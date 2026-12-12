package com.smartcane.app.data.repository

import com.smartcane.app.core.common.IdGenerator
import com.smartcane.app.core.common.TimeProvider
import com.smartcane.app.domain.model.SessionStatus
import com.smartcane.app.domain.model.WalkSession
import com.smartcane.app.domain.model.WalkSessionState
import com.smartcane.app.domain.repository.WalkSessionRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * PROTOTİP: Yalnızca bellek içi oturum durumu tutar.
 * Kamera, BLE, konum veya foreground service başlatmaz; yayınlanan durum her zaman
 * `isPrototype = true` taşır. Aşama 7'de WalkSessionService tabanlı uygulamayla değiştirilecektir.
 */
@Singleton
class PrototypeWalkSessionRepository @Inject constructor(
    private val time: TimeProvider,
    private val ids: IdGenerator,
) : WalkSessionRepository {

    private val mutex = Mutex()
    private val _state = MutableStateFlow<WalkSessionState>(WalkSessionState.Idle)
    override val state: StateFlow<WalkSessionState> = _state.asStateFlow()

    override suspend fun start(): Result<Unit> = mutex.withLock {
        if (_state.value is WalkSessionState.Active) return@withLock Result.success(Unit)
        val session = WalkSession(
            sessionId = ids.newId(),
            startTime = time.nowMillis(),
            sessionStatus = SessionStatus.ACTIVE,
        )
        _state.value = WalkSessionState.Active(session, isPrototype = true)
        Result.success(Unit)
    }

    override suspend fun stop(): Result<Unit> = mutex.withLock {
        _state.value = WalkSessionState.Idle
        Result.success(Unit)
    }
}
