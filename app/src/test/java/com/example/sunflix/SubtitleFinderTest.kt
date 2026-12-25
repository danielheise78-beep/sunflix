package com.example.sunflix

import com.example.sunflix.data.SubtitleFinder
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SubtitleFinderTest {
    private fun item(vararg subs: String) = JSONObject("""{"Id":"1","MediaSources":[{"Id":"a","MediaStreams":[{"Type":"Audio","Language":"ger"}${subs.joinToString("") { ",$it" }}]}]}""")
    private fun hit(id: String, name: String, extra: String = "", count: Int = 100) = JSONObject("""{"Id":"$id","Name":"$name","Language":"ger","DownloadCount":$count$extra}""")

    @Test fun `nur vollstaendige deutsche Untertitel zaehlen`() {
        assertTrue(SubtitleFinder.needs(item())); assertTrue(SubtitleFinder.needs(item("""{"Type":"Subtitle","Language":"eng"}""")))
        assertTrue(SubtitleFinder.needs(item("""{"Type":"Subtitle","Language":"ger","IsForced":true}""")))
        assertFalse(SubtitleFinder.needs(item("""{"Type":"Subtitle","Language":"ger","IsForced":true}""", """{"Type":"Subtitle","Language":"deu"}""")))
        assertFalse(SubtitleFinder.needs(JSONObject("""{"Id":"1"}""")))
    }

    @Test fun `passende Datei gewinnt`() {
        val path = "/filme/Dune (2021)/Dune.2021.German.DL.1080p.BluRay.x264-ABC.mkv"
        val web = hit("web", "Dune.2021.WEB.H264-XYZ", count = 90000); val blu = hit("blu", "Dune.2021.1080p.BluRay.x264-ABC")
        assertEquals("blu", SubtitleFinder.choose(listOf(web, blu), path)!!.getString("Id"))
        assertEquals("hash", SubtitleFinder.choose(listOf(blu, hit("hash", "x", ""","IsHashMatch":true""")), path)!!.getString("Id"))
        assertNull(SubtitleFinder.choose(listOf(hit("f", "Dune.2021.FORCED"), hit("g", "Dune", ""","IsForced":true"""), JSONObject("""{"Id":"e","Name":"Dune","Language":"eng"}""")), path))
        assertNull(SubtitleFinder.choose(emptyList(), null))
    }
}
