/*
 * This file is part of AndroidIDE.
 *
 * AndroidIDE is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.itsaky.androidide.utils

import java.io.File

internal object EditorFilePolicy {

  const val MAX_FILE_SIZE_BYTES = 10L * 1024 * 1024

  fun canOpen(file: File): Boolean {
    return file.isFile && file.length() <= MAX_FILE_SIZE_BYTES
  }
}
