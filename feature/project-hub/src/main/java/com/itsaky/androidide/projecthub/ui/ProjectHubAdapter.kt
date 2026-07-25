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
import android.view.ViewGroup
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.itsaky.androidide.projecthub.R
import com.itsaky.androidide.projecthub.databinding.LayoutProjectHubGroupCardBinding
import com.itsaky.androidide.projecthub.databinding.LayoutProjectHubProjectCardBinding
import com.itsaky.androidide.projecthub.model.GroupColor
import com.itsaky.androidide.projecthub.model.GroupIcon
import com.itsaky.androidide.projecthub.model.HubProject
import com.itsaky.androidide.projecthub.model.ProjectGroup
import com.itsaky.androidide.projecthub.model.ProjectHubCatalog
import com.itsaky.androidide.projecthub.model.ProjectStatus
import com.itsaky.androidide.resources.R as ResourcesR
import java.text.DateFormat
import java.util.Date

class ProjectHubAdapter(
  private val onProjectClick: (HubProject) -> Unit,
  private val onProjectLongClick: (HubProject, android.view.View) -> Unit,
  private val onGroupClick: (ProjectGroup) -> Unit
) : ListAdapter<ProjectHubCard, RecyclerView.ViewHolder>(ProjectHubCardDiff) {

  fun submitCatalog(catalog: ProjectHubCatalog) {
    val cards = buildList {
      catalog.groups.sortedBy { it.name.lowercase() }.forEach { group ->
        add(ProjectHubCard.Group(group, catalog.projects.count { it.groupId == group.id }))
      }
      catalog.projects.filter { it.groupId == null }
        .sortedBy { it.name.lowercase() }
        .forEach { add(ProjectHubCard.Project(it)) }
    }
    submitList(cards)
  }

  override fun getItemViewType(position: Int): Int = when (getItem(position)) {
    is ProjectHubCard.Group -> VIEW_TYPE_GROUP
    is ProjectHubCard.Project -> VIEW_TYPE_PROJECT
  }

  override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
    val inflater = LayoutInflater.from(parent.context)
    return when (viewType) {
      VIEW_TYPE_GROUP -> GroupViewHolder(
        LayoutProjectHubGroupCardBinding.inflate(inflater, parent, false)
      )
      else -> ProjectViewHolder(
        LayoutProjectHubProjectCardBinding.inflate(inflater, parent, false)
      )
    }
  }

  override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
    when (val card = getItem(position)) {
      is ProjectHubCard.Group -> (holder as GroupViewHolder).bind(card)
      is ProjectHubCard.Project -> (holder as ProjectViewHolder).bind(card.project)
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
      groupDescription.maxLines = if (card.group.description.isBlank()) 0 else 2
      groupProjectCount.text = context.resources.getQuantityString(
        R.plurals.project_hub_group_project_count,
        card.projectCount,
        card.projectCount
      )
      root.setOnClickListener { onGroupClick(card.group) }
    }
  }

  private inner class ProjectViewHolder(
    private val binding: LayoutProjectHubProjectCardBinding
  ) : RecyclerView.ViewHolder(binding.root) {

    fun bind(project: HubProject) = binding.apply {
      val context = root.context
      val statusName = context.getString(project.status.labelResource())
      projectIcon.setImageResource(project.language.iconResource())
      projectName.text = project.name
      projectMetadata.text = context.getString(
        R.string.project_hub_metadata,
        project.version,
        project.language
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
      root.setOnClickListener { onProjectClick(project) }
      root.setOnLongClickListener {
        onProjectLongClick(project, it)
        true
      }
    }
  }

  private companion object {
    const val VIEW_TYPE_GROUP = 0
    const val VIEW_TYPE_PROJECT = 1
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

private object ProjectHubCardDiff : DiffUtil.ItemCallback<ProjectHubCard>() {
  override fun areItemsTheSame(oldItem: ProjectHubCard, newItem: ProjectHubCard): Boolean {
    return oldItem.stableId == newItem.stableId
  }

  override fun areContentsTheSame(oldItem: ProjectHubCard, newItem: ProjectHubCard): Boolean {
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
private fun String.iconResource(): Int = when (this) {
  "Kotlin" -> ResourcesR.drawable.ic_language_kotlin
  "Java" -> ResourcesR.drawable.ic_language_java
  "C/C++" -> ResourcesR.drawable.ic_language_cpp
  "Pawn" -> ResourcesR.drawable.ic_code
  else -> ResourcesR.drawable.ic_android
}
