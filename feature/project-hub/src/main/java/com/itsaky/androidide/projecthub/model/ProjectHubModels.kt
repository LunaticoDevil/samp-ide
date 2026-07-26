/*
 * This file is part of AndroidIDE.
 *
 * AndroidIDE is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.itsaky.androidide.projecthub.model

data class ProjectHubCatalog(
  val groups: List<ProjectGroup> = emptyList(),
  val projects: List<HubProject> = emptyList(),
  val displaySettings: ProjectHubDisplaySettings? = null,
  val managedItems: List<ManagedItem> = emptyList()
)

data class ProjectHubDisplaySettings(
  val filter: ProjectHubFilter = ProjectHubFilter.ALL,
  val viewMode: ProjectHubViewMode = ProjectHubViewMode.LIST,
  val gridColumns: Int = DEFAULT_GRID_COLUMNS
) {
  companion object {
    const val DEFAULT_GRID_COLUMNS = 2
    const val MIN_GRID_COLUMNS = 2
    const val MAX_GRID_COLUMNS = 3
  }
}

val ProjectHubCatalog.effectiveDisplaySettings: ProjectHubDisplaySettings
  get() = displaySettings ?: ProjectHubDisplaySettings()

data class ProjectGroup(
  val id: String,
  val name: String,
  val color: GroupColor,
  val icon: GroupIcon,
  val description: String
)

data class HubProject(
  val id: String,
  val path: String,
  val name: String,
  val version: String,
  val language: String,
  val lastModified: Long,
  val status: ProjectStatus = ProjectStatus.ACTIVE,
  val groupId: String? = null,
  val iconPath: String? = null
)

data class ManagedItem(
  val id: String,
  val type: ManagedItemType,
  val name: String,
  val path: String? = null,
  val lastModified: Long,
  val groupId: String? = null
)

enum class ManagedItemType {
  SAMP,
  OPENMP,
  MYSQL
}

sealed interface ProjectHubItem {
  val id: String
  val name: String
  val lastModified: Long
  val groupId: String?

  data class AndroidProject(val project: HubProject) : ProjectHubItem {
    override val id: String = project.id
    override val name: String = project.name
    override val lastModified: Long = project.lastModified
    override val groupId: String? = project.groupId
  }

  data class Managed(val item: ManagedItem) : ProjectHubItem {
    override val id: String = item.id
    override val name: String = item.name
    override val lastModified: Long = item.lastModified
    override val groupId: String? = item.groupId
  }
}

enum class ProjectHubFilter {
  ALL,
  GROUPS,
  PROJECTS,
  SERVERS,
  DATABASES
}

fun ProjectHubCatalog.items(
  filter: ProjectHubFilter,
  groupId: String?
): List<ProjectHubItem> {
  if (filter == ProjectHubFilter.GROUPS) return emptyList()

  val androidProjects: Sequence<ProjectHubItem> = if (
    filter == ProjectHubFilter.ALL || filter == ProjectHubFilter.PROJECTS
  ) {
    projects.asSequence()
      .filter { it.groupId == groupId }
      .map { ProjectHubItem.AndroidProject(it) }
  } else {
    emptySequence()
  }
  val managed: Sequence<ProjectHubItem> = managedItems.asSequence()
    .filter { it.groupId == groupId }
    .filter { item ->
      when (filter) {
        ProjectHubFilter.ALL -> true
        ProjectHubFilter.SERVERS -> item.type == ManagedItemType.SAMP ||
          item.type == ManagedItemType.OPENMP
        ProjectHubFilter.DATABASES -> item.type == ManagedItemType.MYSQL
        ProjectHubFilter.GROUPS,
        ProjectHubFilter.PROJECTS -> false
      }
    }
    .map { ProjectHubItem.Managed(it) }

  return (androidProjects + managed).sortedBy { it.name.lowercase() }.toList()
}

fun ProjectHubCatalog.independentItems(filter: ProjectHubFilter): List<ProjectHubItem> {
  return items(filter, groupId = null)
}

fun ProjectHubCatalog.visibleItemCount(filter: ProjectHubFilter): Int {
  val groupCount = if (filter.showsGroups()) groups.size else 0
  return groupCount + independentItems(filter).size
}

fun ProjectHubCatalog.groupItemCount(groupId: String): Int {
  return projects.count { it.groupId == groupId } +
    managedItems.count { it.groupId == groupId }
}

fun ProjectHubCatalog.removeGroupAndReleaseItems(groupId: String): ProjectHubCatalog {
  return copy(
    groups = groups.filterNot { it.id == groupId },
    projects = projects.map { project ->
      if (project.groupId == groupId) project.copy(groupId = null) else project
    },
    managedItems = managedItems.map { item ->
      if (item.groupId == groupId) item.copy(groupId = null) else item
    }
  )
}

fun ProjectHubFilter.showsGroups(): Boolean {
  return this == ProjectHubFilter.ALL || this == ProjectHubFilter.GROUPS
}

enum class ProjectHubViewMode {
  LIST,
  GRID
}

enum class GroupColor {
  BLUE,
  GREEN,
  ORANGE,
  PURPLE
}

enum class GroupIcon {
  FOLDER,
  CODE,
  SERVER,
  STAR
}

enum class ProjectStatus {
  ACTIVE,
  ATTENTION,
  PAUSED,
  ERROR
}
