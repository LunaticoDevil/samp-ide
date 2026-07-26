/*
 * This file is part of AndroidIDE.
 *
 * AndroidIDE is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.itsaky.androidide.utils

import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.RandomAccessFile

class EditorFilePolicyTest {

  @get:Rule
  val temporaryFolder = TemporaryFolder()

  @Test
  fun `accepts regular file within limit`() {
    val file = temporaryFolder.newFile().apply { writeText("main() {}") }

    assertThat(EditorFilePolicy.canOpen(file)).isTrue()
  }

  @Test
  fun `rejects directory`() {
    assertThat(EditorFilePolicy.canOpen(temporaryFolder.newFolder())).isFalse()
  }

  @Test
  fun `rejects file exceeding limit`() {
    val file = temporaryFolder.newFile()
    RandomAccessFile(file, "rw").use {
      it.setLength(EditorFilePolicy.MAX_FILE_SIZE_BYTES + 1)
    }

    assertThat(EditorFilePolicy.canOpen(file)).isFalse()
  }
}
