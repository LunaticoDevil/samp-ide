package com.itsaky.androidide.fragments

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.fragment.app.viewModels
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.itsaky.androidide.activities.MainActivity
import com.itsaky.androidide.app.BaseIDEActivity
import com.itsaky.androidide.common.databinding.LayoutDialogProgressBinding
import com.itsaky.androidide.preferences.databinding.LayoutDialogTextInputBinding
import com.itsaky.androidide.projecthub.ProjectHubViewModel
import com.itsaky.androidide.projecthub.ProjectHubViewModelFactory
import com.itsaky.androidide.projecthub.databinding.FragmentProjectHubBinding
import com.itsaky.androidide.projecthub.model.HubProject
import com.itsaky.androidide.projecthub.model.ProjectHubCatalog
import com.itsaky.androidide.projecthub.model.ProjectHubDisplaySettings
import com.itsaky.androidide.projecthub.model.ProjectHubFilter
import com.itsaky.androidide.projecthub.model.ProjectHubViewMode
import com.itsaky.androidide.projecthub.model.effectiveDisplaySettings
import com.itsaky.androidide.projecthub.ui.ProjectHubActionItem
import com.itsaky.androidide.projecthub.ui.ProjectHubActionMenu
import com.itsaky.androidide.projecthub.ui.ProjectHubAdapter
import com.itsaky.androidide.projecthub.ui.ProjectHubDialogs
import com.itsaky.androidide.resources.R.string
import com.itsaky.androidide.tasks.runOnUiThread
import com.itsaky.androidide.utils.DialogUtils
import com.itsaky.androidide.utils.Environment
import com.itsaky.androidide.utils.flashError
import com.itsaky.androidide.utils.flashSuccess
import com.itsaky.androidide.viewmodel.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.lib.ProgressMonitor
import org.slf4j.LoggerFactory
import java.io.File
import java.util.concurrent.CancellationException
import com.itsaky.androidide.projecthub.R as ProjectHubR
import com.itsaky.androidide.resources.R as ResourcesR

class MainFragment : BaseFragment() {

  private val mainViewModel by viewModels<MainViewModel>(ownerProducer = { requireActivity() })
  private val projectHubViewModel by viewModels<ProjectHubViewModel>(
    ownerProducer = { requireActivity() },
    factoryProducer = { ProjectHubViewModelFactory(requireContext()) }
  )

  private var _binding: FragmentProjectHubBinding? = null
  private val binding: FragmentProjectHubBinding
    get() = checkNotNull(_binding)

  private lateinit var adapter: ProjectHubAdapter
  private var dialogController: ProjectHubDialogs? = null
  private var catalog = ProjectHubCatalog()
  private var updatingControls = false

  override fun onCreateView(
    inflater: LayoutInflater,
    container: ViewGroup?,
    savedInstanceState: Bundle?
  ): View {
    _binding = FragmentProjectHubBinding.inflate(inflater, container, false)
    return binding.root
  }

  override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
    super.onViewCreated(view, savedInstanceState)

    adapter = ProjectHubAdapter(
      onProjectClick = ::openPersistedProject,
      onProjectLongClick = { project, anchor -> dialogs().showProjectOptions(project, anchor) },
      onGroupClick = { group ->
        dialogs().showGroup(group, catalog, ::openPersistedProject)
      },
      onGroupLongClick = { group, anchor ->
        dialogs().showGroupOptions(group, catalog, anchor, ::openPersistedProject)
      }
    )

    binding.projectHubList.adapter = adapter
    binding.projectHubActions.setOnClickListener(::showActionMenu)
    binding.projectHubGridColumns.setOnClickListener {
      dialogs().showGridColumnPicker(catalog.effectiveDisplaySettings.gridColumns)
    }
    binding.projectHubFilter.addOnButtonCheckedListener { _, checkedId, checked ->
      if (!checked || updatingControls) return@addOnButtonCheckedListener
      projectHubViewModel.updateFilter(when (checkedId) {
        ProjectHubR.id.project_hub_filter_groups -> ProjectHubFilter.GROUPS
        ProjectHubR.id.project_hub_filter_projects -> ProjectHubFilter.PROJECTS
        else -> ProjectHubFilter.ALL
      })
    }
    binding.projectHubViewMode.addOnButtonCheckedListener { _, checkedId, checked ->
      if (!checked || updatingControls) return@addOnButtonCheckedListener
      projectHubViewModel.updateViewMode(
        if (checkedId == ProjectHubR.id.project_hub_view_grid) {
          ProjectHubViewMode.GRID
        } else {
          ProjectHubViewMode.LIST
        }
      )
    }

