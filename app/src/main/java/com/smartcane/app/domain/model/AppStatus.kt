package com.smartcane.app.domain.model

/** Uygulamanın tüm modüllerinin anlık durum özeti. */
data class AppStatus(
    val caneConnectionState: ModuleState,
    val cameraState: ModuleState,
    val aiState: ModuleState,
    val gpsState: ModuleState,
    val speechState: ModuleState,
    val walkSessionState: WalkSessionState,
)

/** Aktif yürüyüş oturumu durumu. */
sealed interface WalkSessionState {
    data object Idle : WalkSessionState

    /**
     * @param isPrototype true ise oturum hiçbir donanıma/algılamaya bağlı değildir
     * ve kullanıcıya bu açıkça bildirilmelidir.
     */
    data class Active(val session: WalkSession, val isPrototype: Boolean) : WalkSessionState
}

enum class SessionStatus { ACTIVE, COMPLETED, ABORTED }

data class WalkSession(
    val sessionId: String,
    val startTime: Long,
    val endTime: Long? = null,
    val sessionStatus: SessionStatus,
) {
    /** Bitmiş oturumlar için süre (ms); aktif oturumda [now] ile hesaplanır. */
    fun durationMillis(now: Long): Long = ((endTime ?: now) - startTime).coerceAtLeast(0L)
}
