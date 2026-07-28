/*
 * This file is part of AndroidIDE.
 *
 * AndroidIDE is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.itsaky.androidide.processrunner

import android.os.Bundle
import android.view.View
import androidx.core.view.isVisible
import androidx.fragment.app.viewModels
import com.itsaky.androidide.fragments.FragmentWithBinding
import com.itsaky.androidide.processrunner.databinding.FragmentProcessPanelBinding

class ProcessPanelFragment : FragmentWithBinding<FragmentProcessPanelBinding>(
  FragmentProcessPanelBinding::inflate
) {

  private val viewModel by viewModels<ProcessPanelViewModel> {
    ProcessPanelViewModelFactory()
  }

  override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
    super.onViewCreated(view, savedInstanceState)
    binding.runUname.setOnClickListener { viewModel.runUname() }
    binding.runList.setOnClickListener { viewModel.runList() }
    binding.cancelProcess.setOnClickListener { viewModel.cancel() }

    viewModel.state.observe(viewLifecycleOwner) { state ->
      binding.processCwd.text = state.cwd
      binding.processStatus.text = state.status
      binding.processStdout.text = state.stdout.ifBlank { getString(R.string.process_no_output) }
      binding.processStderr.text = state.stderr.ifBlank { getString(R.string.process_no_errors) }
      binding.runUname.isEnabled = !state.isRunning
      binding.runList.isEnabled = !state.isRunning
      binding.cancelProcess.isVisible = state.isRunning
    }
  }
}
