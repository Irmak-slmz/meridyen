package com.smartcane.app.domain.usecase

import com.smartcane.app.domain.model.AppStatus
import com.smartcane.app.domain.model.ModuleState
import com.smartcane.app.domain.model.WalkSessionState
import com.smartcane.app.domain.repository.SystemStatusRepository
import com.smartcane.app.domain.repository.WalkSessionRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

class ObserveAppStatusUseCase @Inject constructor(
    private val system: SystemStatusRepository,
    private val walk: WalkSessionRepository,
) {
    operator fun invoke(): Flow<AppStatus> = combine(
        system.caneState,
        system.cameraState,
        system.aiState,
        system.gpsState,
        combine(system.speechState, walk.state) { s, w -> s to w },
    ) { cane, camera, ai, gps, (speech, walkState) ->
        AppStatus(cane, camera, ai, gps, speech, walkState)
    }
}

class StartWalkSessionUseCase @Inject constructor(private val walk: WalkSessionRepository) {
    suspend operator fun invoke(): Result<Unit> =
        if (walk.state.value is WalkSessionState.Active) Result.success(Unit) else walk.start()
}

class StopWalkSessionUseCase @Inject constructor(private val walk: WalkSessionRepository) {
    suspend operator fun invoke(): Result<Unit> =
        if (walk.state.value is WalkSessionState.Idle) Result.success(Unit) else walk.stop()
}

/** Bir modülün doğrulanmış biçimde çalıştığını gösterir. */
fun ModuleState.isOperational(): Boolean = this is ModuleState.Active
