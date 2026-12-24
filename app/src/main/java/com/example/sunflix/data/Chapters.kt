package com.example.sunflix.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Ein Kapitel: Startzeit + Titel. */
data class Chapter(val startMs: Long, val title: String)

/** Kapitel eines Titels – aus Emby (falls vorhanden) oder von der KI aus den Untertiteln erstellt. */
object Chapters {

    private fun file(c: Context, id: String) = File(File(c.filesDir, "chapters").apply { mkdirs() }, "$id.json")

    fun cached(context: Context, itemId: String): List<Chapter>? = runCatching {
        val f = file(context, itemId)
        if (!f.exists()) return null
        val arr = JSONArray(f.readText())
        List(arr.length()) { i -> arr.getJSONObject(i).let { Chapter(it.getLong("ms"), it.getString("t")) } }
    }.getOrNull()

    private fun save(context: Context, itemId: String, list: List<Chapter>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("ms", it.startMs).put("t", it.title)) }
        file(context, itemId).writeText(arr.toString())
    }

    /** Echte Kapitel aus der Datei, wenn sie sinnvolle Namen haben (nicht nur „Kapitel 1, 2 …“). */
    suspend fun fromServer(client: EmbyClient, itemId: String): List<Chapter> {
        val o = JSONObject(client.rawGet("/Users/${client.userId}/Items/$itemId?Fields=Chapters"))
        val arr = o.optJSONArray("Chapters") ?: return emptyList()
        val list = (0 until arr.length()).map { arr.getJSONObject(it) }
            .filter { it.optString("MarkerType", "Chapter") == "Chapter" }
            .map { Chapter(it.optLong("StartPositionTicks") / 10_000, it.optString("Name")) }
        val generic = list.count { c -> c.title.isBlank() || Regex("""(?i)^(chapter|kapitel)\s*\d+$""").matches(c.title.trim()) || Regex("""^\d+$""").matches(c.title.trim()) }
        return if (list.size >= 3 && generic < list.size / 2) list else emptyList()
    }

    /** Für die Zeitleiste im Player: KI-Kapitel falls vorhanden, sonst alle aus der Datei (auch ohne Namen). Kostet keine KI. */
    suspend fun forPlayer(context: Context, client: EmbyClient, itemId: String): List<Chapter> {
        cached(context, itemId)?.takeIf { it.isNotEmpty() }?.let { return it }
        val arr = JSONObject(client.rawGet("/Users/${client.userId}/Items/$itemId?Fields=Chapters")).optJSONArray("Chapters") ?: return emptyList()
        return (0 until arr.length()).map { arr.getJSONObject(it) }
            .filter { it.optString("MarkerType", "Chapter") == "Chapter" }
            .mapIndexed { i, o -> Chapter(o.optLong("StartPositionTicks") / 10_000, o.optString("Name").trim().ifBlank { "Kapitel ${i + 1}" }) }
    }

    /** Server-Kapitel, sonst gespeicherte KI-Kapitel, sonst von der KI neu erstellen. */
    suspend fun load(context: Context, client: EmbyClient, item: EmbyItem, allowAi: Boolean): List<Chapter> {
        cached(context, item.id)?.let { return it }
        runCatching { fromServer(client, item.id) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
        if (!allowAi) return emptyList()
        val settings = Settings(context)
        val ai = AiClient.from(settings)
        val transcript = SceneFinder(client, ai).transcript(item)
        val list = ai.chapters(SceneFinder.titleOf(item), transcript).map { Chapter(it.first, it.second) }
        if (list.isNotEmpty()) save(context, item.id, list)
        return list
    }
}
