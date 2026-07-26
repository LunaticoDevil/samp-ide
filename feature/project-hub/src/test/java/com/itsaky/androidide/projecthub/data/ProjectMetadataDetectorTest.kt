/*
 * This file is part of AndroidIDE.
 *
 * AndroidIDE is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.itsaky.androidide.projecthub.data

import com.google.common.truth.Truth.assertThat
import com.itsaky.androidide.projecthub.model.ProjectStatus
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files

class ProjectMetadataDetectorTest {

  private lateinit var root: File

  @Before
  fun setup() {
    root = Files.createTempDirectory("project-hub-metadata").toFile()
  }

  @After
  fun cleanup() {
    root.deleteRecursively()
  }

  @Test
  fun `detects Android version and predominant language`() {
    File(root, "app/src/main/java/example").mkdirs()
    File(root, "app/build.gradle.kts").apply {
      parentFile?.mkdirs()
      writeText("android { defaultConfig { versionName = \"2.4.1\" } }")
    }
    File(root, "app/src/main/java/example/Main.kt").writeText("class Main")
    File(root, "app/src/main/java/example/Other.kt").writeText("class Other")
    File(root, "app/src/main/java/example/Legacy.java").writeText("class Legacy {}")

    val project = ProjectMetadataDetector.inspect(root)

    assertThat(project.name).isEqualTo(root.name)
    assertThat(project.version).isEqualTo("2.4.1")
    assertThat(project.language).isEqualTo("Kotlin")
    assertThat(project.lastModified).isGreaterThan(0L)
  }

  @Test
  fun `refresh preserves identity status and group`() {
    File(root, "main.pwn").writeText("main() {}")
    val original = ProjectMetadataDetector.inspect(root, groupId = "servers")
      .copy(status = ProjectStatus.ATTENTION)

    val refreshed = ProjectMetadataDetector.inspect(root, original)

    assertThat(refreshed.id).isEqualTo(original.id)
    assertThat(refreshed.groupId).isEqualTo("servers")
    assertThat(refreshed.status).isEqualTo(ProjectStatus.ATTENTION)
    assertThat(refreshed.language).isEqualTo("Pawn")
  }

  @Test
  fun `detects raster launcher icon when available`() {
    val icon = File(root, "app/src/main/res/mipmap-xxhdpi/ic_launcher.webp").apply {
      parentFile?.mkdirs()
      writeBytes(byteArrayOf(1, 2, 3))
    }

    val project = ProjectMetadataDetector.inspect(root)

    assertThat(project.iconPath).isEqualTo(icon.canonicalPath)
  }

  @Test
  fun `uses custom launcher name declared in manifest`() {
    File(root, "app/src/main/AndroidManifest.xml").apply {
      parentFile?.mkdirs()
      writeText("""<manifest><application android:icon="@mipmap/meu_icone" /></manifest>""")
    }
    val icon = File(root, "app/src/main/res/mipmap-hdpi/meu_icone.png").apply {
      parentFile?.mkdirs()
      writeBytes(byteArrayOf(1, 2, 3))
    }

    val project = ProjectMetadataDetector.inspect(root)

    assertThat(project.iconPath).isEqualTo(icon.canonicalPath)
  }

  @Test
  fun `ignores oversized metadata file`() {
    val buildFile = File(root, "app/build.gradle.kts").apply {
      parentFile?.mkdirs()
      writeText("android { defaultConfig { versionName = \"9.9.9\" } }")
    }
    RandomAccessFile(buildFile, "rw").use { it.setLength(1024L * 1024) }

    val project = ProjectMetadataDetector.inspect(root)

    assertThat(project.version).isEqualTo("Não informada")
  }
}
