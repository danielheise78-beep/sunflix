package com.example.sunflix.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import java.time.LocalDate

/**
 * 🎄 Weihnachtsfilme: holt automatisch die beliebtesten Weihnachtsfilme über Seerr auf den Server
 * und sortiert alle vorhandenen in die Sammlung „Weihnachtsfilme“ (sichtbar in Emby und als Reihe
 * auf der Startseite). Erkennung über das TMDB-Schlagwort „christmas“ plus typische Titel;
 * weitere Filme und die Weihnachtsfolgen von Serien findet die KI ([AutoAi]).
 */
object Christmas {
    const val COLLECTION = "Weihnachtsfilme"

    val TARGETS = listOf(25, 50, 100, 200)
    val RATINGS = listOf(5.5, 6.0, 6.5, 7.0)

    var running by mutableStateOf(false)
        private set
    var status by mutableStateOf("")
        private set

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("sunflix_christmas", Context.MODE_PRIVATE)

    fun enabled(c: Context) = prefs(c).getBoolean("auto", false)
    fun setEnabled(c: Context, v: Boolean) = prefs(c).edit { putBoolean("auto", v) }
    fun target(c: Context) = prefs(c).getInt("target", 50)
    fun setTarget(c: Context, v: Int) = prefs(c).edit { putInt("target", v) }
    fun minRating(c: Context) = prefs(c).getFloat("rating", 6.0f).toDouble()
    fun setMinRating(c: Context, v: Double) = prefs(c).edit { putFloat("rating", v.toFloat()) }
    fun lastStatus(c: Context) = prefs(c).getString("status", "") ?: ""

    /** Weihnachtszeit: 1. November bis 6. Januar – dann erscheint die Reihe auf der Startseite. */
    fun isSeason(today: LocalDate = LocalDate.now()): Boolean =
        today.monthValue == 11 || today.monthValue == 12 || (today.monthValue == 1 && today.dayOfMonth <= 6)

    /** Automatisch nachladen nur vom 1. November bis Heiligabend. */
    private fun isLoadingSeason(today: LocalDate = LocalDate.now()): Boolean =
        today.monthValue == 11 || (today.monthValue == 12 && today.dayOfMonth <= 24)

    private val SEARCH_TERMS = listOf("Weihnachten", "Christmas", "Xmas", "Santa", "Grinch", "Nikolaus", "Christkind", "Weihnachtsmann")
    private val TITLE_REGEX = Regex("weihnacht|christmas|xmas|x-mas|santa|grinch|nikolaus|christkind|noel|nöel|rentier|reindeer|mistletoe|mistelzweig", RegexOption.IGNORE_CASE)

    private val TITLE_TERMS = listOf("Weihnacht", "Christmas", "Xmas", "Grinch", "Santa Clause", "Nikolaus", "Christkind")

    // ---- Weihnachtsfolgen von Serien ----

    @Volatile private var collectionId: String? = null
    @Volatile private var episodes: List<String> = emptyList()

    internal fun remember(id: String) { collectionId = id }
    fun isCollection(id: String) = id == collectionId

    fun init(context: Context) { episodes = prefs(context).getString("episodes", "").orEmpty().split(",").filter { it.isNotBlank() } }

    internal fun setEpisodes(context: Context, ids: List<String>) {
        episodes = ids
        prefs(context).edit { putString("episodes", ids.joinToString(",")) }
    }

    /** Folgen, die zur Sammlung gehören, dort aber fehlen, weil der Server nur ganze Serien und Filme aufnimmt. */
    suspend fun missingEpisodes(client: EmbyClient): List<EmbyItem> = runCatching {
        if (episodes.isEmpty()) emptyList()
        else client.byIds(episodes).sortedWith(compareBy({ it.seriesName }, { it.parentIndexNumber }, { it.indexNumber }))
    }.getOrDefault(emptyList())

    /** Inhalt für die Startseite: die Sammlung, sonst Titelsuche. */
    suspend fun homeItems(client: EmbyClient): List<EmbyItem> {
        val col = runCatching { client.findCollection(COLLECTION) }.getOrNull()
        val list = if (col != null) client.collectionItems(col.id)
        else TITLE_TERMS.flatMap { runCatching { client.searchMovies(it) }.getOrDefault(emptyList()) }.distinctBy { it.id }
        val all = (list + missingEpisodes(client)).distinctBy { it.id }
        // Ungesehene zuerst, sonst gemischt – jeden Tag eine andere Reihenfolge
        val seed = LocalDate.now().toEpochDay()
        return all.shuffled(kotlin.random.Random(seed)).sortedBy { it.played }
    }

