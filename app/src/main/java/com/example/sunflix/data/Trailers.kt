package com.example.sunflix.data

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs
import kotlin.math.ceil

/** Ein Trailer: Datei auf dem Server ([local]) oder YouTube-Video ([videoId]). */
data class Trailer(
    val title: String,
    val german: Boolean,
    val videoId: String? = null,
    val local: EmbyItem? = null,
    val channel: String? = null,
    val duration: String? = null,
)

/** [best] = sofort abspielen (deutsch oder, wie bei Emby, der hinterlegte); sonst stehen unsichere Treffer in [others]. */
data class TrailerResult(val best: Trailer?, val others: List<Trailer>, val search: String, /** Ersatz, falls sich [best] nicht abspielen lässt */ val spare: List<String> = emptyList())

/**
 * 🎞 Deutschen Trailer zu einem Film oder einer Serie finden:
 * 1. deutsche Datei auf dem Server, 2. KinoCheck (deutsche Kinotrailer, ohne Schlüssel), 3. die in Emby bzw. Seerr hinterlegten Trailer,
 * 4. nur mit YouTube-Schlüssel im Sunflix-Server: Suche auf YouTube. Gibt es keinen deutschen, läuft wie bei Emby der hinterlegte.
 */
class Trailers(private val context: Context, private val client: EmbyClient) {

    suspend fun find(item: EmbyItem): TrailerResult {
        val prefs = context.applicationContext.getSharedPreferences("sunflix_trailers", Context.MODE_PRIVATE)
        val info = client.trailerInfo(item.id)
        val names = listOfNotNull(item.name, info.originalTitle).distinct()
        val series = item.type == "Series"
        val search = listOfNotNull(item.name, item.year?.toString()?.takeUnless { series }, if (series) "Serie" else null, "Trailer Deutsch German").joinToString(" ")

        val local = attempt { client.localTrailers(item.id) }.orEmpty().map { t ->
            val german = attempt { client.mediaSource(t.id) }?.audioTracks.orEmpty().any { it.language?.lowercase() in GERMAN }
            Trailer(t.name, german || isGerman(t.name, null), local = t)
        }
        local.firstOrNull { it.german }?.let { return TrailerResult(it, emptyList(), search) }

        val blocked = prefs.getStringSet("blocked", emptySet()).orEmpty()
        prefs.getString(item.id, null)?.let { saved ->
            runCatching { JSONObject(saved) }.getOrNull()?.takeIf { System.currentTimeMillis() - it.optLong("t") < KEEP_MS }
                ?.let { return TrailerResult(Trailer(it.getString("n"), true, videoId = it.getString("id")), emptyList(), search) }
        }

        // Hinterlegte Trailer gehören sicher zum Titel – nur die Sprache ist offen
        val known = LinkedHashMap<String, String>()
        info.urls.forEach { (url, name) -> videoId(url)?.let { known.putIfAbsent(it, name) } }
        info.tmdbId?.let { id ->
            attempt { SeerrClient.fromSettings(Settings(context))?.trailers(if (series) "tv" else "movie", id) }
                ?.forEach { (key, name) -> known.putIfAbsent(key, name) }
        }
        blocked.forEach { known.remove(it) }
        val kinoAll = attempt { kinoCheck(info, series) }.orEmpty().filter { it.videoId !in blocked }
        val kino = kinoAll.firstOrNull()
        fun spare(best: Trailer) = (kinoAll.mapNotNull { it.videoId } + known.keys).distinct() - setOfNotNull(best.videoId)
        val stored = if (kino == null) describe(known) else emptyList()
        val found = kino ?: stored.firstOrNull { it.german } ?: run {
            val hits = if (YouTube.available) attempt { YouTube.search(search) }.orEmpty().filter { it.id !in blocked } else emptyList()
            val rated = hits.mapNotNull { v -> rate(v, names, item.year)?.let { v to it } }
            rated.filter { it.second.sure && it.second.german }.maxByOrNull { it.second.points }?.first?.let { trailer(it, true) }
                ?: if (rated.none { it.second.german } && (local + stored).isNotEmpty()) return (local + stored).first().let { TrailerResult(it, emptyList(), search, spare(it)) }
                else return TrailerResult(null, (local + stored + rated.sortedByDescending { it.second.points }.map { (v, r) -> trailer(v, r.german) })
                    .distinctBy { it.videoId ?: it.local?.id }.sortedByDescending { it.german }.take(8), search)
        }
        prefs.edit().putString(item.id, JSONObject().put("id", found.videoId).put("n", found.title).put("t", System.currentTimeMillis()).toString()).apply()
        return TrailerResult(found, emptyList(), search, spare(found))
    }

