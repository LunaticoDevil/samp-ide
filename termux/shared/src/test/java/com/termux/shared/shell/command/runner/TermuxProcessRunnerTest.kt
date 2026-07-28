package com.termux.shared.shell.command.runner

import com.google.common.truth.Truth.assertThat
import com.itsaky.androidide.process.ProcessEvent
import com.itsaky.androidide.process.ProcessRequest
import com.itsaky.androidide.process.ProcessResult
import com.itsaky.androidide.process.ProcessTermination
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import org.junit.After
import org.junit.Test

class TermuxProcessRunnerTest {

  private val executor: ExecutorService = Executors.newCachedThreadPool()
  private val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()

  @After
  fun tearDown() {
    executor.shutdownNow()
    scheduler.shutdownNow()
  }

  @Test
  fun `streams both outputs closes stdin and finishes once`() {
    val process = ControlledProcess("stdout", "stderr", initiallyFinished = true)
    val events = CopyOnWriteArrayList<ProcessEvent>()
    val finished = CountDownLatch(1)
    val runner = runner(process)

    runner.start(request()) { event ->
      events += event
      if (event is ProcessEvent.Finished) finished.countDown()
    }

    assertThat(finished.await(2, TimeUnit.SECONDS)).isTrue()
    val result = events.filterIsInstance<ProcessEvent.Finished>().single().result
    assertThat(events.filterIsInstance<ProcessEvent.Started>()).hasSize(1)
    assertThat(events.filterIsInstance<ProcessEvent.Output>().map { it.text })
      .containsAtLeast("stdout", "stderr")
    assertThat(result.termination).isEqualTo(ProcessTermination.EXITED)
    assertThat(result.stdout).isEqualTo("stdout")
    assertThat(result.stderr).isEqualTo("stderr")
    assertThat(process.stdinClosed.get()).isTrue()
  }

  @Test
  fun `cancellation is non blocking idempotent and finishes once`() {
    val process = ControlledProcess()
    val terminationExecutor = CapturingExecutor()
    val started = CountDownLatch(1)
    val finished = CountDownLatch(1)
    val results = CopyOnWriteArrayList<ProcessResult>()
    val handle = runner(process, terminationExecutor).start(request()) { event ->
      if (event is ProcessEvent.Started) started.countDown()
      if (event is ProcessEvent.Finished) {
        results += event.result
        finished.countDown()
      }
    }
    assertThat(started.await(2, TimeUnit.SECONDS)).isTrue()

    handle.cancel()
    handle.cancel()

    assertThat(process.destroyCalls.get()).isEqualTo(0)
    assertThat(terminationExecutor.taskCount).isEqualTo(1)
    terminationExecutor.runNext()
    assertThat(finished.await(3, TimeUnit.SECONDS)).isTrue()
    assertThat(results).hasSize(1)
    assertThat(results.single().termination).isEqualTo(ProcessTermination.CANCELLED)
    assertThat(process.destroyCalls.get()).isEqualTo(1)
  }

  @Test
  fun `timeout has a distinct terminal cause`() {
    val process = ControlledProcess()
    val finished = CountDownLatch(1)
    var result: ProcessResult? = null

    runner(process).start(request(timeoutMillis = 25L)) { event ->
      if (event is ProcessEvent.Finished) {
        result = event.result
        finished.countDown()
      }
    }

    assertThat(finished.await(3, TimeUnit.SECONDS)).isTrue()
    assertThat(result?.termination).isEqualTo(ProcessTermination.TIMED_OUT)
  }

  private fun runner(
    process: Process,
    terminationExecutor: Executor? = null
  ): TermuxProcessRunner {
    return TermuxProcessRunner(
      preparer = ProcessRequestPreparer {
        PreparedProcess(listOf("fake"), it.workingDirectory, emptyMap())
      },
      starter = ProcessStarter { process },
      executor = executor,
      scheduler = scheduler,
      terminationExecutor = terminationExecutor
    )
  }

  private fun request(timeoutMillis: Long = 0L): ProcessRequest {
    return ProcessRequest(
      executable = "fake",
      workingDirectory = File("/").absoluteFile,
      timeoutMillis = timeoutMillis
    )
  }

  private class ControlledProcess(
    stdout: String = "",
    stderr: String = "",
    initiallyFinished: Boolean = false
  ) : Process() {

    private val done = CountDownLatch(if (initiallyFinished) 0 else 1)
    private val alive = AtomicBoolean(!initiallyFinished)
    private val stdin = TrackingOutputStream()
    private val stdout = ByteArrayInputStream(stdout.toByteArray())
    private val stderr = ByteArrayInputStream(stderr.toByteArray())
    val destroyCalls = AtomicInteger()
    val stdinClosed: AtomicBoolean
      get() = stdin.closed

    override fun getOutputStream(): OutputStream = stdin
    override fun getInputStream(): InputStream = stdout
    override fun getErrorStream(): InputStream = stderr

    override fun waitFor(): Int {
      done.await()
      return exitValue()
    }

    override fun waitFor(timeout: Long, unit: TimeUnit): Boolean = done.await(timeout, unit)

    override fun exitValue(): Int {
      if (alive.get()) throw IllegalThreadStateException()
      return if (destroyCalls.get() == 0) 0 else 143
    }

    override fun destroy() {
      if (alive.compareAndSet(true, false)) {
        destroyCalls.incrementAndGet()
        done.countDown()
      }
    }

    override fun destroyForcibly(): Process {
      destroy()
      return this
    }

    override fun isAlive(): Boolean = alive.get()
  }

  private class TrackingOutputStream : ByteArrayOutputStream() {
    val closed = AtomicBoolean(false)

    override fun close() {
      closed.set(true)
      super.close()
    }
  }

  private class CapturingExecutor : Executor {
    private val tasks = CopyOnWriteArrayList<Runnable>()
    val taskCount: Int
      get() = tasks.size

    override fun execute(command: Runnable) {
      tasks += command
    }

    fun runNext() {
      tasks.removeAt(0).run()
    }
  }
}
