package com.example.sunflix.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

private fun normalize(url: String) = url.trim().trimEnd('/').let { if (it.startsWith("http")) it else "http://$it" }

private suspend fun httpGet(url: String, headers: Map<String, String> = emptyMap()): String = withContext(Dispatchers.IO) {
    val conn = URL(url).openConnection() as HttpURLConnection
    try {
        conn.connectTimeout = 10_000
        conn.readTimeout = 20_000
        headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
        val code = conn.responseCode
        if (code !in 200..299) throw EmbyException(if (code == 401) "API-Schlüssel ungültig" else "Fehler ($code)")
        conn.inputStream.bufferedReader().use { it.readText() }
    } finally {
        conn.disconnect()
    }
}

/** GET über das Sunflix-Plugin auf dem Server (Schlüssel bleibt dort). */
private suspend fun viaPlugin(service: String, path: String): String = withContext(Dispatchers.IO) {
    val (code, text) = ServerPlugin.proxyBlocking(service, "GET", path)
    if (code !in 200..299) throw EmbyException(if (code == 401) "API-Schlüssel im Sunflix-Plugin ungültig" else if (code == 503) text else "Fehler ($code)")
    text
}

/** Freier Platz eines Laufwerks. */
data class DiskInfo(val path: String, val label: String?, val free: Long, val total: Long) {
    val usedFraction get() = if (total > 0) (1f - free.toFloat() / total).coerceIn(0f, 1f) else 0f
}

/** Ein Eintrag im Kalender (neue Folge oder Film-Veröffentlichung). */
data class CalendarEntry(
    val date: LocalDate,
    val time: String?,
    val title: String,
    val detail: String,
    val isMovie: Boolean,
    val hasFile: Boolean,
)

/** Radarr (Filme) oder Sonarr (Serien) – v3-API. */
class ArrClient(baseUrl: String, private val apiKey: String, val isSonarr: Boolean, private val viaServer: Boolean = false) {
    private val base = normalize(baseUrl)
    private suspend fun get(path: String) =
        if (viaServer) viaPlugin(if (isSonarr) "sonarr" else "radarr", "/api/v3$path")
        else httpGet("$base/api/v3$path", mapOf("X-Api-Key" to apiKey))

    suspend fun diskSpace(): List<DiskInfo> {
        val arr = JSONArray(get("/diskspace"))
        return (0 until arr.length()).map { arr.getJSONObject(it) }.map {
            DiskInfo(it.optString("path"), it.str("label"), it.optLong("freeSpace"), it.optLong("totalSpace"))
        }
    }

    suspend fun calendar(days: Long = 14): List<CalendarEntry> {
        val start = LocalDate.now()
        val end = start.plusDays(days)
        val arr = JSONArray(get("/calendar?start=$start&end=$end" + if (isSonarr) "&includeSeries=true" else ""))
        val zone = ZoneId.systemDefault()
        return (0 until arr.length()).map { arr.getJSONObject(it) }.mapNotNull { o ->
            if (isSonarr) {
                val air = o.str("airDateUtc")?.let { runCatching { OffsetDateTime.parse(it).atZoneSameInstant(zone) }.getOrNull() }
                    ?: return@mapNotNull null
                CalendarEntry(
                    date = air.toLocalDate(),
                    time = "%02d:%02d".format(air.hour, air.minute),
                    title = o.optJSONObject("series")?.str("title") ?: "?",
                    detail = "S${o.optInt("seasonNumber")} E${o.optInt("episodeNumber")} · ${o.optString("title")}",
                    isMovie = false,
                    hasFile = o.optBoolean("hasFile"),
                )
            } else {
                // Nächstes Datum im Zeitraum: digital > Heimkino > Kino
                val candidates = listOf("digitalRelease" to "Digital", "physicalRelease" to "Blu-ray/DVD", "inCinemas" to "Kino")
                    .mapNotNull { (k, label) -> o.str(k)?.take(10)?.let { d -> runCatching { LocalDate.parse(d) }.getOrNull()?.let { it to label } } }
                    .filter { !it.first.isBefore(start) && !it.first.isAfter(end) }
                val (date, label) = candidates.minByOrNull { it.first } ?: return@mapNotNull null
                CalendarEntry(date, null, o.optString("title"), "${o.optInt("year")} · $label", true, o.optBoolean("hasFile"))
            }
        }
    }

