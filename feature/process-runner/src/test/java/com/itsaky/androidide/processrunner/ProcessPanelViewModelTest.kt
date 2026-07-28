package com.itsaky.androidide.processrunner

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.google.common.truth.Truth.assertThat
import com.itsaky.androidide.process.ProcessHandle
import com.itsaky.androidide.process.ProcessListener
import com.itsaky.androidide.process.ProcessRequest
import com.itsaky.androidide.process.ProcessRunner
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ProcessPanelViewModelTest {

  @Test
  fun `runs uname in injected project root and cancels handle`() {
    val runner = FakeProcessRunner()
    val root = File("/tmp/project")
    val viewModel = ProcessPanelViewModel(runner, root)

    viewModel.runUname()
    viewModel.cancel()

    assertThat(runner.request?.executable).isEqualTo("uname")
    assertThat(runner.request?.arguments).containsExactly("-a")
    assertThat(runner.request?.workingDirectory).isEqualTo(root)
    assertThat(runner.handle.cancelled).isTrue()
  }

  @Test
  fun `clearing view model store cancels running process`() {
    val runner = FakeProcessRunner()
    val store = ViewModelStore()
    val provider = ViewModelProvider(store, object : ViewModelProvider.Factory {
      @Suppress("UNCHECKED_CAST")
      override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return ProcessPanelViewModel(runner, File("/tmp/project")) as T
      }
    })
    provider[ProcessPanelViewModel::class.java].runUname()

    store.clear()

    assertThat(runner.handle.cancelled).isTrue()
  }

  private class FakeProcessRunner : ProcessRunner {
    var request: ProcessRequest? = null
    val handle = FakeProcessHandle()

    override fun start(request: ProcessRequest, listener: ProcessListener): ProcessHandle {
      this.request = request
      return handle
    }
  }

  private class FakeProcessHandle : ProcessHandle {
    override val operationId: String = "test"
    var cancelled = false

    override fun cancel() {
      cancelled = true
    }
  }
}
