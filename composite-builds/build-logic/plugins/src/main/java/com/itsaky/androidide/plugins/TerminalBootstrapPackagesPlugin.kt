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

package com.itsaky.androidide.plugins

import com.itsaky.androidide.build.config.AbiConfig
import com.itsaky.androidide.plugins.util.DownloadUtils
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.internal.os.OperatingSystem
import java.io.File

/**
 * Gradle plugin which downloads the bootstrap packages for the terminal.
 *
 * @author Akash Yadav
 */
class TerminalBootstrapPackagesPlugin : Plugin<Project> {

  companion object {

    /**
     * The bootstrap packages, mapped with the CPU ABI as the key and the ZIP file's sha256sum as the value.
     */
    private val BOOTSTRAP_PACKAGES = mapOf(
      "aarch64" to "68da03ed270d59cafcd37981b00583c713b42cb440adf03d1bf980f39a55181d",
      "arm" to "f3d9f2da7338bd00b02a8df192bdc22ad431a5eef413cecf4cd78d7a54ffffbf",
      "x86_64" to "6e4e50a206c3384c36f141b2496c1a7c69d30429e4e20268c51a84143530af67"
    )

    /**
     * The bootstrap packages version, basically the tag name of the GitHub release.
     */
    private const val BOOTSTRAP_PACKAGES_VERSION = "16.12.2023"

    private const val PACKAGES_DOWNLOAD_URL =
      "https://github.com/AndroidIDEOfficial/terminal-packages/releases/download/bootstrap-%1\$s/bootstrap-%2\$s.zip"

    /**
     * Preprocessor guard for each bootstrap architecture.
     */
    private val ARCH_GUARDS = mapOf(
      "aarch64" to "__aarch64__",
      "arm" to "__arm__",
      "x86_64" to "__x86_64__"
    )
  }

  override fun apply(target: Project) {
    target.run {

      // only download the bootstraps for the ABIs this build actually produces
      val arches = AbiConfig.enabledAbis(project).keys
        .map(AbiConfig.ABI_TO_BOOTSTRAP_ARCH::getValue)
        .toSet()

      check(arches.isNotEmpty()) {
        "No bootstrap packages to download. Check the '${AbiConfig.PROP_BUILD_ABIS}' property."
      }

      val bootstrapOut = project.layout.buildDirectory.dir("bootstrap-packages")
        .get().asFile

      val files = BOOTSTRAP_PACKAGES.filterKeys(arches::contains).map { (arch, sha256) ->
        val file = File(bootstrapOut, "bootstrap-${arch}.zip")
        file.parentFile.mkdirs()

        DownloadUtils.doDownload(
          file = file,
          remoteUrl = PACKAGES_DOWNLOAD_URL.format(BOOTSTRAP_PACKAGES_VERSION, arch),
          expectedChecksum = sha256,
          logger = logger
        )

        return@map arch to file
      }.toMap()

      // built line by line instead of with a raw string: interpolating the (variable length)
      // branch list into a trimIndent()'d template makes the resulting indentation depend on
      // the interpolated content
      val lines = mutableListOf(
        "    .global blob",
        "    .global blob_size",
        "    .section .rodata",
        "blob:"
      )

      files.entries.forEachIndexed { index, (arch, file) ->
        val directive = if (index == 0) "#if" else "#elif"
        lines += "$directive defined ${ARCH_GUARDS.getValue(arch)}"
        lines += "    .incbin \"${escapePathOnWindows(file.absolutePath)}\""
      }

      lines += listOf(
        "#else",
        "# error Unsupported arch",
        "#endif",
        "1:",
        "blob_size:",
        "    .int 1b - blob",
        ""
      )

      project.file("src/main/cpp/termux-bootstrap-zip.S")
        .writeText(lines.joinToString("\n"))
    }
  }

  private fun escapePathOnWindows(path: String): String {
    if (OperatingSystem.current().isWindows) {
      // escape backslashes when building on Windows
      return path.replace("\\", "\\\\")
    }

    return path
  }
}