package com.example.sunflix

import com.example.sunflix.data.AudioTrackInfo
import com.example.sunflix.data.Chapter
import com.example.sunflix.data.MediaSourceInfo
import com.example.sunflix.ui.OsdButton
import com.example.sunflix.ui.OsdKey
import com.example.sunflix.ui.OsdOption
import com.example.sunflix.ui.OsdPlayer
import com.example.sunflix.ui.OsdState
import com.example.sunflix.ui.audioFormatLabel
import com.example.sunflix.ui.subtitleDelayPanel
import com.example.sunflix.ui.vlcTrackLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Player-Steuerung: Bedienung mit der Fernbedienung, Spulen und Tonspur-Wechsel. */
class PlayerOsdTest {

    private class Fake(var converted: Boolean = false) : OsdPlayer {
        override var playing = true
        override var positionMs = 600_000L
        override var durationMs = 7_200_000L
        var audio = 0
        var rate = 1f
        override fun togglePause() { playing = !playing }
        override fun seekTo(ms: Long) { positionMs = ms }
        override fun audioOrdinal() = if (converted) -1 else audio
        override fun selectAudio(ordinal: Int): Boolean { if (converted) return false; audio = ordinal; return true }
        override fun ownAudioTracks() = listOf(OsdOption("Spur 1", selected = true) {})
        override fun subtitleTracks() = listOf(OsdOption("Aus", selected = true) {}, OsdOption("Deutsch") {})
        override fun speed() = rate
        override fun setSpeed(speed: Float) { rate = speed }
    }

    private fun track(o: Int, lang: String, title: String? = null, default: Boolean = false) =
        AudioTrackInfo(o + 1, o, lang, title, null, "eac3", 6, null, default)

    @Test
    fun remoteMovesThroughButtonsAndBackClosesStepByStep() {
        val s = OsdState(Fake())
        s.show()
        assertEquals(OsdButton.Play, s.focused)
        s.key(OsdKey.Right); assertEquals(OsdButton.Forward, s.focused)
        // Ohne Nachbarfolge und Kapitel gibt es diese Knöpfe nicht
        s.key(OsdKey.Right); assertEquals(OsdButton.Subtitles, s.focused)
        s.key(OsdKey.Ok)
        assertEquals("Untertitel", s.panel?.title)
        assertTrue(s.back()); assertNull(s.panel); assertTrue(s.visible)
        assertTrue(s.back()); assertFalse(s.visible)
        assertFalse(s.back())
    }

    @Test
    fun scrubbingJumpsOnlyOnceAndStaysInsideTheFilm() {
        val p = Fake(); val s = OsdState(p)
        s.scrub(true); s.scrub(true); s.scrub(false)
        assertEquals(600_000L, p.positionMs)
        assertEquals(650_000L, s.scrubMs)
        s.commitScrub()
        assertEquals(650_000L, p.positionMs); assertNull(s.scrubMs)
        p.positionMs = 5_000; s.scrub(false); s.commitScrub(); assertEquals(0L, p.positionMs)
        p.positionMs = 7_195_000; s.scrub(true); s.commitScrub(); assertEquals(7_199_000L, p.positionMs)
        // Live-TV hat keine Länge
        p.durationMs = 0; s.scrub(true); assertNull(s.scrubMs)
    }

    @Test
    fun audioListStartsWithGermanAndSwitchesAtOnce() {
        val p = Fake(); val s = OsdState(p)
        s.source = MediaSourceInfo("s", "mkv", audioTracks = listOf(track(0, "eng", default = true), track(1, "ger"), track(2, "eng", "Commentary")))
        var saved: AudioTrackInfo? = null; var restarted = false
        s.onAudioChosen = { saved = it }; s.onAudioRestart = { restarted = true }
        s.show(); s.press(OsdButton.Audio)
        assertEquals(listOf("Deutsch", "Englisch", "Englisch (Kommentar)"), s.options.map { it.label })
        assertEquals("Dolby Digital+ · 5.1", s.options[0].detail)
        assertEquals(1, s.panelIndex)               // steht auf der laufenden Spur
        s.key(OsdKey.Up); s.key(OsdKey.Ok)
        assertEquals(1, p.audio); assertEquals("ger", saved?.language); assertFalse(restarted); assertNull(s.panel)
    }

    @Test
    fun convertedStreamRestartsForAnotherTrack() {
        val s = OsdState(Fake(converted = true))
        s.source = MediaSourceInfo("s", "mkv", audioTracks = listOf(track(0, "ger", default = true), track(1, "eng")))
        s.expectedOrdinal = 0
        var restarted: String? = null
        s.onAudioRestart = { restarted = it.language }
        s.show(); s.press(OsdButton.Audio)
        assertTrue(s.options[0].selected)
        s.choose(1)
        assertEquals("eng", restarted)
    }

    @Test
    fun chaptersSpeedAndSubtitleDelay() {
        val p = Fake(); val s = OsdState(p)
        s.chapters = listOf(Chapter(0, "Anfang"), Chapter(500_000, "Mitte"), Chapter(900_000, "Ende"))
        s.show()
        assertTrue(OsdButton.ChapterList in s.buttons)
        s.press(OsdButton.ChapterList)
        assertEquals(1, s.panelIndex); s.choose(2); assertEquals(900_000L, p.positionMs)
        s.press(OsdButton.Speed); s.choose(OsdState.SPEEDS.indexOf(1.25f)); assertEquals(1.25f, p.rate)
        assertEquals("1,25×", OsdState.speedLabel(1.25f))
        var delay = 0L
        s.open(subtitleDelayPanel({ delay }) { delay = it })
        s.choose(4); s.choose(3)
        assertEquals(600L, delay); assertEquals("0,6 s später", s.options[0].label)   // Liste bleibt offen
        s.choose(0); assertEquals(0L, delay)
    }

    @Test
    fun labels() {
        assertEquals("Deutsch", vlcTrackLabel("Track 1 - [German]"))
        assertEquals("Englisch · Kommentar", vlcTrackLabel("Kommentar - [English]"))
        assertEquals("Surround", vlcTrackLabel("Surround"))
        assertEquals("DTS-HD MA · 7.1", audioFormatLabel(AudioTrackInfo(1, 0, "eng", null, null, "dts", 8, "DTS-HD MA", false)))
    }
}
