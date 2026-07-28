/*
 * This file is part of AndroidIDE.
 *
 * AndroidIDE is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.itsaky.androidide.processrunner

import android.content.Context
import android.graphics.drawable.Drawable
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.itsaky.androidide.actions.ActionData
import com.itsaky.androidide.actions.ActionItem
import com.itsaky.androidide.actions.SidebarActionItem
import kotlin.reflect.KClass

class ProcessRunnerSidebarAction(context: Context, override val order: Int) : SidebarActionItem {

  override val id: String = "ide.editor.sidebar.processRunner"
  override val fragmentClass: KClass<out Fragment> = ProcessPanelFragment::class
  override var label: String = context.getString(R.string.process_panel_title)
  override var icon: Drawable? = ContextCompat.getDrawable(context, R.drawable.ic_process_runner)
  override var visible: Boolean = true
  override var enabled: Boolean = true
  override var requiresUIThread: Boolean = true
  override var location: ActionItem.Location = ActionItem.Location.EDITOR_SIDEBAR

  override suspend fun execAction(data: ActionData): Any = false
}
