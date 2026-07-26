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
    assertThat(catalog.managedItems).isEmpty()
  }

  @Test
  fun `old projects filter remains Android projects`() {
    val catalog = Gson().fromJson(
      """{"groups":[],"projects":[],"displaySettings":{"filter":"PROJECTS"}}""",
      ProjectHubCatalog::class.java
    )

    assertThat(catalog.effectiveDisplaySettings.filter).isEqualTo(ProjectHubFilter.PROJECTS)
    assertThat(catalog.managedItems).isEmpty()
  }

  @Test
  fun `filters return the expected independent item types`() {
    val catalog = ProjectHubCatalog(
      groups = listOf(ProjectGroup("group", "Group", GroupColor.BLUE, GroupIcon.FOLDER, "")),
      projects = listOf(project("android", null), project("grouped-android", "group")),
      managedItems = listOf(
        managed("samp", ManagedItemType.SAMP, null),
        managed("openmp", ManagedItemType.OPENMP, null),
        managed("mysql", ManagedItemType.MYSQL, null),
        managed("grouped-samp", ManagedItemType.SAMP, "group")
      )
    )

    assertThat(catalog.independentItems(ProjectHubFilter.ALL).map { it.id })
      .containsExactly("android", "mysql", "openmp", "samp")
      .inOrder()
    assertThat(catalog.independentItems(ProjectHubFilter.GROUPS)).isEmpty()
    assertThat(catalog.independentItems(ProjectHubFilter.PROJECTS).map { it.id })
      .containsExactly("android")
    assertThat(catalog.independentItems(ProjectHubFilter.SERVERS).map { it.id })
      .containsExactly("openmp", "samp")
      .inOrder()
    assertThat(catalog.independentItems(ProjectHubFilter.DATABASES).map { it.id })
      .containsExactly("mysql")
    assertThat(catalog.visibleItemCount(ProjectHubFilter.ALL)).isEqualTo(5)
    assertThat(catalog.visibleItemCount(ProjectHubFilter.GROUPS)).isEqualTo(1)
    assertThat(catalog.visibleItemCount(ProjectHubFilter.PROJECTS)).isEqualTo(1)
    assertThat(catalog.visibleItemCount(ProjectHubFilter.SERVERS)).isEqualTo(2)
    assertThat(catalog.visibleItemCount(ProjectHubFilter.DATABASES)).isEqualTo(1)
  }

  @Test
  fun `group count includes Android and managed items`() {
    val catalog = ProjectHubCatalog(
      projects = listOf(project("android", "group"), project("other", null)),
      managedItems = listOf(
        managed("server", ManagedItemType.SAMP, "group"),
        managed("database", ManagedItemType.MYSQL, "group"),
        managed("other-server", ManagedItemType.OPENMP, null)
      )
    )

    assertThat(catalog.groupItemCount("group")).isEqualTo(3)
    assertThat(catalog.items(ProjectHubFilter.ALL, "group").map { it.id })
      .containsExactly("android", "database", "server")
      .inOrder()
  }

  @Test
  fun `deleting group releases Android and managed items`() {
    val catalog = ProjectHubCatalog(
      groups = listOf(ProjectGroup("group", "Group", GroupColor.BLUE, GroupIcon.FOLDER, "")),
      projects = listOf(project("android", "group")),
      managedItems = listOf(managed("server", ManagedItemType.SAMP, "group"))
    )

    val updated = catalog.removeGroupAndReleaseItems("group")

    assertThat(updated.groups).isEmpty()
    assertThat(updated.projects.single().groupId).isNull()
    assertThat(updated.managedItems.single().groupId).isNull()
  }

  @Test
  fun `only all and groups filters expose group cards`() {
    assertThat(ProjectHubFilter.ALL.showsGroups()).isTrue()
    assertThat(ProjectHubFilter.GROUPS.showsGroups()).isTrue()
    assertThat(ProjectHubFilter.PROJECTS.showsGroups()).isFalse()
    assertThat(ProjectHubFilter.SERVERS.showsGroups()).isFalse()
    assertThat(ProjectHubFilter.DATABASES.showsGroups()).isFalse()
  }

  private fun project(id: String, groupId: String?): HubProject {
    return HubProject(id, "/tmp/$id", id, "1.0", "Kotlin", 1L, groupId = groupId)
  }

  private fun managed(id: String, type: ManagedItemType, groupId: String?): ManagedItem {
    return ManagedItem(id, type, id, null, 1L, groupId)
  }
}
