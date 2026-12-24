package com.example.sunflix.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

data class YtVideo(
    val id: String,
    val title: String,
    val channel: String,
    val thumb: String,
    val duration: String? = null,
    val views: Long? = null,
    val live: Boolean = false,
    /** Sprache des Tons laut Kanal (de, en-US …), oft nicht angegeben */
    val audioLanguage: String? = null,
)

/**
 * YouTube über das Sunflix-Plugin (YouTube Data API v3, Schlüssel liegt auf dem Server).
 * Abgespielt wird mit der offiziellen YouTube-App bzw. im Browser.
 */
object YouTube {
    val available: Boolean get() = ServerPlugin.info?.youTube == true
    val channels: List<String> get() = ServerPlugin.info?.youTubeChannels.orEmpty()

    /** Kategorien für die Reihen (YouTube-Kategorie-IDs, Deutschland). */
    val CATEGORIES = listOf(
        "10" to "🎵 Musik", "20" to "🎮 Gaming", "24" to "🎭 Unterhaltung", "23" to "😂 Comedy",
        "1" to "🎬 Film & Animation", "28" to "🔬 Wissenschaft & Technik", "17" to "⚽ Sport", "25" to "📰 Nachrichten",
    )

    // Kleiner Zwischenspeicher – schont das Tageskontingent der API
    private val cache = HashMap<String, Pair<Long, Any>>()
    @Suppress("UNCHECKED_CAST")
    private suspend fun <T : Any> cached(key: String, minutes: Int = 30, load: suspend () -> T): T {
        cache[key]?.let { (t, v) -> if (System.currentTimeMillis() - t < minutes * 60_000L) return v as T }
        return load().also { cache[key] = System.currentTimeMillis() to it }
    }

    private suspend fun api(path: String): JSONObject = withContext(Dispatchers.IO) {
        val (code, body) = ServerPlugin.youTubeBlocking(path)
        if (code !in 200..299) {
            val msg = runCatching { JSONObject(body).getJSONObject("error").optString("message") }.getOrNull()
            throw EmbyException(
                when {
                    code == 503 -> body
                    code == 403 && msg?.contains("quota", true) == true -> "YouTube-Tageskontingent aufgebraucht – morgen wieder"
                    code == 400 || code == 403 -> "YouTube-Schlüssel ungültig oder API nicht aktiviert"
                    else -> "YouTube-Fehler ($code)${msg?.let { ": $it" } ?: ""}"
                }
            )
        }
        JSONObject(body)
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    suspend fun trending(categoryId: String? = null): List<YtVideo> = cached("trend:$categoryId") {
        parseVideos(api("/videos?part=snippet,contentDetails,statistics&chart=mostPopular&regionCode=DE&hl=de&maxResults=30" +
            (categoryId?.let { "&videoCategoryId=$it" } ?: "")))
    }

    suspend fun search(query: String): List<YtVideo> = cached("search:${query.lowercase()}", 60) {
        val res = api("/search?part=snippet&type=video&maxResults=30&regionCode=DE&relevanceLanguage=de&safeSearch=moderate&q=${enc(query)}")
        val ids = res.optJSONArray("items").objects().mapNotNull { it.optJSONObject("id")?.optString("videoId")?.ifBlank { null } }
        details(ids)
    }

    /** Neueste Videos eines Kanals (@handle oder Kanal-ID). Liefert Kanalname + Videos. */
    suspend fun channel(handleOrId: String): Pair<String, List<YtVideo>> = cached("ch:$handleOrId") {
        val h = handleOrId.trim().removePrefix("https://www.youtube.com/").removePrefix("youtube.com/")
        val q = if (h.startsWith("UC") && !h.startsWith("@")) "id=${enc(h)}" else "forHandle=${enc(if (h.startsWith("@")) h else "@$h")}"
        val ch = api("/channels?part=snippet,contentDetails&$q").optJSONArray("items").objects().firstOrNull()
            ?: throw EmbyException("Kanal „$handleOrId“ nicht gefunden")
        val title = ch.optJSONObject("snippet")?.optString("title") ?: handleOrId
        val uploads = ch.optJSONObject("contentDetails")?.optJSONObject("relatedPlaylists")?.optString("uploads")
            ?: return@cached title to emptyList<YtVideo>()
        val items = api("/playlistItems?part=contentDetails&maxResults=20&playlistId=${enc(uploads)}").optJSONArray("items").objects()
        title to details(items.mapNotNull { it.optJSONObject("contentDetails")?.optString("videoId") })
    }

    /** Angaben zu bekannten Videos (kostet kaum Kontingent); gelöschte fehlen im Ergebnis. */
    suspend fun videos(ids: List<String>): List<YtVideo> = cached("videos:$ids", 60) { details(ids) }

    private suspend fun details(ids: List<String>): List<YtVideo> {
        if (ids.isEmpty()) return emptyList()
        val byId = parseVideos(api("/videos?part=snippet,contentDetails,statistics&hl=de&id=${ids.take(50).joinToString(",")}"))
            .associateBy { it.id }
        return ids.mapNotNull { byId[it] }
    }

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    private fun parseVideos(json: JSONObject): List<YtVideo> = json.optJSONArray("items").objects().mapNotNull { v ->
        val sn = v.optJSONObject("snippet") ?: return@mapNotNull null
        val thumbs = sn.optJSONObject("thumbnails")
        val thumb = listOf("maxres", "standard", "high", "medium", "default")
            .firstNotNullOfOrNull { thumbs?.optJSONObject(it)?.optString("url")?.ifBlank { null } } ?: ""
        YtVideo(
            id = v.optString("id"),
            title = sn.optJSONObject("localized")?.optString("title")?.ifBlank { null } ?: sn.optString("title"),
            channel = sn.optString("channelTitle"),
            thumb = thumb,
            duration = v.optJSONObject("contentDetails")?.optString("duration")?.let(::prettyDuration),
            views = v.optJSONObject("statistics")?.optString("viewCount")?.toLongOrNull(),
            live = sn.optString("liveBroadcastContent") == "live",
            audioLanguage = sn.optString("defaultAudioLanguage").ifBlank { null },
        )
    }

    /** ISO-8601 (PT1H2M3S) → „1:02:03“ */
    fun prettyDuration(iso: String): String? {
        val m = Regex("""PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?""").matchEntire(iso) ?: return null
        val (h, mi, se) = m.destructured
        val hh = h.toIntOrNull() ?: 0; val mm = mi.toIntOrNull() ?: 0; val ss = se.toIntOrNull() ?: 0
        if (hh == 0 && mm == 0 && ss == 0) return null
        return if (hh > 0) "%d:%02d:%02d".format(hh, mm, ss) else "%d:%02d".format(mm, ss)
    }

    fun prettyViews(n: Long): String = when {
        n >= 1_000_000_000 -> "%.1f Mrd. Aufrufe".format(java.util.Locale.GERMANY, n / 1e9)
        n >= 1_000_000 -> "%.1f Mio. Aufrufe".format(java.util.Locale.GERMANY, n / 1e6)
        n >= 1_000 -> "${n / 1000} Tsd. Aufrufe"
        else -> "$n Aufrufe"
    }

    /** In der YouTube-App (Handy/Fernseher) bzw. im Browser (Windows) abspielen. */
    fun play(context: Context, video: YtVideo) = open(context, video.id)

    fun open(context: Context, videoId: String) = browse(context, "https://www.youtube.com/watch?v=$videoId")

    fun openSearch(context: Context, query: String) = browse(context, "https://www.youtube.com/results?search_query=${enc(query)}")

    private fun browse(context: Context, url: String) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}
