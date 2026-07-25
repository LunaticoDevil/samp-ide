/*
 * This file is part of AndroidIDE.
 *
 * AndroidIDE is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.itsaky.androidide.projecthub.ui

import android.content.Context
import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.itsaky.androidide.projecthub.R
import com.itsaky.androidide.projecthub.databinding.LayoutProjectHubGroupCardBinding
import com.itsaky.androidide.projecthub.databinding.LayoutProjectHubGroupCardGridBinding
import com.itsaky.androidide.projecthub.databinding.LayoutProjectHubProjectCardBinding
import com.itsaky.androidide.projecthub.databinding.LayoutProjectHubProjectCardGridBinding
import com.itsaky.androidide.projecthub.model.GroupColor
import com.itsaky.androidide.projecthub.model.GroupIcon
import com.itsaky.androidide.projecthub.model.HubProject
import com.itsaky.androidide.projecthub.model.ProjectGroup
import com.itsaky.androidide.projecthub.model.ProjectHubCatalog
import com.itsaky.androidide.projecthub.model.ProjectHubFilter
import com.itsaky.androidide.projecthub.model.ProjectHubViewMode
import com.itsaky.androidide.projecthub.model.ProjectStatus
import com.itsaky.androidide.resources.R as ResourcesR
import java.text.DateFormat
import java.io.File
import java.util.Date

class ProjectHubAdapter(
  private val onProjectClick: (HubProject) -> Unit,
  private val onProjectLongClick: (HubProject, android.view.View) -> Unit,
  private val onGroupClick: (ProjectGroup) -> Unit,
  private val onGroupLongClick: (ProjectGroup, View) -> Unit
) : ListAdapter<ProjectHubCard, RecyclerView.ViewHolder>(ProjectHubCardDiff) {

  private var gridMode = false

  fun submitCatalog(
    catalog: ProjectHubCatalog,
    filter: ProjectHubFilter,
    viewMode: ProjectHubViewMode
  ) {
    val newGridMode = viewMode == ProjectHubViewMode.GRID
    if (gridMode != newGridMode) {
      gridMode = newGridMode
      notifyDataSetChanged()
    }
    submitList(catalog.cards(filter))
  }

  override fun getItemViewType(position: Int): Int = when (getItem(position)) {
    is ProjectHubCard.Group -> if (gridMode) VIEW_TYPE_GROUP_GRID else VIEW_TYPE_GROUP
    is ProjectHubCard.Project -> if (gridMode) VIEW_TYPE_PROJECT_GRID else VIEW_TYPE_PROJECT
  }

  override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
    val inflater = LayoutInflater.from(parent.context)
    return when (viewType) {
      VIEW_TYPE_GROUP -> GroupViewHolder(
        LayoutProjectHubGroupCardBinding.inflate(inflater, parent, false)
      )
      VIEW_TYPE_GROUP_GRID -> GridGroupViewHolder(
        LayoutProjectHubGroupCardGridBinding.inflate(inflater, parent, false)
      )
      VIEW_TYPE_PROJECT -> ProjectViewHolder(
        LayoutProjectHubProjectCardBinding.inflate(inflater, parent, false)
      )
      else -> GridProjectViewHolder(
        LayoutProjectHubProjectCardGridBinding.inflate(inflater, parent, false)
      )
    }
  }

  override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
    when (val card = getItem(position)) {
      is ProjectHubCard.Group -> when (holder) {
        is GroupViewHolder -> holder.bind(card)
        is GridGroupViewHolder -> holder.bind(card)
        else -> Unit
      }
      is ProjectHubCard.Project -> when (holder) {
        is ProjectViewHolder -> holder.bind(card.project)
        is GridProjectViewHolder -> holder.bind(card.project)
        else -> Unit
      }
    }
  }

  private inner class GridGroupViewHolder(
    private val binding: LayoutProjectHubGroupCardGridBinding
  ) : RecyclerView.ViewHolder(binding.root) {

    fun bind(card: ProjectHubCard.Group) = binding.apply {
      val context = root.context
      val color = ContextCompat.getColor(context, card.group.color.colorResource())
      groupColor.backgroundTintList = ColorStateList.valueOf(color)
      groupIcon.setImageResource(card.group.icon.drawableResource())
      groupIcon.imageTintList = ColorStateList.valueOf(color)
      groupName.text = card.group.name
      groupDescription.text = card.group.description
      groupDescription.isVisible = card.group.description.isNotBlank()
      groupProjectCount.text = context.resources.getQuantityString(
        R.plurals.project_hub_group_project_count,
        card.projectCount,
        card.projectCount
      )
      root.setOnClickListener { onGroupClick(card.group) }
      root.setOnLongClickListener {
        onGroupLongClick(card.group, it)
        true
      }
    }
  }

  private inner class GroupViewHolder(
    private val binding: LayoutProjectHubGroupCardBinding
  ) : RecyclerView.ViewHolder(binding.root) {

    fun bind(card: ProjectHubCard.Group) = binding.apply {
      val context = root.context
      val color = ContextCompat.getColor(context, card.group.color.colorResource())
      groupColor.backgroundTintList = ColorStateList.valueOf(color)
      groupIcon.setImageResource(card.group.icon.drawableResource())
      groupIcon.imageTintList = ColorStateList.valueOf(color)
      groupName.text = card.group.name
      groupDescription.text = card.group.description
      groupDescription.isVisible = card.group.description.isNotBlank()
      groupProjectCount.text = context.resources.getQuantityString(
        R.plurals.project_hub_group_project_count,
        card.projectCount,
        card.projectCount
      )
      root.setOnClickListener { onGroupClick(card.group) }
      root.setOnLongClickListener {
        onGroupLongClick(card.group, it)
        true
      }
    }
  }

  private inner class ProjectViewHolder(
    private val binding: LayoutProjectHubProjectCardBinding
  ) : RecyclerView.ViewHolder(binding.root) {

    fun bind(project: HubProject) {
      binding.bindProject(
        project,
        { selected, _ -> onProjectClick(selected) },
        onProjectLongClick
      )
    }
  }

  private inner class GridProjectViewHolder(
    private val binding: LayoutProjectHubProjectCardGridBinding
  ) : RecyclerView.ViewHolder(binding.root) {

    fun bind(project: HubProject) {
      binding.bindProject(
        project,
        { selected, _ -> onProjectClick(selected) },
        onProjectLongClick
      )
    }
  }

  private companion object {
    const val VIEW_TYPE_GROUP = 0
    const val VIEW_TYPE_PROJECT = 1
    const val VIEW_TYPE_GROUP_GRID = 2
    const val VIEW_TYPE_PROJECT_GRID = 3
  }
}

class ProjectCardsAdapter(
  private val onProjectClick: (HubProject, View) -> Unit,
  private val onProjectLongClick: (HubProject, View) -> Unit
) : ListAdapter<HubProject, ProjectCardsAdapter.ProjectViewHolder>(HubProjectDiff) {

  class ProjectViewHolder(
    val binding: LayoutProjectHubProjectCardBinding
  ) : RecyclerView.ViewHolder(binding.root)

  override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ProjectViewHolder {
    return ProjectViewHolder(LayoutProjectHubProjectCardBinding.inflate(
      LayoutInflater.from(parent.context),
      parent,
      false
    ))
  }

  override fun onBindViewHolder(holder: ProjectViewHolder, position: Int) {
    holder.binding.bindProject(getItem(position), onProjectClick, onProjectLongClick)
  }
}

private fun LayoutProjectHubProjectCardBinding.bindProject(
  project: HubProject,
  onClick: (HubProject, View) -> Unit,
  onLongClick: (HubProject, View) -> Unit
) {
  val context = root.context
  val fallbackIcon = project.language.iconResource()
  val statusName = context.getString(project.status.labelResource())

  if (project.iconPath.isNullOrBlank()) {
    Glide.with(projectIcon).clear(projectIcon)
    projectIcon.setImageResource(fallbackIcon)
  } else {
    Glide.with(projectIcon)
      .load(File(project.iconPath))
      .placeholder(fallbackIcon)
      .error(fallbackIcon)
      .into(projectIcon)
  }
  projectName.text = project.name
  val version = project.version.takeUnless { it == "Unknown" }
    ?: context.getString(R.string.project_hub_version_unknown)
  val language = project.language.takeUnless { it == "Unknown" }
    ?: context.getString(R.string.project_hub_language_unknown)
  projectMetadata.text = context.getString(
    R.string.project_hub_metadata,
    version,
    language
  )
  projectModified.text = context.getString(
    R.string.project_hub_last_modified,
    DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(project.lastModified))
  )
  projectStatus.backgroundTintList = ColorStateList.valueOf(
    ContextCompat.getColor(context, project.status.colorResource())
  )
  projectStatus.contentDescription = context.getString(
    R.string.project_hub_project_status_description,
    statusName
  )
  root.setOnClickListener { onClick(project, it) }
  root.setOnLongClickListener {
    onLongClick(project, it)
    true
  }
}

private fun LayoutProjectHubProjectCardGridBinding.bindProject(
  project: HubProject,
  onClick: (HubProject, View) -> Unit,
  onLongClick: (HubProject, View) -> Unit
) {
  val context = root.context
  val fallbackIcon = project.language.iconResource()
  val statusName = context.getString(project.status.labelResource())

  if (project.iconPath.isNullOrBlank()) {
    Glide.with(projectIcon).clear(projectIcon)
    projectIcon.setImageResource(fallbackIcon)
  } else {
    Glide.with(projectIcon)
      .load(File(project.iconPath))
      .placeholder(fallbackIcon)
      .error(fallbackIcon)
      .into(projectIcon)
  }
  projectName.text = project.name
  val version = project.version.takeUnless { it == "Unknown" }
    ?: context.getString(R.string.project_hub_version_unknown)
  val language = project.language.takeUnless { it == "Unknown" }
    ?: context.getString(R.string.project_hub_language_unknown)
  projectMetadata.text = context.getString(
    R.string.project_hub_metadata,
    version,
    language
  )
  projectModified.text = context.getString(
    R.string.project_hub_last_modified,
    DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(project.lastModified))
  )
  projectStatus.backgroundTintList = ColorStateList.valueOf(
    ContextCompat.getColor(context, project.status.colorResource())
  )
  projectStatus.contentDescription = context.getString(
    R.string.project_hub_project_status_description,
    statusName
  )
  root.setOnClickListener { onClick(project, it) }
  root.setOnLongClickListener {
    onLongClick(project, it)
    true
  }
}

sealed interface ProjectHubCard {
  val stableId: String

  data class Group(val group: ProjectGroup, val projectCount: Int) : ProjectHubCard {
    override val stableId: String = "group:${group.id}"
  }

  data class Project(val project: HubProject) : ProjectHubCard {
    override val stableId: String = "project:${project.id}"
  }
}

internal fun ProjectHubCatalog.cards(filter: ProjectHubFilter): List<ProjectHubCard> = buildList {
  if (filter != ProjectHubFilter.PROJECTS) {
    groups.sortedBy { it.name.lowercase() }.forEach { group ->
      add(ProjectHubCard.Group(group, projects.count { it.groupId == group.id }))
    }
  }
  if (filter != ProjectHubFilter.GROUPS) {
    projects.filter { it.groupId == null }
      .sortedBy { it.name.lowercase() }
      .forEach { add(ProjectHubCard.Project(it)) }
  }
}

private object ProjectHubCardDiff : DiffUtil.ItemCallback<ProjectHubCard>() {
  override fun areItemsTheSame(oldItem: ProjectHubCard, newItem: ProjectHubCard): Boolean {
    return oldItem.stableId == newItem.stableId
  }

  override fun areContentsTheSame(oldItem: ProjectHubCard, newItem: ProjectHubCard): Boolean {
    return oldItem == newItem
  }
}

private object HubProjectDiff : DiffUtil.ItemCallback<HubProject>() {
  override fun areItemsTheSame(oldItem: HubProject, newItem: HubProject): Boolean {
    return oldItem.id == newItem.id
  }

  override fun areContentsTheSame(oldItem: HubProject, newItem: HubProject): Boolean {
    return oldItem == newItem
  }
}

@ColorRes
internal fun GroupColor.colorResource(): Int = when (this) {
  GroupColor.BLUE -> R.color.project_hub_blue
  GroupColor.GREEN -> R.color.project_hub_green
  GroupColor.ORANGE -> R.color.project_hub_orange
  GroupColor.PURPLE -> R.color.project_hub_purple
}

@DrawableRes
internal fun GroupIcon.drawableResource(): Int = when (this) {
  GroupIcon.FOLDER -> ResourcesR.drawable.ic_folder
  GroupIcon.CODE -> ResourcesR.drawable.ic_code
  GroupIcon.SERVER -> ResourcesR.drawable.ic_bash_commands
  GroupIcon.STAR -> R.drawable.ic_project_hub_star
}

@ColorRes
internal fun ProjectStatus.colorResource(): Int = when (this) {
  ProjectStatus.ACTIVE -> R.color.project_hub_status_active
  ProjectStatus.ATTENTION -> R.color.project_hub_status_attention
  ProjectStatus.PAUSED -> R.color.project_hub_status_paused
  ProjectStatus.ERROR -> R.color.project_hub_status_error
}

internal fun ProjectStatus.labelResource(): Int = when (this) {
  ProjectStatus.ACTIVE -> R.string.project_hub_status_active
  ProjectStatus.ATTENTION -> R.string.project_hub_status_attention
  ProjectStatus.PAUSED -> R.string.project_hub_status_paused
  ProjectStatus.ERROR -> R.string.project_hub_status_error
}

@DrawableRes
internal fun String.iconResource(): Int = when (this) {
  "Kotlin" -> ResourcesR.drawable.ic_language_kotlin
  "Java" -> ResourcesR.drawable.ic_language_java
  "C/C++" -> ResourcesR.drawable.ic_language_cpp
  "Pawn" -> ResourcesR.drawable.ic_code
  else -> ResourcesR.drawable.ic_android
}
