package com.example.sunflix.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Film-Treffer bei Seerr (TMDB). status: 5 = verfügbar, 2/3/4 = angefragt/in Arbeit/teilweise. */
data class SeerrMovie(val tmdbId: Int, val title: String, val year: Int?, val status: Int?) {
    val available get() = status == 5
    val requested get() = status in 2..4
}

/** Film oder Serie aus Seerr/TMDB. */
data class SeerrMedia(
    val tmdbId: Int,
    val type: String,              // movie | tv
    val title: String,
    val year: Int?,
    val overview: String?,
    val posterPath: String?,
    val backdropPath: String?,
    val status: Int?,              // 1 unbekannt, 2 angefragt, 3 in Arbeit, 4 teilweise, 5 verfügbar
    val serverItemId: String?,     // ID auf dem Emby-/Jellyfin-Server, wenn vorhanden
    val rating: Double? = null,    // TMDB-Bewertung
    val votes: Int = 0,
) {
    val available get() = status == 5
    val partially get() = status == 4
    val requested get() = status == 2 || status == 3
    val posterUrl get() = posterPath?.let { "https://image.tmdb.org/t/p/w342$it" }
    val backdropUrl get() = backdropPath?.let { "https://image.tmdb.org/t/p/w780$it" }
    val statusLabel get() = when (status) {
        5 -> "✓ Vorhanden"
        4 -> "◐ Teilweise"
        3 -> "⏳ Wird geladen"
        2 -> "⏳ Angefragt"
        else -> null
    }

    companion object {
        fun from(o: JSONObject, typeHint: String? = null): SeerrMedia? {
            val type = o.optString("mediaType").ifBlank { typeHint ?: "" }
            if (type != "movie" && type != "tv") return null
            val info = o.optJSONObject("mediaInfo")
            return SeerrMedia(
                tmdbId = o.optInt("id"),
                type = type,
                title = o.str("title") ?: o.str("name") ?: "?",
                year = (o.str("releaseDate") ?: o.str("firstAirDate"))?.take(4)?.toIntOrNull(),
                overview = o.str("overview"),
                posterPath = o.str("posterPath"),
                backdropPath = o.str("backdropPath"),
                status = info?.optInt("status"),
                serverItemId = info?.str("jellyfinMediaId") ?: info?.str("embyMediaId") ?: info?.str("mediaId"),
                rating = o.optDouble("voteAverage").takeIf { !it.isNaN() },
                votes = o.optInt("voteCount"),
            )
        }
    }
}

/** Staffel einer Serie (für die Auswahl beim Anfragen). */
data class SeerrSeason(val number: Int, val name: String, val episodes: Int, val status: Int?)

/** Laufender Download zu einer Anfrage (von Radarr/Sonarr über Seerr gemeldet). */
data class SeerrDownload(val title: String, val percent: Float, val timeLeft: String?)

/** Eine Anfrage in Seerr. status: 1 wartet auf Freigabe, 2 freigegeben, 3 abgelehnt. */
data class SeerrRequest(
    val id: Int,
    val status: Int,
    val tmdbId: Int,
    val type: String,
    val mediaStatus: Int?,
    val requestedBy: String,
    val createdAt: String?,
    val seasons: List<Int>,
    val downloads: List<SeerrDownload>,
    val serverItemId: String?,
    var details: SeerrMedia? = null,
) {
    val statusText get() = when {
        status == 3 -> "✗ Abgelehnt"
        mediaStatus == 5 -> "✓ Verfügbar"
        downloads.isNotEmpty() -> "⬇ Lädt ${(downloads.map { it.percent }.average() * 100).toInt()} %"
        mediaStatus == 4 -> "◐ Teilweise verfügbar"
        status == 1 -> "⏳ Wartet auf Freigabe"
        mediaStatus == 3 -> "🔎 Wird gesucht"
        else -> "✓ Freigegeben"
    }
}

/** Client für Seerr / Overseerr / Jellyseerr. */
class SeerrClient(baseUrl: String, private val apiKey: String, private val cookie: String? = null, private val viaServer: Boolean = false) {
    private val base = baseUrl.trim().trimEnd('/').let { if (it.startsWith("http")) it else "http://$it" }

