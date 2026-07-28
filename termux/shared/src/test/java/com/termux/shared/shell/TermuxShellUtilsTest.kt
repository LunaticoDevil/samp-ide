package com.termux.shared.shell

import com.google.common.truth.Truth.assertThat
import com.termux.shared.termux.TermuxConstants
import com.termux.shared.termux.shell.TermuxShellUtils
import java.nio.file.Files
import org.junit.Test

class TermuxShellUtilsTest {

  @Test
  fun `normalizes script without shebang to Termux shell`() {
    val script = Files.createTempFile("pawn-script", ".sh").toFile().apply {
      writeText("echo test\n")
    }

    try {
      val command = TermuxShellUtils.setupShellCommandArguments(
        script.absolutePath,
        arrayOf("argument")
      )

      assertThat(command.asList()).containsExactly(
        "${TermuxConstants.TERMUX_BIN_PREFIX_DIR_PATH}/sh",
        script.absolutePath,
        "argument"
      ).inOrder()
    } finally {
      script.delete()
    }
  }

  @Test
  fun `rewrites system shebang to Termux shell`() {
    val script = Files.createTempFile("pawn-script", ".sh").toFile().apply {
      writeText("#!/bin/sh\necho test\n")
    }

    try {
      val command = TermuxShellUtils.setupShellCommandArguments(script.absolutePath, null)

      assertThat(command.asList()).containsExactly(
        "${TermuxConstants.TERMUX_BIN_PREFIX_DIR_PATH}/sh",
        script.absolutePath
      ).inOrder()
    } finally {
      script.delete()
    }
  }
}
