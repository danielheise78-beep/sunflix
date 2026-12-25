package com.example.sunflix

import com.example.sunflix.data.Trailers
import com.example.sunflix.data.YtVideo
import org.junit.Assert.*
import org.junit.Test

class TrailersTest {
    private fun v(title: String, lang: String? = null, duration: String? = "2:14", views: Long = 1000) =
        YtVideo("x", title, "Kanal", "", duration, views, audioLanguage = lang)
    private fun rate(title: String, name: String, year: Int?, original: String? = null, lang: String? = null, duration: String? = "2:14") =
        Trailers.rate(v(title, lang, duration), listOfNotNull(name, original), year)
    private fun sure(title: String, name: String, year: Int?, original: String? = null) = rate(title, name, year, original)?.let { it.sure && it.german } == true

    @Test fun `YouTube-Kennung aus allen Schreibweisen`() {
        for (u in listOf("https://www.youtube.com/watch?v=dQw4w9WgXcQ", "http://youtube.com/watch?feature=x&v=dQw4w9WgXcQ&t=3", "https://youtu.be/dQw4w9WgXcQ?si=1",
            "https://www.youtube.com/embed/dQw4w9WgXcQ", "plugin://plugin.video.youtube/?action=play_video&videoid=dQw4w9WgXcQ"))
            assertEquals(u, "dQw4w9WgXcQ", Trailers.videoId(u))
        assertNull(Trailers.videoId("https://vimeo.com/1234567")); assertNull(Trailers.videoId("https://www.youtube.com/watch?v=dQw4w9WgXcQzz"))
    }

    @Test fun `deutscher Ton wird erkannt`() {
        assertTrue(Trailers.isGerman("DUNE Trailer German Deutsch (2021)", null))
        assertTrue(Trailers.isGerman("Dune – Offizieller Trailer", null))
        assertTrue(Trailers.isGerman("Dune Trailer German Deutsch", "en"))           // Titel zählt mehr als die Kanal-Angabe
        assertTrue(Trailers.isGerman("Das Boot Trailer", "de-DE"))
        assertFalse(Trailers.isGerman("Dune | Official Trailer", "en-US")); assertFalse(Trailers.isGerman("Dune Official Trailer", null))
        assertFalse(Trailers.isGerman("Parasite Trailer (OmU) deutsche Untertitel", "ko")); assertFalse(Trailers.isGerman("DUNE Trailer German Subtitles", null))
    }

    @Test fun `eindeutige Treffer`() {
        assertTrue(sure("ALIEN Trailer German Deutsch (1979)", "Alien", 1979))
        assertTrue(sure("Kevin - Allein zu Haus | Trailer Deutsch", "Kevin – Allein zu Haus", 1990))
        assertTrue(sure("MATRIX Trailer 2 German Deutsch", "Matrix", 1999))
        assertTrue(sure("Die Eiskönigin 2 Trailer Deutsch German (2019)", "Die Eiskönigin 2", 2019))
        assertTrue(sure("ROCKY II Trailer Deutsch", "Rocky 2", 1979))
        assertTrue(sure("Blade Runner 2049 Trailer German Deutsch (2017)", "Blade Runner 2049", 2017))
        assertTrue(sure("1917 Trailer German Deutsch (2020)", "1917", 2019))
        assertTrue(sure("DIE GROSSE WELLE Trailer Deutsch", "Die große Welle", 2020))
        assertTrue(sure("Home Alone Trailer Deutsch", "Kevin – Allein zu Haus", 1990, "Home Alone"))
        assertTrue(sure("The LEGO Movie Trailer German Deutsch", "The LEGO Movie", 2014))
    }

    @Test fun `Fortsetzungen und Neuauflagen werden nicht verwechselt`() {
        assertFalse(sure("Die Eiskönigin 2 Trailer Deutsch German (2019)", "Die Eiskönigin", 2013))
        assertFalse(sure("Die Eiskönigin 2 Trailer Deutsch German", "Die Eiskönigin", 2013))
        assertFalse(sure("Blade Runner 2049 Trailer German Deutsch", "Blade Runner", 1982))
        assertFalse(sure("ALIEN: Romulus Trailer German Deutsch (2024)", "Alien", 1979))
        assertFalse(sure("ALIEN Covenant Trailer German Deutsch", "Alien", 1979))      // ohne Jahr: nur in der Auswahl
        assertNotNull(rate("ALIEN Covenant Trailer German Deutsch", "Alien", 1979))
        assertFalse(sure("ES Kapitel 2 Trailer German Deutsch (2019)", "Es", 2017))
        assertFalse(sure("Dune Trailer Deutsch German (2021)", "Dune", 1984))
        assertFalse(sure("Rocky Trailer Deutsch", "Rocky 2", 1979))
    }

    @Test fun `was kein Trailer ist faellt weg`() {
        assertNull(rate("Dune Kritik & Trailer Deutsch", "Dune", 2021)); assertNull(rate("Dune Trailer Reaction German", "Dune", 2021))
        assertNull(rate("Dune ganzer Film Deutsch", "Dune", 2021)); assertNull(rate("Dune Trailer German Deutsch", "Dune", 2021, duration = "1:52:10"))
        assertNull(rate("Der Marsianer Trailer German Deutsch", "Interstellar", 2014))
        assertFalse(rate("Dune | Official Trailer", "Dune", 2021, lang = "en")!!.german)
    }

    @Test fun `deutsch schlaegt englisch, Trailer schlaegt Teaser`() {
        val en = rate("Dune Official Trailer", "Dune", 2021, lang = "en")!!; val de = rate("Dune Trailer German Deutsch", "Dune", 2021)!!
        val teaser = rate("Dune Teaser German Deutsch", "Dune", 2021)!!
        assertTrue(de.points > en.points); assertTrue(de.points > teaser.points)
    }

    @Test fun `KinoCheck-Antwort`() {
        val v = """{"id":"v6tc","type":"video","youtube_video_id":"RYp8xMRaIMQ","title":"DUNE Trailer German Deutsch (2021)","language":"%s","categories":["Trailer"]}"""
        Trailers.fromKinoCheck("""{"id":"a","tmdb_id":438631,"language":"de","trailer":${v.format("de")},"videos":[]}""").single().let { assertEquals("RYp8xMRaIMQ", it.videoId); assertTrue(it.german) }
        assertEquals(1, Trailers.fromKinoCheck("""{"trailer":null,"videos":[${v.format("de")}]}""").size)
        assertTrue(Trailers.fromKinoCheck("""{"trailer":${v.format("en")},"videos":[]}""").isEmpty())
        assertTrue(Trailers.fromKinoCheck("""{"title":"Kevin - Allein zu Haus","trailer":null,"videos":[]}""").isEmpty()); assertTrue(Trailers.fromKinoCheck("""{"trailer":null}""").isEmpty())
    }
}
