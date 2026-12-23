package com.example.sunflix.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** 😴 Einschlaf-Timer: gilt über Folgen hinweg, bis der Player verlassen wird. */
object SleepTimer {
    val MINUTES = listOf(15, 30, 45, 60, 90)

    /** Zeitpunkt (ms), an dem pausiert wird – null = aus */
    var deadline by mutableStateOf<Long?>(null)
        private set

    /** Nach dem laufenden Titel aufhören (keine nächste Folge) */
    var atEnd by mutableStateOf(false)
        private set

    /** „Schaust du noch?“ ist eingeblendet */
    var prompt by mutableStateOf(false)
        private set

    /** Der Player gibt gerade an den nächsten Titel/Player ab – Timer behalten */
    private var handover = false

    val active: Boolean get() = deadline != null || atEnd

    fun start(minutes: Int, now: Long = System.currentTimeMillis()) {
        cancel()
        deadline = now + minutes * 60_000L
    }

    fun stopAtEnd() { cancel(); atEnd = true }

    fun cancel() { deadline = null; atEnd = false; prompt = false; handover = false }

    /** Restminuten, aufgerundet */
    fun minutesLeft(now: Long = System.currentTimeMillis()): Int? =
        deadline?.let { ((it - now).coerceAtLeast(0) + 59_999L).div(60_000L).toInt() }

    /** Jede Sekunde aufrufen; true genau einmal, wenn die Zeit um ist. */
    fun expired(now: Long = System.currentTimeMillis()): Boolean {
        val d = deadline ?: return false
        if (now < d) return false
        deadline = null
        prompt = true
        return true
    }

    fun handOver() { handover = true }

    /** Player geschlossen: Timer nur behalten, wenn direkt weitergespielt wird. */
    fun playerClosed() { if (handover) handover = false else cancel() }
}
