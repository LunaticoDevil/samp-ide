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
import android.widget.PopupMenu
import com.itsaky.androidide.projecthub.ProjectHubViewModel
import com.itsaky.androidide.projecthub.R
import com.itsaky.androidide.projecthub.databinding.LayoutDialogProjectGroupBinding
import com.itsaky.androidide.projecthub.model.GroupColor
import com.itsaky.androidide.projecthub.model.GroupIcon
import com.itsaky.androidide.projecthub.model.HubProject
import com.itsaky.androidide.projecthub.model.ProjectGroup
import com.itsaky.androidide.projecthub.model.ProjectHubCatalog
import com.itsaky.androidide.projecthub.model.ProjectStatus
import com.itsaky.androidide.utils.DialogUtils

class ProjectHubDialogs(
  private val context: Context,
  private val inflater: LayoutInflater,
  private val viewModel: ProjectHubViewModel
) {

  fun showDestinationPicker(
    catalog: ProjectHubCatalog,
    onSelected: (String?) -> Unit
  ) {
    val groups = catalog.groups.sortedBy { it.name.lowercase() }
    val choices = groups.map(ProjectGroup::name) + listOf(
      context.getString(R.string.project_hub_create_group),
      context.getString(R.string.project_hub_independent_project)
    )

    DialogUtils.newMaterialDialogBuilder(context)
      .setTitle(R.string.project_hub_select_destination)
      .setItems(choices.toTypedArray()) { dialog, which ->
        dialog.dismiss()
        when {
          which < groups.size -> onSelected(groups[which].id)
          which == groups.size -> showCreateGroup(catalog) { group -> onSelected(group.id) }
          else -> onSelected(null)
        }
      }
      .setNegativeButton(android.R.string.cancel, null)
      .show()
  }

  fun showCreateGroup(
    catalog: ProjectHubCatalog,
    onCreated: (ProjectGroup) -> Unit = {}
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

    binding.groupColor.setAdapter(dropdownAdapter(colorLabels))
    binding.groupIcon.setAdapter(dropdownAdapter(iconLabels))
    binding.groupColor.setText(colorLabels.first(), false)
    binding.groupIcon.setText(iconLabels.first(), false)

    val dialog = DialogUtils.newMaterialDialogBuilder(context)
      .setTitle(R.string.project_hub_create_group)
      .setView(binding.root)
      .setPositiveButton(R.string.project_hub_create_group, null)
      .setNegativeButton(android.R.string.cancel, null)
      .create()

    dialog.setOnShowListener {
      dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
        val name = binding.groupName.text?.toString().orEmpty().trim()
        when {
          name.isEmpty() -> {
            binding.groupNameLayout.error = context.getString(R.string.project_hub_group_name_required)
          }
          catalog.groups.any { it.name.equals(name, ignoreCase = true) } -> {
            binding.groupNameLayout.error = context.getString(R.string.project_hub_group_name_duplicate)
          }
          else -> {
            binding.groupNameLayout.error = null
            val colorIndex = colorLabels.indexOf(binding.groupColor.text.toString()).coerceAtLeast(0)
            val iconIndex = iconLabels.indexOf(binding.groupIcon.text.toString()).coerceAtLeast(0)
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).isEnabled = false
            viewModel.createGroup(
              name = name,
              color = colors[colorIndex],
              icon = icons[iconIndex],
              description = binding.groupDescription.text?.toString().orEmpty()
            ) { result ->
              if (!dialog.isShowing) {
                return@createGroup
              }
              dialog.getButton(DialogInterface.BUTTON_POSITIVE).isEnabled = true
              result.onSuccess { group ->
                dialog.dismiss()
                onCreated(group)
              }.onFailure {
                binding.groupNameLayout.error = context.getString(R.string.project_hub_group_failed)
              }
            }
          }
        }
      }
    }
    dialog.show()
  }

  fun showGroup(
    group: ProjectGroup,
    catalog: ProjectHubCatalog,
    onProjectOpen: (HubProject) -> Unit
  ) {
    val projects = catalog.projects.filter { it.groupId == group.id }
      .sortedBy { it.name.lowercase() }
    val builder = DialogUtils.newMaterialDialogBuilder(context)
      .setTitle(group.name)
      .setPositiveButton(R.string.project_hub_move_project) { _, _ ->
        showMigrationPicker(group, catalog)
      }
      .setNegativeButton(R.string.project_hub_close, null)

    if (projects.isEmpty()) {
      builder.setMessage(R.string.project_hub_group_projects_empty)
    } else {
      builder.setItems(projects.map(HubProject::name).toTypedArray()) { dialog, which ->
        dialog.dismiss()
        onProjectOpen(projects[which])
      }
    }
    builder.show()
  }

  fun showProjectOptions(project: HubProject, anchor: View) {
    PopupMenu(context, anchor).apply {
      menu.add(R.string.project_hub_change_status)
      setOnMenuItemClickListener {
        showStatusPicker(project)
        true
      }
      show()
    }
  }

  private fun showMigrationPicker(group: ProjectGroup, catalog: ProjectHubCatalog) {
    val candidates = catalog.projects.filter { it.groupId != group.id }
      .sortedBy { it.name.lowercase() }
    if (candidates.isEmpty()) {
      DialogUtils.newMaterialDialogBuilder(context)
        .setTitle(R.string.project_hub_move_project)
        .setMessage(R.string.project_hub_no_projects_to_move)
        .setPositiveButton(android.R.string.ok, null)
        .show()
      return
    }

    DialogUtils.newMaterialDialogBuilder(context)
      .setTitle(R.string.project_hub_move_project)
      .setItems(candidates.map(HubProject::name).toTypedArray()) { dialog, which ->
        viewModel.moveProject(candidates[which].id, group.id)
        dialog.dismiss()
      }
      .setNegativeButton(android.R.string.cancel, null)
      .show()
  }

  private fun showStatusPicker(project: HubProject) {
    val statuses = ProjectStatus.entries
    val labels = Array<CharSequence>(statuses.size) { index ->
      context.getString(statuses[index].labelResource())
    }
    DialogUtils.newSingleChoiceDialog(
      context = context,
      title = context.getString(R.string.project_hub_select_status),
      choices = labels,
      checkedChoice = statuses.indexOf(project.status),
      cancelable = true
    ) { selected ->
      viewModel.updateStatus(project.id, statuses[selected])
    }.show()
  }

  private fun dropdownAdapter(values: List<String>): ArrayAdapter<String> {
    return ArrayAdapter(context, android.R.layout.simple_list_item_1, values)
  }
}
