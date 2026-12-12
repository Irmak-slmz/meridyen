package com.smartcane.app.data.caption

import com.smartcane.app.data.detection.VoiceAlertStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class CaptionSpeech {
    private val mutableStatus = MutableStateFlow<VoiceAlertStatus>(VoiceAlertStatus.Initializing)
    val status = mutableStatus.asStateFlow()

    fun initialize(configureEngine: () -> Boolean) {
        mutableStatus.value = if (runCatching(configureEngine).getOrDefault(false)) VoiceAlertStatus.Ready
        else VoiceAlertStatus.Unavailable("Türkçe Android seslendirmesi başlatılamadı.")
    }

    fun submit(speak: () -> Boolean): Boolean {
        if (status.value != VoiceAlertStatus.Ready) return false
        return runCatching(speak).getOrDefault(false)
    }

    fun initializing() {
        mutableStatus.value = VoiceAlertStatus.Initializing
    }
}
