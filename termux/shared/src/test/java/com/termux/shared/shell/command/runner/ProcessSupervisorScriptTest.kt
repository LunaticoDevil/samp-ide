package com.termux.shared.shell.command.runner

import com.google.common.truth.Truth.assertThat
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import org.junit.Assume.assumeTrue
import org.junit.Test

class ProcessSupervisorScriptTest {

  @Test
  fun `supervisor forwards termination to descendant process group`() {
    val binDirectory = File("/usr/bin")
    assumeTrue(File(binDirectory, "setsid").canExecute())
    assumeTrue(File(binDirectory, "kill").canExecute())
    assumeTrue(File(binDirectory, "sleep").canExecute())
    assumeTrue(File("/bin/sh").canExecute())

    val directory = Files.createTempDirectory("process-supervisor-test").toFile()
    val script = File(directory, "supervise.sh").apply {
      writeText(buildSupervisorScript(binDirectory.path))
      setExecutable(true)
    }
    val childPidFile = File(directory, "child.pid")
    val process = ProcessBuilder(
      "/bin/sh",
      script.path,
      "/bin/sh",
      "-c",
      "sleep 30 & echo \"\u0024!\" > \"\u00241\"; wait",
      "child",
      childPidFile.path
    ).start()

    try {
      assertThat(waitUntil(2_000L) { childPidFile.isFile && childPidFile.length() > 0L }).isTrue()
      val childPid = childPidFile.readText().trim()

      process.destroy()

      assertThat(process.waitFor(3, TimeUnit.SECONDS)).isTrue()
      assertThat(waitUntil(2_000L) { !isProcessAlive(childPid) }).isTrue()
    } finally {
      if (process.isAlive) process.destroyForcibly()
      childPidFile.delete()
      script.delete()
      directory.delete()
    }
  }

  @Test
  fun `supervisor remembers a signal received before child registration`() {
    val script = buildSupervisorScript("/usr/bin")

    assertThat(script).contains("signal_pending=1")
    assertThat(script).contains("if [ \"\u0024signal_pending\" -eq 1 ]")
    assertThat(script.indexOf("cleanup_group\ntrap - TERM"))
      .isGreaterThan(script.indexOf("wait \"\u0024child\""))
  }

  @Test
  fun `supervisor preserves stdin for background child`() {
    val binDirectory = File("/usr/bin")
    assumeTrue(File(binDirectory, "setsid").canExecute())
    assumeTrue(File("/bin/sh").canExecute())

    val directory = Files.createTempDirectory("process-supervisor-stdin-test").toFile()
    val script = File(directory, "supervise.sh").apply {
      writeText(buildSupervisorScript(binDirectory.path))
      setExecutable(true)
    }
    val process = ProcessBuilder(
      "/bin/sh",
      script.path,
      "/bin/sh",
      "-c",
      "IFS= read -r line; printf '%s\\n' \"${'$'}line\""
    ).start()

    try {
      process.outputStream.bufferedWriter().use { writer ->
        writer.write("acp-frame")
        writer.newLine()
      }

      assertThat(process.waitFor(2, TimeUnit.SECONDS)).isTrue()
      assertThat(process.inputStream.bufferedReader().readText().trim()).isEqualTo("acp-frame")
    } finally {
      if (process.isAlive) process.destroyForcibly()
      script.delete()
      directory.delete()
    }
  }

  private fun isProcessAlive(pid: String): Boolean {
    return ProcessBuilder("kill", "-0", pid).start().waitFor() == 0
  }

  private fun waitUntil(timeoutMillis: Long, condition: () -> Boolean): Boolean {
    val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
    while (System.nanoTime() < deadline) {
      if (condition()) return true
      Thread.sleep(25L)
    }
    return condition()
  }
}
