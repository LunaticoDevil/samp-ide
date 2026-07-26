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
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.PopupWindow
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.widget.PopupWindowCompat
import com.google.android.material.R as MaterialR
import com.itsaky.androidide.projecthub.R
import com.itsaky.androidide.projecthub.databinding.LayoutProjectHubActionItemBinding
import com.itsaky.androidide.projecthub.databinding.LayoutProjectHubActionMenuBinding
import com.itsaky.androidide.utils.resolveAttr

data class ProjectHubActionItem(
  val id: Int,
  @StringRes val title: Int,
  @DrawableRes val icon: Int,
  val destructive: Boolean = false,
  val submenu: List<ProjectHubActionItem> = emptyList()
)

internal data class ProjectHubPopupPlacement(val x: Int, val y: Int)

internal fun constrainedPopupWidth(desiredWidth: Int, frameWidth: Int, gap: Int): Int {
  return desiredWidth.coerceAtMost((frameWidth - gap * 2).coerceAtLeast(1))
}

internal fun calculateSubmenuPlacement(
  frameLeft: Int,
  frameTop: Int,
  frameRight: Int,
  frameBottom: Int,
  parentLeft: Int,
  parentTop: Int,
  parentWidth: Int,
  parentHeight: Int,
  selectedTop: Int,
  childWidth: Int,
  childHeight: Int,
  gap: Int,
  raise: Int
): ProjectHubPopupPlacement {
  val maxX = (frameRight - childWidth).coerceAtLeast(frameLeft)
  val maxY = (frameBottom - childHeight).coerceAtLeast(frameTop)
  fun safeX(value: Int) = value.coerceIn(frameLeft, maxX)
  fun safeY(value: Int) = value.coerceIn(frameTop, maxY)

  val left = parentLeft - childWidth - gap
  if (left >= frameLeft) {
    return ProjectHubPopupPlacement(left, safeY(selectedTop - raise))
  }

  val above = parentTop - childHeight - gap
  if (above >= frameTop) {
    return ProjectHubPopupPlacement(safeX(parentLeft), above)
  }

  val below = parentTop + parentHeight + gap
  if (below + childHeight <= frameBottom) {
    return ProjectHubPopupPlacement(safeX(parentLeft), below)
  }

  val horizontalShift = (gap * 2)
    .coerceAtMost((parentWidth / 8).coerceAtLeast(gap))
    .coerceAtMost((frameRight - frameLeft - childWidth).coerceAtLeast(0))
  val overlap = maxOf(gap, childHeight / 6)
    .coerceAtMost((parentHeight - 1).coerceAtLeast(0))
  return ProjectHubPopupPlacement(
    safeX(parentLeft - horizontalShift),
    safeY(parentTop - childHeight + overlap)
  )
}

object ProjectHubActionMenu {

  fun show(
    context: Context,
    anchor: View,
    items: List<ProjectHubActionItem>,
    aboveAnchor: Boolean = false,
    onSelected: (Int) -> Unit
  ): PopupWindow {
    val inflater = LayoutInflater.from(context)
    val binding = LayoutProjectHubActionMenuBinding.inflate(inflater)
    val frame = Rect().also(anchor.rootView::getWindowVisibleDisplayFrame)
    if (frame.width() <= 0 || frame.height() <= 0) {
      frame.set(
        0,
        0,
        context.resources.displayMetrics.widthPixels,
        context.resources.displayMetrics.heightPixels
      )
    }
    val gap = context.resources.getDimensionPixelSize(R.dimen.project_hub_action_menu_gap)
    val desiredWidth = context.resources.getDimensionPixelSize(
      R.dimen.project_hub_action_menu_width
    )
    val visibleWidth = frame.width().takeIf { it > 0 }
      ?: context.resources.displayMetrics.widthPixels
    val popup = newPopup(
      context,
      binding,
      focusable = true,
      width = constrainedPopupWidth(desiredWidth, visibleWidth, gap)
    )
    var submenuPopup: PopupWindow? = null
    var selectedParent: com.google.android.material.button.MaterialButton? = null

    items.forEach { item ->
      val itemBinding = LayoutProjectHubActionItemBinding.inflate(
        inflater,
        binding.actionMenuItems,
        false
      )
      itemBinding.root.apply {
        setText(item.title)
        setIconResource(item.icon)
        setCheckable(item.submenu.isNotEmpty())
        if (item.destructive) {
          val errorColor = context.resolveAttr(MaterialR.attr.colorError)
          setTextColor(errorColor)
          iconTint = ColorStateList.valueOf(errorColor)
        }
        setOnClickListener {
          if (item.submenu.isEmpty()) {
            popup.dismiss()
            onSelected(item.id)
          } else {
            submenuPopup?.dismiss()
            selectedParent?.isChecked = false
            isChecked = true
            selectedParent = this
            submenuPopup = showSubmenu(
              context,
              anchor,
              binding.root,
              this,
              item.submenu
            ) { selected ->
              popup.dismiss()
              onSelected(selected)
            }
          }
        }
      }
      binding.actionMenuItems.addView(itemBinding.root)
    }

    binding.root.measure(
      View.MeasureSpec.makeMeasureSpec(popup.width, View.MeasureSpec.EXACTLY),
      View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
    )
    val yOffset = if (aboveAnchor) {
      -anchor.height - binding.root.measuredHeight
    } else {
      0
    }
    val attachListener = object : View.OnAttachStateChangeListener {
      override fun onViewAttachedToWindow(view: View) = Unit

      override fun onViewDetachedFromWindow(view: View) {
        popup.dismiss()
      }
    }
    anchor.addOnAttachStateChangeListener(attachListener)
    popup.setOnDismissListener {
      submenuPopup?.dismiss()
      anchor.removeOnAttachStateChangeListener(attachListener)
    }
    if (anchor.isAttachedToWindow && anchor.windowToken != null) {
      try {
        PopupWindowCompat.showAsDropDown(popup, anchor, 0, yOffset, Gravity.END)
      } catch (_: WindowManager.BadTokenException) {
        popup.dismiss()
      }
    }
    return popup
  }

