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
  val displaySettings: ProjectHubDisplaySettings? = null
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

enum class ProjectHubFilter {
  ALL,
  GROUPS,
  PROJECTS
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
