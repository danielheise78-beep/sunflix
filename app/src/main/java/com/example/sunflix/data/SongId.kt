package com.example.sunflix.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/** Erkannter Song. */
data class Song(val artist: String, val title: String, val album: String?, val year: String?, val link: String?, val spotify: String?)

/**
 * „Welcher Song läuft gerade?“ – holt ~12 Sekunden Ton ab der aktuellen Stelle vom Server
 * und lässt ihn von AudD (audd.io) erkennen.
 */
object SongId {

    suspend fun recognize(client: EmbyClient, itemId: String, positionMs: Long, apiKey: String): Song? = withContext(Dispatchers.IO) {
        val viaServer = ServerPlugin.songId
        if (!viaServer && apiKey.isBlank()) throw EmbyException("Kein AudD-Schlüssel – bitte in den Einstellungen eintragen")
        val audio = fetchAudio(client, itemId, positionMs)
        if (audio.size < 20_000) throw EmbyException("Konnte keinen Ton vom Server holen")
        val result = if (viaServer) ServerPlugin.songIdBlocking(audio) else upload(audio, apiKey)
        if (result.optString("status") != "success") {
            throw EmbyException(result.optJSONObject("error")?.optString("error_message") ?: "Erkennung fehlgeschlagen")
        }
        val r = result.optJSONObject("result") ?: return@withContext null
        Song(
            artist = r.optString("artist"),
            title = r.optString("title"),
            album = r.str("album"),
            year = r.str("release_date")?.take(4),
            link = r.str("song_link"),
            spotify = r.optJSONObject("spotify")?.optJSONObject("external_urls")?.str("spotify"),
        )
    }

    /** Tonspur als MP3 ab der Position (Server wandelt nur den Ton um). */
    private fun fetchAudio(client: EmbyClient, itemId: String, positionMs: Long): ByteArray {
        val url = client.audioSnippetUrl(itemId, (positionMs - 2_000).coerceAtLeast(0))
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        try {
            val out = ByteArrayOutputStream()
            conn.inputStream.use { input ->
                val buf = ByteArray(16 * 1024)
                // ~12 s bei 128 kbit/s ≈ 200 KB
                while (out.size() < 200_000) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                }
            }
            return out.toByteArray()
        } finally {
            conn.disconnect()
        }
    }

    private fun upload(audio: ByteArray, apiKey: String): JSONObject {
        val boundary = "----sunflix" + UUID.randomUUID().toString().replace("-", "")
        val conn = URL("https://api.audd.io/").openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        try {
            conn.outputStream.use { os ->
                fun field(name: String, value: String) {
                    os.write("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n".toByteArray())
                }
                field("api_token", apiKey)
                field("return", "spotify")
                os.write("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"snippet.mp3\"\r\nContent-Type: audio/mpeg\r\n\r\n".toByteArray())
                os.write(audio)
                os.write("\r\n--$boundary--\r\n".toByteArray())
            }
            val text = (if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: "{}"
            return JSONObject(text)
        } finally {
            conn.disconnect()
        }
    }
}
