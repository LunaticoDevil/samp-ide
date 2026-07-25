/*
 * This file is part of AndroidIDE.
 *
 * AndroidIDE is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.itsaky.androidide.projecthub.model

import com.google.common.truth.Truth.assertThat
import com.google.gson.Gson
import org.junit.Test

class ProjectHubModelsTest {

  @Test
  fun `old catalog uses default display settings`() {
    val catalog = Gson().fromJson(
      """{"groups":[],"projects":[]}""",
      ProjectHubCatalog::class.java
    )

    assertThat(catalog.effectiveDisplaySettings.filter).isEqualTo(ProjectHubFilter.ALL)
    assertThat(catalog.effectiveDisplaySettings.viewMode).isEqualTo(ProjectHubViewMode.LIST)
    assertThat(catalog.effectiveDisplaySettings.gridColumns).isEqualTo(2)
  }
}