    projectHubViewModel.state.observe(viewLifecycleOwner) { state ->
      catalog = state.catalog
      val settings = catalog.effectiveDisplaySettings
      adapter.submitCatalog(catalog, settings.filter, settings.viewMode)
      applyDisplaySettings(settings)
      binding.projectHubActions.isEnabled = !state.isLoading
      val visibleItems = when (settings.filter) {
        ProjectHubFilter.ALL -> catalog.groups.size + catalog.projects.count { it.groupId == null }
        ProjectHubFilter.GROUPS -> catalog.groups.size
        ProjectHubFilter.PROJECTS -> catalog.projects.count { it.groupId == null }
      }
      binding.projectHubEmpty.isVisible = !state.isLoading && visibleItems == 0
      binding.projectHubList.isVisible = visibleItems > 0
    }
  }

  override fun onResume() {
    super.onResume()
    if (projectHubViewModel.state.value?.isLoading == false) {
      projectHubViewModel.refreshProjects()
    }
  }

  override fun onDestroyView() {
    dialogController?.dismissAll()
    dialogController = null
    binding.projectHubList.adapter = null
    _binding = null
    super.onDestroyView()
  }

  private fun showActionMenu(anchor: View) {
    ProjectHubActionMenu.show(
      context = requireContext(),
      anchor = anchor,
      aboveAnchor = true,
      items = listOf(
        ProjectHubActionItem(
          ACTION_CREATE_PROJECT,
          ProjectHubR.string.project_hub_create_project,
          ResourcesR.drawable.ic_add
        ),
        ProjectHubActionItem(
          ACTION_OPEN_PROJECT,
          ProjectHubR.string.project_hub_open_project,
          ResourcesR.drawable.ic_folder
        ),
        ProjectHubActionItem(
          ACTION_CLONE_REPOSITORY,
          ProjectHubR.string.project_hub_clone_repository,
          ResourcesR.drawable.ic_git
        ),
        ProjectHubActionItem(
          ACTION_CREATE_GROUP,
          ProjectHubR.string.project_hub_create_group,
          ResourcesR.drawable.ic_new_folder
        )
      )
    ) { action ->
      when (action) {
        ACTION_CREATE_PROJECT -> selectDestination { groupId ->
          projectHubViewModel.pendingGroupId = groupId
          showCreateProject()
        }
        ACTION_OPEN_PROJECT -> selectDestination(::pickProjectDirectory)
        ACTION_CLONE_REPOSITORY -> selectDestination(::cloneGitRepo)
        ACTION_CREATE_GROUP -> dialogs().showCreateGroup(catalog)
      }
    }
  }

  private fun applyDisplaySettings(settings: ProjectHubDisplaySettings) {
    val currentLayout = binding.projectHubList.layoutManager
    when (settings.viewMode) {
      ProjectHubViewMode.LIST -> {
        if (currentLayout !is LinearLayoutManager || currentLayout is GridLayoutManager) {
          binding.projectHubList.layoutManager = LinearLayoutManager(requireContext())
        }
      }
      ProjectHubViewMode.GRID -> {
        if (currentLayout !is GridLayoutManager || currentLayout.spanCount != settings.gridColumns) {
          binding.projectHubList.layoutManager = GridLayoutManager(
            requireContext(),
            settings.gridColumns
          )
        }
      }
    }

    updatingControls = true
    binding.projectHubFilter.check(when (settings.filter) {
      ProjectHubFilter.ALL -> ProjectHubR.id.project_hub_filter_all
      ProjectHubFilter.GROUPS -> ProjectHubR.id.project_hub_filter_groups
      ProjectHubFilter.PROJECTS -> ProjectHubR.id.project_hub_filter_projects
    })
    binding.projectHubViewMode.check(
      if (settings.viewMode == ProjectHubViewMode.GRID) {
        ProjectHubR.id.project_hub_view_grid
      } else {
        ProjectHubR.id.project_hub_view_list
      }
    )
    updatingControls = false
    binding.projectHubGridColumns.isVisible = settings.viewMode == ProjectHubViewMode.GRID
    binding.projectHubGridColumns.text = getString(
      ProjectHubR.string.project_hub_grid_columns_value,
      settings.gridColumns
    )
  }

  private fun selectDestination(action: (String?) -> Unit) {
    dialogs().showDestinationPicker(catalog, action)
  }

  private fun pickProjectDirectory(groupId: String?) {
    pickDirectory { root ->
      projectHubViewModel.registerProject(root, groupId)
      (requireActivity() as MainActivity).openProject(root)
    }
  }

  private fun showCreateProject() {
    mainViewModel.setScreen(MainViewModel.SCREEN_TEMPLATE_LIST)
  }

  private fun openPersistedProject(project: HubProject) {
    val root = File(project.path)
    if (!root.isDirectory) {
      flashError(string.msg_opened_project_does_not_exist)
      return
    }
    (requireActivity() as MainActivity).openProject(root)
  }

  private fun cloneGitRepo(groupId: String?) {
    val builder = DialogUtils.newMaterialDialogBuilder(requireContext())
    val inputBinding = LayoutDialogTextInputBinding.inflate(layoutInflater)
    inputBinding.name.setHint(string.git_clone_repo_url)

    builder.setView(inputBinding.root)
    builder.setTitle(string.git_clone_repo)
    builder.setCancelable(true)
    builder.setPositiveButton(string.git_clone) { dialog, _ ->
      dialog.dismiss()
      val url = inputBinding.name.editText?.text?.toString()
      doClone(url, groupId)
    }
    builder.setNegativeButton(android.R.string.cancel, null)
    builder.show()
  }

  private fun doClone(repo: String?, destinationGroupId: String?) {
    if (repo.isNullOrBlank()) {
      log.warn("Unable to clone repo. Invalid repo URL")
      return
    }

    var url = repo.trim()
    if (!url.endsWith(".git")) {
      url += ".git"
    }

    val builder = DialogUtils.newMaterialDialogBuilder(requireContext())
    val progressBinding = LayoutDialogProgressBinding.inflate(layoutInflater)
    progressBinding.message.visibility = View.VISIBLE

    builder.setTitle(string.git_clone_in_progress)
    builder.setMessage(url)
    builder.setView(progressBinding.root)
    builder.setCancelable(false)

    val repoName = url.substringAfterLast('/').substringBeforeLast(".git")
    val targetDir = File(Environment.PROJECTS_DIR, repoName)
    val progress = GitCloneProgressMonitor(progressBinding.progress, progressBinding.message)
    val coroutineScope = (activity as? BaseIDEActivity)?.activityScope ?: viewLifecycleScope
    var getDialog: (() -> AlertDialog?)? = null

    val cloneJob = coroutineScope.launch(Dispatchers.IO) {
      val git = try {
        Git.cloneRepository()
          .setURI(url)
          .setDirectory(targetDir)
          .setProgressMonitor(progress)
          .call()
      } catch (error: Throwable) {
        if (!progress.isCancelled) {
          log.error("Unable to clone Git repository", error)
          withContext(Dispatchers.Main) {
            getDialog?.invoke()?.takeIf(AlertDialog::isShowing)?.dismiss()
            showCloneError(error)
          }
        }
        null
      }

      try {
        git?.close()
      } finally {
        withContext(Dispatchers.Main) {
          getDialog?.invoke()?.takeIf(AlertDialog::isShowing)?.dismiss()
          if (git != null) {
            projectHubViewModel.registerProject(targetDir, destinationGroupId)
            flashSuccess(string.git_clone_success)
          }
        }
      }
    }

    builder.setPositiveButton(android.R.string.cancel) { iface, _ ->
      iface.dismiss()
      progress.cancel()
      cloneJob.cancel(CancellationException("Cancelled by user"))
    }

    val dialog = builder.show()
    getDialog = { dialog }
  }

  private fun showCloneError(error: Throwable?) {
    if (error == null) {
      flashError(string.git_clone_failed)
      return
    }

    DialogUtils.newMaterialDialogBuilder(requireContext())
      .setTitle(string.git_clone_failed)
      .setMessage(error.localizedMessage)
      .setPositiveButton(android.R.string.ok, null)
      .show()
  }

  private fun dialogs(): ProjectHubDialogs {
    return dialogController ?: ProjectHubDialogs(
      requireContext(),
      layoutInflater,
      projectHubViewModel
    ).also { dialogController = it }
  }

  class GitCloneProgressMonitor(
    private val progress: LinearProgressIndicator,
    private val message: TextView
  ) : ProgressMonitor {

    @Volatile
    private var cancelled = false

    fun cancel() {
      cancelled = true
    }

    override fun start(totalTasks: Int) {
      runOnUiThread { progress.max = totalTasks }
    }

    override fun beginTask(title: String?, totalWork: Int) {
      runOnUiThread { message.text = title }
    }

    override fun update(completed: Int) {
      runOnUiThread { progress.progress = completed }
    }

    override fun showDuration(enabled: Boolean) = Unit

    override fun endTask() = Unit

    override fun isCancelled(): Boolean = cancelled || Thread.currentThread().isInterrupted
  }

  private companion object {
    const val ACTION_CREATE_PROJECT = 1
    const val ACTION_OPEN_PROJECT = 2
    const val ACTION_CLONE_REPOSITORY = 3
    const val ACTION_CREATE_GROUP = 4

    val log = LoggerFactory.getLogger(MainFragment::class.java)
  }
}
