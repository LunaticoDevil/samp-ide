/*
 *  This file is part of AndroidIDE.
 *
 *  AndroidIDE is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  AndroidIDE is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *   along with AndroidIDE.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.itsaky.androidide.build.config

import org.gradle.api.Project

/**
 * Selects which ABIs the build produces.
 *
 * By default all ABIs are built. Set the `ide.build.abis` Gradle property to a
 * comma-separated subset to build fewer of them, either in `gradle.properties` or with
 * `-Pide.build.abis=...` on the command line.
 */
object AbiConfig {

  const val PROP_BUILD_ABIS = "ide.build.abis"

  /**
   * Every ABI the IDE can be built for.
   *
   * The keys are the ABI names. The value for each ABI is a number that will be incremented
   * to the base version code of the IDE and set as the version code of that ABI's APK.
   *
   * For example, if the base version code of the IDE is 270 (for v2.7.0), then for arm64-v8a
   * the version code will be `100 * 270 + 2` i.e. `27002`.
   *
   * These numbers are part of the published version codes, so they must never be reassigned:
   * lowering one makes Android refuse to install the new APK over an existing one. Building a
   * subset filters this map and keeps each ABI's original number.
   */
  val ALL_ABIS = mapOf("armeabi-v7a" to 1, "arm64-v8a" to 2, "x86_64" to 3)

  /**
   * Maps an ABI name to the architecture name used by the terminal bootstrap packages.
   */
  val ABI_TO_BOOTSTRAP_ARCH = mapOf(
    "armeabi-v7a" to "arm",
    "arm64-v8a" to "aarch64",
    "x86_64" to "x86_64"
  )

  /**
   * The ABIs this build produces, as a subset of [ALL_ABIS] with the original version code
   * increments preserved.
   */
  fun enabledAbis(project: Project): Map<String, Int> {
    val prop = project.findProperty(PROP_BUILD_ABIS)?.toString()?.trim()
    if (prop.isNullOrBlank()) {
      return ALL_ABIS
    }

    val requested = prop.split(',').map(String::trim).filter(String::isNotEmpty)

    val unknown = requested.filterNot(ALL_ABIS::containsKey)
    require(unknown.isEmpty()) {
      "Unknown ABI(s) ${unknown.joinToString()} in '$PROP_BUILD_ABIS'." +
          " Valid values are: ${ALL_ABIS.keys.joinToString()}"
    }

    require(requested.isNotEmpty()) {
      "'$PROP_BUILD_ABIS' is set but lists no ABI." +
          " Valid values are: ${ALL_ABIS.keys.joinToString()}"
    }

    // filter instead of rebuilding the map, so the version code increments stay put
    return ALL_ABIS.filterKeys(requested::contains)
  }
}