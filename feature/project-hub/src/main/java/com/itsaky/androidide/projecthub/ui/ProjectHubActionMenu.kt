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
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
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
  val destructive: Boolean = false
)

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
    val popup = PopupWindow(
      binding.root,
      context.resources.getDimensionPixelSize(R.dimen.project_hub_action_menu_width),
      ViewGroup.LayoutParams.WRAP_CONTENT,
      true
    ).apply {
      setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
      elevation = context.resources.getDimension(R.dimen.project_hub_action_menu_elevation)
      isOutsideTouchable = true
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
        if (item.destructive) {
          val errorColor = context.resolveAttr(MaterialR.attr.colorError)
          setTextColor(errorColor)
          iconTint = ColorStateList.valueOf(errorColor)
        }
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
      anchor.removeOnAttachStateChangeListener(attachListener)
    }
    PopupWindowCompat.showAsDropDown(popup, anchor, 0, yOffset, Gravity.END)
    return popup
  }
}
