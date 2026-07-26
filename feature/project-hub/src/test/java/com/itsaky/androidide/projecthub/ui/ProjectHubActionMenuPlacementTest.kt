/*
 * This file is part of AndroidIDE.
 *
 * AndroidIDE is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.itsaky.androidide.projecthub.ui

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ProjectHubActionMenuPlacementTest {

  @Test
  fun `popup width is constrained inside narrow frame`() {
    assertThat(constrainedPopupWidth(desiredWidth = 840, frameWidth = 360, gap = 8))
      .isEqualTo(344)
  }

  @Test
  fun `submenu uses left side and slight raise when space allows`() {
    val placement = placement(
      frameRight = 1000,
      frameBottom = 800,
      parentLeft = 700,
      parentTop = 250,
      selectedTop = 320,
      childWidth = 200,
      childHeight = 240
    )

    assertThat(placement).isEqualTo(ProjectHubPopupPlacement(x = 492, y = 308))
  }

  @Test
  fun `narrow submenu moves fully above parent when possible`() {
    val placement = placement(
      frameRight = 400,
      frameBottom = 800,
      parentLeft = 24,
      parentTop = 500,
      selectedTop = 520,
      childWidth = 352,
      childHeight = 240
    )

    assertThat(placement).isEqualTo(ProjectHubPopupPlacement(x = 24, y = 252))
  }

  @Test
  fun `tight fallback leaves lower part of parent visible`() {
    val placement = placement(
      frameRight = 360,
      frameBottom = 600,
      parentLeft = 16,
      parentTop = 180,
      selectedTop = 200,
      childWidth = 344,
      childHeight = 260
    )

    assertThat(placement.x).isEqualTo(0)
    assertThat(placement.y).isEqualTo(0)
    assertThat(placement.y + 260).isLessThan(180 + PARENT_HEIGHT)
  }

  private fun placement(
    frameRight: Int,
    frameBottom: Int,
    parentLeft: Int,
    parentTop: Int,
    selectedTop: Int,
    childWidth: Int,
    childHeight: Int
  ): ProjectHubPopupPlacement = calculateSubmenuPlacement(
    frameLeft = 0,
    frameTop = 0,
    frameRight = frameRight,
    frameBottom = frameBottom,
    parentLeft = parentLeft,
    parentTop = parentTop,
    parentWidth = 352,
    parentHeight = PARENT_HEIGHT,
    selectedTop = selectedTop,
    childWidth = childWidth,
    childHeight = childHeight,
    gap = 8,
    raise = 12
  )

  private companion object {
    const val PARENT_HEIGHT = 220
  }
}
