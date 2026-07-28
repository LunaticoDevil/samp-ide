/*
 * This file is part of AndroidIDE.
 *
 * AndroidIDE is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.itsaky.androidide.process

import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.Assert.assertThrows
import org.junit.Test

class DuplexProcessRequestTest {

  @Test
  fun `accepts an absolute working directory`() {
    val request = DuplexProcessRequest("opencode", listOf("acp"), File("/project"))

    assertThat(request.arguments).containsExactly("acp")
    assertThat(request.maxCapturedStderrCharacters).isEqualTo(ProcessRequest.DEFAULT_CAPTURE_LIMIT)
  }

  @Test
  fun `rejects invalid requests`() {
    assertThrows(IllegalArgumentException::class.java) {
      DuplexProcessRequest(" ", workingDirectory = File("/project"))
    }
    assertThrows(IllegalArgumentException::class.java) {
      DuplexProcessRequest("opencode", workingDirectory = File("project"))
    }
    assertThrows(IllegalArgumentException::class.java) {
      DuplexProcessRequest("opencode", workingDirectory = File("/project"), maxCapturedStderrCharacters = 0)
    }
  }
}
