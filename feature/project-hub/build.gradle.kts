/*
 * This file is part of AndroidIDE.
 *
 * AndroidIDE is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

import com.itsaky.androidide.build.config.BuildConfig

plugins {
  id("com.android.library")
  id("kotlin-android")
}

android {
  namespace = "${BuildConfig.packageName}.projecthub"
}

dependencies {
  implementation(libs.androidx.constraintlayout)
  implementation(libs.androidx.coordinatorlayout)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.fragment.ktx)
  implementation(libs.androidx.recyclerview)
  implementation(libs.common.glide)
  implementation(libs.common.kotlin.coroutines.android)
  implementation(libs.google.gson)
  implementation(libs.google.material)

  implementation(projects.core.common)
  implementation(projects.core.resources)
  implementation(projects.logging.logger)

  testImplementation(libs.tests.google.truth)
  testImplementation(libs.tests.junit)
}
