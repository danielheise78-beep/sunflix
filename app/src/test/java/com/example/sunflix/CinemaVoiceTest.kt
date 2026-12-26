package com.example.sunflix

import com.example.sunflix.data.CinemaVoice
import org.junit.Assert.assertEquals
import org.junit.Test

class CinemaVoiceTest {
    @Test fun `Ansage passt zu Titel und Uhrzeit`() {
        assertEquals("Handys aus. Popcorn raus. Heute Abend: Dune. Anschnallen, es geht los.", CinemaVoice.text("Dune (2021)", 20))
        assertEquals("Handys aus. Popcorn raus. Jetzt im Kino: Was ist mit Bob? Anschnallen, es geht los.", CinemaVoice.text("Was ist mit Bob?", 14))
    }

    @Test fun `Sonderzeichen werden sprechbar`() {
        assertEquals("Mission, Impossible und Co", CinemaVoice.spokenTitle("Mission: Impossible & Co"))
        assertEquals("2001, Odyssee im Weltraum", CinemaVoice.spokenTitle("2001: Odyssee im Weltraum"))
        assertEquals("Blade Runner 2049", CinemaVoice.spokenTitle("Blade Runner 2049 (2017)"))
    }
}
