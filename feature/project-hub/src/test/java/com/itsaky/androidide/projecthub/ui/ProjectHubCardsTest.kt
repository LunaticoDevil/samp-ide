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
import com.itsaky.androidide.projecthub.model.ManagedItem
import com.itsaky.androidide.projecthub.model.ManagedItemType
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
    projects = listOf(grouped, independent),
    managedItems = listOf(
      managed("samp", "Servidor", ManagedItemType.SAMP, null),
      managed("mysql", "Banco", ManagedItemType.MYSQL, null),
      managed("grouped-openmp", "OpenMP", ManagedItemType.OPENMP, group.id)
    )
  )

  @Test
  fun `all shows groups and independent projects`() {
    assertThat(catalog.cards(ProjectHubFilter.ALL).map(ProjectHubCard::stableId))
      .containsExactly("group:group", "managed:mysql", "project:independent", "managed:samp")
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

  @Test
  fun `server and database filters show their distinct managed cards`() {
    assertThat(catalog.cards(ProjectHubFilter.SERVERS).map(ProjectHubCard::stableId))
      .containsExactly("managed:samp")
    assertThat(catalog.cards(ProjectHubFilter.DATABASES).map(ProjectHubCard::stableId))
      .containsExactly("managed:mysql")
  }

  @Test
  fun `group count includes Android and managed cards`() {
    val card = catalog.cards(ProjectHubFilter.GROUPS).single() as ProjectHubCard.Group

    assertThat(card.itemCount).isEqualTo(2)
  }

  @Test
  fun `managed types use distinct card visuals`() {
    assertThat(ManagedItemType.entries.map { it.iconResource() }.toSet()).hasSize(3)
    assertThat(ManagedItemType.entries.map { it.colorResource() }.toSet()).hasSize(3)
  }

  private fun project(id: String, name: String, groupId: String?): HubProject {
    return HubProject(id, "/tmp/$id", name, "1.0", "Kotlin", 1L, groupId = groupId)
  }

  private fun managed(
    id: String,
    name: String,
    type: ManagedItemType,
    groupId: String?
  ): ManagedItem = ManagedItem(id, type, name, null, 1L, groupId)
}
