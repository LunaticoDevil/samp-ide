/*
 * This file is part of AndroidIDE.
 *
 * AndroidIDE is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.itsaky.androidide.projecthub.data

import com.itsaky.androidide.projecthub.model.ProjectHubCatalog

interface ProjectHubRepository {
  suspend fun load(): ProjectHubCatalog

  suspend fun save(catalog: ProjectHubCatalog)
}
