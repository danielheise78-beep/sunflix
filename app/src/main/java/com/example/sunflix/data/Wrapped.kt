package com.example.sunflix.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Ein im Jahr gesehener Titel. */
data class WatchedEntry(val item: EmbyItem, val at: java.time.ZonedDateTime, val playCount: Int)

/** „Dein Jahr in Sunflix“ – alles, was der Rückblick zeigt. */
data class WrappedStats(
    val year: Int,
    val minutes: Long,
    val movies: Int,
    val episodes: Int,
    val titles: Int,
    val rewatches: Int,
    val topGenres: List<Pair<String, Int>>,
    val topSeries: List<Triple<String, String?, Int>>,      // Name, Serien-Id, Folgen
    val topSeriesImage: Pair<String, String?>?,             // Bild der Lieblingsserie
    val topActors: List<Pair<Person, Int>>,
    val busiestDay: Pair<LocalDate, Int>?,
    val monthMinutes: LongArray,
    val decade: Pair<Int, Int>?,                             // Jahrzehnt, Anzahl
    val oldest: EmbyItem?,
    val nightShare: Int,                                     // % nach 22 Uhr
    val weekendShare: Int,
    val first: WatchedEntry?,
    val last: WatchedEntry?,
    val longest: EmbyItem?,
) {
    val hours get() = minutes / 60
    val isEmpty get() = titles == 0
}

object Wrapped {
    private const val PAGE_SIZE = 400
    private const val MAX_ITEMS = 4000
    // Ohne Overview & Backdrop – spart spürbar JSON-Größe und Speicher bei vielen Einträgen
    private const val FIELDS = "Genres,People,ProductionYear,RunTimeTicks,SeriesPrimaryImageTag" +
        "&EnableUserData=true&EnableImages=true&EnableImageTypes=Primary,Thumb&ImageTypeLimit=1"

    private val cacheMutex = Mutex()
    private val cache = HashMap<String, Pair<Long, WrappedStats>>()

    private fun parseDate(s: String?): java.time.ZonedDateTime? =
        s?.takeIf { it.isNotBlank() }?.let { runCatching { Instant.parse(it).atZone(ZoneId.systemDefault()) }.getOrNull() }

    /** Alles Gesehene des Jahres (paginiert nach „zuletzt gesehen“ mit frühem Abbruch ab Vorjahr). */
    suspend fun watched(client: EmbyClient, year: Int): List<WatchedEntry> = withContext(Dispatchers.Default) {
        val result = ArrayList<WatchedEntry>()
        var startIndex = 0
        var olderCount = 0
        while (startIndex < MAX_ITEMS) {
            val json = JSONObject(
                client.rawGet(
                    "/Users/${client.userId}/Items?Recursive=true&IncludeItemTypes=Movie,Episode&Filters=IsPlayed" +
                        "&SortBy=DatePlayed&SortOrder=Descending&StartIndex=$startIndex&Limit=$PAGE_SIZE&Fields=$FIELDS"
                )
            )
            val arr = json.optJSONArray("Items") ?: break
            val len = arr.length()
            if (len == 0) break
            var stop = false
            for (i in 0 until len) {
                val o = arr.getJSONObject(i)
                val ud = o.optJSONObject("UserData") ?: continue
                val at = parseDate(ud.optString("LastPlayedDate")) ?: continue
                when {
                    at.year > year -> continue
                    at.year < year -> {
                        olderCount++
                        if (olderCount >= 25) {
                            stop = true
                            break
                        }
                    }
                    else -> {
                        olderCount = 0
                        val item = EmbyItem.from(o)
                        if (KidsMode.allows(item)) {
                            result.add(WatchedEntry(item, at, ud.optInt("PlayCount", 1).coerceAtLeast(1)))
                        }
                    }
                }
            }
            startIndex += len
            val total = json.optInt("TotalRecordCount", Int.MAX_VALUE)
            if (stop || len < PAGE_SIZE || startIndex >= total) break
        }
        result
    }

