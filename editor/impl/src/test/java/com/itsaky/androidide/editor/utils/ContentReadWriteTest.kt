/*
 * This file is part of AndroidIDE.
 *
 * AndroidIDE is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.itsaky.androidide.editor.utils

import com.google.common.truth.Truth.assertThat
import com.itsaky.androidide.editor.utils.ContentReadWrite.readContent
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class ContentReadWriteTest {

  @get:Rule
  val temporaryFolder = TemporaryFolder()

  @Test
  fun `reads content at character limit`() {
    val file = temporaryFolder.newFile().apply { writeText("12345") }

    assertThat(file.readContent(maxCharacters = 5).toString()).isEqualTo("12345")
  }

  @Test
  fun `stops reading content over character limit`() {
    val file = temporaryFolder.newFile().apply { writeText("12345") }

    assertThrows(IOException::class.java) {
      file.readContent(maxCharacters = 4)
    }
  }
}