    /** Freie Trailer-Auskunft von KinoCheck über die TMDB- bzw. IMDb-Kennung (1000 Anfragen am Tag ohne Schlüssel). */
    private suspend fun kinoCheck(info: EmbyClient.TrailerInfo, series: Boolean): List<Trailer> = withContext(Dispatchers.IO) {
        val id = info.tmdbId?.let { "tmdb_id=$it" } ?: info.imdbId?.let { "imdb_id=$it" } ?: return@withContext emptyList()
        val conn = URL("https://api.kinocheck.com/${if (series) "shows" else "movies"}?$id&language=de&categories=Trailer").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 8_000; conn.readTimeout = 8_000
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", "Sunflix/${com.example.sunflix.BuildConfig.VERSION_NAME} (https://github.com/${com.example.sunflix.BuildConfig.GITHUB_REPO})")
            if (conn.responseCode != 200) emptyList() else fromKinoCheck(conn.inputStream.bufferedReader().use { it.readText() })
        } finally { conn.disconnect() }
    }

    /** Titel und Sprache der hinterlegten Videos; gelöschte fallen weg. */
    private suspend fun describe(known: Map<String, String>): List<Trailer> {
        if (known.isEmpty()) return emptyList()
        val ids = known.keys.take(12)
        if (YouTube.available) attempt { YouTube.videos(ids) }?.let { list ->
            return list.map { v -> trailer(v, isGerman(v.title, v.audioLanguage) || isGerman(known[v.id].orEmpty(), v.audioLanguage)) }
        }
        return coroutineScope {
            ids.map { id -> async(Dispatchers.IO) { oEmbed(id, known[id].orEmpty())?.let { (title, channel) ->
                Trailer(title, isGerman(title, null) || isGerman(known[id].orEmpty(), null), videoId = id, channel = channel)
            } } }.awaitAll().filterNotNull()
        }
    }

