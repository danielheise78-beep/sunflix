package com.example.sunflix

import com.example.sunflix.data.AudioTrackInfo
import com.example.sunflix.data.MediaSourceInfo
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
}
