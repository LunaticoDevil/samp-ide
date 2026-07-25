/*
 * This file is part of AndroidIDE.
 *
 * AndroidIDE is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.itsaky.androidide.projecthub.ui

import com.google.common.truth.Truth.assertThat
import com.itsaky.androidide.projecthub.model.GroupColor
import com.itsaky.androidide.projecthub.model.GroupIcon
import com.itsaky.androidide.projecthub.model.HubProject
import com.itsaky.androidide.projecthub.model.ProjectGroup
import com.itsaky.androidide.projecthub.model.ProjectHubCatalog
import com.itsaky.androidide.projecthub.model.ProjectHubFilter
import org.junit.Test

class ProjectHubCardsTest {

  private val group = ProjectGroup("group", "Grupo", GroupColor.BLUE, GroupIcon.FOLDER, "")
  private val grouped = project("grouped", "Agrupado", group.id)
  private val independent = project("independent", "Independente", null)
  private val catalog = ProjectHubCatalog(
    groups = listOf(group),
    projects = listOf(grouped, independent)
  )

  @Test
  fun `all shows groups and independent projects`() {
    assertThat(catalog.cards(ProjectHubFilter.ALL).map(ProjectHubCard::stableId))
      .containsExactly("group:group", "project:independent")
      .inOrder()
  }

  @Test
  fun `groups hides independent projects`() {
    assertThat(catalog.cards(ProjectHubFilter.GROUPS).map(ProjectHubCard::stableId))
      .containsExactly("group:group")
  }

  @Test
  fun `projects shows only independent projects`() {
    assertThat(catalog.cards(ProjectHubFilter.PROJECTS).map(ProjectHubCard::stableId))
      .containsExactly("project:independent")
  }

  private fun project(id: String, name: String, groupId: String?): HubProject {
    return HubProject(id, "/tmp/$id", name, "1.0", "Kotlin", 1L, groupId = groupId)
  }
}
