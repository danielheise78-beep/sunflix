package com.example.sunflix.data

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import kotlin.random.Random

/** Ein abspielbarer Programmpunkt (Film oder Folge). */
data class ChannelEntry(val id: String, val title: String, val runtimeMs: Long, val rating: String?)

/** Ein Themensender aus der eigenen Sammlung. */
data class Channel(
    val id: String,
    val name: String,
    val emoji: String,
    val description: String,
    val entries: List<ChannelEntry>,
)

/** Sendung im Programm mit Start- und Endzeit. */
data class Program(val entry: ChannelEntry, val startMs: Long, val endMs: Long) {
    fun offsetAt(now: Long) = (now - startMs).coerceAtLeast(0)
    fun progressAt(now: Long) = ((now - startMs).toFloat() / (endMs - startMs)).coerceIn(0f, 1f)
}

/** Speichert die Sender lokal (JSON in den App-Einstellungen). */
class ChannelStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("sunflix_tv", Context.MODE_PRIVATE)

    fun load(): List<Channel> = runCatching {
        val arr = JSONArray(prefs.getString("channels", "[]"))
        List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            val e = o.getJSONArray("entries")
            Channel(
                id = o.getString("id"),
                name = o.getString("name"),
                emoji = o.optString("emoji", "📺"),
                description = o.optString("description"),
                entries = List(e.length()) { j ->
                    val x = e.getJSONObject(j)
                    ChannelEntry(
                        x.getString("id"), x.getString("title"), x.getLong("ms"),
                        if (x.isNull("rating")) null else x.optString("rating").ifBlank { null }
                    )
                }
            )
        }
    }.getOrDefault(emptyList())

    fun save(channels: List<Channel>) {
        val arr = JSONArray()
        channels.forEach { c ->
            val e = JSONArray()
            c.entries.forEach { x ->
                e.put(JSONObject().put("id", x.id).put("title", x.title).put("ms", x.runtimeMs).put("rating", x.rating ?: JSONObject.NULL))
            }
            arr.put(
                JSONObject().put("id", c.id).put("name", c.name).put("emoji", c.emoji)
                    .put("description", c.description).put("entries", e)
            )
        }
        prefs.edit { putString("channels", arr.toString()) }
    }

    fun byId(id: String): Channel? = load().firstOrNull { it.id == id }
}

/**
 * Programmplan wie beim echten Fernsehen: Jeden Tag ab 0 Uhr läuft eine gemischte
 * Reihenfolge, die für alle Geräte und Neustarts am selben Tag gleich ist.
 */
object TvSchedule {
    private const val DEFAULT_RUNTIME = 30 * 60_000L

    private fun playable(channel: Channel) =
        channel.entries.filter { KidsMode.allowsRating(it.rating) || (it.rating == null && KidsMode.showUnrated) }

    /** Sendungen ab der aktuell laufenden, maximal [count] Stück. */
    fun programs(channel: Channel, now: Long = System.currentTimeMillis(), count: Int = 4): List<Program> {
        val entries = playable(channel)
        if (entries.isEmpty()) return emptyList()

        val day = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val dayStart = day.timeInMillis
        val seed = channel.id.hashCode() * 31 + day.get(Calendar.DAY_OF_YEAR) + day.get(Calendar.YEAR) * 400
        val order = entries.shuffled(Random(seed))

        var t = dayStart
        var i = 0
        // vorspulen bis zur laufenden Sendung
        while (true) {
            val len = order[i % order.size].runtimeMs.takeIf { it > 60_000 } ?: DEFAULT_RUNTIME
            if (t + len > now) break
            t += len
            i++
        }
        return List(count) { k ->
            val e = order[(i + k) % order.size]
            val len = e.runtimeMs.takeIf { it > 60_000 } ?: DEFAULT_RUNTIME
            val start = t
            t += len
            Program(e, start, start + len)
        }
    }

    fun now(channel: Channel, now: Long = System.currentTimeMillis()): Program? = programs(channel, now, 1).firstOrNull()
}

/** Baut Sender – per KI aus der Sammlung, ohne KI nach Genres. */
class ChannelBuilder(private val client: EmbyClient, private val ai: AiClient?) {

    suspend fun build(onStatus: (String) -> Unit): List<Channel> {
        onStatus("Lese deine Mediathek …")
        val catalog = CatalogCache.get(client).filter { !it.isIso && !it.isDiscFolder }
        if (catalog.isEmpty()) throw EmbyException("Keine abspielbaren Filme oder Serien gefunden")

        val plans: List<Triple<Triple<String, String, String>, List<EmbyItem>, Int>> = try {
            if (ai == null) throw IllegalStateException()
            onStatus("KI plant deine Sender …")
            ai.planChannels(catalog).mapIndexed { i, (meta, items) -> Triple(meta, items, i) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            genreChannels(catalog).mapIndexed { i, (meta, items) -> Triple(meta, items, i) }
        }

        val episodeCache = mutableMapOf<String, List<EmbyItem>>()
        return plans.mapNotNull { (meta, items, index) ->
            val (name, emoji, description) = meta
            onStatus("Stelle „$name“ zusammen …")
            val entries = mutableListOf<ChannelEntry>()
            for (item in items) {
                if (item.type == "Series") {
                    val episodes = episodeCache.getOrPut(item.id) {
                        runCatching { client.episodes(item.id) }.getOrDefault(emptyList())
                    }
                    episodes.shuffled().take(10).forEach { ep ->
                        entries += ChannelEntry(
                            ep.id,
                            "${item.name} – ${ep.subtitle ?: ""} ${ep.name}".trim(),
                            ep.runTimeTicks?.div(10_000) ?: 0L,
                            item.officialRating
                        )
                    }
                } else {
                    entries += ChannelEntry(item.id, item.name, item.runTimeTicks?.div(10_000) ?: 0L, item.officialRating)
                }
            }
            if (entries.isEmpty()) null
            else Channel("ch$index-${name.hashCode()}", name, emoji, description, entries.distinctBy { it.id })
        }
    }

    /** Ersatz ohne KI: ein Sender pro großem Genre. */
    private fun genreChannels(catalog: List<EmbyItem>): List<Pair<Triple<String, String, String>, List<EmbyItem>>> {
        val emojis = mapOf(
            "Action" to "💥", "Komödie" to "😂", "Comedy" to "😂", "Horror" to "🎃", "Drama" to "🎭",
            "Science Fiction" to "🚀", "Science-Fiction" to "🚀", "Thriller" to "🔪", "Animation" to "🧸",
            "Abenteuer" to "🗺️", "Adventure" to "🗺️", "Krimi" to "🕵️", "Crime" to "🕵️", "Fantasy" to "🐉",
            "Familie" to "👨‍👩‍👧", "Family" to "👨‍👩‍👧", "Dokumentarfilm" to "🌍", "Documentary" to "🌍",
            "Liebesfilm" to "❤️", "Romance" to "❤️",
        )
        return catalog.flatMap { item -> item.genres.map { it to item } }
            .groupBy({ it.first }, { it.second })
            .filter { it.value.size >= 5 }
            .entries.sortedByDescending { it.value.size }
            .take(8)
            .map { (genre, items) ->
                Triple("$genre-Kanal", emojis[genre] ?: "📺", "Rund um die Uhr: $genre") to items.take(60)
            }
    }
}
