/*
 * This file is part of AndroidIDE.
 *
 * AndroidIDE is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.termux.shared.shell.command.runner

import android.content.Context
import com.itsaky.androidide.process.BoundedTextBuffer
import com.itsaky.androidide.process.ProcessEvent
import com.itsaky.androidide.process.ProcessHandle
import com.itsaky.androidide.process.ProcessListener
import com.itsaky.androidide.process.ProcessRequest
import com.itsaky.androidide.process.ProcessResult
import com.itsaky.androidide.process.ProcessRunner
import com.itsaky.androidide.process.ProcessStream
import com.itsaky.androidide.process.ProcessTermination
import com.itsaky.androidide.process.ProcessTerminationArbiter
import com.termux.shared.termux.TermuxConstants
import com.termux.shared.termux.file.TermuxFileUtils
import com.termux.shared.termux.shell.TermuxShellUtils
import com.termux.shared.termux.shell.command.environment.TermuxShellEnvironment
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

internal data class PreparedProcess(
  val command: List<String>,
  val workingDirectory: File,
  val environment: Map<String, String>
)

internal fun interface ProcessRequestPreparer {
  fun prepare(request: ProcessRequest): PreparedProcess
}

internal fun interface ProcessStarter {
  fun start(process: PreparedProcess): Process
}

internal class BootstrapUnavailableException(message: String) : IllegalStateException(message)

class TermuxProcessRunner internal constructor(
  private val preparer: ProcessRequestPreparer,
  private val starter: ProcessStarter,
  private val executor: ExecutorService,
  private val scheduler: ScheduledExecutorService,
  private val terminationExecutor: Executor? = null
) : ProcessRunner {

  constructor(context: Context) : this(
    preparer = TermuxProcessPreparer(context.applicationContext),
    starter = ProcessStarter { prepared ->
      ProcessBuilder(prepared.command)
        .directory(prepared.workingDirectory)
        .redirectErrorStream(false)
        .also { builder ->
          builder.environment().apply {
            clear()
            putAll(prepared.environment)
          }
        }
        .start()
    },
    executor = Executors.newCachedThreadPool(),
    scheduler = Executors.newSingleThreadScheduledExecutor(),
    terminationExecutor = null
  )

  override fun start(request: ProcessRequest, listener: ProcessListener): ProcessHandle {
    val operation = Operation(request, listener)
    executor.execute(operation::run)
    return operation
  }

  private inner class Operation(
    private val request: ProcessRequest,
    private val listener: ProcessListener
  ) : ProcessHandle {

    override val operationId: String = UUID.randomUUID().toString()
    private val process = AtomicReference<Process?>()
    private val terminalCause = ProcessTerminationArbiter()
    private val finished = AtomicBoolean(false)
    private val terminationDispatched = AtomicBoolean(false)
    private val eventLock = Any()
    private val stdout = BoundedTextBuffer(request.maxCapturedCharacters)
    private val stderr = BoundedTextBuffer(request.maxCapturedCharacters)

    fun run() {
      if (terminalCause.cause == ProcessTermination.CANCELLED) {
        finish(ProcessTermination.CANCELLED)
        return
      }

      try {
        val prepared = preparer.prepare(request)
        val startedProcess = starter.start(prepared)
        process.set(startedProcess)
        startedProcess.outputStream.close()
        emitWhileRunning(ProcessEvent.Started(operationId))

        if (terminalCause.cause == ProcessTermination.CANCELLED) {
          dispatchTermination(startedProcess)
        }

        val stdoutPump = pump(startedProcess.inputStream, ProcessStream.STDOUT, stdout)
        val stderrPump = pump(startedProcess.errorStream, ProcessStream.STDERR, stderr)
        val timeout = if (request.timeoutMillis > 0L) {
          scheduler.schedule({
            if (startedProcess.isAlive && terminalCause.claim(ProcessTermination.TIMED_OUT)) {
              dispatchTermination(startedProcess)
            }
          }, request.timeoutMillis, TimeUnit.MILLISECONDS)
        } else null

        val exitCode = startedProcess.waitFor()
        terminalCause.claim(ProcessTermination.EXITED)
        joinPump(stdoutPump, startedProcess.inputStream)
        joinPump(stderrPump, startedProcess.errorStream)
        timeout?.cancel(false)
        finish(terminalCause.resolve(ProcessTermination.EXITED), exitCode)
      } catch (error: BootstrapUnavailableException) {
        finish(ProcessTermination.BOOTSTRAP_UNAVAILABLE, message = error.message)
      } catch (error: Throwable) {
        finish(
          terminalCause.resolve(ProcessTermination.FAILED),
          message = error.message ?: error.javaClass.simpleName
        )
      } finally {
        process.getAndSet(null)?.let { if (it.isAlive) terminate(it) }
      }
    }

    override fun cancel() {
      if (finished.get()) return
      val current = process.get()
      if (current != null && !current.isAlive) return
      if (!terminalCause.claim(ProcessTermination.CANCELLED)) return
      current?.let(::dispatchTermination)
    }

    private fun pump(
      input: InputStream,
      stream: ProcessStream,
      capture: BoundedTextBuffer
    ): Thread = Thread({
      runCatching {
        InputStreamReader(input, StandardCharsets.UTF_8).use { reader ->
          val chars = CharArray(1024)
          while (!finished.get()) {
            val count = reader.read(chars)
            if (count < 0) break
            if (count == 0) continue
            val text = String(chars, 0, count)
            capture.append(text)
            emitWhileRunning(ProcessEvent.Output(operationId, stream, text))
          }
        }
      }
    }, "process-$operationId-${stream.name.lowercase()}").apply {
      isDaemon = true
      start()
    }

    private fun joinPump(thread: Thread, stream: InputStream) {
      thread.join(PUMP_JOIN_MILLIS)
      if (thread.isAlive) {
        runCatching { stream.close() }
        thread.interrupt()
        thread.join(PUMP_CLOSE_JOIN_MILLIS)
      }
    }

    private fun dispatchTermination(target: Process) {
      if (!terminationDispatched.compareAndSet(false, true)) return
      (terminationExecutor ?: executor).execute { terminate(target) }
    }

    private fun terminate(target: Process) = synchronized(target) {
      if (target.isAlive) {
        // The fixed supervisor script receives TERM and forwards it to the setsid process group.
        target.destroy()
        if (!target.waitFor(TERMINATION_GRACE_MILLIS, TimeUnit.MILLISECONDS) && target.isAlive) {
          target.destroyForcibly()
          target.waitFor(FORCED_TERMINATION_WAIT_MILLIS, TimeUnit.MILLISECONDS)
        }
      }
      runCatching { target.inputStream.close() }
      runCatching { target.errorStream.close() }
      runCatching { target.outputStream.close() }
    }

    private fun finish(
      termination: ProcessTermination,
      exitCode: Int? = null,
      message: String? = null
    ) {
      val resolvedTermination = terminalCause.resolve(termination)
      if (!finished.compareAndSet(false, true)) return
      synchronized(eventLock) {
        emit(ProcessEvent.Finished(ProcessResult(
          operationId = operationId,
          termination = resolvedTermination,
          exitCode = exitCode,
          stdout = stdout.toString(),
          stderr = stderr.toString(),
          message = message
        )))
      }
    }

    private fun emitWhileRunning(event: ProcessEvent) {
      synchronized(eventLock) {
        if (!finished.get()) emit(event)
      }
    }

    private fun emit(event: ProcessEvent) {
      runCatching { listener.onEvent(event) }
    }
  }

  companion object {
    private const val TERMINATION_GRACE_MILLIS = 1_000L
    private const val FORCED_TERMINATION_WAIT_MILLIS = 250L
    private const val PUMP_JOIN_MILLIS = 1_000L
    private const val PUMP_CLOSE_JOIN_MILLIS = 250L
  }
}

internal class TermuxProcessPreparer(private val context: Context) : ProcessRequestPreparer {

  override fun prepare(request: ProcessRequest): PreparedProcess {
    return prepare(request.executable, request.arguments, request.workingDirectory)
  }

  fun prepare(
    executableValue: String,
    arguments: List<String>,
    requestedWorkingDirectory: File
  ): PreparedProcess {
    ensureBootstrapReady()
    require(requestedWorkingDirectory.isDirectory) {
      "Diretorio de trabalho indisponivel: ${requestedWorkingDirectory.path}"
    }

    val workingDirectory = requestedWorkingDirectory.canonicalFile
    val executable = resolveExecutable(executableValue, workingDirectory)
    val childCommand = TermuxShellUtils.setupShellCommandArguments(
      executable.absolutePath,
      arguments.toTypedArray()
    )
    val supervisor = ensureSupervisorScript()
    val shell = File(TermuxConstants.TERMUX_BIN_PREFIX_DIR, "sh")
    val environment = TermuxShellEnvironment().getEnvironment(context, false).apply {
      remove("BASH_ENV")
      remove("ENV")
      remove("SHELLOPTS")
      remove("LD_PRELOAD")
      remove("LD_LIBRARY_PATH")
      put("PATH", TermuxConstants.TERMUX_BIN_PREFIX_DIR_PATH)
      put("PWD", workingDirectory.absolutePath)
    }

    return PreparedProcess(
      command = buildList {
        add(shell.absolutePath)
        add(supervisor.absolutePath)
        addAll(childCommand)
      },
      workingDirectory = workingDirectory,
      environment = environment
    )
  }

  private fun ensureBootstrapReady() {
    val requiredExecutables = listOf("sh", "kill", "sleep", "setsid")
      .map { File(TermuxConstants.TERMUX_BIN_PREFIX_DIR, it) }
    val ready = TermuxFileUtils.isTermuxPrefixDirectoryAccessible(false, false) == null &&
      !TermuxFileUtils.isTermuxPrefixDirectoryEmpty() &&
      !TermuxConstants.TERMUX_STAGING_PREFIX_DIR.exists() &&
      TermuxConstants.TERMUX_BIN_PREFIX_DIR.isDirectory &&
      TermuxShellUtils.shellExists(false) &&
      requiredExecutables.all(File::canExecute)
    if (!ready) {
      throw BootstrapUnavailableException(
        "O ambiente Termux ainda nao foi instalado. Conclua a configuracao da IDE."
      )
    }
  }

  private fun resolveExecutable(value: String, workingDirectory: File): File {
    val executable = File(value).let {
      when {
        it.isAbsolute -> it.canonicalFile
        value.contains(File.separatorChar) -> File(workingDirectory, value).canonicalFile.also { file ->
          require(file.toPath().startsWith(workingDirectory.toPath())) {
            "Executavel relativo fora do projeto: $value"
          }
        }
        else -> File(TermuxConstants.TERMUX_BIN_PREFIX_DIR_PATH, value).canonicalFile
      }
    }
    require(executable.isFile && executable.canExecute()) {
      "Executavel indisponivel: ${executable.path}"
    }
    return executable
  }

  private fun ensureSupervisorScript(): File {
    return synchronized(SUPERVISOR_INSTALL_LOCK) {
      val directory = File(context.filesDir, "process-runner")
      require(directory.isDirectory || directory.mkdirs()) {
        "Nao foi possivel criar ${directory.path}"
      }
      val script = File(directory, "supervise.sh")
      val expected = buildSupervisorScript(TermuxConstants.TERMUX_BIN_PREFIX_DIR_PATH)
      if (script.isFile && script.readText() == expected && script.canExecute()) {
        return@synchronized script
      }

      val staging = File(directory, "supervise-${UUID.randomUUID()}.tmp")
      try {
        staging.writeText(expected)
        require(staging.setExecutable(true, true)) { "Nao foi possivel preparar o supervisor" }
        runCatching {
          Files.move(
            staging.toPath(),
            script.toPath(),
            StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING
          )
        }.getOrElse {
          Files.move(staging.toPath(), script.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
      } finally {
        if (staging.exists()) staging.delete()
      }
      script
    }
  }

  companion object {
    private val SUPERVISOR_INSTALL_LOCK = Any()
  }
}

internal fun buildSupervisorScript(binDirectory: String): String {
  return """
      #!${binDirectory}/sh
      child=0
      signal_pending=0

      cleanup_group() {
        if [ "${'$'}child" -gt 0 ] && "${binDirectory}/kill" -0 -- "-${'$'}child" 2>/dev/null; then
          "${binDirectory}/kill" -TERM -- "-${'$'}child" 2>/dev/null || true
          "${binDirectory}/sleep" 0.5
          "${binDirectory}/kill" -KILL -- "-${'$'}child" 2>/dev/null || true
        fi
      }

      interrupted() {
        signal_pending=1
        if [ "${'$'}child" -gt 0 ]; then
          cleanup_group
          exit 143
        fi
      }

      trap interrupted TERM INT HUP
      exec 3<&0
      "${binDirectory}/setsid" "${'$'}@" <&3 3<&- &
      child=${'$'}!
      exec 3<&-
      if [ "${'$'}signal_pending" -eq 1 ]; then
        cleanup_group
        exit 143
      fi
      wait "${'$'}child"
      status=${'$'}?
      cleanup_group
      trap - TERM INT HUP
      exit "${'$'}status"
    """.trimIndent() + "\n"
}
