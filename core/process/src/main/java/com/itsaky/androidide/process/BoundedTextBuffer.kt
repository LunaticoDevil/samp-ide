/*
 * This file is part of AndroidIDE.
 *
 * AndroidIDE is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.itsaky.androidide.process

class BoundedTextBuffer(private val capacity: Int) {

  private val value = StringBuilder(capacity.coerceAtMost(4096))

  init {
    require(capacity > 0) { "Capacity must be positive" }
  }

  @Synchronized
  fun append(text: String) {
    if (text.isEmpty()) return
    if (text.length >= capacity) {
      value.setLength(0)
      value.append(text, text.length - capacity, text.length)
      return
    }

    val overflow = value.length + text.length - capacity
    if (overflow > 0) value.delete(0, overflow)
    value.append(text)
  }

  @Synchronized
  fun clear() {
    value.setLength(0)
  }

  @Synchronized
  override fun toString(): String = value.toString()
}
