/*
 * This file is part of AndroidIDE.
 *
 * AndroidIDE is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.itsaky.androidide.process

import java.util.concurrent.atomic.AtomicReference

class ProcessTerminationArbiter {

  private val value = AtomicReference<ProcessTermination?>()

  val cause: ProcessTermination?
    get() = value.get()

  fun claim(cause: ProcessTermination): Boolean {
    return value.compareAndSet(null, cause)
  }

  fun resolve(defaultCause: ProcessTermination): ProcessTermination {
    value.compareAndSet(null, defaultCause)
    return value.get()!!
  }
}
