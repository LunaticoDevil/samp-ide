/*
 * This file is part of AndroidIDE.
 *
 * AndroidIDE is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.itsaky.androidide.acpchat

import com.itsaky.androidide.acp.AcpClient
import com.itsaky.androidide.acp.AcpClientListener
import com.itsaky.androidide.acp.AcpConnection
import com.itsaky.androidide.acp.AcpRpcException
import com.itsaky.androidide.acp.AcpSession
import com.itsaky.androidide.acp.AcpSessionUpdate
import com.itsaky.androidide.process.DuplexProcessRequest
import java.io.File
import java.util.LinkedHashMap
import java.util.concurrent.CompletionException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

enum class AcpChatRole {
  USER,
  AGENT,
  TOOL
}

data class AcpChatMessage(
  val id: String,
  val role: AcpChatRole,
  val text: String,
  val status: String? = null
)

data class AcpChatSnapshot(
  val cwd: String,
  val status: String = "Desconectado",
  val messages: List<AcpChatMessage> = emptyList(),
  val starting: Boolean = false,
  val ready: Boolean = false,
  val generating: Boolean = false,
  val cancellable: Boolean = false,
  val historyTruncated: Boolean = false
)

interface AcpChatRuntime : AutoCloseable {
  fun addListener(listener: (AcpChatSnapshot) -> Unit)
  fun removeListener(listener: (AcpChatSnapshot) -> Unit)
  fun start()
  fun send(text: String): Boolean
  fun cancel()
}

interface AcpRuntimeRegistry {
  fun getOrCreate(projectRoot: File): AcpChatRuntime
  fun closeProject(projectRoot: File)
  fun closeAll()
}

class DefaultAcpRuntimeRegistry(private val client: AcpClient) : AcpRuntimeRegistry {

  private val runtimes = LinkedHashMap<String, AcpChatRuntime>()

  override fun getOrCreate(projectRoot: File): AcpChatRuntime = synchronized(runtimes) {
    val canonical = runCatching { projectRoot.canonicalFile }.getOrElse { projectRoot.absoluteFile }
    runtimes.getOrPut(canonical.path) { ProjectAcpChatRuntime(client, canonical) }
  }

  override fun closeProject(projectRoot: File) {
    val canonicalPath = runCatching { projectRoot.canonicalPath }.getOrElse { projectRoot.absolutePath }
    synchronized(runtimes) { runtimes.remove(canonicalPath) }?.close()
  }

  override fun closeAll() {
    val active = synchronized(runtimes) {
      runtimes.values.toList().also { runtimes.clear() }
    }
    active.forEach(AcpChatRuntime::close)
  }
}

internal class ProjectAcpChatRuntime(
  private val client: AcpClient,
  private val projectRoot: File
) : AcpChatRuntime, AcpClientListener {

  private val lock = Any()
  private val listeners = CopyOnWriteArrayList<(AcpChatSnapshot) -> Unit>()
  private val messages = LinkedHashMap<String, AcpChatMessage>()
  private val closed = AtomicBoolean(false)
  private val publishScheduled = AtomicBoolean(false)
  private val publishExecutor = Executors.newSingleThreadScheduledExecutor { runnable ->
    Thread(runnable, "acp-chat-publisher").apply { isDaemon = true }
  }
  private var connection: AcpConnection? = null
  private var sessionId: String? = null
  private var starting = false
  private var generating = false
  private var promptActive = false
  private var setupCancelled = false
  private var historyTruncated = false
  private var turn = 0L
  private var activeAgentMessageId: String? = null
  private var authHelp: String? = null
  private var authMethodId: String? = null
  private var status = "Desconectado"
  private var ready = false

  override fun addListener(listener: (AcpChatSnapshot) -> Unit) {
    listeners += listener
    listener(snapshot())
  }

  override fun removeListener(listener: (AcpChatSnapshot) -> Unit) {
    listeners -= listener
  }

  override fun start() {
    synchronized(lock) {
      if (closed.get() || starting || ready || connection != null) return
      starting = true
      status = "Iniciando OpenCode..."
    }
    publish()

    val next = try {
      client.connect(
        DuplexProcessRequest(
          executable = "opencode",
          arguments = listOf("acp"),
          workingDirectory = projectRoot,
          maxCapturedStderrCharacters = STDERR_LIMIT
        ),
        this
      )
    } catch (error: Throwable) {
      fail("Falha ao iniciar: ${error.safeMessage()}")
      return
    }
    val discard = synchronized(lock) {
      if (closed.get()) true else {
        connection = next
        false
      }
    }
    if (discard) {
      next.close()
      return
    }
    next.initialize().whenComplete { agent, error ->
      if (closed.get()) return@whenComplete
      if (error != null) {
        synchronized(lock) {
          if (connection === next) connection = null
        }
        next.close()
        fail("ACP indisponivel: ${error.safeMessage()}")
      } else {
        synchronized(lock) {
          if (closed.get() || connection !== next) {
            next.close()
            return@whenComplete
          }
          starting = false
          ready = true
          authMethodId = agent.authMethods.firstOrNull()?.id
          authHelp = agent.authMethods.firstOrNull()?.description
          status = buildString {
            append("Pronto")
            agent.name?.let { append(" - ").append(it) }
            agent.version?.let { append(' ').append(it) }
          }
        }
        publish()
      }
    }
  }

  override fun send(text: String): Boolean {
    val prompt = text.trim()
    if (prompt.isEmpty()) return false
    val activeConnection: AcpConnection
    synchronized(lock) {
      if (!ready || generating || closed.get()) return false
      activeConnection = connection ?: return false
      generating = true
      promptActive = false
      setupCancelled = false
      turn++
      activeAgentMessageId = "agent-turn-$turn"
      messages["user-turn-$turn"] = AcpChatMessage("user-turn-$turn", AcpChatRole.USER, prompt)
      trimMessages()
      status = "Enviando..."
    }
    publish()

    val sessionFuture = sessionId?.let { java.util.concurrent.CompletableFuture.completedFuture(it) }
      ?: createSession(activeConnection).thenApply { session ->
        synchronized(lock) {
          if (setupCancelled || closed.get() || connection !== activeConnection) {
            throw java.util.concurrent.CancellationException("Preparacao cancelada")
          }
          sessionId = session.sessionId
        }
        session.sessionId
      }

    sessionFuture.thenCompose { id ->
      synchronized(lock) {
        if (closed.get()) throw IllegalStateException("Chat encerrado")
        promptActive = true
        status = "Gerando resposta..."
      }
      publish()
      activeConnection.prompt(id, prompt)
    }
      .whenComplete { result, error ->
        val cancelledDuringSetup = synchronized(lock) { setupCancelled }
        if (error != null && !cancelledDuringSetup) {
          synchronized(lock) { sessionId }?.let { id ->
            runCatching { activeConnection.cancelPrompt(id) }
          }
        }
        synchronized(lock) {
          generating = false
          promptActive = false
          setupCancelled = false
          if (cancelledDuringSetup) sessionId = null
          activeAgentMessageId = null
          status = if (cancelledDuringSetup) {
            "Preparacao cancelada"
          } else if (error != null) {
            errorStatus("Falha no prompt", error)
          } else {
            when (result.get("stopReason")?.asString) {
              "cancelled" -> "Geracao cancelada"
              "end_turn" -> "Pronto"
              null -> "Turno concluido"
              else -> "Concluido: ${result.get("stopReason").asString}"
            }
          }
        }
        publish()
      }
    return true
  }

  private fun createSession(activeConnection: AcpConnection): CompletableFuture<AcpSession> {
    return activeConnection.newSession(projectRoot).handle { session, error -> session to error }
      .thenCompose { (session, error) ->
        if (error == null && session != null) {
          return@thenCompose CompletableFuture.completedFuture(session)
        }
        if (error == null) {
          return@thenCompose failedFuture(IllegalStateException("Resposta de sessao vazia"))
        }
        val methodId = synchronized(lock) { authMethodId }
        if (methodId == null || !error.isAuthFailure()) {
          return@thenCompose failedFuture(error)
        }
        activeConnection.authenticate(methodId).thenCompose {
          activeConnection.newSession(projectRoot)
        }
      }
  }

  override fun cancel() {
    var closeConnection: AcpConnection? = null
    val activeSession = synchronized(lock) {
      if (!generating) return
      if (!promptActive) {
        setupCancelled = true
        ready = false
        status = "Cancelando preparacao..."
        closeConnection = connection
        null
      } else {
        status = "Cancelando..."
        sessionId
      }
    }
    if (closeConnection != null) {
      closeConnection?.close()
      publish()
      return
    }
    publish()
    if (activeSession != null) {
      runCatching { connection?.cancelPrompt(activeSession) }
        .onFailure { fail("Falha ao cancelar: ${it.safeMessage()}") }
    }
  }

  override fun onSessionUpdate(update: AcpSessionUpdate) {
    synchronized(lock) {
      if (closed.get()) return
      val activeSession = sessionId
      if (activeSession != null && update.sessionId != activeSession) return
      val type = update.update.get("sessionUpdate")?.asString ?: return
      when (type) {
        "agent_message_chunk" -> appendAgentChunk(update)
        "tool_call", "tool_call_update" -> updateTool(update)
        "usage_update" -> {
          val used = update.update.get("used")?.asLong
          val size = update.update.get("size")?.asLong
          if (used != null && size != null) status = "Gerando - contexto $used/$size"
        }
      }
    }
    schedulePublish()
  }

  private fun appendAgentChunk(notification: AcpSessionUpdate) {
    val text = notification.update.getAsJsonObject("content")?.get("text")?.asString ?: return
    val id = notification.update.get("messageId")?.asString ?: activeAgentMessageId ?: "agent-turn-$turn"
    val current = messages[id]
    messages[id] = AcpChatMessage(
      id = id,
      role = AcpChatRole.AGENT,
      text = appendBounded(current?.text.orEmpty(), text, MESSAGE_LIMIT)
    )
    trimMessages()
    status = "Gerando resposta..."
  }

  private fun updateTool(notification: AcpSessionUpdate) {
    val id = notification.update.get("toolCallId")?.asString ?: return
    val current = messages[id]
    val title = notification.update.get("title")?.asString ?: current?.text ?: "Ferramenta"
    val toolStatus = notification.update.get("status")?.asString ?: current?.status
    messages[id] = AcpChatMessage(id, AcpChatRole.TOOL, title.takeLast(MESSAGE_LIMIT), toolStatus)
    trimMessages()
  }

  override fun onStderr(text: String) {
    // stderr is intentionally not surfaced because agents may include sensitive diagnostics.
  }

  override fun onClosed(error: Throwable?) {
    if (closed.get()) return
    synchronized(lock) {
      connection = null
      starting = false
      ready = false
      generating = false
      promptActive = false
      sessionId = null
      status = error?.let { "Conexao encerrada: ${it.safeMessage()}" }
        ?: "Conexao encerrada"
    }
    publish()
  }

  private fun fail(message: String) {
    synchronized(lock) {
      starting = false
      ready = false
      generating = false
      promptActive = false
      status = message
    }
    publish()
  }

  private fun snapshot(): AcpChatSnapshot = synchronized(lock) {
    AcpChatSnapshot(
      cwd = projectRoot.path,
      status = status,
      messages = messages.values.toList(),
      starting = starting,
      ready = ready,
      generating = generating,
      cancellable = generating,
      historyTruncated = historyTruncated
    )
  }

  private fun publish() {
    val next = snapshot()
    listeners.forEach { listener -> runCatching { listener(next) } }
  }

  private fun schedulePublish() {
    if (closed.get() || !publishScheduled.compareAndSet(false, true)) return
    runCatching {
      publishExecutor.schedule({
        publishScheduled.set(false)
        if (!closed.get()) publish()
      }, PUBLISH_INTERVAL_MILLIS, TimeUnit.MILLISECONDS)
    }.onFailure { publishScheduled.set(false) }
  }

  private fun trimMessages() {
    while (messages.size > MESSAGE_COUNT_LIMIT) {
      val first = messages.entries.firstOrNull()?.key ?: return
      messages.remove(first)
      historyTruncated = true
    }
  }

  private fun errorStatus(prefix: String, error: Throwable): String {
    val detail = error.safeMessage()
    val auth = authHelp.takeIf {
      detail.contains("auth", ignoreCase = true) || detail.contains("provider", ignoreCase = true)
    }
    return "$prefix: $detail" + (auth?.let { ". $it" } ?: "")
  }

  override fun close() {
    if (!closed.compareAndSet(false, true)) return
    synchronized(lock) {
      connection?.close()
      connection = null
      ready = false
      generating = false
      promptActive = false
      sessionId = null
      status = "Encerrado"
    }
    publishExecutor.shutdownNow()
    publish()
    listeners.clear()
  }

  companion object {
    private const val STDERR_LIMIT = 16 * 1024
    private const val MESSAGE_LIMIT = 32 * 1024
    private const val MESSAGE_COUNT_LIMIT = 100
    private const val PUBLISH_INTERVAL_MILLIS = 150L
  }
}

private fun appendBounded(current: String, next: String, limit: Int): String {
  if (current.length + next.length <= limit) return current + next
  val marker = "[Inicio da mensagem ocultado]\n"
  val available = (limit - marker.length).coerceAtLeast(0)
  return marker + (current + next).takeLast(available)
}

private fun Throwable.isAuthFailure(): Boolean {
  var current = this
  while ((current is CompletionException || current is java.util.concurrent.ExecutionException) &&
    current.cause != null) {
    current = current.cause!!
  }
  return current is AcpRpcException && (
    current.code == -32000 ||
      current.message.contains("auth", ignoreCase = true) ||
      current.message.contains("login", ignoreCase = true)
    )
}

private fun <T> failedFuture(error: Throwable): CompletableFuture<T> {
  return CompletableFuture<T>().also { it.completeExceptionally(error) }
}

private fun Throwable.safeMessage(): String {
  var current = this
  while ((current is CompletionException || current is java.util.concurrent.ExecutionException) &&
    current.cause != null) {
    current = current.cause!!
  }
  return current.message ?: current.javaClass.simpleName
}
