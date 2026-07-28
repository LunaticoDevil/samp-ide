/*
 * This file is part of AndroidIDE.
 *
 * AndroidIDE is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.itsaky.androidide.acp

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.itsaky.androidide.process.DuplexProcessConnection
import com.itsaky.androidide.process.DuplexProcessEvent
import com.itsaky.androidide.process.DuplexProcessRequest
import com.itsaky.androidide.process.DuplexProcessRunner
import com.itsaky.androidide.process.ProcessStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

class AcpClient(
  private val processRunner: DuplexProcessRunner,
  private val maxFrameCharacters: Int = DEFAULT_MAX_FRAME_CHARACTERS,
  private val requestTimeoutMillis: Long = DEFAULT_REQUEST_TIMEOUT_MILLIS
) {

  init {
    require(maxFrameCharacters > 0) { "Frame limit must be positive" }
    require(requestTimeoutMillis > 0) { "Request timeout must be positive" }
  }

  fun connect(
    request: DuplexProcessRequest,
    listener: AcpClientListener,
    permissionPolicy: AcpPermissionPolicy = AllowOncePermissionPolicy
  ): AcpConnection {
    return AcpConnection(
      runner = processRunner,
      processRequest = request,
      listener = listener,
      permissionPolicy = permissionPolicy,
      maxFrameCharacters = maxFrameCharacters,
      requestTimeoutMillis = requestTimeoutMillis
    ).also(AcpConnection::start)
  }

  companion object {
    const val DEFAULT_MAX_FRAME_CHARACTERS = 1024 * 1024
    const val DEFAULT_REQUEST_TIMEOUT_MILLIS = 120_000L
  }
}

class AcpConnection internal constructor(
  private val runner: DuplexProcessRunner,
  private val processRequest: DuplexProcessRequest,
  private val listener: AcpClientListener,
  private val permissionPolicy: AcpPermissionPolicy,
  private val maxFrameCharacters: Int,
  private val requestTimeoutMillis: Long
) : AutoCloseable {

  private data class PendingRequest(
    val future: CompletableFuture<JsonElement>,
    val timeout: AtomicReference<ScheduledFuture<*>?> = AtomicReference()
  )

  private val gson = Gson()
  private val framer = JsonLineFramer(maxFrameCharacters)
  private val nextId = AtomicLong(1L)
  private val process = AtomicReference<DuplexProcessConnection?>()
  private val startedEventSeen = AtomicBoolean(false)
  private val started = CompletableFuture<Unit>()
  private val closed = AtomicBoolean(false)
  private val pending = ConcurrentHashMap<String, PendingRequest>()
  private val cancelledSessions = ConcurrentHashMap.newKeySet<String>()
  private val permissionLock = Any()
  private val scheduler = Executors.newSingleThreadScheduledExecutor { runnable ->
    Thread(runnable, "acp-request-timeouts").apply { isDaemon = true }
  }

  internal fun start() {
    try {
      val connection = runner.start(processRequest, ::onProcessEvent)
      process.set(connection)
      if (closed.get()) {
        connection.cancel()
      } else if (startedEventSeen.get()) {
        started.complete(Unit)
      }
    } catch (error: Throwable) {
      fail(AcpProtocolException("Failed to start ACP process", error))
    }
  }

  fun initialize(): CompletableFuture<AcpAgentInfo> {
    val capabilities = JsonObject().apply {
      add("fs", JsonObject().apply {
        addProperty("readTextFile", false)
        addProperty("writeTextFile", false)
      })
      addProperty("terminal", false)
    }
    val params = JsonObject().apply {
      addProperty("protocolVersion", PROTOCOL_VERSION)
      add("clientCapabilities", capabilities)
    }
    return request("initialize", params).thenApply { element ->
      val result = element.requireObject("initialize result")
      val version = result.requiredInt("protocolVersion")
      if (version != PROTOCOL_VERSION) {
        throw AcpProtocolException("Unsupported ACP protocol version: $version")
      }
      val info = result.getAsJsonObject("agentInfo")
      AcpAgentInfo(
        protocolVersion = version,
        name = info?.nullableString("name"),
        version = info?.nullableString("version"),
        authMethods = result.getAsJsonArray("authMethods")?.mapNotNull { auth ->
          runCatching {
            val objectValue = auth.requireObject("auth method")
            AcpAuthMethod(
              id = objectValue.requiredString("id"),
              name = objectValue.requiredString("name"),
              description = objectValue.nullableString("description")
            )
          }.getOrNull()
        }.orEmpty()
      )
    }
  }

  fun newSession(workingDirectory: File): CompletableFuture<AcpSession> {
    require(workingDirectory.isAbsolute) { "Session cwd must be absolute" }
    val params = JsonObject().apply {
      addProperty("cwd", workingDirectory.path)
      add("mcpServers", JsonArray())
    }
    return request("session/new", params).thenApply { element ->
      val result = element.requireObject("session/new result")
      AcpSession(result.requiredString("sessionId"), result.get("configOptions"))
    }
  }

  fun loadSession(sessionId: String, workingDirectory: File): CompletableFuture<AcpSession> {
    require(sessionId.isNotBlank()) { "Session id must not be blank" }
    require(workingDirectory.isAbsolute) { "Session cwd must be absolute" }
    val params = JsonObject().apply {
      addProperty("sessionId", sessionId)
      addProperty("cwd", workingDirectory.path)
      add("mcpServers", JsonArray())
    }
    return request("session/load", params).thenApply { element ->
      val result = element.requireObject("session/load result")
      AcpSession(sessionId, result.get("configOptions"))
    }
  }

  fun listSessions(workingDirectory: File): CompletableFuture<JsonObject> {
    require(workingDirectory.isAbsolute) { "Session cwd must be absolute" }
    return request("session/list", JsonObject().apply {
      addProperty("cwd", workingDirectory.path)
    }).thenApply { it.requireObject("session/list result") }
  }

  fun authenticate(methodId: String): CompletableFuture<Unit> {
    require(methodId.isNotBlank()) { "Authentication method id must not be blank" }
    return request("authenticate", JsonObject().apply {
      addProperty("methodId", methodId)
    }).thenApply { Unit }
  }

  fun prompt(sessionId: String, text: String): CompletableFuture<JsonObject> {
    require(sessionId.isNotBlank()) { "Session id must not be blank" }
    require(text.isNotBlank()) { "Prompt must not be blank" }
    val prompt = JsonArray().apply {
      add(JsonObject().apply {
        addProperty("type", "text")
        addProperty("text", text)
      })
    }
    cancelledSessions.remove(sessionId)
    return request("session/prompt", JsonObject().apply {
      addProperty("sessionId", sessionId)
      add("prompt", prompt)
    }, PROMPT_TIMEOUT_MILLIS)
      .thenApply { it.requireObject("session/prompt result") }
      .whenComplete { _, _ -> cancelledSessions.remove(sessionId) }
  }

  fun cancelPrompt(sessionId: String) {
    require(sessionId.isNotBlank()) { "Session id must not be blank" }
    synchronized(permissionLock) {
      cancelledSessions += sessionId
      send(JsonObject().apply {
        addProperty("jsonrpc", JSON_RPC_VERSION)
        addProperty("method", "session/cancel")
        add("params", JsonObject().apply { addProperty("sessionId", sessionId) })
      })
    }
  }

  private fun request(
    method: String,
    params: JsonObject,
    timeoutMillis: Long = requestTimeoutMillis
  ): CompletableFuture<JsonElement> {
    return started.thenCompose {
      if (closed.get()) return@thenCompose failedFuture(AcpProtocolException("ACP connection is closed"))
      val id = nextId.getAndIncrement()
      val key = "n:$id"
      val future = CompletableFuture<JsonElement>()
      val request = PendingRequest(future)
      pending[key] = request
      val timeout = try {
        scheduler.schedule({
          if (pending.remove(key, request)) {
            request.future.completeExceptionally(TimeoutException("ACP request timed out: $method"))
          }
        }, timeoutMillis, TimeUnit.MILLISECONDS)
      } catch (error: Throwable) {
        pending.remove(key, request)
        future.completeExceptionally(error)
        return@thenCompose future
      }
      request.timeout.set(timeout)
      if (pending[key] !== request) timeout.cancel(false)
      try {
        send(JsonObject().apply {
          addProperty("jsonrpc", JSON_RPC_VERSION)
          addProperty("id", id)
          addProperty("method", method)
          add("params", params)
        })
      } catch (error: Throwable) {
        pending.remove(key)?.timeout?.get()?.cancel(false)
        future.completeExceptionally(error)
      }
      future
    }
  }

  private fun send(message: JsonObject) {
    if (closed.get()) throw AcpProtocolException("ACP connection is closed")
    val frame = gson.toJson(message)
    if (frame.length > maxFrameCharacters) {
      throw AcpProtocolException("Outgoing ACP frame exceeds $maxFrameCharacters characters")
    }
    val bytes = (frame + "\n").toByteArray(StandardCharsets.UTF_8)
    try {
      process.get()?.write(bytes) ?: throw AcpProtocolException("ACP process has not started")
    } catch (error: Throwable) {
      fail(AcpProtocolException("Failed to write to ACP process", error))
      throw error
    }
  }

  private fun onProcessEvent(event: DuplexProcessEvent) {
    when (event) {
      is DuplexProcessEvent.Started -> {
        startedEventSeen.set(true)
        if (process.get() != null) started.complete(Unit)
      }
      is DuplexProcessEvent.Output -> {
        if (event.stream == ProcessStream.STDERR) {
          runCatching { listener.onStderr(event.text) }
        } else {
          try {
            framer.append(event.text, ::onFrame)
          } catch (error: Throwable) {
            fail(AcpProtocolException(error.message ?: "Invalid ACP frame", error))
          }
        }
      }
      is DuplexProcessEvent.StreamClosed -> {
        if (event.stream == ProcessStream.STDOUT) {
          fail(AcpProtocolException(
            event.message?.let { "ACP stdout closed: $it" } ?: "ACP stdout closed unexpectedly"
          ))
        }
      }
      is DuplexProcessEvent.Finished -> {
        val detail = event.message
        val error = if (closed.get()) null else AcpProtocolException(
          "ACP process ended (${event.termination}, exit=${event.exitCode})" +
            (detail?.let { ": $it" } ?: "")
        )
        finish(error, cancelProcess = false)
      }
    }
  }

  private fun onFrame(frame: String) {
    val message = try {
      JsonParser.parseString(frame).requireObject("JSON-RPC frame")
    } catch (error: Throwable) {
      throw AcpProtocolException("Invalid JSON-RPC frame", error)
    }
    if (message.nullableString("jsonrpc") != JSON_RPC_VERSION) {
      throw AcpProtocolException("Unsupported JSON-RPC version")
    }

    val method = message.nullableString("method")
    val id = message.get("id")
    val hasId = message.has("id")
    when {
      method != null && hasId -> onReverseRequest(id, method, message.get("params"))
      method != null -> onNotification(method, message.get("params"))
      hasId -> onResponse(id, message)
      else -> throw AcpProtocolException("JSON-RPC frame has no method or id")
    }
  }

  private fun onResponse(id: JsonElement?, message: JsonObject) {
    val key = requestKey(id)
    val request = pending[key] ?: return
    val error = message.getAsJsonObject("error")
    val failure = if (error != null) AcpRpcException(
      code = error.requiredInt("code"),
      message = error.requiredString("message"),
      data = error.get("data")
    ) else null
    val result = if (error == null) {
      message.get("result") ?: throw AcpProtocolException("JSON-RPC response has no result or error")
    } else null
    if (!pending.remove(key, request)) return
    request.timeout.get()?.cancel(false)
    if (error != null) {
      request.future.completeExceptionally(failure!!)
      return
    }
    request.future.complete(result!!)
  }

  private fun onNotification(method: String, params: JsonElement?) {
    if (method != "session/update") return
    val objectValue = params.requireObject("session/update params")
    runCatching {
      listener.onSessionUpdate(AcpSessionUpdate(
        sessionId = objectValue.requiredString("sessionId"),
        update = objectValue.get("update").requireObject("session update")
      ))
    }
  }

  private fun onReverseRequest(id: JsonElement, method: String, params: JsonElement?) {
    requestKey(id)
    if (method != "session/request_permission") {
      sendError(id, -32601, "Method not found: $method")
      return
    }
    try {
      val objectValue = params.requireObject("permission params")
      val options = objectValue.getAsJsonArray("options")?.map { option ->
        val item = option.requireObject("permission option")
        AcpPermissionOption(
          optionId = item.requiredString("optionId"),
          name = item.requiredString("name"),
          kind = item.requiredString("kind")
        )
      }.orEmpty()
      val request = AcpPermissionRequest(
        sessionId = objectValue.requiredString("sessionId"),
        toolCall = objectValue.get("toolCall").requireObject("permission tool call"),
        options = options
      )
      synchronized(permissionLock) {
        val selected = if (request.sessionId in cancelledSessions) null else {
          permissionPolicy.selectOption(request)
            ?.takeIf { candidate -> options.any { it.optionId == candidate } }
        }
        sendResult(id, JsonObject().apply {
          add("outcome", JsonObject().apply {
            if (selected == null) {
              addProperty("outcome", "cancelled")
            } else {
              addProperty("outcome", "selected")
              addProperty("optionId", selected)
            }
          })
        })
      }
    } catch (error: Throwable) {
      sendError(id, -32602, error.message ?: "Invalid permission request")
    }
  }

  private fun sendResult(id: JsonElement, result: JsonElement) {
    send(JsonObject().apply {
      addProperty("jsonrpc", JSON_RPC_VERSION)
      add("id", id.deepCopy())
      add("result", result)
    })
  }

  private fun sendError(id: JsonElement, code: Int, message: String) {
    send(JsonObject().apply {
      addProperty("jsonrpc", JSON_RPC_VERSION)
      add("id", id.deepCopy())
      add("error", JsonObject().apply {
        addProperty("code", code)
        addProperty("message", message)
      })
    })
  }

  private fun fail(error: Throwable) = finish(error, cancelProcess = true)

  private fun finish(error: Throwable?, cancelProcess: Boolean) {
    if (!closed.compareAndSet(false, true)) return
    if (cancelProcess) process.get()?.cancel()
    scheduler.shutdownNow()
    if (!started.isDone) started.completeExceptionally(error ?: AcpProtocolException("ACP connection closed"))
    pending.values.forEach { request ->
      request.timeout.get()?.cancel(false)
      request.future.completeExceptionally(error ?: AcpProtocolException("ACP connection closed"))
    }
    pending.clear()
    runCatching { listener.onClosed(error) }
  }

  override fun close() {
    finish(null, cancelProcess = true)
  }

  companion object {
    private const val JSON_RPC_VERSION = "2.0"
    private const val PROTOCOL_VERSION = 1
    private const val PROMPT_TIMEOUT_MILLIS = 30 * 60 * 1_000L
  }
}

private fun requestKey(id: JsonElement?): String {
  if (id == null || id.isJsonNull) return "null"
  if (!id.isJsonPrimitive) throw AcpProtocolException("Invalid JSON-RPC id")
  val primitive = id.asJsonPrimitive
  return when {
    primitive.isNumber -> {
      val value = runCatching { primitive.asBigDecimal.longValueExact() }
        .getOrElse { throw AcpProtocolException("Invalid numeric JSON-RPC id") }
      "n:$value"
    }
    primitive.isString -> "s:${primitive.asString}"
    else -> throw AcpProtocolException("Invalid JSON-RPC id")
  }
}

private fun JsonElement?.requireObject(label: String): JsonObject {
  if (this == null || !isJsonObject) throw AcpProtocolException("Expected $label object")
  return asJsonObject
}

private fun JsonObject.requiredString(name: String): String {
  val value = nullableString(name)
  if (value.isNullOrBlank()) throw AcpProtocolException("Missing $name")
  return value
}

private fun JsonObject.nullableString(name: String): String? {
  val value = get(name) ?: return null
  return if (value.isJsonPrimitive && value.asJsonPrimitive.isString) value.asString else null
}

private fun JsonObject.requiredInt(name: String): Int {
  val value = get(name)
  if (value == null || !value.isJsonPrimitive || !value.asJsonPrimitive.isNumber) {
    throw AcpProtocolException("Missing $name")
  }
  return value.asInt
}

private fun <T> failedFuture(error: Throwable): CompletableFuture<T> {
  return CompletableFuture<T>().also { it.completeExceptionally(error) }
}
