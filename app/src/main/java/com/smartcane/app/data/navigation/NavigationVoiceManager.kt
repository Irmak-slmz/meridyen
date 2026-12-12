package com.smartcane.app.data.navigation

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.accessibility.AccessibilityManager
import com.akillibaston.domain.nav.Clock
import com.akillibaston.domain.nav.FeedbackArbiter
import com.akillibaston.domain.nav.NavPriority
import com.akillibaston.domain.nav.PrioritizedAlert
import com.akillibaston.domain.nav.SpokenMessage
import com.akillibaston.domain.nav.spokenLabelTr
import com.smartcane.app.data.caption.Caption
import com.smartcane.app.data.caption.CaptionPreferences
import com.smartcane.app.data.caption.CaptionSpeech
import com.smartcane.app.data.caption.CaptionSpeed
import com.smartcane.app.data.caption.GlobalCaptionManager
import com.smartcane.app.data.caption.shouldSpeak
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

@Singleton
class NavigationVoiceManager @Inject constructor(
    @ApplicationContext private val context: Context,
    val captions: GlobalCaptionManager,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val speechAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(speechAttributes)
        .setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener({ change ->
            if (change < 0 && hasAudioFocus) {
                val id = utteranceId
                engine?.stop()
                id?.let(::finished)
            }
        }, handler)
        .build()
    private var hasAudioFocus = false
    private var foreground = false
    private var userSpeaking = false
    var onPlayback: ((Boolean) -> Unit)? = null
    var onAccessibleAnnouncement: ((Long) -> Unit)? = null
    val clock = object : Clock { override fun nowNs(): Long = SystemClock.elapsedRealtimeNanos() }
    val arbiter = FeedbackArbiter(clock)
    private val settings = context.getSharedPreferences("caption-settings", Context.MODE_PRIVATE)
    private val accessibility = context.getSystemService(AccessibilityManager::class.java)
    private val speech = CaptionSpeech()
    val status = speech.status
    private var sequence = 0L
    private var utteranceId: String? = null
    private var speaking: PrioritizedAlert? = null
    private var holdingUrgentCaption = false
    private var engine: TextToSpeech? = null
    private var generation = 0
    private var cameraVoice = true
    private var mapVoice = true
    /** Kullanıcı okunan listeden seçim yaparken nesne duyurusu mikrofonu kapatmasın. */
    @Volatile var cameraQuietUntilMillis = 0L
        private set

    init {
        captions.preferences(CaptionPreferences(
            visible = settings.getBoolean("visible", true),
            automatic = settings.getBoolean("automatic", true),
            speed = CaptionSpeed.entries.firstOrNull { it.name == settings.getString("speed", null) }
                ?: CaptionSpeed.SYSTEM,
            detailed = settings.getBoolean("detailed", false),
        ))
        captions.touchExploration(accessibility?.isTouchExplorationEnabled == true)
        accessibility?.addTouchExplorationStateChangeListener { enabled ->
            runOnMain {
                captions.touchExploration(enabled)
                stopIfMuted()
            }
        }
        runOnMain(::initialize)
    }

    private fun initialize() {
        val attempt = ++generation
        speech.initializing()
        engine = runCatching {
            TextToSpeech(context) { result ->
                handler.post {
                    if (attempt != generation) return@post
                    speech.initialize configureEngine@{
                        val tts = engine ?: return@configureEngine false
                        result == TextToSpeech.SUCCESS && configure(tts)
                    }
                }
            }
        }.getOrElse {
            speech.initialize { false }
            null
        }
    }

    private fun configure(tts: TextToSpeech): Boolean {
        val turkish = Locale.forLanguageTag("tr-TR")
        val preferred = tts.voice?.takeIf { it.locale.language == "tr" && "notInstalled" !in it.features.orEmpty() }
        if (preferred == null) {
            val voices = tts.voices.orEmpty().filter { it.locale.language == "tr" && "notInstalled" !in it.features.orEmpty() }
            val installedOffline = voices.filterNot { it.isNetworkConnectionRequired }
                .sortedByDescending { it.locale == turkish }
            val selected = (installedOffline + voices).distinct().any { tts.setVoice(it) == TextToSpeech.SUCCESS }
            if (!selected && tts.setLanguage(turkish) < TextToSpeech.LANG_AVAILABLE) return false
        }
        tts.setAudioAttributes(speechAttributes)
        captions.state.value.preferences.speed.multiplier?.let { tts.setSpeechRate(it) }
        return tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) = Unit
            override fun onDone(id: String) { handler.post { finished(id) } }
            @Deprecated("Android API callback")
            override fun onError(id: String) { handler.post { finished(id) } }
            override fun onError(id: String, errorCode: Int) { handler.post { finished(id) } }
            override fun onStop(id: String, interrupted: Boolean) { handler.post { finished(id) } }
        }) == TextToSpeech.SUCCESS
    }

    fun updatePreferences(update: (CaptionPreferences) -> CaptionPreferences) = runOnMain {
        val previous = captions.state.value.preferences
        val value = update(previous)
        if (value == previous) return@runOnMain
        captions.preferences(value)
        settings.edit().putBoolean("visible", value.visible).putBoolean("automatic", value.automatic)
            .putString("speed", value.speed.name).putBoolean("detailed", value.detailed).apply()
        if (previous.speed != value.speed) {
            val previousId = utteranceId
            val override = value.speed.multiplier
            if (override != null) engine?.setSpeechRate(override)
            else {
                engine?.shutdown()
                initialize()
                if (!holdingUrgentCaption) previousId?.let(::finished)
            }
        } else stopIfMuted()
    }

    fun setForeground(active: Boolean) = runOnMain {
        foreground = active
        if (!active) apply(arbiter.cancel(*NavPriority.entries.toTypedArray()))
    }

    fun setUserSpeaking(active: Boolean) = runOnMain { userSpeaking = active }

    private fun beginPlayback(): Boolean {
        if (!hasAudioFocus) {
            hasAudioFocus = audioManager?.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
        if (hasAudioFocus) onPlayback?.invoke(true)
        return hasAudioFocus
    }

    private fun endPlayback() {
        if (!hasAudioFocus) return
        hasAudioFocus = false
        audioManager?.abandonAudioFocusRequest(focus)
        onPlayback?.invoke(false)
    }

    fun setCameraVoice(enabled: Boolean) = runOnMain {
        cameraVoice = enabled
        stopIfMuted()
    }

    /** [text] okunup yanıtlanana kadar kamera duyurularını bekletir; engel uyarıları etkilenmez. */
    fun awaitAnswer(text: String) {
        cameraQuietUntilMillis = SystemClock.elapsedRealtime() + text.length * 80L + 12_000L
    }

    fun setMapVoice(enabled: Boolean) = runOnMain {
        mapVoice = enabled
        stopIfMuted()
    }

    fun say(text: String, priority: NavPriority = NavPriority.P3_NAVIGATION) = submit(Caption(text, priority = priority))

    fun submit(caption: Caption) = runOnMain { enqueue(caption, manual = false) }

    fun replay() = runOnMain {
        val caption = captions.state.value.current ?: return@runOnMain
        if ((arbiter.activeAlert()?.priority?.rank ?: Int.MAX_VALUE) <= NavPriority.P1_NEAR_OBSTACLE.rank) return@runOnMain
        enqueue(caption.copy(priority = NavPriority.P5_SCREEN), manual = true)
    }

    private fun enqueue(caption: Caption, manual: Boolean) {
        if (caption.shortText.isBlank()) return
        val active = arbiter.activeAlert()?.message as? SpokenMessage.System
        if (active?.text == caption.shortText && active.manual == manual) return
        val alert = PrioritizedAlert(
            "voice-${++sequence}", caption.priority,
            SpokenMessage.System("speech", caption.shortText, caption.detailedText, caption.automatic, manual),
            clock.nowNs(), caption.priority.defaultTtlMs,
        )
        apply(arbiter.submit(alert))
    }

    fun deliver(actions: List<FeedbackArbiter.ArbiterAction>) = runOnMain { actions.forEach(::apply) }

    fun cancel(vararg priorities: NavPriority) = runOnMain { apply(arbiter.cancel(*priorities)) }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == handler.looper) block() else handler.post { block() }
    }

    private fun sourceEnabled(priority: NavPriority) = when (priority) {
        NavPriority.P2_CAMERA_OBJECT -> cameraVoice
        NavPriority.P3_NAVIGATION, NavPriority.P4_ASSISTANT_POI -> mapVoice
        else -> true
    }

    private fun apply(action: FeedbackArbiter.ArbiterAction) {
        when (action) {
            FeedbackArbiter.ArbiterAction.Idle -> Unit
            FeedbackArbiter.ArbiterAction.StopAllAudio -> stopEngine()
            is FeedbackArbiter.ArbiterAction.SpeakNow -> {
                val alert = action.alert
                if (arbiter.activeAlert()?.id != alert.id) return
                val caption = alert.toCaption()
                val manual = (alert.message as? SpokenMessage.System)?.manual == true
                if (!manual) captions.publish(caption)
                val state = captions.state.value
                val text = caption.text(state.preferences.detailed)
                val id = "meridyen-${++sequence}"
                val played = foreground && (!userSpeaking || caption.urgent) &&
                    state.shouldSpeak(caption, manual, sourceEnabled(alert.priority)) && speech.submit {
                    beginPlayback() && engine?.speak(if (action.isResume) "Devam ediyorum. $text" else text,
                        TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.SUCCESS
                }
                if (played) {
                    utteranceId = id
                    speaking = alert
                    holdingUrgentCaption = false
                } else {
                    stopEngine()
                    if (foreground && !manual && state.preferences.visible && state.touchExploration) {
                        pauseForAccessibility(text)
                    }
                    if (caption.urgent && state.preferences.visible) {
                        utteranceId = id
                        speaking = alert
                        holdingUrgentCaption = true
                        handler.postDelayed({ finished(id) }, URGENT_CAPTION_HOLD_MILLIS)
                    } else if (arbiter.activeAlert()?.id == alert.id) {
                        apply(arbiter.onFinishedSpeaking())
                    }
                }
            }
        }
    }

    private fun pauseForAccessibility(text: String) {
        onAccessibleAnnouncement?.invoke((text.length * 65L).coerceIn(1_000L, 15_000L))
    }

    private fun stopIfMuted() {
        if (holdingUrgentCaption) return
        val alert = speaking ?: return
        val manual = (alert.message as? SpokenMessage.System)?.manual == true
        if (captions.state.value.shouldSpeak(alert.toCaption(), manual, sourceEnabled(alert.priority))) return
        val id = utteranceId ?: return
        val state = captions.state.value
        if (state.touchExploration && state.preferences.visible) {
            pauseForAccessibility(alert.toCaption().text(state.preferences.detailed))
        }
        engine?.stop()
        finished(id)
    }

    private fun stopEngine() {
        if (hasAudioFocus) engine?.stop()
        endPlayback()
        utteranceId = null
        speaking = null
        holdingUrgentCaption = false
    }

    private fun finished(id: String) {
        if (utteranceId != id) return
        val stillActive = speaking?.id == arbiter.activeAlert()?.id
        utteranceId = null
        speaking = null
        holdingUrgentCaption = false
        endPlayback()
        if (stillActive) apply(arbiter.onFinishedSpeaking())
    }

    private companion object {
        const val URGENT_CAPTION_HOLD_MILLIS = 3_000L
    }
}

private fun PrioritizedAlert.toCaption(): Caption = when (val item = message) {
    is SpokenMessage.System -> Caption(item.text, item.detailedText, priority, item.automatic)
    is SpokenMessage.NavigationInstruction -> Caption(item.text, priority = priority)
    is SpokenMessage.PoiNarration -> Caption(item.text, item.expandedText, priority)
    is SpokenMessage.MetricDistance -> Caption(
        "${item.direction.spokenLabelTr()} yaklaşık ${item.meters.roundToInt()} metre uzaklıkta ${item.label ?: "engel"} var.",
        priority = priority,
    )
    is SpokenMessage.ApproxDistance -> Caption(
        "${item.direction.spokenLabelTr()} ${item.minM.roundToInt()} ile ${item.maxM.roundToInt()} metre arasında ${item.label} var.",
        priority = priority,
    )
    is SpokenMessage.Approaching -> Caption("${item.direction.spokenLabelTr()} ${item.label} yaklaşıyor.", priority = priority)
}
