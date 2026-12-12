package com.akillibaston.domain.nav

/**
 * Deterministic Feedback Arbiter matching PDF Section 9 priority hierarchy:
 * - P0 (ESP32 Critical): flushes all TTS queues, suspends P4
 * - P1..P3: interrupts lower priorities; stale P3 nav instructions are discarded
 * - P4 (POI / Assistant): paused on P0/P1 interruption and resumed with "Devam ediyorum."
 */
class FeedbackArbiter(private val clock: Clock) {
    private val queue = mutableListOf<PrioritizedAlert>()
    private var currentSpeaking: PrioritizedAlert? = null
    private var pausedP4: PrioritizedAlert? = null

    sealed interface ArbiterAction {
        data class SpeakNow(val alert: PrioritizedAlert, val isResume: Boolean = false) : ArbiterAction
        data object StopAllAudio : ArbiterAction
        data object Idle : ArbiterAction
    }

    @Synchronized
    fun submit(alert: PrioritizedAlert): ArbiterAction {
        val nowNs = clock.nowNs()
        pruneExpired(nowNs)

        if (alert.priority == NavPriority.P0_ESP32_CRITICAL) {
            if (currentSpeaking?.priority == NavPriority.P4_ASSISTANT_POI) {
                pausedP4 = currentSpeaking
            }
            currentSpeaking = alert
            queue.removeAll { it.priority != NavPriority.P4_ASSISTANT_POI }
            return ArbiterAction.SpeakNow(alert)
        }

        val active = currentSpeaking
        if (active != null && alert.priority.rank < active.priority.rank) {
            if (active.priority == NavPriority.P4_ASSISTANT_POI) {
                pausedP4 = active
            }
            // Interrupted P3 navigation becomes stale and is discarded (PDF Section 9)
            currentSpeaking = alert
            return ArbiterAction.SpeakNow(alert)
        }

        if (active == null) {
            currentSpeaking = alert
            return ArbiterAction.SpeakNow(alert)
        }

        // Rapidly changing sources keep only the latest pending message.
        if (alert.priority == NavPriority.P3_NAVIGATION ||
            alert.priority == NavPriority.P2_CAMERA_OBJECT ||
            alert.priority == NavPriority.P5_SCREEN
        ) {
            queue.removeAll { it.priority == alert.priority }
        }
        queue.add(alert)
        queue.sortBy { it.priority.rank }
        return ArbiterAction.Idle
    }

    @Synchronized
    fun onFinishedSpeaking(): ArbiterAction {
        currentSpeaking = null
        val nowNs = clock.nowNs()
        pruneExpired(nowNs)

        if (queue.isNotEmpty()) {
            val next = queue.removeAt(0)
            currentSpeaking = next
            return ArbiterAction.SpeakNow(next)
        }

        val resume = pausedP4
        if (resume != null && !isExpired(resume, nowNs)) {
            pausedP4 = null
            currentSpeaking = resume
            return ArbiterAction.SpeakNow(resume, isResume = true)
        }
        pausedP4 = null
        return ArbiterAction.Idle
    }

    @Synchronized
    fun activeAlert(): PrioritizedAlert? = currentSpeaking

    @Synchronized
    fun cancel(vararg priorities: NavPriority): ArbiterAction {
        queue.removeAll { it.priority in priorities }
        if (pausedP4?.priority in priorities) pausedP4 = null
        if (currentSpeaking?.priority !in priorities) return ArbiterAction.Idle
        val next = onFinishedSpeaking()
        return if (next == ArbiterAction.Idle) ArbiterAction.StopAllAudio else next
    }

    private fun isExpired(a: PrioritizedAlert, nowNs: Long): Boolean {
        if (a.ttlMs <= 0L) return false
        return (nowNs - a.createdNs) > a.ttlMs * 1_000_000L
    }

    private fun pruneExpired(nowNs: Long) {
        queue.removeAll { isExpired(it, nowNs) }
        val paused = pausedP4
        if (paused != null && isExpired(paused, nowNs)) {
            pausedP4 = null
        }
    }
}

