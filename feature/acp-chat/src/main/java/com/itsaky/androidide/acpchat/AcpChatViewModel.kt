/*
 * This file is part of AndroidIDE.
 *
 * AndroidIDE is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.itsaky.androidide.acpchat

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.itsaky.androidide.lookup.Lookup
import com.itsaky.androidide.projects.IProjectManager

data class AcpChatUiState(
  val cwd: String,
  val status: String,
  val transcript: String,
  val canSend: Boolean,
  val canRetry: Boolean,
  val generating: Boolean,
  val cancellable: Boolean
)

class AcpChatViewModel(
  runtime: AcpChatRuntime?,
  private val runtimeResolver: () -> AcpChatRuntime? = { runtime }
) : ViewModel() {

  private var runtime: AcpChatRuntime? = runtime

  private val _state = MutableLiveData(
    AcpChatUiState(
      cwd = "Nenhum projeto aberto",
      status = if (runtime == null) "Chat indisponivel" else "Iniciando...",
      transcript = "",
      canSend = false,
      canRetry = true,
      generating = false,
      cancellable = false
    )
  )
  private val runtimeListener: (AcpChatSnapshot) -> Unit = { snapshot ->
    _state.postValue(snapshot.toUiState())
  }

  val state: LiveData<AcpChatUiState> = _state

  init {
    runtime?.addListener(runtimeListener)
    runtime?.start()
  }

  fun send(text: String): Boolean = runtime?.send(text) == true

  fun cancel() = runtime?.cancel()

  fun retry() {
    var active = runtime
    if (active == null) {
      active = runtimeResolver()
      if (active != null) {
        runtime = active
        active.addListener(runtimeListener)
      }
    }
    if (active == null) {
      _state.value = _state.value?.copy(status = "Nenhum projeto aberto", canRetry = true)
      return
    }
    active.start()
  }

  override fun onCleared() {
    runtime?.removeListener(runtimeListener)
  }
}

internal fun AcpChatSnapshot.toUiState(): AcpChatUiState {
  val blocks = ArrayDeque<String>()
  var length = 0
  var truncated = false
  for (message in messages.asReversed()) {
    val block = when (message.role) {
      AcpChatRole.USER -> "Voce\n${message.text}"
      AcpChatRole.AGENT -> "Assistente\n${message.text}"
      AcpChatRole.TOOL -> "Ferramenta${message.status?.let { " [$it]" }.orEmpty()}\n${message.text}"
    }
    val separator = if (blocks.isEmpty()) 0 else 2
    if (length + separator + block.length > TRANSCRIPT_LIMIT) {
      truncated = true
      break
    }
    blocks.addFirst(block)
    length += separator + block.length
  }
  return AcpChatUiState(
    cwd = cwd,
    status = status,
    transcript = (if (truncated || historyTruncated) {
      listOf("[Mensagens anteriores ocultadas]")
    } else emptyList())
      .plus(blocks)
      .joinToString("\n\n"),
    canSend = ready && !generating,
    canRetry = !starting && !ready && !generating,
    generating = generating,
    cancellable = cancellable
  )
}

private const val TRANSCRIPT_LIMIT = 64 * 1024

class AcpChatViewModelFactory : ViewModelProvider.Factory {

  @Suppress("UNCHECKED_CAST")
  override fun <T : ViewModel> create(modelClass: Class<T>): T {
    require(modelClass.isAssignableFrom(AcpChatViewModel::class.java)) {
      "Unknown ViewModel class: ${modelClass.name}"
    }
    val resolver = {
      val root = runCatching { IProjectManager.getInstance().projectDir }.getOrNull()
      val registry = Lookup.getDefault().lookup(AcpRuntimeRegistry::class.java)
      if (root != null && registry != null) registry.getOrCreate(root) else null
    }
    return AcpChatViewModel(resolver(), resolver) as T
  }
}