    /** Öffentliche YouTube-Auskunft ohne Schlüssel: Titel und Kanal. null = gelöscht oder privat; keine Antwort = [name] aus Emby. */
    private suspend fun oEmbed(id: String, name: String): Pair<String, String?>? = withContext(Dispatchers.IO) {
        val unknown: Pair<String, String?> = name.ifBlank { "Trailer" } to null
        runCatching {
            val watch = URLEncoder.encode("https://www.youtube.com/watch?v=$id", "UTF-8")
            val conn = URL("https://www.youtube.com/oembed?format=json&url=$watch").openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 8_000; conn.readTimeout = 8_000
                if (conn.responseCode in listOf(400, 403, 404)) null else if (conn.responseCode != 200) unknown
                else JSONObject(conn.inputStream.bufferedReader().use { it.readText() }).let { it.getString("title") to it.optString("author_name").ifBlank { null } }
            } finally { conn.disconnect() }
        }.getOrDefault(unknown)
    }

    private fun trailer(v: YtVideo, german: Boolean) = Trailer(v.title, german, videoId = v.id, channel = v.channel, duration = v.duration)

    private suspend fun <T> attempt(block: suspend () -> T): T? = try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }

    internal data class Rating(val german: Boolean, val sure: Boolean, val points: Double)

    companion object {
        private const val KEEP_MS = 60L * 24 * 3600 * 1000
        private val GERMAN = setOf("de", "ger", "deu", "german", "deutsch")

        /** Trailer lässt sich nicht (mehr) abspielen → nie wieder vorschlagen und neu suchen. */
        fun block(context: Context, videoId: String) {
            val prefs = context.applicationContext.getSharedPreferences("sunflix_trailers", Context.MODE_PRIVATE)
            prefs.edit().putStringSet("blocked", (prefs.getStringSet("blocked", emptySet()).orEmpty() + videoId).toList().takeLast(500).toSet()).apply()
            prefs.all.filterValues { (it as? String)?.contains("\"$videoId\"") == true }.keys.forEach { prefs.edit().remove(it).apply() }
        }

        internal fun fromKinoCheck(text: String): List<Trailer> {
            val o = JSONObject(text)
            val videos = o.optJSONArray("videos")
            return (listOf(o.optJSONObject("trailer")) + (0 until (videos?.length() ?: 0)).map { videos!!.optJSONObject(it) }).filterNotNull()
                .filter { it.optString("language") == "de" && Regex("[\\w-]{11}").matches(it.optString("youtube_video_id")) }
                .map { Trailer(it.optString("title"), true, videoId = it.getString("youtube_video_id"), channel = "KinoCheck") }.distinctBy { it.videoId }
        }

        internal fun videoId(url: String): String? =
            Regex("""(?:[?&]v=|youtu\.be/|/embed/|/shorts/|video_?id=)([\w-]{11})(?![\w-])""", RegexOption.IGNORE_CASE).find(url)?.groupValues?.get(1)

        private val SAYS_GERMAN = Regex("""\b(deutsch(e|er|es)?|german|offizielle[rs]?|synchronisiert)\b""")
        private val ONLY_SUBTITLES = Regex("""\b(untertiteln?|omu|omeu|ov|subbed|subs?|subtitles?|subtitled|originalversion|originalfassung|englisch(er)?)\b""")

        /** Deutscher Ton? Der Titel zählt mehr als die Angabe des Kanals; „deutsche Untertitel“ reicht nicht. */
        internal fun isGerman(title: String, audioLanguage: String?): Boolean {
            val t = title.lowercase()
            if (ONLY_SUBTITLES.containsMatchIn(t)) return false
            return SAYS_GERMAN.containsMatchIn(t) || audioLanguage?.lowercase()?.startsWith("de") == true
        }

        private val NOT_A_TRAILER = Regex("""\b(reaction|reagiert|review|kritik|parod(y|ie)|fan ?-?made|concept|konzept|gameplay|game|spiel|soundtrack|ost|honest|erkl(ä|ae)rt|analyse|breakdown|making of|interview|lego)\b""")
        private val FILLER = setOf("trailer", "teaser", "official", "offizieller", "offizielle", "offizielles", "deutsch", "deutscher", "german", "hd", "uhd", "4k", "neu", "neuer", "new", "der",
            "die", "das", "the", "film", "movie", "kino", "kinotrailer", "clip", "clips", "exklusiv", "exclusive", "final", "finaler", "staffel", "season", "serie", "series", "netflix", "ab", "jetzt", "im", "in", "to")
        private val ROMAN = mapOf("ii" to 2, "iii" to 3, "iv" to 4, "v" to 5, "vi" to 6, "vii" to 7, "viii" to 8, "ix" to 9)

        internal fun words(text: String): List<String> = java.text.Normalizer.normalize(text.lowercase().replace("ß", "ss").replace("&", " und "), java.text.Normalizer.Form.NFD)
            .replace(Regex("""\p{M}+|['’`]"""), "").split(Regex("""[^\p{L}\p{N}]+""")).filter { it.isNotEmpty() }
            .map { ROMAN[it]?.toString() ?: it }              // „Rocky II“ = „Rocky 2“

        private fun year(w: String) = w.toIntOrNull()?.takeIf { w.length == 4 && it in 1900..2100 }
        private fun part(w: String) = w.toIntOrNull()?.takeIf { it in 2..30 }

        /** Passt das gefundene Video zum Titel? null = nein. „sure“ nur, wenn eine Verwechslung (Fortsetzung, Neuauflage) unwahrscheinlich ist. */
        internal fun rate(v: YtVideo, names: List<String>, year: Int?): Rating? {
            val low = v.title.lowercase()
            if (!Regex("""trailer|teaser""").containsMatchIn(low)) return null
            // „Lego“, „Game“ … sind nur ein Ausschlussgrund, wenn sie nicht zum Filmtitel gehören
            if (NOT_A_TRAILER.findAll(low).any { m -> names.none { m.value in it.lowercase() } }) return null
            val seconds = v.duration?.split(":")?.mapNotNull { it.toIntOrNull() }?.fold(0) { a, b -> a * 60 + b }
            if (seconds != null && seconds !in 15..360 || v.live) return null

            val all = words(v.title)
            val head = all.takeWhile { "trailer" !in it && "teaser" !in it }
            return names.mapNotNull { name ->
                val film = words(name)
                if (film.isEmpty()) return@mapNotNull null
                fun hits(list: List<String>) = film.count { it in list }
                val needed = ceil(film.size * 0.7).toInt()
                // Üblich ist „TITEL Trailer …“; dahinter stehen Zusätze wie „Trailer 2“ oder der Kanal
                val part = if (hits(head) >= needed) head else all
                if (hits(part) < needed) return@mapNotNull null
                val years = all.filter { it !in film }.mapNotNull(::year)
                if (year != null && years.isNotEmpty() && years.none { abs(it - year) <= 1 }) return@mapNotNull null
                if (part === head && head.mapNotNull(::part).toSet() != film.mapNotNull(::part).toSet()) return@mapNotNull null
                val extra = part.filter { it !in film && it !in FILLER && year(it) == null && part(it) == null }
                val rightYear = years.isNotEmpty() && year != null
                val german = isGerman(v.title, v.audioLanguage)
                Rating(german, sure = part === head && (extra.isEmpty() || rightYear || film.size >= 3),
                    points = hits(part).toDouble() / film.size * 3 - extra.size * 0.3 + (if (rightYear) 1.0 else 0.0) + (if (german) 2.0 else 0.0) +
                        (if ("trailer" in low) 1.0 else 0.0) + Math.log10((v.views ?: 0L) + 1.0) * 0.15)
            }.maxByOrNull { it.points }
        }
    }
}
