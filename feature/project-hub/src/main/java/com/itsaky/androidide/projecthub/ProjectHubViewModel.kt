/*
 * This file is part of AndroidIDE.
 *
 * AndroidIDE is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.itsaky.androidide.projecthub

import android.content.Context
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.itsaky.androidide.projecthub.data.ProjectHubRepository
import com.itsaky.androidide.projecthub.data.ProjectMetadataDetector
import com.itsaky.androidide.projecthub.data.SharedPreferencesProjectHubRepository
import com.itsaky.androidide.projecthub.model.GroupColor
import com.itsaky.androidide.projecthub.model.GroupIcon
import com.itsaky.androidide.projecthub.model.HubProject
import com.itsaky.androidide.projecthub.model.ManagedItem
import com.itsaky.androidide.projecthub.model.ManagedItemType
import com.itsaky.androidide.projecthub.model.ProjectGroup
import com.itsaky.androidide.projecthub.model.ProjectHubCatalog
import com.itsaky.androidide.projecthub.model.ProjectHubDisplaySettings
import com.itsaky.androidide.projecthub.model.ProjectHubFilter
import com.itsaky.androidide.projecthub.model.ProjectHubViewMode
import com.itsaky.androidide.projecthub.model.ProjectStatus
import com.itsaky.androidide.projecthub.model.effectiveDisplaySettings
import com.itsaky.androidide.projecthub.model.removeGroupAndReleaseItems
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.io.File
import java.util.UUID

data class ProjectHubUiState(
  val catalog: ProjectHubCatalog = ProjectHubCatalog(),
  val isLoading: Boolean = true
)

class ProjectHubViewModel(
  private val repository: ProjectHubRepository
) : ViewModel() {

  private val mutationMutex = Mutex()
  private val initialized = CompletableDeferred<Unit>()
  private val _state = MutableLiveData(ProjectHubUiState())

  val state: LiveData<ProjectHubUiState> = _state

  var pendingGroupId: String? = null

  init {
    viewModelScope.launch {
      try {
        mutationMutex.withLock {
          val catalog = runCatching { repository.load() }
            .onFailure { log.error("Unable to load the project catalog", it) }
            .getOrDefault(ProjectHubCatalog())
          _state.value = ProjectHubUiState(catalog = sanitize(catalog), isLoading = false)
        }
      } finally {
        initialized.complete(Unit)
      }
    }
  }

  fun createGroup(
    name: String,
    color: GroupColor,
    icon: GroupIcon,
    description: String,
    onComplete: (Result<ProjectGroup>) -> Unit = {}
  ) {
    viewModelScope.launch {
      initialized.await()
      val result = runCatching {
        mutationMutex.withLock {
          val catalog = currentCatalog()
          val normalizedName = name.trim()
          require(normalizedName.isNotEmpty()) { "Group name cannot be empty" }
          require(catalog.groups.none { it.name.equals(normalizedName, ignoreCase = true) }) {
            "A group with this name already exists"
          }

          val group = ProjectGroup(
            id = UUID.randomUUID().toString(),
            name = normalizedName,
            color = color,
            icon = icon,
            description = description.trim()
          )
          persist(catalog.copy(groups = catalog.groups + group))
          group
        }
      }.onFailure { log.error("Unable to create a project group", it) }
      onComplete(result)
    }
  }

  fun registerProject(
    root: File,
    groupId: String?,
    onComplete: (Result<HubProject>) -> Unit = {}
  ) {
    viewModelScope.launch {
      initialized.await()
      val result = runCatching {
        mutationMutex.withLock {
          val catalog = currentCatalog()
          val normalizedPath = withContext(Dispatchers.IO) {
            runCatching { root.canonicalPath }.getOrElse { root.absolutePath }
          }
          val existing = catalog.projects.firstOrNull { it.path == normalizedPath }
          val validGroupId = groupId?.takeIf { id -> catalog.groups.any { it.id == id } }
          val project = withContext(Dispatchers.IO) {
            ProjectMetadataDetector.inspect(root, existing, validGroupId)
          }
          val projects = catalog.projects.filterNot { it.id == project.id } + project
          persist(catalog.copy(projects = projects))
          project
        }
      }.onFailure { log.error("Unable to register a project", it) }
      onComplete(result)
    }
  }

  fun importKnownProject(root: File) {
    viewModelScope.launch {
      initialized.await()
      runCatching {
        mutationMutex.withLock {
          val catalog = currentCatalog()
          val normalizedPath = withContext(Dispatchers.IO) {
            runCatching { root.canonicalPath }.getOrElse { root.absolutePath }
          }
          val existing = catalog.projects.firstOrNull { it.path == normalizedPath }
          val project = withContext(Dispatchers.IO) {
            ProjectMetadataDetector.inspect(root, existing, existing?.groupId)
          }
          val projects = catalog.projects.filterNot { it.id == project.id } + project
          persist(catalog.copy(projects = projects))
        }
      }.onFailure { log.error("Unable to import the last known project", it) }
    }
  }

  fun moveProject(
    projectId: String,
    groupId: String?,
    onComplete: (Result<Unit>) -> Unit = {}
  ) {
    mutateCatalog("Unable to move project", { catalog ->
      val validGroupId = groupId?.takeIf { id -> catalog.groups.any { it.id == id } }
      catalog.copy(projects = catalog.projects.map { project ->
        if (project.id == projectId) project.copy(groupId = validGroupId) else project
      })
    }, onComplete)
  }

  fun createManagedItem(
    type: ManagedItemType,
    name: String,
    path: String?,
    lastModified: Long = System.currentTimeMillis(),
    groupId: String? = null,
    onComplete: (Result<ManagedItem>) -> Unit = {}
  ) {
    viewModelScope.launch {
      initialized.await()
      val result = runCatching {
        mutationMutex.withLock {
          val catalog = currentCatalog()
          val item = ManagedItem(
            id = UUID.randomUUID().toString(),
            type = type,
            name = normalizedManagedName(name),
            path = path?.trim()?.takeIf { it.isNotEmpty() },
            lastModified = lastModified,
            groupId = validGroupId(catalog, groupId)
          )
          persist(catalog.copy(managedItems = catalog.managedItems + item))
          item
        }
      }.onFailure { log.error("Unable to create a managed item", it) }
      onComplete(result)
    }
  }

  fun updateManagedItem(
    itemId: String,
    type: ManagedItemType,
    name: String,
    path: String?,
    lastModified: Long,
    groupId: String?,
    onComplete: (Result<ManagedItem>) -> Unit = {}
  ) {
    viewModelScope.launch {
      initialized.await()
      val result = runCatching {
        mutationMutex.withLock {
          val catalog = currentCatalog()
          val current = requireNotNull(catalog.managedItems.firstOrNull { it.id == itemId }) {
            "Managed item not found"
          }
          val updated = current.copy(
            type = type,
            name = normalizedManagedName(name),
            path = path?.trim()?.takeIf { it.isNotEmpty() },
            lastModified = lastModified,
            groupId = validGroupId(catalog, groupId)
          )
          persist(catalog.copy(managedItems = catalog.managedItems.map {
            if (it.id == itemId) updated else it
          }))
          updated
        }
      }.onFailure { log.error("Unable to update a managed item", it) }
      onComplete(result)
    }
  }

  fun moveManagedItem(
    itemId: String,
    groupId: String?,
    onComplete: (Result<Unit>) -> Unit = {}
  ) {
    mutateCatalog("Unable to move a managed item", { catalog ->
      val destination = validGroupId(catalog, groupId)
      catalog.copy(managedItems = catalog.managedItems.map { item ->
        if (item.id == itemId) item.copy(groupId = destination) else item
      })
    }, onComplete)
  }

  fun deleteManagedItem(
    itemId: String,
    onComplete: (Result<Unit>) -> Unit = {}
  ) {
    mutateCatalog("Unable to delete a managed item", { catalog ->
      catalog.copy(managedItems = catalog.managedItems.filterNot { it.id == itemId })
    }, onComplete)
  }

  fun updateGroup(
    groupId: String,
    name: String,
    description: String,
    color: GroupColor,
    icon: GroupIcon,
    onComplete: (Result<ProjectGroup>) -> Unit = {}
  ) {
    viewModelScope.launch {
      initialized.await()
      val result = runCatching {
        mutationMutex.withLock {
          val catalog = currentCatalog()
          val normalizedName = name.trim()
          require(normalizedName.isNotEmpty()) { "Group name cannot be empty" }
          require(catalog.groups.none {
            it.id != groupId && it.name.equals(normalizedName, ignoreCase = true)
          }) { "A group with this name already exists" }

          val current = requireNotNull(catalog.groups.firstOrNull { it.id == groupId })
          val updated = current.copy(
            name = normalizedName,
            description = description.trim(),
            color = color,
            icon = icon
          )
          persist(catalog.copy(groups = catalog.groups.map {
            if (it.id == groupId) updated else it
          }))
          updated
        }
      }.onFailure { log.error("Unable to update a project group", it) }
      onComplete(result)
    }
  }

  fun deleteGroup(
    groupId: String,
    onComplete: (Result<Unit>) -> Unit = {}
  ) {
    mutateCatalog("Unable to delete project group", { catalog ->
      catalog.removeGroupAndReleaseItems(groupId)
    }, onComplete)
  }

  fun deleteProject(
    projectId: String,
    onComplete: (Result<Unit>) -> Unit = {}
  ) {
    mutateCatalog("Unable to remove project from catalog", { catalog ->
      catalog.copy(projects = catalog.projects.filterNot { it.id == projectId })
    }, onComplete)
  }

  fun updateFilter(filter: ProjectHubFilter) {
    updateDisplaySettings { it.copy(filter = filter) }
  }

  fun updateViewMode(viewMode: ProjectHubViewMode) {
    updateDisplaySettings { it.copy(viewMode = viewMode) }
  }

  fun updateGridColumns(columns: Int) {
    updateDisplaySettings {
      it.copy(gridColumns = columns.coerceIn(
        ProjectHubDisplaySettings.MIN_GRID_COLUMNS,
        ProjectHubDisplaySettings.MAX_GRID_COLUMNS
      ))
    }
  }

  fun updateStatus(projectId: String, status: ProjectStatus) {
    mutateCatalog("Unable to update project status", mutation = { catalog ->
      catalog.copy(projects = catalog.projects.map { project ->
        if (project.id == projectId) project.copy(status = status) else project
      })
    })
  }

  fun refreshProjects() {
    mutateCatalog("Unable to refresh project metadata", mutation = { catalog ->
      val projects = catalog.projects.map { project ->
        val root = File(project.path)
        if (root.isDirectory) ProjectMetadataDetector.inspect(root, project) else project
      }
      if (projects == catalog.projects) catalog else catalog.copy(projects = projects)
    })
  }

  private fun mutateCatalog(
    errorMessage: String,
    mutation: (ProjectHubCatalog) -> ProjectHubCatalog,
    onComplete: (Result<Unit>) -> Unit = {}
  ) {
    viewModelScope.launch {
      initialized.await()
      val result = runCatching {
        mutationMutex.withLock {
          val catalog = currentCatalog()
          val updated = withContext(Dispatchers.IO) { mutation(catalog) }
          if (updated != catalog) {
            persist(updated)
          }
        }
      }.onFailure { log.error(errorMessage, it) }
      onComplete(result)
    }
  }

  private fun updateDisplaySettings(
    mutation: (ProjectHubDisplaySettings) -> ProjectHubDisplaySettings
  ) {
    mutateCatalog("Unable to update project hub display settings", mutation = { catalog ->
      catalog.copy(displaySettings = mutation(catalog.effectiveDisplaySettings))
    })
  }

  private suspend fun persist(catalog: ProjectHubCatalog) {
    repository.save(catalog)
    _state.value = ProjectHubUiState(catalog = catalog, isLoading = false)
  }

  private fun currentCatalog(): ProjectHubCatalog = _state.value?.catalog ?: ProjectHubCatalog()

  private fun normalizedManagedName(name: String): String {
    return name.trim().also {
      require(it.isNotEmpty()) { "Managed item name cannot be empty" }
    }
  }

  private fun validGroupId(catalog: ProjectHubCatalog, groupId: String?): String? {
    return groupId?.takeIf { id -> catalog.groups.any { it.id == id } }
  }

  private fun sanitize(catalog: ProjectHubCatalog): ProjectHubCatalog {
    val groupIds = catalog.groups.mapTo(mutableSetOf(), ProjectGroup::id)
    val settings = catalog.effectiveDisplaySettings
    return catalog.copy(
      projects = catalog.projects.map { project ->
        if (project.groupId == null || project.groupId in groupIds) {
          project
        } else {
          project.copy(groupId = null)
        }
      },
      managedItems = catalog.managedItems.orEmpty().map { item ->
        if (item.groupId == null || item.groupId in groupIds) {
          item
        } else {
          item.copy(groupId = null)
        }
      },
      displaySettings = settings.copy(gridColumns = settings.gridColumns.coerceIn(
        ProjectHubDisplaySettings.MIN_GRID_COLUMNS,
        ProjectHubDisplaySettings.MAX_GRID_COLUMNS
      ))
    )
  }

  companion object {
    private val log = LoggerFactory.getLogger(ProjectHubViewModel::class.java)
  }
}

class ProjectHubViewModelFactory(context: Context) : ViewModelProvider.Factory {

  private val repository = SharedPreferencesProjectHubRepository(context.applicationContext)

  @Suppress("UNCHECKED_CAST")
  override fun <T : ViewModel> create(modelClass: Class<T>): T {
    require(modelClass.isAssignableFrom(ProjectHubViewModel::class.java)) {
      "Unknown ViewModel class: ${modelClass.name}"
    }
    return ProjectHubViewModel(repository) as T
  }
}
