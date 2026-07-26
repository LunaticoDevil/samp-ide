/*
 * This file is part of AndroidIDE.
 *
 * AndroidIDE is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.itsaky.androidide.viewmodel

import android.app.Application
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class MainViewModelTest {

  @Test
  fun `pending project open is consumed once`() {
    val viewModel = MainViewModel()
    val project = File("/project")

    viewModel.queueProjectOpen(project)

    assertThat(viewModel.consumePendingProjectOpen()).isEqualTo(project)
    assertThat(viewModel.consumePendingProjectOpen()).isNull()
  }

  @Test
  fun `registration failure is consumed once`() {
    val viewModel = MainViewModel()

    viewModel.queueProjectRegistrationFailure()

    assertThat(viewModel.consumeProjectRegistrationFailure()).isTrue()
    assertThat(viewModel.consumeProjectRegistrationFailure()).isFalse()
  }
}
