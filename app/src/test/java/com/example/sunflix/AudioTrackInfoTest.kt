package com.example.sunflix

import com.example.sunflix.data.AudioTrackInfo
import com.example.sunflix.data.MediaSourceInfo
import com.example.sunflix.data.Settings
import org.junit.Assert.assertEquals
import org.junit.Test

class AudioTrackInfoTest {

    @Test
    fun formatsGermanAndEnglishAudioLabelsCleanly() {
        val de = AudioTrackInfo(
            streamIndex = 1,
            audioOrdinal = 0,
            language = "ger",
            title = null,
            displayTitle = null,
            codec = "eac3",
            channels = 6,
            profile = null,
            isDefault = true,
        )
        val en = AudioTrackInfo(
            streamIndex = 2,
            audioOrdinal = 1,
            language = "eng",
            title = null,
            displayTitle = null,
            codec = "dts",
            channels = 8,
            profile = null,
            isDefault = false,
        )
        assertEquals("Deutsch · EAC3 5.1", de.shortLabel)
        assertEquals("Englisch · DTS 7.1", en.shortLabel)
    }

    @Test
    fun withTrackOverridesActiveAudioCodecAndChannels() {
        val en = AudioTrackInfo(2, 1, "eng", null, null, "dts", 8, "DTS-HD MA", false)
        val src = MediaSourceInfo(
            id = "src1",
            container = "mkv",
            audioCodec = "ac3",
            audioChannels = 6,
            audioTracks = listOf(en),
        ).withTrack(en)

        assertEquals("dts", src.audioCodec)
        assertEquals(8, src.audioChannels)
        assertEquals("DTS-HD MA", src.audioProfile)
    }

    private fun track(ordinal: Int, lang: String?, title: String? = null, default: Boolean = false) =
        AudioTrackInfo(ordinal + 1, ordinal, lang, title, null, "ac3", 6, null, default)

    private fun source(vararg tracks: AudioTrackInfo) = MediaSourceInfo("s", "mkv", audioTracks = tracks.toList())

    private fun pref(t: AudioTrackInfo) = Settings.AudioTrackPref(t.streamIndex, t.audioOrdinal, t.language, t.shortLabel)

    @Test
    fun germanIsChosenEvenIfEnglishIsDefault() {
        val src = source(track(0, "eng", default = true), track(1, "ger"))
        assertEquals(1, src.resolveTrack(null, "de")?.audioOrdinal)
        assertEquals(listOf(1, 0), src.tracksFor("de").map { it.audioOrdinal })
    }

    @Test
    fun germanIsFoundByTitleAndCommentaryIsSkipped() {
        assertEquals(1, source(track(0, "eng", default = true), track(1, "und", "Deutsch")).resolveTrack(null, "de")?.audioOrdinal)
        assertEquals(1, source(track(0, "deu", "Kommentar", true), track(1, "deu")).resolveTrack(null, "de")?.audioOrdinal)
    }

    @Test
    fun withoutGermanOrWithOriginalTheFileDecides() {
        assertEquals(null, source(track(0, "eng", default = true)).resolveTrack(null, "de"))
        assertEquals(null, source(track(0, "eng"), track(1, "ger")).resolveTrack(null, "orig"))
    }

    @Test
    fun ownChoiceWinsAndFollowsLanguageAcrossEpisodes() {
        val en = track(1, "eng")
        assertEquals(1, source(track(0, "ger"), en).resolveTrack(pref(en), "de")?.audioOrdinal)
        assertEquals(0, source(track(0, "eng"), track(1, "ger")).resolveTrack(pref(en), "de")?.audioOrdinal)
        assertEquals(0, source(track(0, "ger"), track(1, "fre")).resolveTrack(pref(en), "de")?.audioOrdinal)
    }
}
