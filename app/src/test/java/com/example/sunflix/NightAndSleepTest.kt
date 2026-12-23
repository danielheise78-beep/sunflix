package com.example.sunflix

import com.example.sunflix.data.SleepTimer
import com.example.sunflix.player.NightCompressor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin

class NightAndSleepTest {
    @After fun reset() = SleepTimer.cancel()

    /** Pegel (Spitze, dBFS) eines Tons nach dem Einschwingen */
    private fun levelAfter(inputDb: Double, channels: Int = 2, channel: Int = 0): Double {
        val c = NightCompressor(48_000, channels)
        val amp = 32767 * Math.pow(10.0, inputDb / 20)
        val s = ShortArray(48_000 * channels)
        for (i in 0 until 48_000) s[i * channels + channel] = (amp * sin(2 * PI * 440 * i / 48_000)).toInt().toShort()
        c.process(s, s.size)
        val peak = (24_000 until 48_000).maxOf { abs(s[it * channels + channel].toInt()) }
        return 20 * log10(peak / 32767.0)
    }

    @Test fun quietGetsLouderAndLoudGetsQuieter() {
        assertEquals(-30.0, levelAfter(-40.0), 0.7)
        assertEquals(-10.0, levelAfter(0.0), 0.7)
    }

    @Test fun centerIsRaisedAndBassLowered() {
        assertTrue(levelAfter(-40.0, 6, 2) > levelAfter(-40.0, 6, 0) + 2)
        assertTrue(levelAfter(-40.0, 6, 3) < levelAfter(-40.0, 6, 0) - 5)
    }

    @Test fun suddenExplosionNeverClips() {
        val c = NightCompressor(48_000, 1)
        val s = ShortArray(9_600) { i -> if (i < 4_800) (if (i % 2 == 0) 100 else -100) else (if (i % 2 == 0) 32767 else -32768) }
        c.process(s, s.size)
        assertTrue(s.maxOf { abs(it.toInt()) } <= 29_200)
    }

    @Test fun timerExpiresExactlyOnce() {
        SleepTimer.start(30, now = 0)
        assertEquals(30, SleepTimer.minutesLeft(1))
        assertFalse(SleepTimer.expired(29 * 60_000L))
        assertTrue(SleepTimer.expired(30 * 60_000L))
        assertTrue(SleepTimer.prompt)
        assertFalse(SleepTimer.expired(31 * 60_000L))
    }

    @Test fun timerSurvivesNextEpisodeButNotLeavingThePlayer() {
        SleepTimer.start(30, now = 0)
        SleepTimer.handOver(); SleepTimer.playerClosed()
        assertEquals(30, SleepTimer.minutesLeft(0))
        SleepTimer.playerClosed()
        assertNull(SleepTimer.minutesLeft(0))
    }
}
