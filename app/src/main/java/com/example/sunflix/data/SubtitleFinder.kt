package com.example.sunflix.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * 💬 Holt fehlende deutsche Untertitel für Filme und Folgen. Suche und Download laufen über den Untertitel-Dienst von
 * Emby/Jellyfin (z. B. Open Subtitles); die Datei legt der Server neben den Film. Neues zuerst, bis das Tageslimit erreicht ist.
 */
internal class SubtitleFinder(
    private val client: EmbyClient, private val state: AutoState, private val status: (String) -> Unit, private val save: suspend () -> Unit,
) {
    suspend fun run(): String {
        status("💬 Suche Filme und Folgen ohne deutsche Untertitel …")
        val now = System.currentTimeMillis()
        // Erfolglose nach 30 Tagen noch einmal versuchen
        if (now - state.long("subsReset") > 30L * 24 * 3600_000) { state.put("subsSeen", ""); state.put("subsReset", now.toString()) }
        val seen = state.seen("subsSeen")
        val missing = missing()
        val todo = missing.filter { AutoState.mark(it.getString("Id")) !in seen }
        var loaded = 0; var searched = 0; var hits = 0; var failures = 0
        var problem: String? = null
        val tried = ArrayList<String>()
        for (o in todo.take(MAX_SEARCH)) {
            status("💬 Deutsche Untertitel … ${searched + 1}/${minOf(todo.size, MAX_SEARCH)} · $loaded geladen")
            val id = o.getString("Id")
            val source = o.objects("MediaSources").firstOrNull()?.str("Id") ?: id
            searched++
            val best = try {
                val found = client.rawGet("/Items/$id/RemoteSearch/Subtitles/ger?MediaSourceId=${enc(source)}")
                val list = JSONArray(found).let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }
                if (list.isNotEmpty()) hits++
                choose(list, o.str("Path"))
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                if (++failures >= 3) { problem = "Die Untertitel-Suche antwortet nicht: ${e.message}"; break }
                continue
            }
            if (best != null) {
                try {
                    client.rawPost("/Items/$id/RemoteSearch/Subtitles/${enc(best.getString("Id"))}?MediaSourceId=${enc(source)}")
                    loaded++; failures = 0
                } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    if (++failures >= 3) { problem = "Tageslimit des Untertitel-Dienstes vermutlich erreicht, morgen geht es weiter"; break }
                    continue
                }
            }
            tried += id
            if (searched >= 25 && hits == 0) {
                // Nichts abhaken: Sobald ein Dienst eingerichtet ist, wird alles noch einmal gesucht
                problem = "Kein einziger Treffer. Ist in Emby ein Untertitel-Dienst eingerichtet (Plugin „Open Subtitles“ mit deinem Zugang)?"
                break
            }
            if (hits > 0 && searched % 20 == 0) { tried.mapTo(seen) { AutoState.mark(it) }; state.putSeen("subsSeen", seen); save() }
            delay(400)
        }
        if (hits > 0) { tried.mapTo(seen) { AutoState.mark(it) }; state.putSeen("subsSeen", seen) }
        state.put("subsLast", now.toString())
        return buildString {
            append("✓ $loaded deutsche Untertitel geladen · ${missing.size - loaded} Titel noch ohne")
            if (problem == null && todo.size > searched) append("\n${todo.size - searched} weitere beim nächsten Lauf")
            problem?.let { append("\n⚠ $it") }
        }
    }

    private suspend fun missing(): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        var start = 0
        while (true) {
            val page = withContext(Dispatchers.Default) {
                JSONObject(client.rawGet("/Users/${client.userId}/Items?Recursive=true&IncludeItemTypes=Movie,Episode&Fields=MediaSources,Path&EnableImages=false" +
                    "&SortBy=DateCreated&SortOrder=Descending&StartIndex=$start&Limit=$PAGE")).objects("Items")
            }
            out += page.filter { needs(it) }.map { o -> JSONObject().put("Id", o.getString("Id")).put("Path", o.str("Path"))
                .put("MediaSources", JSONArray(o.objects("MediaSources").take(1).map { JSONObject().put("Id", it.str("Id")) })) }
            start += page.size
            if (page.size < PAGE) return out
            status("💬 Prüfe Mediathek … $start Titel")
        }
    }

    companion object {
        private const val PAGE = 500
        private const val MAX_SEARCH = 300
        private val GERMAN = setOf("de", "deu", "ger", "german", "deutsch")
        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

        /** Echte Datei ohne vollständige deutsche Untertitel? „Forced“ (nur fremdsprachige Stellen) zählt nicht. */
        internal fun needs(o: JSONObject): Boolean {
            if (o.optString("LocationType") == "Virtual") return false
            val source = o.objects("MediaSources").firstOrNull() ?: return false
            return source.objects("MediaStreams").none { it.optString("Type") == "Subtitle" && it.str("Language")?.lowercase() in GERMAN && !it.optBoolean("IsForced") }
        }

        private fun words(s: String?) = s.orEmpty().lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 1 }.toSet()

        /** Bester Treffer: genau diese Datei, dann gleiche Veröffentlichung (passt zeitlich), dann am häufigsten geladen. */
        internal fun choose(list: List<JSONObject>, path: String?): JSONObject? {
            val file = words(path.orEmpty().substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.'))
            return list.filter { o ->
                !o.str("Id").isNullOrBlank() && !o.optBoolean("IsForced") && !o.optBoolean("Forced") && !Regex("\\bforced\\b", RegexOption.IGNORE_CASE).containsMatchIn(o.str("Name").orEmpty()) &&
                    (listOf("Language", "ThreeLetterISOLanguageName").mapNotNull { o.str(it)?.lowercase() }.let { l -> l.isEmpty() || l.any { it in GERMAN } })
            }.maxByOrNull { o ->
                val name = words(o.str("Name"))
                val same = if (file.isEmpty() || name.isEmpty()) 0.0 else name.count { it in file }.toDouble() / name.size
                (if (o.optBoolean("IsHashMatch")) 100.0 else 0.0) + same * 10 + Math.log10(o.optDouble("DownloadCount", 0.0).coerceAtLeast(0.0) + 1)
            }
        }
    }
}
