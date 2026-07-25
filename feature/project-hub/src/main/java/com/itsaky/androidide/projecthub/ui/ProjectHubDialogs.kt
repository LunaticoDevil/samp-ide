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
import android.content.DialogInterface
import android.view.LayoutInflater
import android.view.View
import android.widget.ArrayAdapter
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.itsaky.androidide.projecthub.ProjectHubViewModel
import com.itsaky.androidide.projecthub.R
import com.itsaky.androidide.projecthub.databinding.LayoutDialogGroupProjectsBinding
import com.itsaky.androidide.projecthub.databinding.LayoutDialogProjectGroupBinding
import com.itsaky.androidide.projecthub.model.GroupColor
import com.itsaky.androidide.projecthub.model.GroupIcon
import com.itsaky.androidide.projecthub.model.HubProject
import com.itsaky.androidide.projecthub.model.ProjectGroup
import com.itsaky.androidide.projecthub.model.ProjectHubCatalog
import com.itsaky.androidide.projecthub.model.ProjectHubDisplaySettings
import com.itsaky.androidide.projecthub.model.ProjectStatus
import com.itsaky.androidide.resources.R as ResourcesR
import com.itsaky.androidide.utils.DialogUtils

class ProjectHubDialogs(
  private val context: Context,
  private val inflater: LayoutInflater,
  private val viewModel: ProjectHubViewModel
) {

  private val activeDialogs = mutableSetOf<AlertDialog>()

  fun dismissAll() {
    activeDialogs.toList().forEach { dialog ->
      if (dialog.isShowing) dialog.dismiss()
    }
    activeDialogs.clear()
  }

  fun showDestinationPicker(
    catalog: ProjectHubCatalog,
    onSelected: (String?) -> Unit
  ) {
    val groups = catalog.groups.sortedBy { it.name.lowercase() }
    val builder = DialogUtils.newMaterialDialogBuilder(context)
      .setTitle(R.string.project_hub_select_destination)
      .setPositiveButton(R.string.project_hub_create_group) { _, _ ->
        showGroupEditor(catalog) { group -> onSelected(group.id) }
      }
      .setNeutralButton(R.string.project_hub_independent_project) { dialog, _ ->
        dialog.dismiss()
        onSelected(null)
      }
      .setNegativeButton(R.string.project_hub_cancel, null)

    if (groups.isEmpty()) {
      builder.setMessage(R.string.project_hub_no_groups)
    } else {
      builder.setItems(groups.map(ProjectGroup::name).toTypedArray()) { dialog, which ->
        dialog.dismiss()
        onSelected(groups[which].id)
      }
    }
    show(builder)
  }

  fun showCreateGroup(
    catalog: ProjectHubCatalog,
    onCreated: (ProjectGroup) -> Unit = {}
  ) {
    showGroupEditor(catalog, onSaved = onCreated)
  }

  fun showGroup(
    group: ProjectGroup,
    catalog: ProjectHubCatalog,
    onProjectOpen: (HubProject) -> Unit
  ) {
    showGroupProjects(
      group,
      catalog,
      managementMode = false,
      onProjectOpen = onProjectOpen
    )
  }

  fun showGroupOptions(
    group: ProjectGroup,
    catalog: ProjectHubCatalog,
    anchor: View,
    onProjectOpen: (HubProject) -> Unit
  ) {
    ProjectHubActionMenu.show(
      context = context,
      anchor = anchor,
      items = listOf(
        ProjectHubActionItem(ACTION_EDIT_GROUP, R.string.project_hub_edit_group, ResourcesR.drawable.ic_file_rename),
        ProjectHubActionItem(ACTION_MANAGE_PROJECTS, R.string.project_hub_manage_projects, ResourcesR.drawable.ic_tree),
        ProjectHubActionItem(
          ACTION_DELETE_GROUP,
          R.string.project_hub_delete_group,
          ResourcesR.drawable.ic_delete,
          destructive = true
        )
      )
    ) { action ->
      when (action) {
        ACTION_EDIT_GROUP -> showGroupEditor(catalog, group)
        ACTION_MANAGE_PROJECTS -> showGroupProjects(
          group,
          catalog,
          managementMode = true,
          onProjectOpen = onProjectOpen
        )
        ACTION_DELETE_GROUP -> confirmDeleteGroup(group)
      }
    }
  }

  fun showProjectOptions(
    project: HubProject,
    anchor: View,
    beforeAction: () -> Unit = {}
  ) {
    ProjectHubActionMenu.show(
      context,
      anchor,
      listOf(
        ProjectHubActionItem(
          ACTION_CHANGE_STATUS,
          R.string.project_hub_change_status,
          ResourcesR.drawable.ic_color_scheme
        ),
        ProjectHubActionItem(
          ACTION_DELETE_PROJECT,
          R.string.project_hub_delete_project,
          ResourcesR.drawable.ic_delete,
          destructive = true
        )
      )
    ) { action ->
      beforeAction()
      when (action) {
        ACTION_CHANGE_STATUS -> showStatusPicker(project)
        ACTION_DELETE_PROJECT -> confirmDeleteProject(project)
      }
    }
  }

  fun showGridColumnPicker(currentColumns: Int) {
    val columns = (ProjectHubDisplaySettings.MIN_GRID_COLUMNS..ProjectHubDisplaySettings.MAX_GRID_COLUMNS)
      .toList()
    val labels = Array<CharSequence>(columns.size) { index ->
      context.getString(R.string.project_hub_grid_columns_value, columns[index])
    }
    showSingleChoice(
      title = context.getString(R.string.project_hub_grid_columns),
      choices = labels,
      checkedChoice = columns.indexOf(currentColumns).coerceAtLeast(0)
    ) { selected -> viewModel.updateGridColumns(columns[selected]) }
  }

  private fun showGroupEditor(
    catalog: ProjectHubCatalog,
    group: ProjectGroup? = null,
    onSaved: (ProjectGroup) -> Unit = {}
  ) {
    val binding = LayoutDialogProjectGroupBinding.inflate(inflater)
    val colors = GroupColor.entries
    val icons = GroupIcon.entries
    val colorLabels = arrayOf(
      R.string.project_hub_color_blue,
      R.string.project_hub_color_green,
      R.string.project_hub_color_orange,
      R.string.project_hub_color_purple
    ).map(context::getString)
    val iconLabels = arrayOf(
      R.string.project_hub_icon_folder,
      R.string.project_hub_icon_code,
      R.string.project_hub_icon_server,
      R.string.project_hub_icon_star
    ).map(context::getString)
    val initialColor = group?.color ?: GroupColor.BLUE
    val initialIcon = group?.icon ?: GroupIcon.FOLDER

    binding.groupColor.setAdapter(dropdownAdapter(colorLabels))
    binding.groupIcon.setAdapter(dropdownAdapter(iconLabels))
    binding.groupName.setText(group?.name.orEmpty())
    binding.groupDescription.setText(group?.description.orEmpty())
    binding.groupColor.setText(colorLabels[colors.indexOf(initialColor)], false)
    binding.groupIcon.setText(iconLabels[icons.indexOf(initialIcon)], false)

    val dialog = DialogUtils.newMaterialDialogBuilder(context)
      .setTitle(if (group == null) R.string.project_hub_create_group else R.string.project_hub_edit_group)
      .setView(binding.root)
      .setPositiveButton(if (group == null) R.string.project_hub_create_group else R.string.project_hub_save, null)
      .setNegativeButton(R.string.project_hub_cancel, null)
      .create()

    dialog.setOnShowListener {
      dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
        val name = binding.groupName.text?.toString().orEmpty().trim()
        when {
          name.isEmpty() -> {
            binding.groupNameLayout.error = context.getString(R.string.project_hub_group_name_required)
          }
          catalog.groups.any {
            it.id != group?.id && it.name.equals(name, ignoreCase = true)
          } -> {
            binding.groupNameLayout.error = context.getString(R.string.project_hub_group_name_duplicate)
          }
          else -> {
            binding.groupNameLayout.error = null
            val color = colors[colorLabels.indexOf(binding.groupColor.text.toString()).coerceAtLeast(0)]
            val icon = icons[iconLabels.indexOf(binding.groupIcon.text.toString()).coerceAtLeast(0)]
            val onComplete: (Result<ProjectGroup>) -> Unit = { result ->
              if (dialog.isShowing) {
                dialog.getButton(DialogInterface.BUTTON_POSITIVE).isEnabled = true
                result.onSuccess { saved ->
                  dialog.dismiss()
                  onSaved(saved)
                }.onFailure {
                  binding.groupNameLayout.error = context.getString(R.string.project_hub_group_failed)
                }
              }
            }
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).isEnabled = false
            if (group == null) {
              viewModel.createGroup(
                name,
                color,
                icon,
                binding.groupDescription.text?.toString().orEmpty(),
                onComplete
              )
            } else {
              viewModel.updateGroup(
                group.id,
                name,
                binding.groupDescription.text?.toString().orEmpty(),
                color,
                icon,
                onComplete
              )
            }
          }
        }
      }
    }
    track(dialog)
    dialog.show()
  }

  private fun showGroupProjects(
    group: ProjectGroup,
    catalog: ProjectHubCatalog,
    managementMode: Boolean,
    onProjectOpen: (HubProject) -> Unit
  ) {
    val binding = LayoutDialogGroupProjectsBinding.inflate(inflater)
    lateinit var dialog: AlertDialog
    val projects = catalog.projects.filter { it.groupId == group.id }
      .sortedBy { it.name.lowercase() }
    val adapter = ProjectCardsAdapter(
      onProjectClick = { project, anchor ->
        if (managementMode) {
          showManagedProjectOptions(project, anchor) {
            dialog.dismiss()
          }
        } else {
          dialog.dismiss()
          onProjectOpen(project)
        }
      },
      onProjectLongClick = { project, anchor ->
        if (managementMode) {
          showManagedProjectOptions(project, anchor) { dialog.dismiss() }
        } else {
          showProjectOptions(project, anchor) { dialog.dismiss() }
        }
      }
    )
    binding.groupProjectsHint.isVisible = managementMode
    binding.groupProjectsEmpty.isVisible = projects.isEmpty()
    binding.groupProjectsList.isVisible = projects.isNotEmpty()
    binding.groupProjectsList.layoutManager = LinearLayoutManager(context)
    binding.groupProjectsList.adapter = adapter
    adapter.submitList(projects)

    dialog = DialogUtils.newMaterialDialogBuilder(context)
      .setTitle(group.name)
      .setView(binding.root)
      .setPositiveButton(R.string.project_hub_move_project) { _, _ ->
        showMigrationPicker(group, catalog)
      }
      .setNegativeButton(R.string.project_hub_close, null)
      .create()
    track(dialog) { binding.groupProjectsList.adapter = null }
    dialog.show()
  }

  private fun showManagedProjectOptions(
    project: HubProject,
    anchor: View,
    onChanged: () -> Unit = {}
  ) {
    ProjectHubActionMenu.show(
      context,
      anchor,
      listOf(
        ProjectHubActionItem(
          ACTION_REMOVE_FROM_GROUP,
          R.string.project_hub_remove_from_group,
          ResourcesR.drawable.ic_folder_close
        ),
        ProjectHubActionItem(
          ACTION_DELETE_PROJECT,
          R.string.project_hub_delete_project,
          ResourcesR.drawable.ic_delete,
          destructive = true
        )
      )
    ) { action ->
      when (action) {
        ACTION_REMOVE_FROM_GROUP -> {
          viewModel.moveProject(project.id, null)
          onChanged()
        }
        ACTION_DELETE_PROJECT -> confirmDeleteProject(project, onChanged)
      }
    }
  }

  private fun showMigrationPicker(group: ProjectGroup, catalog: ProjectHubCatalog) {
    val candidates = catalog.projects.filter { it.groupId != group.id }
      .sortedBy { it.name.lowercase() }
    if (candidates.isEmpty()) {
      show(DialogUtils.newMaterialDialogBuilder(context)
        .setTitle(R.string.project_hub_move_project)
        .setMessage(R.string.project_hub_no_projects_to_move)
        .setPositiveButton(R.string.project_hub_close, null))
      return
    }

    show(DialogUtils.newMaterialDialogBuilder(context)
      .setTitle(R.string.project_hub_move_project)
      .setItems(candidates.map(HubProject::name).toTypedArray()) { dialog, which ->
        viewModel.moveProject(candidates[which].id, group.id)
        dialog.dismiss()
      }
      .setNegativeButton(R.string.project_hub_cancel, null))
  }

  private fun confirmDeleteGroup(group: ProjectGroup) {
    show(DialogUtils.newMaterialDialogBuilder(context)
      .setTitle(context.getString(R.string.project_hub_delete_group_title, group.name))
      .setMessage(R.string.project_hub_delete_group_message)
      .setNegativeButton(R.string.project_hub_cancel, null)
      .setPositiveButton(R.string.project_hub_delete) { dialog, _ ->
        viewModel.deleteGroup(group.id)
        dialog.dismiss()
      })
  }

  private fun confirmDeleteProject(project: HubProject, onDeleted: () -> Unit = {}) {
    show(DialogUtils.newMaterialDialogBuilder(context)
      .setTitle(context.getString(R.string.project_hub_delete_project_title, project.name))
      .setMessage(R.string.project_hub_delete_project_message)
      .setNegativeButton(R.string.project_hub_cancel, null)
      .setPositiveButton(R.string.project_hub_delete) { dialog, _ ->
        viewModel.deleteProject(project.id)
        dialog.dismiss()
        onDeleted()
      })
  }

  private fun showStatusPicker(project: HubProject) {
    val statuses = ProjectStatus.entries
    val labels = Array<CharSequence>(statuses.size) { index ->
      context.getString(statuses[index].labelResource())
    }
    showSingleChoice(
      title = context.getString(R.string.project_hub_select_status),
      choices = labels,
      checkedChoice = statuses.indexOf(project.status)
    ) { selected -> viewModel.updateStatus(project.id, statuses[selected]) }
  }

  private fun showSingleChoice(
    title: String,
    choices: Array<CharSequence>,
    checkedChoice: Int,
    onSelected: (Int) -> Unit
  ) {
    var selected = checkedChoice
    show(DialogUtils.newMaterialDialogBuilder(context)
      .setTitle(title)
      .setSingleChoiceItems(choices, checkedChoice) { _, which -> selected = which }
      .setPositiveButton(R.string.project_hub_confirm) { dialog, _ ->
        dialog.dismiss()
        onSelected(selected)
      }
      .setNegativeButton(R.string.project_hub_cancel, null))
  }

  private fun show(builder: MaterialAlertDialogBuilder): AlertDialog {
    return track(builder.show())
  }

  private fun track(dialog: AlertDialog, onDismiss: () -> Unit = {}): AlertDialog {
    activeDialogs += dialog
    dialog.setOnDismissListener {
      activeDialogs -= dialog
      onDismiss()
    }
    return dialog
  }

  private fun dropdownAdapter(values: List<String>): ArrayAdapter<String> {
    return ArrayAdapter(context, android.R.layout.simple_list_item_1, values)
  }

  private companion object {
    const val ACTION_CHANGE_STATUS = 1
    const val ACTION_EDIT_GROUP = 2
    const val ACTION_MANAGE_PROJECTS = 3
    const val ACTION_DELETE_GROUP = 4
    const val ACTION_REMOVE_FROM_GROUP = 5
    const val ACTION_DELETE_PROJECT = 6
  }
}