  private fun showSubmenu(
    context: Context,
    windowAnchor: View,
    parentView: View,
    selectedView: View,
    items: List<ProjectHubActionItem>,
    onSelected: (Int) -> Unit
  ): PopupWindow {
    val inflater = LayoutInflater.from(context)
    val binding = LayoutProjectHubActionMenuBinding.inflate(inflater)
    val frame = Rect().also(windowAnchor.rootView::getWindowVisibleDisplayFrame)
    if (frame.width() <= 0 || frame.height() <= 0) {
      frame.set(
        0,
        0,
        context.resources.displayMetrics.widthPixels,
        context.resources.displayMetrics.heightPixels
      )
    }
    val gap = context.resources.getDimensionPixelSize(R.dimen.project_hub_action_menu_gap)
    val desiredWidth = context.resources.getDimensionPixelSize(
      R.dimen.project_hub_action_menu_width
    )
    val visibleWidth = frame.width().takeIf { it > 0 }
      ?: context.resources.displayMetrics.widthPixels
    val popup = newPopup(
      context,
      binding,
      focusable = false,
      width = constrainedPopupWidth(desiredWidth, visibleWidth, gap)
    ).apply {
      isOutsideTouchable = false
    }
    items.forEach { item ->
      val itemBinding = LayoutProjectHubActionItemBinding.inflate(
        inflater,
        binding.actionMenuItems,
        false
      )
      itemBinding.root.apply {
        setText(item.title)
        setIconResource(item.icon)
        setOnClickListener {
          popup.dismiss()
          onSelected(item.id)
        }
      }
      binding.actionMenuItems.addView(itemBinding.root)
    }

    binding.root.measure(
      View.MeasureSpec.makeMeasureSpec(popup.width, View.MeasureSpec.EXACTLY),
      View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
    )
    val parentLocation = IntArray(2).also(parentView::getLocationOnScreen)
    val selectedLocation = IntArray(2).also(selectedView::getLocationOnScreen)
    val raise = context.resources.getDimensionPixelSize(R.dimen.project_hub_action_submenu_raise)
    val childWidth = popup.width
    val childHeight = binding.root.measuredHeight
    val placement = calculateSubmenuPlacement(
      frameLeft = frame.left,
      frameTop = frame.top,
      frameRight = frame.right,
      frameBottom = frame.bottom,
      parentLeft = parentLocation[0],
      parentTop = parentLocation[1],
      parentWidth = parentView.width,
      parentHeight = parentView.height,
      selectedTop = selectedLocation[1],
      childWidth = childWidth,
      childHeight = childHeight,
      gap = gap,
      raise = raise
    )
    if (windowAnchor.isAttachedToWindow && windowAnchor.windowToken != null) {
      try {
        popup.showAtLocation(
          windowAnchor,
          Gravity.TOP or Gravity.START,
          placement.x,
          placement.y
        )
      } catch (_: WindowManager.BadTokenException) {
        popup.dismiss()
      }
    }
    return popup
  }

  private fun newPopup(
    context: Context,
    binding: LayoutProjectHubActionMenuBinding,
    focusable: Boolean,
    width: Int
  ): PopupWindow {
    return PopupWindow(
      binding.root,
      width,
      ViewGroup.LayoutParams.WRAP_CONTENT,
      focusable
    ).apply {
      setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
      elevation = context.resources.getDimension(R.dimen.project_hub_action_menu_elevation)
      isOutsideTouchable = focusable
    }
  }
}
