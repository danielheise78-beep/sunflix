package com.example.sunflix

import com.example.sunflix.data.ServerPlugin
import com.example.sunflix.data.Settings
import org.junit.Assert.assertEquals
import org.junit.Test

class ServerDefaultsTest {
    private val own = "https://server.sunflix.org"

    @Test fun `Sunflix-Server wird von selbst gefunden`() {
        assertEquals(listOf(own, "https://emby.sunflix.org/sunflix"), ServerPlugin.candidates("", "https://emby.sunflix.org"))
        assertEquals(listOf(own, "https://EMBY.sunflix.org:443/sunflix"), ServerPlugin.candidates(" ", "https://EMBY.sunflix.org:443"))
        assertEquals(listOf(own, "https://emby.sunflix.org/sunflix"), ServerPlugin.candidates("server.sunflix.org/", "https://emby.sunflix.org"))
        // Alte Adresse vom PC: wird versucht, danach geht es mit der richtigen weiter
        assertEquals(listOf("http://192.168.1.5:8090", own, "https://emby.sunflix.org/sunflix"), ServerPlugin.candidates("http://192.168.1.5:8090", "https://emby.sunflix.org"))
    }

    @Test fun `fremde Emby-Server schicken ihre Anmeldung nicht dorthin`() {
        for (o in listOf("https://emby.example.org", "http://192.168.1.5:8096", "https://emby.sunflix.org.example.com", "https://evilsunflix.org", "https://x.example/?.sunflix.org"))
            assertEquals(listOf("$o/sunflix"), ServerPlugin.candidates("", o))
    }

    @Test fun `abgeschaltetes KI-Modell wird ersetzt`() {
        val neu = "google/gemini-3.1-flash-lite"
        assertEquals(neu, Settings.currentModel(null)); assertEquals(neu, Settings.currentModel(" ")); assertEquals(neu, Settings.currentModel("google/gemini-2.5-flash"))
        assertEquals("google/gemini-3.6-flash", Settings.currentModel("google/gemini-3.6-flash"))
    }
}