    companion object {
        fun sonarr(s: Settings) = when {
            ServerPlugin.sonarr -> ArrClient("", "", true, viaServer = true)
            s.sonarrUrl.isBlank() || s.sonarrKey.isBlank() -> null
            else -> ArrClient(s.sonarrUrl, s.sonarrKey, true)
        }
        fun radarr(s: Settings) = when {
            ServerPlugin.radarr -> ArrClient("", "", false, viaServer = true)
            s.radarrUrl.isBlank() || s.radarrKey.isBlank() -> null
            else -> ArrClient(s.radarrUrl, s.radarrKey, false)
        }
    }
}

/** Ein Download in SABnzbd. */
data class SabItem(
    val id: String,
    val name: String,
    val percent: Float,
    val mbLeft: Double,
    val mbTotal: Double,
    val timeLeft: String,
    val status: String,
    val priority: String,
)

data class SabQueue(
    val paused: Boolean,
    val speed: String,
    val timeLeft: String,
    val mbLeft: Double,
    val items: List<SabItem>,
    val history: List<Pair<String, String>>,   // Name → Status
)

/** SABnzbd-API (Warteschlange, Pause/Fortsetzen, Priorität). */
class SabClient(baseUrl: String, private val apiKey: String, private val viaServer: Boolean = false) {
    private val base = normalize(baseUrl)
    private suspend fun api(params: String) =
        if (viaServer) viaPlugin("sabnzbd", "/api?output=json&$params")
        else httpGet("$base/api?output=json&apikey=$apiKey&$params")

    suspend fun queue(): SabQueue {
        val q = JSONObject(api("mode=queue")).getJSONObject("queue")
        val slots = q.optJSONArray("slots") ?: JSONArray()
        val history = runCatching {
            val h = JSONObject(api("mode=history&limit=8")).getJSONObject("history").optJSONArray("slots") ?: JSONArray()
            (0 until h.length()).map { h.getJSONObject(it) }.map { it.optString("name") to it.optString("status") }
        }.getOrDefault(emptyList())
        return SabQueue(
            paused = q.optBoolean("paused"),
            speed = q.optString("speed").ifBlank { "0" },
            timeLeft = q.optString("timeleft"),
            mbLeft = q.optString("mbleft").toDoubleOrNull() ?: 0.0,
            items = (0 until slots.length()).map { slots.getJSONObject(it) }.map { s ->
                SabItem(
                    id = s.optString("nzo_id"),
                    name = s.optString("filename"),
                    percent = (s.optString("percentage").toFloatOrNull() ?: 0f) / 100f,
                    mbLeft = s.optString("mbleft").toDoubleOrNull() ?: 0.0,
                    mbTotal = s.optString("mb").toDoubleOrNull() ?: 0.0,
                    timeLeft = s.optString("timeleft"),
                    status = s.optString("status"),
                    priority = s.optString("priority"),
                )
            },
            history = history,
        )
    }

    suspend fun pauseAll() { api("mode=pause") }
    suspend fun resumeAll() { api("mode=resume") }
    suspend fun pause(id: String) { api("mode=queue&name=pause&value=$id") }
    suspend fun resume(id: String) { api("mode=queue&name=resume&value=$id") }
    /** Priorität: 2 = erzwingen, 1 = hoch, 0 = normal, -1 = niedrig */
    suspend fun priority(id: String, value: Int) { api("mode=queue&name=priority&value=$id&value2=$value") }

    companion object {
        fun fromSettings(s: Settings) = when {
            ServerPlugin.sab -> SabClient("", "", viaServer = true)
            s.sabUrl.isBlank() || s.sabKey.isBlank() -> null
            else -> SabClient(s.sabUrl, s.sabKey)
        }
    }
}
