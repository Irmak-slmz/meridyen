package com.smartcane.app.domain.repository

import com.smartcane.app.domain.model.ModuleState
import com.smartcane.app.domain.model.WalkSessionState
import kotlinx.coroutines.flow.StateFlow

/** Donanım/servis modüllerinin durumlarını yayınlar. */
interface SystemStatusRepository {
    val caneState: StateFlow<ModuleState>
    val cameraState: StateFlow<ModuleState>
    val aiState: StateFlow<ModuleState>
    val gpsState: StateFlow<ModuleState>
    val speechState: StateFlow<ModuleState>
}

/** Yürüyüş oturumu yaşam döngüsü. */
interface WalkSessionRepository {
    val state: StateFlow<WalkSessionState>
    suspend fun start(): Result<Unit>
    suspend fun stop(): Result<Unit>
}
