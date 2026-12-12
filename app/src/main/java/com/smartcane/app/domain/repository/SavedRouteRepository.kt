package com.smartcane.app.domain.repository

import com.smartcane.app.domain.model.SavedRoute

interface SavedRouteRepository {
    suspend fun getAll(): List<SavedRoute>
    suspend fun save(route: SavedRoute)
    suspend fun delete(id: String)
}
