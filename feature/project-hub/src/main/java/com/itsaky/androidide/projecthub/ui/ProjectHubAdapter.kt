/*
 * This file is part of AndroidIDE.
 *
 * AndroidIDE is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.itsaky.androidide.projecthub.ui

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.itsaky.androidide.projecthub.R
import com.itsaky.androidide.projecthub.databinding.LayoutProjectHubGroupCardBinding
import com.itsaky.androidide.projecthub.databinding.LayoutProjectHubGroupCardGridBinding
import com.itsaky.androidide.projecthub.databinding.LayoutProjectHubManagedCardBinding
import com.itsaky.androidide.projecthub.databinding.LayoutProjectHubManagedCardGridBinding
import com.itsaky.androidide.projecthub.databinding.LayoutProjectHubProjectCardBinding
import com.itsaky.androidide.projecthub.databinding.LayoutProjectHubProjectCardGridBinding
import com.itsaky.androidide.projecthub.model.GroupColor
import com.itsaky.androidide.projecthub.model.GroupIcon
import com.itsaky.androidide.projecthub.model.HubProject
import com.itsaky.androidide.projecthub.model.ManagedItem
import com.itsaky.androidide.projecthub.model.ManagedItemType
import com.itsaky.androidide.projecthub.model.ProjectGroup
import com.itsaky.androidide.projecthub.model.ProjectHubCatalog
import com.itsaky.androidide.projecthub.model.ProjectHubFilter
import com.itsaky.androidide.projecthub.model.ProjectHubItem
import com.itsaky.androidide.projecthub.model.ProjectHubViewMode
import com.itsaky.androidide.projecthub.model.ProjectStatus
import com.itsaky.androidide.projecthub.model.groupItemCount
import com.itsaky.androidide.projecthub.model.independentItems
import com.itsaky.androidide.projecthub.model.showsGroups
import com.itsaky.androidide.resources.R as ResourcesR
import java.io.File
import java.text.DateFormat
import java.util.Date

class ProjectHubAdapter(
  private val onProjectClick: (HubProject) -> Unit,
  private val onProjectLongClick: (HubProject, View) -> Unit,
  private val onManagedClick: (ManagedItem, View) -> Unit,
  private val onManagedLongClick: (ManagedItem, View) -> Unit,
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
    is ProjectHubCard.AndroidProject -> if (gridMode) VIEW_TYPE_PROJECT_GRID else VIEW_TYPE_PROJECT
    is ProjectHubCard.Managed -> if (gridMode) VIEW_TYPE_MANAGED_GRID else VIEW_TYPE_MANAGED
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
      VIEW_TYPE_PROJECT_GRID -> GridProjectViewHolder(
        LayoutProjectHubProjectCardGridBinding.inflate(inflater, parent, false)
      )
      VIEW_TYPE_MANAGED -> ManagedViewHolder(
        LayoutProjectHubManagedCardBinding.inflate(inflater, parent, false)
      )
      else -> GridManagedViewHolder(
        LayoutProjectHubManagedCardGridBinding.inflate(inflater, parent, false)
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
      is ProjectHubCard.AndroidProject -> when (holder) {
        is ProjectViewHolder -> holder.bind(card.project)
        is GridProjectViewHolder -> holder.bind(card.project)
        else -> Unit
      }
      is ProjectHubCard.Managed -> when (holder) {
        is ManagedViewHolder -> holder.bind(card.item)
        is GridManagedViewHolder -> holder.bind(card.item)
        else -> Unit
      }
    }
  }

  private inner class GridGroupViewHolder(
    private val binding: LayoutProjectHubGroupCardGridBinding
  ) : RecyclerView.ViewHolder(binding.root) {
    fun bind(card: ProjectHubCard.Group) = binding.bindGroup(card)
  }

  private inner class GroupViewHolder(
    private val binding: LayoutProjectHubGroupCardBinding
  ) : RecyclerView.ViewHolder(binding.root) {
    fun bind(card: ProjectHubCard.Group) = binding.bindGroup(card)
  }

  private inner class ProjectViewHolder(
    private val binding: LayoutProjectHubProjectCardBinding
  ) : RecyclerView.ViewHolder(binding.root) {
    fun bind(project: HubProject) {
      binding.bindProject(project, { selected, _ -> onProjectClick(selected) }, onProjectLongClick)
    }
  }

  private inner class GridProjectViewHolder(
    private val binding: LayoutProjectHubProjectCardGridBinding
  ) : RecyclerView.ViewHolder(binding.root) {
    fun bind(project: HubProject) {
      binding.bindProject(project, { selected, _ -> onProjectClick(selected) }, onProjectLongClick)
    }
  }

  private inner class ManagedViewHolder(
    private val binding: LayoutProjectHubManagedCardBinding
  ) : RecyclerView.ViewHolder(binding.root) {
    fun bind(item: ManagedItem) = binding.bindManaged(item, onManagedClick, onManagedLongClick)
  }

  private inner class GridManagedViewHolder(
    private val binding: LayoutProjectHubManagedCardGridBinding
  ) : RecyclerView.ViewHolder(binding.root) {
    fun bind(item: ManagedItem) = binding.bindManaged(item, onManagedClick, onManagedLongClick)
  }

  private fun LayoutProjectHubGroupCardBinding.bindGroup(card: ProjectHubCard.Group) = apply {
    val color = ContextCompat.getColor(root.context, card.group.color.colorResource())
    groupColor.backgroundTintList = ColorStateList.valueOf(color)
    groupIcon.setImageResource(card.group.icon.drawableResource())
    groupIcon.imageTintList = ColorStateList.valueOf(color)
    groupName.text = card.group.name
    groupDescription.text = card.group.description
    groupDescription.isVisible = card.group.description.isNotBlank()
    groupProjectCount.text = root.resources.getQuantityString(
      R.plurals.project_hub_group_project_count,
      card.itemCount,
      card.itemCount
    )
    root.setOnClickListener { onGroupClick(card.group) }
    root.setOnLongClickListener {
      onGroupLongClick(card.group, it)
      true
    }
  }

  private fun LayoutProjectHubGroupCardGridBinding.bindGroup(card: ProjectHubCard.Group) = apply {
    val color = ContextCompat.getColor(root.context, card.group.color.colorResource())
    groupColor.backgroundTintList = ColorStateList.valueOf(color)
    groupIcon.setImageResource(card.group.icon.drawableResource())
    groupIcon.imageTintList = ColorStateList.valueOf(color)
    groupName.text = card.group.name
    groupDescription.text = card.group.description
    groupDescription.isVisible = card.group.description.isNotBlank()
    groupProjectCount.text = root.resources.getQuantityString(
      R.plurals.project_hub_group_project_count,
      card.itemCount,
      card.itemCount
    )
    root.setOnClickListener { onGroupClick(card.group) }
    root.setOnLongClickListener {
      onGroupLongClick(card.group, it)
      true
    }
  }

  private companion object {
    const val VIEW_TYPE_GROUP = 0
    const val VIEW_TYPE_PROJECT = 1
    const val VIEW_TYPE_GROUP_GRID = 2
    const val VIEW_TYPE_PROJECT_GRID = 3
    const val VIEW_TYPE_MANAGED = 4
    const val VIEW_TYPE_MANAGED_GRID = 5
  }
}

class ProjectItemsAdapter(
  private val onItemClick: (ProjectHubItem, View) -> Unit,
  private val onItemLongClick: (ProjectHubItem, View) -> Unit
) : ListAdapter<ProjectHubItem, RecyclerView.ViewHolder>(ProjectHubItemDiff) {

  override fun getItemViewType(position: Int): Int = when (getItem(position)) {
    is ProjectHubItem.AndroidProject -> VIEW_TYPE_ANDROID
    is ProjectHubItem.Managed -> VIEW_TYPE_MANAGED
  }

  override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
    val inflater = LayoutInflater.from(parent.context)
    return if (viewType == VIEW_TYPE_ANDROID) {
      AndroidViewHolder(LayoutProjectHubProjectCardBinding.inflate(inflater, parent, false))
    } else {
      ManagedViewHolder(LayoutProjectHubManagedCardBinding.inflate(inflater, parent, false))
    }
  }

  override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
    when (val item = getItem(position)) {
      is ProjectHubItem.AndroidProject -> (holder as AndroidViewHolder).binding.bindProject(
        item.project,
        { _, anchor -> onItemClick(item, anchor) },
        { _, anchor -> onItemLongClick(item, anchor) }
      )
      is ProjectHubItem.Managed -> (holder as ManagedViewHolder).binding.bindManaged(
        item.item,
        { _, anchor -> onItemClick(item, anchor) },
        { _, anchor -> onItemLongClick(item, anchor) }
      )
    }
  }

  private class AndroidViewHolder(
    val binding: LayoutProjectHubProjectCardBinding
  ) : RecyclerView.ViewHolder(binding.root)

  private class ManagedViewHolder(
    val binding: LayoutProjectHubManagedCardBinding
  ) : RecyclerView.ViewHolder(binding.root)

  private companion object {
    const val VIEW_TYPE_ANDROID = 0
    const val VIEW_TYPE_MANAGED = 1
  }
}

private fun LayoutProjectHubProjectCardBinding.bindProject(
  project: HubProject,
  onClick: (HubProject, View) -> Unit,
  onLongClick: (HubProject, View) -> Unit
) {
  val context = root.context
  bindProjectIcon(project, projectIcon)
  projectName.text = project.name
  projectMetadata.text = projectMetadata(context, project)
  projectPath.text = project.path
  projectModified.text = modifiedText(context, project.lastModified)
  projectStatus.backgroundTintList = ColorStateList.valueOf(
    ContextCompat.getColor(context, project.status.colorResource())
  )
  projectStatus.contentDescription = context.getString(
    R.string.project_hub_project_status_description,
    context.getString(project.status.labelResource())
  )
  root.setItemListeners(project, onClick, onLongClick)
}

private fun LayoutProjectHubProjectCardGridBinding.bindProject(
  project: HubProject,
  onClick: (HubProject, View) -> Unit,
  onLongClick: (HubProject, View) -> Unit
) {
  val context = root.context
  bindProjectIcon(project, projectIcon)
  projectName.text = project.name
  projectMetadata.text = projectMetadata(context, project)
  projectPath.text = project.path
  projectModified.text = modifiedText(context, project.lastModified)
  projectStatus.backgroundTintList = ColorStateList.valueOf(
    ContextCompat.getColor(context, project.status.colorResource())
  )
  projectStatus.contentDescription = context.getString(
    R.string.project_hub_project_status_description,
    context.getString(project.status.labelResource())
  )
  root.setItemListeners(project, onClick, onLongClick)
}

private fun LayoutProjectHubManagedCardBinding.bindManaged(
  item: ManagedItem,
  onClick: (ManagedItem, View) -> Unit,
  onLongClick: (ManagedItem, View) -> Unit
) {
  val context = root.context
  val color = ContextCompat.getColor(context, item.type.colorResource())
  managedAccent.backgroundTintList = ColorStateList.valueOf(color)
  managedIcon.setImageResource(item.type.iconResource())
  managedIcon.imageTintList = ColorStateList.valueOf(color)
  managedName.text = item.name
  managedType.setText(item.type.labelResource())
  managedPath.text = item.path ?: context.getString(R.string.project_hub_managed_no_path)
  managedModified.text = modifiedText(context, item.lastModified)
  root.setItemListeners(item, onClick, onLongClick)
}

private fun LayoutProjectHubManagedCardGridBinding.bindManaged(
  item: ManagedItem,
  onClick: (ManagedItem, View) -> Unit,
  onLongClick: (ManagedItem, View) -> Unit
) {
  val context = root.context
  val color = ContextCompat.getColor(context, item.type.colorResource())
  managedAccent.backgroundTintList = ColorStateList.valueOf(color)
  managedIcon.setImageResource(item.type.iconResource())
  managedIcon.imageTintList = ColorStateList.valueOf(color)
  managedName.text = item.name
  managedType.setText(item.type.labelResource())
  managedPath.text = item.path ?: context.getString(R.string.project_hub_managed_no_path)
  managedModified.text = modifiedText(context, item.lastModified)
  root.setItemListeners(item, onClick, onLongClick)
}

private fun bindProjectIcon(project: HubProject, image: android.widget.ImageView) {
  val fallbackIcon = project.language.iconResource()
  if (project.iconPath.isNullOrBlank()) {
    Glide.with(image).clear(image)
    image.setImageResource(fallbackIcon)
  } else {
    Glide.with(image)
      .load(File(project.iconPath))
      .placeholder(fallbackIcon)
      .error(fallbackIcon)
      .into(image)
  }
}

private fun projectMetadata(context: android.content.Context, project: HubProject): String {
  val version = project.version.takeUnless { it == "Unknown" }
    ?: context.getString(R.string.project_hub_version_unknown)
  val language = project.language.takeUnless { it == "Unknown" }
    ?: context.getString(R.string.project_hub_language_unknown)
  return context.getString(R.string.project_hub_metadata, version, language)
}

private fun modifiedText(context: android.content.Context, modified: Long): String {
  return context.getString(
    R.string.project_hub_last_modified,
    DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(modified))
  )
}

private fun <T> View.setItemListeners(
  item: T,
  onClick: (T, View) -> Unit,
  onLongClick: (T, View) -> Unit
) {
  setOnClickListener { onClick(item, it) }
  setOnLongClickListener {
    onLongClick(item, it)
    true
  }
}

sealed interface ProjectHubCard {
  val stableId: String

  data class Group(val group: ProjectGroup, val itemCount: Int) : ProjectHubCard {
    override val stableId: String = "group:${group.id}"
  }

  data class AndroidProject(val project: HubProject) : ProjectHubCard {
    override val stableId: String = "project:${project.id}"
  }

  data class Managed(val item: ManagedItem) : ProjectHubCard {
    override val stableId: String = "managed:${item.id}"
  }
}

internal fun ProjectHubCatalog.cards(filter: ProjectHubFilter): List<ProjectHubCard> = buildList {
  if (filter.showsGroups()) {
    groups.sortedBy { it.name.lowercase() }.forEach { group ->
      add(ProjectHubCard.Group(group, groupItemCount(group.id)))
    }
  }
  independentItems(filter).forEach { item ->
    when (item) {
      is ProjectHubItem.AndroidProject -> add(ProjectHubCard.AndroidProject(item.project))
      is ProjectHubItem.Managed -> add(ProjectHubCard.Managed(item.item))
    }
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

private object ProjectHubItemDiff : DiffUtil.ItemCallback<ProjectHubItem>() {
  override fun areItemsTheSame(oldItem: ProjectHubItem, newItem: ProjectHubItem): Boolean {
    return oldItem::class == newItem::class && oldItem.id == newItem.id
  }

  override fun areContentsTheSame(oldItem: ProjectHubItem, newItem: ProjectHubItem): Boolean {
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

@StringRes
internal fun ProjectStatus.labelResource(): Int = when (this) {
  ProjectStatus.ACTIVE -> R.string.project_hub_status_active
  ProjectStatus.ATTENTION -> R.string.project_hub_status_attention
  ProjectStatus.PAUSED -> R.string.project_hub_status_paused
  ProjectStatus.ERROR -> R.string.project_hub_status_error
}

@DrawableRes
internal fun ManagedItemType.iconResource(): Int = when (this) {
  ManagedItemType.SAMP -> R.drawable.ic_project_hub_samp
  ManagedItemType.OPENMP -> R.drawable.ic_project_hub_openmp
  ManagedItemType.MYSQL -> R.drawable.ic_project_hub_mysql
}

@ColorRes
internal fun ManagedItemType.colorResource(): Int = when (this) {
  ManagedItemType.SAMP -> R.color.project_hub_samp
  ManagedItemType.OPENMP -> R.color.project_hub_openmp
  ManagedItemType.MYSQL -> R.color.project_hub_mysql
}

@StringRes
internal fun ManagedItemType.labelResource(): Int = when (this) {
  ManagedItemType.SAMP -> R.string.project_hub_samp
  ManagedItemType.OPENMP -> R.string.project_hub_openmp
  ManagedItemType.MYSQL -> R.string.project_hub_mysql
}

@DrawableRes
internal fun String.iconResource(): Int = when (this) {
  "Kotlin" -> ResourcesR.drawable.ic_language_kotlin
  "Java" -> ResourcesR.drawable.ic_language_java
  "C/C++" -> ResourcesR.drawable.ic_language_cpp
  "Pawn" -> ResourcesR.drawable.ic_code
  else -> ResourcesR.drawable.ic_android
}
