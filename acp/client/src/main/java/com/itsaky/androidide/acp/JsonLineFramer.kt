/*
 * This file is part of AndroidIDE.
 *
 * AndroidIDE is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.itsaky.androidide.acp

internal class JsonLineFramer(private val maxFrameCharacters: Int) {

  private val pending = StringBuilder()

  init {
    require(maxFrameCharacters > 0) { "Frame limit must be positive" }
  }

  fun append(text: String, onFrame: (String) -> Unit) {
    pending.append(text)
    var newline = pending.indexOf("\n")
    while (newline >= 0) {
      require(newline <= maxFrameCharacters) { "ACP frame exceeds $maxFrameCharacters characters" }
      var end = newline
      if (end > 0 && pending[end - 1] == '\r') end--
      val frame = pending.substring(0, end)
      pending.delete(0, newline + 1)
      require(frame.isNotBlank()) { "ACP emitted an empty frame" }
      onFrame(frame)
      newline = pending.indexOf("\n")
    }
    require(pending.length <= maxFrameCharacters) {
      "ACP frame exceeds $maxFrameCharacters characters"
    }
  }
}
