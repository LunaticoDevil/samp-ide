/*
 * This file is part of AndroidIDE.
 *
 * AndroidIDE is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.itsaky.androidide.projecthub.data

import com.itsaky.androidide.projecthub.model.HubProject
import com.itsaky.androidide.projecthub.model.ProjectStatus
import java.io.File
import java.io.IOException
import java.util.UUID

internal object ProjectMetadataDetector {

  private val versionNamePattern = Regex("""versionName\s*(?:=|\s)\s*[\"']([^\"']+)[\"']""")
  private val projectVersionPattern = Regex(
    """^\s*version\s*=\s*[\"']([^\"']+)[\"']""",
    RegexOption.MULTILINE
  )
  private val ignoredDirectories = setOf(".git", ".gradle", ".idea", "build")

  fun inspect(
    root: File,
    existing: HubProject? = null,
    groupId: String? = existing?.groupId
  ): HubProject {
    require(root.isDirectory) { "Project directory does not exist" }

    var lastModified = root.lastModified()
    var iconPath: String? = null
    val manifestIcon = detectManifestIcon(root)
    val languageCounts = mutableMapOf<String, Int>()

    root.walkTopDown()
      .onEnter { it == root || it.name !in ignoredDirectories }
      .filter(File::isFile)
      .take(MAX_INSPECTED_FILES)
      .forEach { file ->
        lastModified = maxOf(lastModified, file.lastModified())
        if (iconPath == null && isLauncherImage(file, manifestIcon)) {
          iconPath = canonicalPath(file)
        }
        languageFor(file.extension)?.let { language ->
          languageCounts[language] = languageCounts.getOrDefault(language, 0) + 1
        }
      }

    return HubProject(
      id = existing?.id ?: UUID.randomUUID().toString(),
      path = canonicalPath(root),
      name = root.name.ifBlank { root.absolutePath },
      version = detectVersion(root),
      language = languageCounts.maxByOrNull { it.value }?.key ?: LANGUAGE_UNKNOWN,
      lastModified = lastModified,
      status = existing?.status ?: ProjectStatus.ACTIVE,
      groupId = groupId,
      iconPath = iconPath
    )
  }

  private fun detectVersion(root: File): String {
    val candidates = sequenceOf(
      File(root, "app/build.gradle.kts"),
      File(root, "app/build.gradle"),
      File(root, "build.gradle.kts"),
      File(root, "build.gradle")
    )

    candidates.filter(File::isFile).forEachIndexed { index, file ->
      readMetadataText(file)?.let { content ->
        versionNamePattern.find(content)?.groupValues?.getOrNull(1)
          ?: if (index >= 2) {
            projectVersionPattern.find(content)?.groupValues?.getOrNull(1)
          } else {
            null
          }
      }?.takeIf(String::isNotBlank)?.let { return it }
    }

    val properties = File(root, "gradle.properties")
    readMetadataText(properties)?.lineSequence()?.firstNotNullOfOrNull { line ->
      val key = line.substringBefore('=', "").trim()
      if (key == "version" || key == "versionName") {
        line.substringAfter('=', "").trim().takeIf(String::isNotBlank)
      } else {
        null
      }
    }?.let { return it }

    return VERSION_UNKNOWN
  }

  private fun readMetadataText(file: File): String? {
    if (!file.isFile || file.length() > MAX_METADATA_FILE_SIZE) {
      return null
    }
    return try {
      file.bufferedReader().use { reader ->
        val content = StringBuilder()
        val buffer = CharArray(DEFAULT_BUFFER_SIZE)
        var count = reader.read(buffer)
        while (count != -1) {
          if (content.length + count > MAX_METADATA_CHARACTERS) {
            return null
          }
          content.append(buffer, 0, count)
          count = reader.read(buffer)
        }
        content.toString()
      }
    } catch (_: IOException) {
      null
    } catch (_: SecurityException) {
      null
    }
  }

  private fun languageFor(extension: String): String? = when (extension.lowercase()) {
    "kt", "kts" -> "Kotlin"
    "java" -> "Java"
    "pawn", "pwn", "inc" -> "Pawn"
    "c", "cc", "cpp", "cxx", "h", "hpp" -> "C/C++"
    else -> null
  }

  private fun detectManifestIcon(root: File): Pair<String, String>? {
    val manifest = File(root, "app/src/main/AndroidManifest.xml")
      .takeIf(File::isFile)
      ?: File(root, "src/main/AndroidManifest.xml").takeIf(File::isFile)
      ?: return null
    val content = readMetadataText(manifest) ?: return null
    val match = Regex("""android:icon\s*=\s*[\"']@(mipmap|drawable)/([^\"']+)[\"']""")
      .find(content)
      ?: return null
    return match.groupValues[1] to match.groupValues[2]
  }

  private fun isLauncherImage(file: File, manifestIcon: Pair<String, String>?): Boolean {
    if (file.extension.lowercase() !in setOf("png", "webp", "jpg", "jpeg")) {
      return false
    }
    val resourceDirectory = file.parentFile?.name.orEmpty()
    if (manifestIcon != null) {
      return resourceDirectory.startsWith(manifestIcon.first) &&
        file.nameWithoutExtension == manifestIcon.second
    }
    val isLauncherName = file.nameWithoutExtension in setOf(
      "ic_launcher",
      "ic_launcher_round",
      "app_icon"
    )
    val isResourceImage = resourceDirectory.startsWith("mipmap") ||
      resourceDirectory.startsWith("drawable")
    return isLauncherName && isResourceImage
  }

  private fun canonicalPath(root: File): String = runCatching {
    root.canonicalPath
  }.getOrElse {
    root.absolutePath
  }

  private const val MAX_INSPECTED_FILES = 2_000
  private const val MAX_METADATA_FILE_SIZE = 256L * 1024
  private const val MAX_METADATA_CHARACTERS = 256 * 1024
  private const val LANGUAGE_UNKNOWN = "Não identificada"
  private const val VERSION_UNKNOWN = "Não informada"
}
