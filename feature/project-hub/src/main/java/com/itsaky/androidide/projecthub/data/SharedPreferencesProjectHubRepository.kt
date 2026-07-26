/*
 * This file is part of AndroidIDE.
 *
 * AndroidIDE is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.itsaky.androidide.projecthub.data

import android.content.Context
import com.google.gson.Gson
import com.itsaky.androidide.projecthub.model.ProjectHubCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

class SharedPreferencesProjectHubRepository(context: Context) : ProjectHubRepository {

  private val preferences = context.applicationContext.getSharedPreferences(
    PREFERENCES_NAME,
    Context.MODE_PRIVATE
  )
  private val gson = Gson()

  override suspend fun load(): ProjectHubCatalog = withContext(Dispatchers.IO) {
    val json = preferences.getString(KEY_CATALOG, null)
    if (json.isNullOrBlank()) {
      ProjectHubCatalog()
    } else {
      val catalog = gson.fromJson(json, ProjectHubCatalog::class.java) ?: ProjectHubCatalog()
      catalog.copy(managedItems = catalog.managedItems.orEmpty())
    }
  }

  override suspend fun save(catalog: ProjectHubCatalog) = withContext(Dispatchers.IO) {
    if (!preferences.edit().putString(KEY_CATALOG, gson.toJson(catalog)).commit()) {
      throw IOException("Unable to persist the project catalog")
    }
  }

  private companion object {
    const val PREFERENCES_NAME = "project_hub"
    const val KEY_CATALOG = "catalog"
  }
}
