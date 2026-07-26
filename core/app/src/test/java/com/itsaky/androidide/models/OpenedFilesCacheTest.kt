/*
 * This file is part of AndroidIDE.
 *
 * AndroidIDE is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.itsaky.androidide.models

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class OpenedFilesCacheTest {

  @Test
  fun `restores only selected file with its selection`() {
    val selection = Range.pointRange(4, 7)
    val cache = OpenedFilesCache(
      selectedFile = "/project/selected.kt",
      allFiles = listOf(
        OpenedFile("/project/hidden.kt", Range.pointRange(1, 2)),
        OpenedFile("/project/selected.kt", selection)
      )
    )

    assertThat(cache.selectedOpenedFile()).isEqualTo(
      OpenedFile("/project/selected.kt", selection)
    )
  }

  @Test
  fun `restores selected file missing from tab list`() {
    val cache = OpenedFilesCache(
      selectedFile = "/project/selected.kt",
      allFiles = emptyList()
    )

    assertThat(cache.selectedOpenedFile()).isEqualTo(
      OpenedFile("/project/selected.kt", Range.NONE)
    )
  }
}
