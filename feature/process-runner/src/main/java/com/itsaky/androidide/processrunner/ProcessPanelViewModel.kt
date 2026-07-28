/*
 * This file is part of AndroidIDE.
 *
 * AndroidIDE is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.itsaky.androidide.processrunner

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.itsaky.androidide.lookup.Lookup
import com.itsaky.androidide.process.BoundedTextBuffer
import com.itsaky.androidide.process.ProcessEvent
import com.itsaky.androidide.process.ProcessHandle
import com.itsaky.androidide.process.ProcessRequest
import com.itsaky.androidide.process.ProcessResult
import com.itsaky.androidide.process.ProcessRunner
import com.itsaky.androidide.process.ProcessStream
import com.itsaky.androidide.process.ProcessTermination
import com.itsaky.androidide.projects.IProjectManager
import java.io.File

data class ProcessPanelState(
  val cwd: String,
  val status: String = "Pronto",
  val stdout: String = "",
  val stderr: String = "",
  val isRunning: Boolean = false
)

class ProcessPanelViewModel(
  private val runner: ProcessRunner?,
  private val projectRoot: File?
) : ViewModel() {

  private val stdout = BoundedTextBuffer(UI_OUTPUT_LIMIT)
  private val stderr = BoundedTextBuffer(UI_OUTPUT_LIMIT)
  private val lock = Any()
  private val _state = MutableLiveData(
    ProcessPanelState(projectRoot?.path ?: "Nenhum projeto aberto")
  )
  private var handle: ProcessHandle? = null

  val state: LiveData<ProcessPanelState> = _state

  fun runUname() = runCommand("uname", listOf("-a"))

  fun runList() = runCommand("ls", listOf("-la"))

  fun cancel() {
    handle?.cancel()
  }

  private fun runCommand(executable: String, arguments: List<String>) {
    val processRunner = runner
    val root = projectRoot
    if (processRunner == null || root == null) {
      _state.value = _state.value!!.copy(
        status = if (root == null) "Nenhum projeto aberto" else "Executor indisponivel"
      )
      return
    }
    if (_state.value?.isRunning == true) return

    synchronized(lock) {
      stdout.clear()
      stderr.clear()
      _state.value = ProcessPanelState(
        cwd = root.path,
        status = "Iniciando $executable...",
        isRunning = true
      )
    }

    handle = processRunner.start(ProcessRequest(
      executable = executable,
      arguments = arguments,
      workingDirectory = root,
      timeoutMillis = 15_000L,
      maxCapturedCharacters = UI_OUTPUT_LIMIT
    )) { event ->
      synchronized(lock) {
        when (event) {
          is ProcessEvent.Started -> post(status = "Executando $executable...", running = true)
          is ProcessEvent.Output -> {
            val target = if (event.stream == ProcessStream.STDOUT) stdout else stderr
            target.append(event.text)
            post(status = "Executando $executable...", running = true)
          }
          is ProcessEvent.Finished -> {
            handle = null
            val result = event.result
            post(status = result.toPanelStatus(), running = false)
          }
        }
      }
    }
  }

  private fun post(status: String, running: Boolean) {
    _state.postValue(ProcessPanelState(
      cwd = projectRoot?.path ?: "Nenhum projeto aberto",
      status = status,
      stdout = stdout.toString(),
      stderr = stderr.toString(),
      isRunning = running
    ))
  }

  override fun onCleared() {
    handle?.cancel()
    handle = null
  }

  companion object {
    private const val UI_OUTPUT_LIMIT = 64 * 1024
  }
}

internal fun ProcessResult.toPanelStatus(): String {
  return when (termination) {
    ProcessTermination.EXITED -> if (exitCode == 0) {
      "Concluido (codigo 0)"
    } else {
      "Falhou (codigo $exitCode)"
    }
    ProcessTermination.CANCELLED -> "Cancelado"
    ProcessTermination.TIMED_OUT -> "Tempo limite excedido"
    ProcessTermination.BOOTSTRAP_UNAVAILABLE -> message ?: "Bootstrap indisponivel"
    ProcessTermination.FAILED -> message ?: "Falha ao executar"
  }
}

class ProcessPanelViewModelFactory : ViewModelProvider.Factory {

  @Suppress("UNCHECKED_CAST")
  override fun <T : ViewModel> create(modelClass: Class<T>): T {
    require(modelClass.isAssignableFrom(ProcessPanelViewModel::class.java)) {
      "Unknown ViewModel class: ${modelClass.name}"
    }
    val runner = Lookup.getDefault().lookup(ProcessRunner::class.java)
    val root = runCatching { IProjectManager.getInstance().projectDir }.getOrNull()
    return ProcessPanelViewModel(runner, root) as T
  }
}
