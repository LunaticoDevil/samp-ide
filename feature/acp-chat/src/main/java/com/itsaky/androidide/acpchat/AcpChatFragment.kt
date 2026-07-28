/*
 * This file is part of AndroidIDE.
 *
 * AndroidIDE is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.itsaky.androidide.acpchat

import android.os.Bundle
import android.view.View
import androidx.core.view.isVisible
import androidx.core.widget.addTextChangedListener
import androidx.fragment.app.viewModels
import com.itsaky.androidide.acpchat.databinding.FragmentAcpChatBinding
import com.itsaky.androidide.fragments.FragmentWithBinding

class AcpChatFragment : FragmentWithBinding<FragmentAcpChatBinding>(
  FragmentAcpChatBinding::inflate
) {

  private val viewModel by viewModels<AcpChatViewModel> { AcpChatViewModelFactory() }

  override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
    super.onViewCreated(view, savedInstanceState)
    binding.sendMessage.setOnClickListener {
      val text = binding.messageInput.text?.toString().orEmpty()
      if (text.isNotBlank() && viewModel.send(text)) {
        binding.messageInput.text?.clear()
      }
    }
    binding.cancelGeneration.setOnClickListener { viewModel.cancel() }
    binding.retryConnection.setOnClickListener { viewModel.retry() }

    viewModel.state.observe(viewLifecycleOwner) { state ->
      val transcriptScroll = binding.transcriptScroll
      val content = transcriptScroll.getChildAt(0)
      val wasNearBottom = content == null ||
        content.height - transcriptScroll.scrollY - transcriptScroll.height < AUTO_SCROLL_THRESHOLD_PX
      binding.chatCwd.text = state.cwd
      binding.chatStatus.text = state.status
      binding.chatTranscript.text = state.transcript.ifBlank { getString(R.string.acp_chat_empty) }
      binding.sendMessage.isEnabled = state.canSend && !binding.messageInput.text.isNullOrBlank()
      binding.messageInput.isEnabled = state.canSend
      binding.cancelGeneration.isVisible = state.cancellable
      binding.retryConnection.isVisible = state.canRetry
      if (wasNearBottom) {
        transcriptScroll.post { transcriptScroll.fullScroll(View.FOCUS_DOWN) }
      }
    }
    binding.messageInput.addTextChangedListener { text ->
      binding.sendMessage.isEnabled = viewModel.state.value?.canSend == true && !text.isNullOrBlank()
    }
  }

  override fun onResume() {
    super.onResume()
    viewModel.retry()
  }

  companion object {
    private const val AUTO_SCROLL_THRESHOLD_PX = 96
  }
}