    /** Automatischer Lauf beim App-Start (Administrator, höchstens alle 20 Stunden). */
    suspend fun autoRun(context: Context, client: EmbyClient) {
        if (ServerPlugin.info?.christmasServer == true) return   // läuft schon auf dem Sunflix-Server
        if (!AdminState.isAdmin || !enabled(context) || !isSeason() || running) return
        val last = prefs(context).getLong("last", 0L)
        if (System.currentTimeMillis() - last < 20 * 3600_000L) return
        run(context, client)
    }

    /** Fehlende Top-Weihnachtsfilme anfragen und die Sammlung aktualisieren. */
    suspend fun run(context: Context, client: EmbyClient): String {
        if (running) return status
        running = true
        status = "🎄 Suche Weihnachtsfilme …"
        try {
            val settings = Settings(context)
            val seerr = SeerrClient.fromSettings(settings)
            val inLibrary = client.moviesByTmdb()

            // 1) Weihnachtsfilme laut TMDB (beliebteste zuerst)
            val christmas = seerr?.let { s ->
                status = "🎄 Frage TMDB …"
                val byKw = runCatching { s.byKeyword("christmas", pages = 15, includeTv = false) }.getOrDefault(emptyList())
                // Zusätzlich die Titelsuche – findet viele, die kein Schlagwort haben
                val byTitle = SEARCH_TERMS.flatMap { t ->
                    status = "🎄 Suche „$t“ …"
                    runCatching { s.search(t, pages = 5) }.getOrDefault(emptyList())
                        .filter { it.type == "movie" && TITLE_REGEX.containsMatchIn(it.title) }
                }
                // Beliebteste (meiste Stimmen) zuerst
                (byKw + byTitle).distinctBy { it.tmdbId }.sortedByDescending { it.votes }
            }.orEmpty()

            // 2) Die besten N sollen da sein – fehlende anfragen
            var requested = 0
            var failed = 0
            var good = 0; var have = 0; var pending = 0
            if (seerr != null) {
                // Ohne Bewertung (Feld fehlt) nicht aussortieren
                val top = christmas
                    .filter { it.rating == null || it.rating == 0.0 || (it.rating >= minRating(context) && it.votes >= 30) }
                    .take(target(context))
                good = top.size
                have = top.count { it.available || it.partially || it.tmdbId in inLibrary }
                pending = top.count { it.requested && !(it.available || it.partially || it.tmdbId in inLibrary) }
                // Nachgeladen wird nur bis Heiligabend, einsortiert bis Dreikönig
                val missing = if (!isLoadingSeason()) emptyList() else top.filter { !it.available && !it.requested && !it.partially && it.tmdbId !in inLibrary }
                missing.forEachIndexed { i, m ->
                    status = "🎄 Frage an (${i + 1}/${missing.size}): ${m.title}"
                    if (runCatching { seerr.requestMovie(m.tmdbId) }.isSuccess) requested++ else failed++
                }
            }

            // 3) Alles Vorhandene in die Sammlung sortieren
            status = "🎄 Sortiere in die Sammlung …"
            val ids = LinkedHashSet<String>()
            christmas.forEach { m -> (inLibrary[m.tmdbId] ?: m.serverItemId?.takeIf { m.available || m.partially })?.let(ids::add) }
            TITLE_TERMS.forEach { t -> runCatching { client.searchMovies(t) }.getOrNull()?.forEach { ids += it.id } }
            var added = 0
            if (ids.isNotEmpty()) {
                val existing = client.findCollection(COLLECTION)
                if (existing == null) {
                    val first = ids.take(40)
                    val newId = client.createCollection(COLLECTION, first).ifBlank { client.findCollection(COLLECTION)?.id ?: "" }
                    if (newId.isNotBlank() && ids.size > 40) client.addToCollection(newId, ids.drop(40))
                    added = ids.size
                } else {
                    val have = client.collectionItems(existing.id).map { it.id }.toSet()
                    val new = ids.filter { it !in have }
                    if (new.isNotEmpty()) client.addToCollection(existing.id, new)
                    added = new.size
                }
            }

            val result = buildString {
                append("✓ ${ids.size} Weihnachtsfilme in der Sammlung")
                if (added > 0) append(" (+$added neu)")
                if (seerr == null) append(" · Seerr nicht eingerichtet – es wird nichts nachgeladen")
                else append("\nTMDB: ${christmas.size} gefunden · $good mit genug ★ · $have schon da · $pending bereits angefragt · $requested neu angefragt")
                append("\nBibliothek: ${inLibrary.size} Filme mit TMDB-Kennung")
                if (failed > 0) append(" · $failed Anfragen fehlgeschlagen")
            }
            prefs(context).edit { putLong("last", System.currentTimeMillis()); putString("status", result) }
            DataRefresh.bump()
            status = result
            return result
        } catch (e: Exception) {
            status = "Fehler: ${e.message}"
            return status
        } finally {
            running = false
        }
    }
}
