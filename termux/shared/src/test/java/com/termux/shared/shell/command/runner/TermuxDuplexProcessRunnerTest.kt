package com.termux.shared.shell.command.runner

import com.google.common.truth.Truth.assertThat
import com.itsaky.androidide.process.DuplexProcessEvent
import com.itsaky.androidide.process.DuplexProcessRequest
import com.itsaky.androidide.process.ProcessTermination
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import org.junit.After
import org.junit.Test

class TermuxDuplexProcessRunnerTest {

  private val executor: ExecutorService = Executors.newCachedThreadPool()

  @After
  fun tearDown() {
    executor.shutdownNow()
  }

  @Test
  fun `keeps stdin writable and serializes lifecycle`() {
    val process = ControlledProcess(stdout = "one\ntwo\n", stderr = "diagnostic")
    val events = CopyOnWriteArrayList<DuplexProcessEvent>()
    val started = CountDownLatch(1)
    val finished = CountDownLatch(1)
    val connection = runner(process).start(request()) { event ->
      events += event
      if (event is DuplexProcessEvent.Started) started.countDown()
      if (event is DuplexProcessEvent.Finished) finished.countDown()
    }
    assertThat(started.await(2, TimeUnit.SECONDS)).isTrue()

    connection.write("request\n".toByteArray())
    connection.closeInput()
    connection.closeInput()
    connection.cancel()

    assertThat(finished.await(3, TimeUnit.SECONDS)).isTrue()
    assertThat(process.stdin.toString(Charsets.UTF_8.name())).isEqualTo("request\n")
    assertThat(process.stdinClosed.get()).isTrue()
    assertThat(events.filterIsInstance<DuplexProcessEvent.Output>().map { it.text })
      .containsAtLeast("one\ntwo\n", "diagnostic")
    val result = events.filterIsInstance<DuplexProcessEvent.Finished>().single()
    assertThat(result.termination).isEqualTo(ProcessTermination.CANCELLED)
    assertThat(result.stderr).isEqualTo("diagnostic")
  }

  @Test
  fun `cancel before spawn never starts the process`() {
    val starterCalls = AtomicInteger()
    val preparing = CountDownLatch(1)
    val continuePreparing = CountDownLatch(1)
    val finished = CountDownLatch(1)
    val runner = TermuxDuplexProcessRunner(
      preparer = DuplexProcessRequestPreparer {
        preparing.countDown()
        continuePreparing.await(2, TimeUnit.SECONDS)
        PreparedProcess(listOf("fake"), it.workingDirectory, emptyMap())
      },
      starter = ProcessStarter {
        starterCalls.incrementAndGet()
        ControlledProcess()
      },
      executor = executor
    )

    val connection = runner.start(request()) {
      if (it is DuplexProcessEvent.Finished) finished.countDown()
    }
    assertThat(preparing.await(2, TimeUnit.SECONDS)).isTrue()
    connection.cancel()
    continuePreparing.countDown()

    assertThat(finished.await(2, TimeUnit.SECONDS)).isTrue()
    assertThat(starterCalls.get()).isEqualTo(0)
  }

  private fun runner(process: Process): TermuxDuplexProcessRunner {
    return TermuxDuplexProcessRunner(
      preparer = DuplexProcessRequestPreparer {
        PreparedProcess(listOf("fake"), it.workingDirectory, emptyMap())
      },
      starter = ProcessStarter { process },
      executor = executor
    )
  }

  private fun request() = DuplexProcessRequest("fake", workingDirectory = File("/").absoluteFile)

  private class ControlledProcess(
    stdout: String = "",
    stderr: String = ""
  ) : Process() {

    private val done = CountDownLatch(1)
    private val alive = AtomicBoolean(true)
    val stdin = TrackingOutputStream()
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
      return 143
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
}
