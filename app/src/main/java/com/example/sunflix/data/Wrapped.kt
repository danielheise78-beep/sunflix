package com.example.sunflix.data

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
    private const val FIELDS = "Genres,People,ProductionYear,RunTimeTicks,SeriesPrimaryImageTag,Overview" +
        "&EnableUserData=true&EnableImages=true&EnableImageTypes=Primary,Backdrop,Thumb&ImageTypeLimit=1"

    private fun parseDate(s: String?): java.time.ZonedDateTime? =
        s?.takeIf { it.isNotBlank() }?.let { runCatching { Instant.parse(it).atZone(ZoneId.systemDefault()) }.getOrNull() }

    /** Alles Gesehene des Jahres (nach „zuletzt gesehen“). */
    suspend fun watched(client: EmbyClient, year: Int): List<WatchedEntry> {
        val json = JSONObject(
            client.rawGet(
                "/Users/${client.userId}/Items?Recursive=true&IncludeItemTypes=Movie,Episode&Filters=IsPlayed" +
                    "&SortBy=DatePlayed&SortOrder=Descending&Limit=4000&Fields=$FIELDS"
            )
        )
        val arr = json.optJSONArray("Items") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            val ud = o.optJSONObject("UserData") ?: return@mapNotNull null
            val at = parseDate(ud.optString("LastPlayedDate")) ?: return@mapNotNull null
            if (at.year != year) return@mapNotNull null
            WatchedEntry(EmbyItem.from(o), at, ud.optInt("PlayCount", 1).coerceAtLeast(1))
        }
    }

    suspend fun compute(client: EmbyClient, year: Int): WrappedStats {
        val list = watched(client, year)
        val movies = list.filter { it.item.type == "Movie" }
        val episodes = list.filter { it.item.type == "Episode" }
        fun mins(e: WatchedEntry) = (e.item.runTimeTicks ?: 0L) / 600_000_000L * e.playCount

        val genres = list.flatMap { e -> e.item.genres.map { it } }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }.take(5).map { it.key to it.value }

        val series = episodes.groupBy { it.item.seriesId ?: it.item.seriesName }
            .map { (_, eps) -> Triple(eps.first().item.seriesName ?: "?", eps.first().item.seriesId, eps.size) }
            .sortedByDescending { it.third }.take(5)
        val topSeriesImage = series.firstOrNull()?.let { s ->
            episodes.firstOrNull { it.item.seriesId == s.second }?.item?.let { ep ->
                ep.seriesId?.let { id -> id to ep.seriesPrimaryTag }
            }
        }

        val actors = list.flatMap { e -> e.item.people.filter { it.type == "Actor" }.take(8) }
            .groupBy { it.id }.map { (_, ps) -> ps.first() to ps.size }
            .sortedByDescending { it.second }.take(6)

        val busiest = list.groupBy { it.at.toLocalDate() }.maxByOrNull { it.value.size }?.let { it.key to it.value.size }
        val months = LongArray(12).also { m -> list.forEach { m[it.at.monthValue - 1] += mins(it) } }
        val decade = movies.mapNotNull { it.item.year?.let { y -> y / 10 * 10 } }.groupingBy { it }.eachCount()
            .maxByOrNull { it.value }?.let { it.key to it.value }
        val night = if (list.isEmpty()) 0 else list.count { it.at.hour >= 22 || it.at.hour < 4 } * 100 / list.size
        val weekend = if (list.isEmpty()) 0 else list.count { it.at.dayOfWeek.value >= 6 } * 100 / list.size

        return WrappedStats(
            year = year,
            minutes = list.sumOf { mins(it) },
            movies = movies.size,
            episodes = episodes.size,
            titles = list.size,
            rewatches = list.count { it.playCount > 1 },
            topGenres = genres,
            topSeries = series,
            topSeriesImage = topSeriesImage,
            topActors = actors,
            busiestDay = busiest,
            monthMinutes = months,
            decade = decade,
            oldest = movies.filter { it.item.year != null }.minByOrNull { it.item.year!! }?.item,
            nightShare = night,
            weekendShare = weekend,
            first = list.minByOrNull { it.at },
            last = list.maxByOrNull { it.at },
            longest = movies.maxByOrNull { it.item.runTimeTicks ?: 0L }?.item,
        )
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
