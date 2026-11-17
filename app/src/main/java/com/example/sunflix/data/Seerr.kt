package com.example.sunflix.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Film-Treffer bei Seerr (TMDB). status: 5 = verfügbar, 2/3/4 = angefragt/in Arbeit/teilweise. */
data class SeerrMovie(val tmdbId: Int, val title: String, val year: Int?, val status: Int?) {
    val available get() = status == 5
    val requested get() = status in 2..4
}

/** Minimaler Client für Seerr / Overseerr / Jellyseerr. */
class SeerrClient(baseUrl: String, private val apiKey: String) {
    private val base = baseUrl.trim().trimEnd('/').let { if (it.startsWith("http")) it else "http://$it" }

    private suspend fun call(method: String, path: String, body: JSONObject? = null): String = withContext(Dispatchers.IO) {
        val conn = URL("$base/api/v1$path").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 10_000
            conn.readTimeout = 20_000
            conn.setRequestProperty("X-Api-Key", apiKey)
            conn.setRequestProperty("Accept", "application/json")
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                val msg = runCatching { JSONObject(text).optString("message") }.getOrNull()?.ifBlank { null }
                throw EmbyException(
                    when (code) {
                        401, 403 -> "Seerr: API-Schlüssel ungültig"
                        409 -> "Wurde schon angefragt"
                        else -> "Seerr-Fehler ($code)${msg?.let { ": $it" } ?: ""}"
                    }
                )
            }
            text
        } finally {
            conn.disconnect()
        }
    }

    /** Sucht einen Film; bevorzugt den Treffer mit passendem Jahr. */
    suspend fun findMovie(title: String, year: Int?): SeerrMovie? {
        val q = URLEncoder.encode(title, "UTF-8").replace("+", "%20")
        val results = JSONObject(call("GET", "/search?query=$q&page=1&language=de")).optJSONArray("results") ?: return null
        val movies = (0 until results.length()).map { results.getJSONObject(it) }
            .filter { it.optString("mediaType") == "movie" }
            .map { o ->
                SeerrMovie(
                    tmdbId = o.getInt("id"),
                    title = o.optString("title"),
                    year = o.optString("releaseDate").take(4).toIntOrNull(),
                    status = o.optJSONObject("mediaInfo")?.optInt("status"),
                )
            }
        return movies.firstOrNull { year != null && it.year == year }
            ?: movies.firstOrNull { year != null && it.year != null && kotlin.math.abs(it.year - year) <= 1 }
            ?: movies.firstOrNull()
    }

    suspend fun requestMovie(tmdbId: Int) {
        call("POST", "/request", JSONObject().put("mediaType", "movie").put("mediaId", tmdbId))
    }

    companion object {
        fun fromSettings(s: Settings): SeerrClient? =
            if (s.seerrUrl.isBlank() || s.seerrKey.isBlank()) null else SeerrClient(s.seerrUrl, s.seerrKey)
    }
}
