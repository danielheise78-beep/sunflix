package com.example.sunflix

import com.example.sunflix.data.AutoState
import com.example.sunflix.data.ChristmasFinder
import com.example.sunflix.data.FilmInfo
import com.example.sunflix.data.numbers
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoAiTest {
    private fun hit(name: String, year: Int, tmdb: String) =
        JSONObject().put("Name", name).put("ProductionYear", year).put("ProviderIds", JSONObject().put("Tmdb", tmdb))

    private fun tmdb(o: JSONObject?) = o?.getJSONObject("ProviderIds")?.getString("Tmdb")

    @Test
    fun yearIsReadFromTheFileName() {
        assertEquals(2019, FilmInfo.fileYear("/m/1917 (2019)/1917.2019.1080p.mkv"))
        assertEquals(2017, FilmInfo.fileYear("D:\\m\\Blade.Runner.2049.2017.2160p.mkv"))
        assertNull(FilmInfo.fileYear("/m/Film/film.1080p.mkv"))
        assertNull(FilmInfo.fileYear(null))
    }

    @Test
    fun ratherNoHitThanAWrongOne() {
        val g = JSONObject("""{"titel":"Es","original":"It","jahr":2017}""")
        assertEquals("2", tmdb(FilmInfo.choose(g, null, listOf(hit("Es", 1990, "1"), hit("Es", 2017, "2")))))
        assertNull(FilmInfo.choose(g, null, listOf(hit("Es", 1990, "1"))))                                  // andere Verfilmung
        assertNull(FilmInfo.choose(g, 1990, listOf(hit("Es", 1990, "1"))))                                  // Dateiname widerspricht der KI
        assertNull(FilmInfo.choose(JSONObject("""{"titel":"Es"}"""), null, listOf(hit("Es", 1990, "1"), hit("Es", 2017, "2"))))
        assertNull(FilmInfo.choose(g, null, listOf(hit("Etwas ganz anderes", 2017, "3"))))
        assertNull(FilmInfo.choose(g, null, listOf(hit("Es", 2017, "2"), hit("Es", 2017, "9"))))            // zwei gleich gute
        assertEquals(1.0, FilmInfo.similar("Die fabelhafte Welt der Amélie", "Die fabelhafte Welt der Amelie!"), 0.0)
        assertTrue(FilmInfo.similar("Alien", "Aliens") < 0.9)
    }

    @Test
    fun gapsAreFound() {
        assertEquals(listOf("nicht erkannt", "keine Beschreibung", "kein Cover"), FilmInfo.missing(JSONObject()))
        assertEquals(emptyList<String>(), FilmInfo.missing(JSONObject("""{"ProviderIds":{"Imdb":"tt1"},"Overview":"x","ImageTags":{"Primary":"p"}}""")))
    }

    @Test
    fun christmasWords() {
        listOf("Heiligabend bei Hoppenstedts", "A Very Merry Episode", "Schöne Bescherung", "Der Adventskranz").forEach { assertTrue(it, ChristmasFinder.WORDS.containsMatchIn(it)) }
        listOf("Das große Adventure", "Abenteuer am See", "Santana spielt auf").forEach { assertFalse(it, ChristmasFinder.WORDS.containsMatchIn(it)) }
    }

    @Test
    fun answersAreChecked() {
        assertEquals(listOf(0, 2), JSONObject("""{"nr":[0,2,2,9,-1,"x"]}""").numbers("nr", 3))
        assertEquals(4, AutoState.mark("12345").length)
        assertEquals(AutoState.mark("12345"), AutoState.mark("12345"))
    }
}
