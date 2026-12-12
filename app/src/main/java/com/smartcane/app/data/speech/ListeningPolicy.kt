package com.smartcane.app.data.speech

internal class ListeningPolicy {
    var foreground = false
    var permitted = false
    var playing = false
    var occupied = false
    val canListen get() = foreground && permitted && !playing && !occupied

    private var failures = 0

    fun retryDelay(backoff: Boolean): Long {
        if (!backoff) {
            failures = 0
            return 500L
        }
        return (1_000L shl failures.coerceAtMost(5)).also { failures++ }.coerceAtMost(30_000L)
    }
}
