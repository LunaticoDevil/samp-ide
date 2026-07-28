/*
 * This file is part of AndroidIDE.
 *
 * AndroidIDE is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.itsaky.androidide.process

import java.io.Closeable
import java.io.File
import java.io.IOException

data class DuplexProcessRequest(
  val executable: String,
  val arguments: List<String> = emptyList(),
  val workingDirectory: File,
  val maxCapturedStderrCharacters: Int = ProcessRequest.DEFAULT_CAPTURE_LIMIT
) {
  init {
    require(executable.isNotBlank()) { "Executable must not be blank" }
    require(workingDirectory.isAbsolute) { "Working directory must be absolute" }
    require(maxCapturedStderrCharacters > 0) { "Stderr capture limit must be positive" }
  }
}

sealed interface DuplexProcessEvent {
  data class Started(val operationId: String) : DuplexProcessEvent

  data class Output(
    val operationId: String,
    val stream: ProcessStream,
    val text: String
  ) : DuplexProcessEvent

  data class StreamClosed(
    val operationId: String,
    val stream: ProcessStream,
    val message: String? = null
  ) : DuplexProcessEvent

  data class Finished(
    val operationId: String,
    val termination: ProcessTermination,
    val exitCode: Int? = null,
    val stderr: String = "",
    val message: String? = null
  ) : DuplexProcessEvent
}

fun interface DuplexProcessListener {
  fun onEvent(event: DuplexProcessEvent)
}

interface DuplexProcessConnection : Closeable {
  val operationId: String

  @Throws(IOException::class)
  fun write(bytes: ByteArray)

  @Throws(IOException::class)
  fun closeInput()

  fun cancel()

  override fun close() = cancel()
}

interface DuplexProcessRunner {
  fun start(
    request: DuplexProcessRequest,
    listener: DuplexProcessListener
  ): DuplexProcessConnection
}
