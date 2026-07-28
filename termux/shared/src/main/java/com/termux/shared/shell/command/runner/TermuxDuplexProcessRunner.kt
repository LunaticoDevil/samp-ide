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
import com.itsaky.androidide.process.DuplexProcessConnection
import com.itsaky.androidide.process.DuplexProcessEvent
import com.itsaky.androidide.process.DuplexProcessListener
import com.itsaky.androidide.process.DuplexProcessRequest
import com.itsaky.androidide.process.DuplexProcessRunner
import com.itsaky.androidide.process.ProcessStream
import com.itsaky.androidide.process.ProcessTermination
import com.itsaky.androidide.process.ProcessTerminationArbiter
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

internal fun interface DuplexProcessRequestPreparer {
  fun prepare(request: DuplexProcessRequest): PreparedProcess
}

class TermuxDuplexProcessRunner internal constructor(
  private val preparer: DuplexProcessRequestPreparer,
  private val starter: ProcessStarter,
  private val executor: ExecutorService,
  private val terminationExecutor: Executor? = null
) : DuplexProcessRunner {

  constructor(context: Context) : this(
    preparer = TermuxProcessPreparer(context.applicationContext).let { termuxPreparer ->
      DuplexProcessRequestPreparer { request ->
        termuxPreparer.prepare(request.executable, request.arguments, request.workingDirectory)
      }
    },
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
    executor = Executors.newCachedThreadPool()
  )

  override fun start(
    request: DuplexProcessRequest,
    listener: DuplexProcessListener
  ): DuplexProcessConnection {
    val operation = Operation(request, listener)
    executor.execute(operation::run)
    return operation
  }

  private inner class Operation(
    private val request: DuplexProcessRequest,
    private val listener: DuplexProcessListener
  ) : DuplexProcessConnection {

    override val operationId: String = UUID.randomUUID().toString()
    private val process = AtomicReference<Process?>()
    private val terminalCause = ProcessTerminationArbiter()
    private val finished = AtomicBoolean(false)
    private val inputClosed = AtomicBoolean(false)
    private val terminationDispatched = AtomicBoolean(false)
    private val eventLock = Any()
    private val writeLock = Any()
    private val stderr = BoundedTextBuffer(request.maxCapturedStderrCharacters)

    fun run() {
      if (terminalCause.cause == ProcessTermination.CANCELLED) {
        finish(ProcessTermination.CANCELLED)
        return
      }

      try {
        val prepared = preparer.prepare(request)
        if (terminalCause.cause == ProcessTermination.CANCELLED) {
          finish(ProcessTermination.CANCELLED)
          return
        }
        val startedProcess = starter.start(prepared)
        process.set(startedProcess)
        if (inputClosed.get()) startedProcess.outputStream.close()
        emitWhileRunning(DuplexProcessEvent.Started(operationId))
        if (terminalCause.cause == ProcessTermination.CANCELLED) {
          dispatchTermination(startedProcess)
        }

        val stdoutPump = pump(startedProcess.inputStream, ProcessStream.STDOUT, null)
        val stderrPump = pump(startedProcess.errorStream, ProcessStream.STDERR, stderr)
        val exitCode = startedProcess.waitFor()
        terminalCause.claim(ProcessTermination.EXITED)
        joinPump(stdoutPump, startedProcess.inputStream)
        joinPump(stderrPump, startedProcess.errorStream)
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

    @Throws(IOException::class)
    override fun write(bytes: ByteArray) {
      require(bytes.isNotEmpty()) { "Cannot write an empty payload" }
      synchronized(writeLock) {
        if (finished.get() || inputClosed.get()) throw IOException("Process input is closed")
        val current = process.get() ?: throw IOException("Process has not started")
        if (!current.isAlive) throw IOException("Process is not running")
        current.outputStream.write(bytes)
        current.outputStream.flush()
      }
    }

    @Throws(IOException::class)
    override fun closeInput() {
      synchronized(writeLock) {
        if (!inputClosed.compareAndSet(false, true)) return
        process.get()?.outputStream?.close()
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
      capture: BoundedTextBuffer?
    ): Thread = Thread({
      val failure = runCatching {
        InputStreamReader(input, StandardCharsets.UTF_8).use { reader ->
          val chars = CharArray(1024)
          while (!finished.get()) {
            val count = reader.read(chars)
            if (count < 0) break
            if (count == 0) continue
            val text = String(chars, 0, count)
            capture?.append(text)
            emitWhileRunning(DuplexProcessEvent.Output(operationId, stream, text))
          }
        }
      }.exceptionOrNull()
      emitWhileRunning(DuplexProcessEvent.StreamClosed(
        operationId = operationId,
        stream = stream,
        message = failure?.let { it.message ?: it.javaClass.simpleName }
      ))
    }, "duplex-$operationId-${stream.name.lowercase()}").apply {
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
        target.destroy()
        if (!target.waitFor(TERMINATION_GRACE_MILLIS, TimeUnit.MILLISECONDS) && target.isAlive) {
          target.destroyForcibly()
          target.waitFor(FORCED_TERMINATION_WAIT_MILLIS, TimeUnit.MILLISECONDS)
        }
      }
      runCatching { target.inputStream.close() }
      runCatching { target.errorStream.close() }
      runCatching { target.outputStream.close() }
      inputClosed.set(true)
    }

    private fun finish(
      termination: ProcessTermination,
      exitCode: Int? = null,
      message: String? = null
    ) {
      val resolved = terminalCause.resolve(termination)
      if (!finished.compareAndSet(false, true)) return
      inputClosed.set(true)
      synchronized(eventLock) {
        emit(DuplexProcessEvent.Finished(
          operationId = operationId,
          termination = resolved,
          exitCode = exitCode,
          stderr = stderr.toString(),
          message = message
        ))
      }
    }

    private fun emitWhileRunning(event: DuplexProcessEvent) {
      synchronized(eventLock) {
        if (!finished.get()) emit(event)
      }
    }

    private fun emit(event: DuplexProcessEvent) {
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
