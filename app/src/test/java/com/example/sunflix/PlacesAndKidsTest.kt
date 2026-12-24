package com.example.sunflix

import com.example.sunflix.data.Cue
import com.example.sunflix.data.FilmPlace
import com.example.sunflix.data.FilmPlaces
import com.example.sunflix.data.KidsAnswers
import com.example.sunflix.data.WorldMapData
import com.example.sunflix.ui.OsdKey
import com.example.sunflix.ui.PlayerSheet
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PlacesAndKidsTest {
    private fun row(kind: String, name: String, coord: String?, country: String?) = """{"kind":{"value":"$kind"},"place":{"value":"x"},"placeLabel":{"value":"$name"}""" +
        (coord?.let { ""","coord":{"datatype":"http://www.opengis.net/ont/geosparql#wktLiteral","value":"$it"}""" } ?: "") +
        (country?.let { ""","countryLabel":{"value":"$it"}""" } ?: "") + "}"

    private fun wiki(vararg rows: String) = FilmPlaces.fromWikidata("""{"results":{"bindings":[${rows.joinToString(",")}]}}""")

    @Test fun `Wikidata-Antwort wird gelesen`() {
        val p = wiki(
            row("s", "Los Angeles", "Point(-118.24368 34.05223)", "Vereinigte Staaten"),
            row("s", "Los Angeles", "Point(-118.25 34.1)", "Vereinigte Staaten"),
            row("s", "Vereinigte Staaten", "Point(-98.5 39.8)", "Vereinigte Staaten"),
            row("s", "Q4711", "Point(1 1)", null),
            row("s", "Mittelerde", null, null),
            row("d", "Neuseeland", "Point(174.0 -41.2)", "Neuseeland"),
        )
        assertEquals(listOf("Los Angeles", "Mittelerde", "Neuseeland"), p.map { it.name })
        assertEquals(34.05223, p[0].lat!!, 1e-6); assertEquals(-118.24368, p[0].lon!!, 1e-6)
        assertFalse(p[1].onMap); assertTrue(p[2].filming)
    }

    @Test fun `Abfrage nur mit gueltiger Kennung`() {
        assertTrue(FilmPlaces.query(mapOf("Imdb" to "tt0095016", "Tmdb" to "562"), false)!!.contains("wdt:P345 \"tt0095016\""))
        assertTrue(FilmPlaces.query(mapOf("tmdb" to "1396"), true)!!.contains("wdt:P4983 \"1396\""))
        assertTrue(FilmPlaces.query(mapOf("tmdb" to "562"), false)!!.contains("wdt:P4947"))
        assertNull(FilmPlaces.query(mapOf("Imdb" to "\" } DROP"), false))
        assertNull(FilmPlaces.query(emptyMap(), false))
    }

    @Test fun `KI ergaenzt belegte Orte und kennzeichnet eigene`() {
        val ai = FilmPlaces.fromAi(JSONObject("""{"handlung":[{"ort":"los angeles","land":"USA","breite":1,"laenge":2,"info":"Hier steht das Hochhaus."},
            {"ort":"Atlantis","breite":null,"laenge":null},{"ort":"Falsch","breite":950,"laenge":2},{"ort":"Nullpunkt","breite":0,"laenge":0},{"land":"ohne Ort"}],
            "gedreht":[{"ort":"Fox Plaza","land":"USA","breite":34.055,"laenge":-118.413,"info":"Fassade"}]}"""))
        val all = FilmPlaces.merge(wiki(row("s", "Los Angeles", "Point(-118.2 34.0)", "USA")), ai)
        assertEquals(listOf("Los Angeles", "Atlantis", "Falsch", "Nullpunkt", "Fox Plaza"), all.map { it.name })
        assertEquals(34.0, all[0].lat!!, 1e-9); assertEquals("Hier steht das Hochhaus.", all[0].note); assertFalse(all[0].fromAi)
        assertEquals(listOf(true, false, false, false, true), all.map { it.onMap }); assertTrue(all[4].fromAi && all[4].filming)
        assertEquals(all, FilmPlaces.fromJson(FilmPlaces.toJson(all)))
        assertTrue(FilmPlaces.fromAi(JSONObject("{}")).isEmpty())
    }

    @Test fun `Weltkarte ist vollstaendig und liegt richtig`() {
        val c = WorldMapData.countries
        assertTrue("Länder: ${c.size}", c.size > 200)
        fun inside(lat: Double, lon: Double) = c.count { s ->
            var hit = false
            val y = WorldMapData.y(lat); val x = lon.toFloat()
            s.rings.forEach { r ->
                var j = r.size - 2
                for (i in r.indices step 2) {
                    if ((r[i + 1] > y) != (r[j + 1] > y) && x < (r[j] - r[i]) * (y - r[i + 1]) / (r[j + 1] - r[i + 1]) + r[i]) hit = !hit
                    j = i
                }
            }
            hit
        }
        assertEquals("Berlin", 1, inside(52.52, 13.40)); assertEquals("Denver", 1, inside(39.74, -104.99))
        assertEquals("Canberra", 1, inside(-35.28, 149.13)); assertEquals("Maseru liegt in Lesotho, nicht in Südafrika", 1, inside(-29.5, 28.2))
        assertEquals("Atlantik", 0, inside(35.0, -40.0)); assertEquals("Pazifik", 0, inside(0.0, -140.0))
    }

    @Test fun `Ausschnitt zeigt alle Orte und bleibt auf der Karte`() {
        for (aspect in listOf(0.7f, 1.6f, 2.4f)) for (places in listOf(
            listOf(52.5 to 13.4), listOf(34.0 to -118.2, 40.7 to -74.0), listOf(-41.3 to 174.8, 51.5 to -0.1, 64.1 to -21.9), listOf(-54.8 to -68.3), listOf(78.2 to 15.6), emptyList())) {
            val v = WorldMapData.fit(places, aspect)
            val h = v.width / aspect
            places.forEach { (lat, lon) ->
                assertTrue("$places $aspect $v", kotlin.math.abs(lon - v.x) <= v.width / 2 && kotlin.math.abs(WorldMapData.y(lat) - v.y) <= h / 2)
            }
            // Hohe schmale Anzeige und Orte rund um die Welt: oben und unten bleibt Meer
            if (h < WorldMapData.BOTTOM - WorldMapData.TOP) assertTrue("$v", v.y - h / 2 >= WorldMapData.TOP - 0.1f && v.y + h / 2 <= WorldMapData.BOTTOM + 0.1f)
            assertTrue("$v", v.x - v.width / 2 >= -180.1f && v.x + v.width / 2 <= 180.1f)
        }
    }

    @Test fun `Kinderantwort kennt nichts Spaeteres`() {
        val cues = (0..200).map { Cue(it * 60_000L, "Satz $it") }
        val (before, now) = KidsAnswers.split(cues, 100 * 60_000L)
        assertTrue(now.contains("Satz 100") && now.contains("Satz 99") && !now.contains("Satz 98"))
        assertTrue(before.contains("Satz 98") && before.contains("Satz 0"))
        assertFalse((before + now).contains("Satz 101"))
        val long = KidsAnswers.split((0..5000).map { Cue(it * 1000L, "x".repeat(60) + it) }, 5_000_000L).first
        assertTrue(long.length <= 30_000 && long.contains("4909"))
        assertEquals("" to "", KidsAnswers.split(emptyList(), 5_000L))
    }

    @Test fun `Fernbedienung in der Einblendung`() {
        val done = mutableListOf<Int>()
        PlayerSheet.show(PlayerSheet.Kind.Places)
        PlayerSheet.key(OsdKey.Down)                                  // noch nichts geladen
        assertEquals(0, PlayerSheet.index)
        PlayerSheet.rows = List(3) { i -> { done += i; PlayerSheet.zoomed = true } }
        PlayerSheet.key(OsdKey.Up); assertEquals(2, PlayerSheet.index)
        PlayerSheet.key(OsdKey.Right); PlayerSheet.key(OsdKey.Down); PlayerSheet.key(OsdKey.Ok)
        assertEquals(listOf(1), done)
        PlayerSheet.back(); assertEquals(PlayerSheet.Kind.Places, PlayerSheet.open)
        PlayerSheet.back(); assertNull(PlayerSheet.open)
    }

    @Test fun `erfundener Ort hat keine Markierung`() = assertFalse(FilmPlace("Gotham", null, null, null, false).onMap)
}
