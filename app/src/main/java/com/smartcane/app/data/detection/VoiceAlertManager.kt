package com.smartcane.app.data.detection

import android.os.SystemClock
import com.akillibaston.domain.nav.NavPriority
import com.smartcane.app.data.navigation.NavigationVoiceManager
import com.smartcane.app.domain.model.ObjectDetection
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface VoiceAlertStatus {
    data object Initializing : VoiceAlertStatus
    data object Ready : VoiceAlertStatus
    data class Unavailable(val reason: String) : VoiceAlertStatus
}

interface VoiceAlertManager : AutoCloseable {
    val status: StateFlow<VoiceAlertStatus>
    val enabled: StateFlow<Boolean>
    fun setEnabled(enabled: Boolean)
    fun onDetections(detections: List<ObjectDetection>)
    override fun close()
}

@Singleton
class TextToSpeechVoiceAlertManager @Inject constructor(
    private val audio: NavigationVoiceManager,
) : VoiceAlertManager {
    private val policy = VerifiedDetectionCaptionPolicy(cooldownMillis = SAME_OBJECT_MILLIS)
    private var lastCaptionAt = -QUIET_MILLIS
    private val mutableEnabled = MutableStateFlow(true)
    private var previousClasses = emptySet<Int>()
    override val status = audio.status
    override val enabled = mutableEnabled.asStateFlow()

    override fun setEnabled(enabled: Boolean) {
        mutableEnabled.value = enabled
        audio.setCameraVoice(enabled)
    }

    override fun onDetections(detections: List<ObjectDetection>) {
        // Tek karelik yanlış tespitler okunmasın: sınıf art arda iki karede görülmeli.
        val confirmed = detections.filter { it.classId in previousClasses }
        previousClasses = detections.mapTo(mutableSetOf()) { it.classId }
        // Kullanıcının istediği yanıt yarıda kesilmez; nesne, yanıt bitince yeni kareden duyurulur.
        if (audio.arbiter.activeAlert()?.priority == NavPriority.P5_SCREEN) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastCaptionAt < QUIET_MILLIS || now < audio.cameraQuietUntilMillis) return
        policy.captionFor(confirmed, now)?.let {
            lastCaptionAt = now
            audio.submit(it)
        }
    }

    override fun close() {
        policy.reset()
        previousClasses = emptySet()
        audio.cancel(NavPriority.P2_CAMERA_OBJECT)
    }

    private companion object {
        /** Aynı tür nesne, yeri değişse bile bu süre dolmadan yinelenmez. */
        const val SAME_OBJECT_MILLIS = 20_000L
        /** Duyurular arasında mikrofonun sesli komut dinleyebileceği boşluk. */
        const val QUIET_MILLIS = 10_000L
    }
}

