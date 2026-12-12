package com.smartcane.app.data.speech

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class ForegroundSpeechRecognizer(
    private val context: Context,
    private val onBeginning: () -> Unit,
    private val onEnd: () -> Unit,
    private val onText: (List<String>) -> Unit,
) : AutoCloseable {
    private val handler = Handler(Looper.getMainLooper())
    private val policy = ListeningPolicy()
    private val mutable = MutableStateFlow("Mikrofon beklemede.")
    val state = mutable.asStateFlow()
    private var recognizer: SpeechRecognizer? = null
    private var onlineAllowed = false
    private var localUnavailable = false
    private var localVerified = false
    private var generation = 0
    private var lastHeard = ""
    private var accessibilityQuiet = false
    private val restart = Runnable(::start)
    private val accessibilityFinished = Runnable {
        accessibilityQuiet = false
        schedule(500)
    }
    private var watchdog: Runnable? = null

    fun foreground(active: Boolean, permitted: Boolean) {
        if (active && !policy.foreground) localUnavailable = false
        policy.foreground = active
        policy.permitted = permitted
        if (!active || !permitted) {
            stop()
            mutable.value = if (active) "Mikrofon izni gerekli." else "Mikrofon beklemede."
        } else schedule(0)
    }

    fun allowOnline(allowed: Boolean) {
        if (onlineAllowed == allowed) return
        onlineAllowed = allowed
        stop()
        schedule(0)
    }

    fun playing(active: Boolean) {
        policy.playing = active
        if (active) {
            stop()
            if (policy.foreground && policy.permitted) mutable.value = "Yanıt veriliyor · Mikrofon beklemede."
        } else schedule(650)
    }

    fun accessibilityAnnouncement(durationMillis: Long) {
        if (!policy.foreground || !policy.permitted) return
        accessibilityQuiet = true
        stop()
        mutable.value = "Altyazı duyuruluyor · Mikrofon beklemede."
        handler.removeCallbacks(accessibilityFinished)
        handler.postDelayed(accessibilityFinished, durationMillis)
    }

    fun handlingCommand(active: Boolean) {
        policy.occupied = active
        if (active) stop() else schedule(500)
    }

    private fun schedule(delay: Long) {
        handler.removeCallbacks(restart)
        if (policy.canListen && !accessibilityQuiet && recognizer == null) handler.postDelayed(restart, delay)
    }

    private fun start() {
        if (!policy.canListen || accessibilityQuiet || recognizer != null) return
        val local = !localUnavailable && Build.VERSION.SDK_INT >= 31 &&
            runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)
        val online = !local && onlineAllowed &&
            runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)
        if (!local && !online) {
            mutable.value = if (onlineAllowed) "Türkçe tanıma servisi kullanılamıyor."
            else "Cihazda çevrimdışı Türkçe tanıma kullanılamıyor. Çevrimiçi tanıma internet ve Ayarlar’dan izin gerektirir."
            return
        }
        val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, local)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
        val token = ++generation
        val speech = runCatching {
            if (local && Build.VERSION.SDK_INT >= 31) SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            else SpeechRecognizer.createSpeechRecognizer(context)
        }.getOrElse {
            if (local) {
                localUnavailable = true
                schedule(0)
            } else retry(true)
            return
        }
        recognizer = speech
        mutable.value = if (local) "Türkçe mikrofon hazırlanıyor." else "Çevrimiçi Türkçe tanıma · İnternet gerekli."
        speech.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (token == generation) mutable.value = when {
                    !local -> "Mikrofon dinliyor · Türkçe · Çevrimiçi servis."
                    localVerified -> "Mikrofon dinliyor · Türkçe · Cihaz üzerinde."
                    else -> "Mikrofon dinliyor · Türkçe cihaz üzerinde deneniyor."
                } + lastHeard
            }
            override fun onBeginningOfSpeech() { if (token == generation) onBeginning() }
            override fun onEndOfSpeech() { if (token == generation) mutable.value = "Komut tanınıyor." }
            override fun onResults(results: Bundle?) {
                if (token != generation) return
                val texts = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty().filter(String::isNotBlank)
                // Yanlış anlaşılan komut fark edilsin; metin yalnızca ekranda tutulur, kaydedilmez.
                lastHeard = texts.firstOrNull()?.let { " Son duyulan: “$it”" } ?: " Son söz anlaşılamadı."
                if (local && texts.isNotEmpty()) localVerified = true
                stop()
                policy.retryDelay(false)
                if (texts.isNotEmpty()) onText(texts)
                schedule(750)
            }
            override fun onError(error: Int) {
                if (token != generation) return
                stop()
                when {
                    error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                        foreground(policy.foreground, permitted = false)
                    local && (error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                        error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ||
                        error == SpeechRecognizer.ERROR_CLIENT || error == SpeechRecognizer.ERROR_SERVER_DISCONNECTED) -> {
                        localUnavailable = true
                        schedule(0)
                    }
                    error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                        error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                        mutable.value = "Tanıma servisi Türkçeyi kullanamıyor."
                    else -> retry(error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                }
            }
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onPartialResults(partialResults: Bundle?) = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })
        val timeout = Runnable {
            if (token == generation) {
                stop()
                retry(true)
            }
        }
        watchdog = timeout
        handler.postDelayed(timeout, 25_000)
        // checkRecognitionSupport kullanılmaz: Android 13'te servis o sırada koparsa çerçeve uygulamayı
        // çökertir. Türkçe yoksa onError bunu zaten ERROR_LANGUAGE_* ile bildirir.
        if (runCatching { speech.startListening(request) }.isFailure) {
            stop()
            retry(true)
        }
    }

    private fun retry(backoff: Boolean) {
        if (backoff) mutable.value = "Tanıma kesildi. Mikrofon yeniden deneyecek."
        else mutable.value = "Mikrofon bir sonraki oturumu bekliyor."
        schedule(policy.retryDelay(backoff))
    }

    private fun stop() {
        handler.removeCallbacks(restart)
        watchdog?.let(handler::removeCallbacks)
        watchdog = null
        generation++
        recognizer?.let {
            runCatching { it.cancel() }
            runCatching { it.destroy() }
            onEnd()
        }
        recognizer = null
    }

    override fun close() {
        policy.foreground = false
        stop()
        handler.removeCallbacksAndMessages(null)
    }
}
