package com.smartcane.app.data.caption

import com.akillibaston.domain.nav.NavPriority
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class CaptionSpeed(val multiplier: Float?) {
    SYSTEM(null), SLOW(0.8f), NORMAL(1f), FAST(1.2f)
}

data class CaptionPreferences(
    val visible: Boolean = true,
    val automatic: Boolean = true,
    val speed: CaptionSpeed = CaptionSpeed.SYSTEM,
    val detailed: Boolean = false,
)

data class Caption(
    val shortText: String,
    val detailedText: String = shortText,
    val priority: NavPriority = NavPriority.P5_SCREEN,
    val automatic: Boolean = true,
) {
    val urgent: Boolean get() = priority.rank <= NavPriority.P1_NEAR_OBSTACLE.rank

    fun text(detailed: Boolean): String = if (detailed) detailedText else shortText
}

data class CaptionState(
    val description: Caption? = null,
    val screenText: String = "",
    val preferences: CaptionPreferences = CaptionPreferences(),
    val touchExploration: Boolean = false,
) {
    val current: Caption? get() = description ?: screenText.takeIf(String::isNotBlank)
        ?.let { Caption(it, automatic = false) }
}

@Singleton
class GlobalCaptionManager @Inject constructor() {
    private val mutable = MutableStateFlow(CaptionState())
    val state = mutable.asStateFlow()

    fun showScreen(text: String) = mutable.update { it.copy(screenText = text) }

    fun publish(caption: Caption) = mutable.update { it.copy(description = caption) }

    internal fun preferences(value: CaptionPreferences) = mutable.update { it.copy(preferences = value) }

    internal fun touchExploration(enabled: Boolean) = mutable.update { it.copy(touchExploration = enabled) }
}

internal fun CaptionState.shouldSpeak(caption: Caption, manual: Boolean, sourceEnabled: Boolean): Boolean =
    manual || (caption.automatic && sourceEnabled && preferences.automatic &&
        !(touchExploration && preferences.visible))
