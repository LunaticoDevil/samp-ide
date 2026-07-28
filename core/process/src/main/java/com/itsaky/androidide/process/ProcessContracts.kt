/*
 * This file is part of AndroidIDE.
 *
 * AndroidIDE is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.itsaky.androidide.process

import java.io.File

data class ProcessRequest(
  val executable: String,
  val arguments: List<String> = emptyList(),
  val workingDirectory: File,
  val timeoutMillis: Long = 0L,
  val maxCapturedCharacters: Int = DEFAULT_CAPTURE_LIMIT
) {
  init {
    require(executable.isNotBlank()) { "Executable must not be blank" }
    require(workingDirectory.isAbsolute) { "Working directory must be absolute" }
    require(timeoutMillis >= 0L) { "Timeout must not be negative" }
    require(maxCapturedCharacters > 0) { "Capture limit must be positive" }
  }

  companion object {
    const val DEFAULT_CAPTURE_LIMIT = 64 * 1024
  }
}

enum class ProcessStream {
  STDOUT,
  STDERR
}

enum class ProcessTermination {
  EXITED,
  CANCELLED,
  TIMED_OUT,
  FAILED,
  BOOTSTRAP_UNAVAILABLE
}

sealed interface ProcessEvent {
  data class Started(val operationId: String) : ProcessEvent

  data class Output(
    val operationId: String,
    val stream: ProcessStream,
    val text: String
  ) : ProcessEvent

  data class Finished(val result: ProcessResult) : ProcessEvent
}

data class ProcessResult(
  val operationId: String,
  val termination: ProcessTermination,
  val exitCode: Int? = null,
  val stdout: String = "",
  val stderr: String = "",
  val message: String? = null
) {
  val isSuccess: Boolean
    get() = termination == ProcessTermination.EXITED && exitCode == 0
}

fun interface ProcessListener {
  fun onEvent(event: ProcessEvent)
}

interface ProcessHandle {
  val operationId: String
  fun cancel()
}

interface ProcessRunner {
  fun start(request: ProcessRequest, listener: ProcessListener): ProcessHandle
}
