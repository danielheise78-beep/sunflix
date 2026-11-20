package com.example.sunflix.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 🏆 Familien-Liga: Punkte für geschaute Filme (10) und Folgen (3), Quiz (5 je richtige Antwort)
 * und Film-Bingo (20). Gemeinsame Tabelle für alle über den Sunflix-Server, Filmkönig des Monats.
 */
object League {
    data class Part(val label: String, val points: Int, val count: Int)
    data class Entry(val user: String, val points: Int, val parts: List<Part>)
    data class Table(val month: String, val ranking: List<Entry>, val lastMonth: String, val champion: Entry?)

    val available: Boolean get() = ServerPlugin.isContainer

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun entry(o: JSONObject) = Entry(
        user = o.optString("User"),
        points = o.optInt("Points"),
        parts = o.optJSONArray("Parts")?.let { a ->
            (0 until a.length()).map { a.getJSONObject(it).let { p -> Part(p.optString("Label"), p.optInt("Points"), p.optInt("Count")) } }
        }.orEmpty()
    )

    suspend fun table(): Table = withContext(Dispatchers.IO) {
        val o = JSONObject(ServerPlugin.leagueBlocking())
        Table(
            month = o.optString("Month"),
            ranking = o.optJSONArray("Ranking")?.let { a -> (0 until a.length()).map { entry(a.getJSONObject(it)) } }.orEmpty(),
            lastMonth = o.optString("LastMonth"),
            champion = o.optJSONObject("Champion")?.let(::entry),
        )
    }

    /** Punkte melden. Liefert die vergebenen Punkte (0 = schon gezählt / keine Liga). */
    suspend fun report(kind: String, detail: String, correct: Int = 0): Int = withContext(Dispatchers.IO) {
        if (!available) return@withContext 0
        runCatching {
            JSONObject(ServerPlugin.leagueBlocking(JSONObject().put("Kind", kind).put("Detail", detail).put("Correct", correct)))
                .optInt("Points")
        }.getOrDefault(0)
    }

    /** Nach dem Abspielen: ist der Film/die Folge jetzt „gesehen“, gibt es Punkte. */
    fun afterPlayback(client: EmbyClient, itemId: String) {
        if (!available) return
        scope.launch {
            runCatching {
                kotlinx.coroutines.delay(1500)   // Emby braucht kurz, bis „gesehen“ gesetzt ist
                val item = client.item(itemId)
                if (item.played) when (item.type) {
                    "Movie" -> report("movie", item.id)
                    "Episode" -> report("episode", item.id)
                }
            }
        }
    }
}