    suspend fun compute(client: EmbyClient, year: Int): WrappedStats {
        val cacheKey = "${client.baseUrl}|${client.userId}|$year|${KidsMode.active}|${KidsMode.maxAge}|${KidsMode.showUnrated}"
        cacheMutex.withLock {
            val hit = cache[cacheKey]
            if (hit != null && System.currentTimeMillis() - hit.first < 5 * 60_000) return hit.second
        }
        val list = watched(client, year)
        val stats = withContext(Dispatchers.Default) {
            val movies = ArrayList<WatchedEntry>()
            val episodes = ArrayList<WatchedEntry>()
            val genreCounts = HashMap<String, Int>()
            val seriesCounts = HashMap<String, MutableList<EmbyItem>>()
            val actorCounts = HashMap<String, Pair<Person, Int>>()
            val dayCounts = HashMap<LocalDate, Int>()
            val decadeCounts = HashMap<Int, Int>()
            val months = LongArray(12)
            var totalMinutes = 0L
            var rewatches = 0
            var nightCount = 0
            var weekendCount = 0
            var oldestMovie: EmbyItem? = null
            var longestMovie: EmbyItem? = null
            var firstEntry: WatchedEntry? = null
            var lastEntry: WatchedEntry? = null

            for (e in list) {
                val item = e.item
                val m = (item.runTimeTicks ?: 0L) / 600_000_000L * e.playCount
                totalMinutes += m
                months[e.at.monthValue - 1] += m
                if (e.playCount > 1) rewatches++
                if (e.at.hour >= 22 || e.at.hour < 4) nightCount++
                if (e.at.dayOfWeek.value >= 6) weekendCount++

                val d = e.at.toLocalDate()
                dayCounts[d] = (dayCounts[d] ?: 0) + 1
                if (firstEntry == null || e.at < firstEntry.at) firstEntry = e
                if (lastEntry == null || e.at > lastEntry.at) lastEntry = e

                for (g in item.genres) genreCounts[g] = (genreCounts[g] ?: 0) + 1

                var actorAdded = 0
                for (p in item.people) {
                    if (p.type == "Actor") {
                        val prev = actorCounts[p.id]
                        actorCounts[p.id] = (prev?.first ?: p) to ((prev?.second ?: 0) + 1)
                        actorAdded++
                        if (actorAdded >= 8) break
                    }
                }

                if (item.type == "Movie") {
                    movies.add(e)
                    item.year?.let { y ->
                        val dec = y / 10 * 10
                        decadeCounts[dec] = (decadeCounts[dec] ?: 0) + 1
                        if (oldestMovie == null || y < (oldestMovie.year ?: Int.MAX_VALUE)) oldestMovie = item
                    }
                    if ((item.runTimeTicks ?: 0L) > (longestMovie?.runTimeTicks ?: -1L)) longestMovie = item
                } else if (item.type == "Episode") {
                    episodes.add(e)
                    val sKey = item.seriesId ?: item.seriesName ?: "?"
                    seriesCounts.getOrPut(sKey) { ArrayList() }.add(item)
                }
            }

            val topGenres = genreCounts.entries.sortedByDescending { it.value }.take(5).map { it.key to it.value }
            val topSeriesList = seriesCounts.values
                .sortedByDescending { it.size }
                .take(5)
            val topSeries = topSeriesList.map { eps ->
                Triple(eps.first().seriesName ?: "?", eps.first().seriesId, eps.size)
            }
            val topSeriesImage = topSeriesList.firstOrNull()?.firstOrNull()?.let { ep ->
                ep.seriesId?.let { id -> id to ep.seriesPrimaryTag }
            }
            val topActors = actorCounts.values.sortedByDescending { it.second }.take(6)
            val busiest = dayCounts.maxByOrNull { it.value }?.let { it.key to it.value }
            val decade = decadeCounts.maxByOrNull { it.value }?.let { it.key to it.value }
            val n = list.size
            val night = if (n == 0) 0 else nightCount * 100 / n
            val weekend = if (n == 0) 0 else weekendCount * 100 / n

            WrappedStats(
                year = year,
                minutes = totalMinutes,
                movies = movies.size,
                episodes = episodes.size,
                titles = n,
                rewatches = rewatches,
                topGenres = topGenres,
                topSeries = topSeries,
                topSeriesImage = topSeriesImage,
                topActors = topActors,
                busiestDay = busiest,
                monthMinutes = months,
                decade = decade,
                oldest = oldestMovie,
                nightShare = night,
                weekendShare = weekend,
                first = firstEntry,
                last = lastEntry,
                longest = longestMovie,
            )
        }
        cacheMutex.withLock { cache[cacheKey] = System.currentTimeMillis() to stats }
        return stats
    }

    /** Text zum Teilen / Kopieren. */
    fun shareText(s: WrappedStats, persona: String?): String = buildString {
        appendLine("☀ Mein Jahr ${s.year} in Sunflix")
        appendLine("⏱ ${s.hours} Stunden · 🎬 ${s.movies} Filme · 📺 ${s.episodes} Folgen")
        s.topGenres.firstOrNull()?.let { appendLine("❤ Lieblingsgenre: ${it.first}") }
        s.topSeries.firstOrNull()?.let { appendLine("🔁 Lieblingsserie: ${it.first} (${it.third} Folgen)") }
        s.topActors.firstOrNull()?.let { appendLine("⭐ Am häufigsten gesehen: ${it.first.name}") }
        persona?.let { appendLine("🔮 $it") }
    }
}