    private suspend fun call(method: String, path: String, body: JSONObject? = null): String = withContext(Dispatchers.IO) {
        if (viaServer) {
            val (code, text) = ServerPlugin.proxyBlocking("seerr", method, "/api/v1$path", body?.toString())
            if (code !in 200..299) {
                val msg = runCatching { JSONObject(text).optString("message") }.getOrNull()?.ifBlank { null } ?: text.take(120).ifBlank { null }
                throw EmbyException(
                    when (code) {
                        401 -> "Seerr: API-Schlüssel im Sunflix-Plugin ungültig"
                        403 -> "Seerr: Dafür fehlt die Berechtigung"
                        409 -> "Wurde schon angefragt"
                        else -> "Seerr-Fehler ($code)${msg?.let { ": $it" } ?: ""}"
                    }
                )
            }
            return@withContext text
        }
        val conn = URL("$base/api/v1$path").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 10_000
            conn.readTimeout = 20_000
            if (cookie != null) conn.setRequestProperty("Cookie", cookie) else conn.setRequestProperty("X-Api-Key", apiKey)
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
                        401 -> if (cookie != null) "Seerr: Anmeldung abgelaufen – bitte in den Einstellungen neu anmelden" else "Seerr: API-Schlüssel ungültig"
                        403 -> "Seerr: Dafür fehlt dir die Berechtigung"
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

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    private fun mediaList(json: String, typeHint: String? = null): List<SeerrMedia> {
        val arr = JSONObject(json).optJSONArray("results") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { SeerrMedia.from(arr.getJSONObject(it), typeHint) }
    }

    /**
     * Viele Treffer zu einem Thema über TMDB-Stichwörter (z. B. „christmas“ → hunderte Weihnachtsfilme).
     */
    suspend fun byKeyword(keyword: String, pages: Int = 3, includeTv: Boolean = true, sortBy: String = "popularity.desc"): List<SeerrMedia> {
        val ids = runCatching {
            val arr = JSONObject(call("GET", "/search/keyword?query=${enc(keyword)}&page=1")).optJSONArray("results") ?: JSONArray()
            (0 until arr.length()).map { arr.getJSONObject(it) }
                .filter { it.optString("name").contains(keyword, true) }
                // genauer Treffer zuerst
                .sortedBy { if (it.optString("name").equals(keyword, true)) 0 else 1 }
                .take(3).map { it.optInt("id") }
        }.getOrDefault(emptyList())
        if (ids.isEmpty()) return emptyList()
        val kw = ids.joinToString("%7C")   // „|“ = ODER (Komma wäre UND → fast keine Treffer)
        val out = mutableListOf<SeerrMedia>()
        for (page in 1..pages) {
            runCatching { out += mediaList(call("GET", "/discover/movies?keywords=$kw&page=$page&sortBy=$sortBy&language=de"), "movie") }
            if (includeTv) runCatching { out += mediaList(call("GET", "/discover/tv?keywords=$kw&page=$page&sortBy=popularity.desc&language=de"), "tv") }
        }
        return out.distinctBy { it.type + it.tmdbId }
    }

    // ---- Entdecken ----
    suspend fun trending() = mediaList(call("GET", "/discover/trending?page=1&language=de"))
    suspend fun popularMovies() = mediaList(call("GET", "/discover/movies?page=1&language=de"), "movie")
    suspend fun popularSeries() = mediaList(call("GET", "/discover/tv?page=1&language=de"), "tv")
    suspend fun upcomingMovies() = mediaList(call("GET", "/discover/movies/upcoming?page=1&language=de"), "movie")
    /** Suche über mehrere Seiten (Seerr liefert 20 je Seite, darunter auch Personen). */
    suspend fun search(query: String, pages: Int = 3): List<SeerrMedia> {
        val out = mutableListOf<SeerrMedia>()
        for (page in 1..pages) {
            val json = runCatching { call("GET", "/search?query=${enc(query)}&page=$page&language=de") }.getOrNull() ?: break
            val list = mediaList(json)
            out += list
            val total = runCatching { JSONObject(json).optInt("totalPages", 1) }.getOrDefault(1)
            if (page >= total) break
        }
        return out.distinctBy { it.type + it.tmdbId }
    }

    /** Details inkl. Staffeln (bei Serien). */
    suspend fun details(type: String, tmdbId: Int): Pair<SeerrMedia?, List<SeerrSeason>> {
        val o = JSONObject(call("GET", "/$type/$tmdbId?language=de"))
        val media = SeerrMedia.from(o, type)
        val mediaInfo = o.optJSONObject("mediaInfo")
        val seasonStatus = mutableMapOf<Int, Int>()
        val infoSeasons = mediaInfo?.optJSONArray("seasons")
        for (i in 0 until (infoSeasons?.length() ?: 0)) {
            val s = infoSeasons!!.getJSONObject(i)
            val nr = s.optInt("seasonNumber")
            val st = s.optInt("status", 1)
            if (st > (seasonStatus[nr] ?: 0)) seasonStatus[nr] = st
        }
        // Auch laufende/genehmigte Anfragen berücksichtigen (manche Seerr-Versionen pflegen mediaInfo.seasons erst später)
        val infoRequests = mediaInfo?.optJSONArray("requests")
        for (i in 0 until (infoRequests?.length() ?: 0)) {
            val req = infoRequests!!.getJSONObject(i)
            if (req.optInt("status") == 3) continue // abgelehnt
            val reqSeasons = req.optJSONArray("seasons")
            for (j in 0 until (reqSeasons?.length() ?: 0)) {
                val nr = reqSeasons!!.getJSONObject(j).optInt("seasonNumber")
                if ((seasonStatus[nr] ?: 1) < 2) seasonStatus[nr] = 2
            }
        }
        val seasons = o.optJSONArray("seasons")?.let { a ->
            (0 until a.length()).map { a.getJSONObject(it) }
                .filter { it.optInt("seasonNumber") > 0 }
                .map {
                    val nr = it.optInt("seasonNumber")
                    SeerrSeason(nr, it.optString("name").ifBlank { "Staffel $nr" }, it.optInt("episodeCount"), seasonStatus[nr])
                }
        } ?: emptyList()
        return media to seasons
    }

    /** Trailer laut TMDB: (YouTube-Kennung, Name). */
    suspend fun trailers(type: String, tmdbId: Int): List<Pair<String, String>> {
        val list = JSONObject(call("GET", "/$type/$tmdbId?language=de")).optJSONArray("relatedVideos") ?: return emptyList()
        return (0 until list.length()).mapNotNull { list.optJSONObject(it) }
            .filter { it.optString("site").equals("YouTube", true) && it.optString("type") in listOf("Trailer", "Teaser") }
            .sortedBy { if (it.optString("type") == "Trailer") 0 else 1 }
            .mapNotNull { v -> v.optString("key").takeIf { Regex("[\\w-]{11}").matches(it) }?.let { it to v.optString("name") } }
    }

    /** Sucht einen Film; bevorzugt den Treffer mit passendem Jahr. */
    suspend fun findMovie(title: String, year: Int?): SeerrMovie? =
        find(title, year, "movie")?.let { SeerrMovie(it.tmdbId, it.title, it.year, it.status) }

    /** Sucht Film oder Serie; bevorzugt passendes Jahr. */
    suspend fun find(title: String, year: Int?, type: String? = null): SeerrMedia? {
        val hits = search(title, pages = 1).filter { type == null || it.type == type }
        return hits.firstOrNull { year != null && it.year == year }
            ?: hits.firstOrNull { year != null && it.year != null && kotlin.math.abs(it.year - year) <= 1 }
            ?: hits.firstOrNull()
    }

    suspend fun requestMovie(tmdbId: Int) {
        call("POST", "/request", JSONObject().put("mediaType", "movie").put("mediaId", tmdbId))
    }

    /** Serie anfragen – bestimmte Staffeln oder (leer) alle. */
    suspend fun requestSeries(tmdbId: Int, seasons: List<Int>) {
        val body = JSONObject().put("mediaType", "tv").put("mediaId", tmdbId)
        if (seasons.isEmpty()) body.put("seasons", "all") else body.put("seasons", JSONArray(seasons))
        call("POST", "/request", body)
    }

    suspend fun request(media: SeerrMedia, seasons: List<Int> = emptyList()) =
        if (media.type == "movie") requestMovie(media.tmdbId) else requestSeries(media.tmdbId, seasons)

    // ---- Anfragen ----
    suspend fun requests(take: Int = 40): List<SeerrRequest> {
        val arr = JSONObject(call("GET", "/request?take=$take&skip=0&sort=added&filter=all")).optJSONArray("results") ?: JSONArray()
        return (0 until arr.length()).map { i ->
            val r = arr.getJSONObject(i)
            val m = r.optJSONObject("media") ?: JSONObject()
            val dl = m.optJSONArray("downloadStatus")?.let { a ->
                (0 until a.length()).map { a.getJSONObject(it) }.map { d ->
                    val size = d.optDouble("size", 0.0)
                    val left = d.optDouble("sizeLeft", 0.0)
                    SeerrDownload(
                        title = d.optString("title"),
                        percent = if (size > 0) ((size - left) / size).toFloat().coerceIn(0f, 1f) else 0f,
                        timeLeft = d.str("timeLeft"),
                    )
                }
            } ?: emptyList()
            SeerrRequest(
                id = r.optInt("id"),
                status = r.optInt("status"),
                tmdbId = m.optInt("tmdbId"),
                type = m.optString("mediaType", r.optString("type")),
                mediaStatus = m.optInt("status"),
                requestedBy = r.optJSONObject("requestedBy")?.let { it.str("displayName") ?: it.str("username") } ?: "?",
                createdAt = r.str("createdAt"),
                seasons = r.optJSONArray("seasons")?.let { a -> (0 until a.length()).map { a.getJSONObject(it).optInt("seasonNumber") } } ?: emptyList(),
                downloads = dl,
                serverItemId = m.str("jellyfinMediaId") ?: m.str("embyMediaId"),
            )
        }
    }

    private val detailCache = mutableMapOf<String, SeerrMedia?>()

    /** Titel/Poster zu Anfragen nachladen (Seerr liefert sie dort nicht mit). */
    suspend fun withDetails(list: List<SeerrRequest>): List<SeerrRequest> {
        list.forEach { r ->
            val key = "${r.type}:${r.tmdbId}"
            r.details = detailCache.getOrPut(key) { runCatching { details(r.type, r.tmdbId).first }.getOrNull() }
        }
        return list
    }

    suspend fun approve(requestId: Int) { call("POST", "/request/$requestId/approve") }
    suspend fun decline(requestId: Int) { call("POST", "/request/$requestId/decline") }

    companion object {
        /** Admins nutzen den API-Schlüssel, alle anderen ihre eigene Seerr-Anmeldung. */
        fun fromSettings(s: Settings): SeerrClient? {
            // Admins: über das Sunflix-Plugin, der Schlüssel bleibt auf dem Server
            if (ServerPlugin.seerr) return SeerrClient("plugin", "", viaServer = true)
            val url = s.seerrUrl.ifBlank { ServerPlugin.info?.seerrUrl ?: "" }
            if (url.isBlank()) return null
            if (AdminState.isAdmin && s.seerrKey.isNotBlank()) return SeerrClient(url, s.seerrKey)
            if (s.seerrCookie.isNotBlank() && s.seerrCookieUser == AdminState.userId) return SeerrClient(url, "", s.seerrCookie)
            return null
        }

        /** Mit dem Emby-/Jellyfin-Konto bei Seerr anmelden. Liefert das Sitzungs-Cookie. */
        suspend fun login(url: String, username: String, password: String): String = withContext(Dispatchers.IO) {
            val base = url.trim().trimEnd('/').let { if (it.startsWith("http")) it else "http://$it" }
            val conn = URL("$base/api/v1/auth/jellyfin").openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "POST"
                conn.connectTimeout = 10_000
                conn.readTimeout = 20_000
                conn.instanceFollowRedirects = false
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(JSONObject().put("username", username).put("password", password).toString().toByteArray()) }
                val code = conn.responseCode
                if (code !in 200..299) throw EmbyException(
                    when (code) {
                        401, 403 -> "Seerr: Benutzer oder Passwort falsch – oder dein Konto ist in Seerr nicht freigeschaltet"
                        else -> "Seerr-Anmeldung fehlgeschlagen ($code)"
                    }
                )
                conn.headerFields.entries.filter { it.key.equals("Set-Cookie", ignoreCase = true) }
                    .flatMap { it.value }.map { it.substringBefore(';') }
                    .firstOrNull { it.startsWith("connect.sid") }
                    ?: throw EmbyException("Seerr hat keine Sitzung zurückgegeben")
            } finally { conn.disconnect() }
        }
    }
}
