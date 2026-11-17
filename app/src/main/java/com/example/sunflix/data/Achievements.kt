package com.example.sunflix.data

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import java.time.OffsetDateTime
import java.time.ZoneId

/** Zähler für Aktionen in der App (Quiz, KI, Downloads …). */
object Stats {
    const val QUIZ_DONE = "quiz_done"
    const val QUIZ_PERFECT = "quiz_perfect"
    const val SCENE_FOUND = "scene_found"
    const val AI_ASK = "ai_ask"
    const val TV_WATCH = "tv_watch"
    const val DOWNLOAD = "download"
    const val TRANSLATE = "translate"
    const val SKIN_PARTY = "skin_party"
    const val XRAY = "xray"

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("sunflix_stats", Context.MODE_PRIVATE)
    fun inc(c: Context, key: String, by: Int = 1) = prefs(c).edit { putInt(key, get(c, key) + by) }
    fun get(c: Context, key: String) = prefs(c).getInt(key, 0)

    fun unlocked(c: Context): Set<String> = prefs(c).getStringSet("unlocked_seen", emptySet()) ?: emptySet()
    fun markSeen(c: Context, ids: Set<String>) = prefs(c).edit { putStringSet("unlocked_seen", ids) }
}

/** Ein Abzeichen mit Fortschritt. */
data class Badge(
    val id: String,
    val emoji: String,
    val title: String,
    val description: String,
    val target: Int,
    val progress: Int,
) {
    val unlocked get() = progress >= target
    val fraction get() = (progress.toFloat() / target).coerceIn(0f, 1f)
}

/** Berechnet Abzeichen aus dem Emby-Verlauf (gesehene Titel) und den lokalen Zählern. */
class AchievementEngine(private val client: EmbyClient, private val context: Context) {

    private data class Played(
        val type: String, val year: Int?, val genres: List<String>, val seriesId: String?, val lastPlayed: OffsetDateTime?,
    )

    private suspend fun played(): List<Played> {
        val json = JSONObject(
            client.rawGet(
                "/Users/${client.userId}/Items?Recursive=true&IsPlayed=true&IncludeItemTypes=Movie,Episode" +
                    "&Fields=ProductionYear,Genres&EnableImages=false&EnableUserData=true"
            )
        )
        val arr = json.optJSONArray("Items") ?: JSONArray()
        return List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            Played(
                type = o.optString("Type"),
                year = o.int("ProductionYear"),
                genres = o.optJSONArray("Genres")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList(),
                seriesId = o.str("SeriesId"),
                lastPlayed = o.optJSONObject("UserData")?.str("LastPlayedDate")
                    ?.let { runCatching { OffsetDateTime.parse(it) }.getOrNull() },
            )
        }
    }

    suspend fun compute(): List<Badge> {
        val p = runCatching { played() }.getOrDefault(emptyList())
        val movies = p.filter { it.type == "Movie" }
        val episodes = p.filter { it.type == "Episode" }
        val zone = ZoneId.systemDefault()

        // Marathon: meiste Folgen einer Serie am selben Tag
        val marathon = episodes.filter { it.lastPlayed != null && it.seriesId != null }
            .groupBy { it.seriesId to it.lastPlayed!!.atZoneSameInstant(zone).toLocalDate() }
            .maxOfOrNull { it.value.size } ?: 0
        val decades = movies.mapNotNull { it.year?.div(10) }.toSet().size
        val classics = movies.count { (it.year ?: 9999) < 1980 }
        val genres = p.flatMap { it.genres }.toSet().size
        val horror = movies.count { m -> m.genres.any { it.contains("Horror", true) } }
        val nightOwl = p.count { it.lastPlayed?.atZoneSameInstant(zone)?.hour in 0..3 }
        fun s(k: String) = Stats.get(context, k)

        return listOf(
            Badge("first", "🎬", "Popcorn an!", "Den ersten Film zu Ende geschaut", 1, movies.size),
            Badge("fan25", "🍿", "Filmfan", "25 Filme gesehen", 25, movies.size),
            Badge("cineast100", "🎥", "Cineast", "100 Filme gesehen", 100, movies.size),
            Badge("legend250", "👑", "Filmlegende", "250 Filme gesehen", 250, movies.size),
            Badge("series50", "📺", "Serienjunkie", "50 Folgen gesehen", 50, episodes.size),
            Badge("series250", "🛋️", "Couch-Potato", "250 Folgen gesehen", 250, episodes.size),
            Badge("marathon", "🏃", "Marathon", "5 Folgen einer Serie an einem Tag", 5, marathon),
            Badge("decades", "⏳", "Zeitreisender", "Filme aus 6 verschiedenen Jahrzehnten", 6, decades),
            Badge("classics", "🎞️", "Klassiker-Kenner", "10 Filme von vor 1980", 10, classics),
            Badge("genres", "🧭", "Genre-Entdecker", "Titel aus 12 verschiedenen Genres", 12, genres),
            Badge("horror", "🎃", "Hartgesotten", "10 Horrorfilme überlebt", 10, horror),
            Badge("nightowl", "🦉", "Nachteule", "5× zwischen Mitternacht und 4 Uhr geschaut", 5, nightOwl),
            Badge("quiz1", "🧠", "Quizmaster", "Ein Film-Quiz mit voller Punktzahl", 1, s(Stats.QUIZ_PERFECT)),
            Badge("quiz10", "🏆", "Quiz-Champion", "10 Quizze mit voller Punktzahl", 10, s(Stats.QUIZ_PERFECT)),
            Badge("detective", "🔎", "Szenen-Detektiv", "5 Szenen per KI gefunden", 5, s(Stats.SCENE_FOUND)),
            Badge("ai", "🤖", "KI-Flüsterer", "10× die KI nach Empfehlungen gefragt", 10, s(Stats.AI_ASK)),
            Badge("zapper", "📡", "Zapper", "10× Sunflix TV eingeschaltet", 10, s(Stats.TV_WATCH)),
            Badge("collector", "⬇️", "Sammler", "5 Titel heruntergeladen", 5, s(Stats.DOWNLOAD)),
            Badge("polyglot", "🌍", "Polyglott", "Untertitel per KI übersetzt", 1, s(Stats.TRANSLATE)),
            Badge("xray", "🎭", "Neugierig", "10× X-Ray geöffnet", 10, s(Stats.XRAY)),
            Badge("party", "🦄", "Party-Tier", "Den Einhorn-Disco-Skin ausprobiert", 1, s(Stats.SKIN_PARTY)),
        )
    }

    /** Neu freigeschaltete Abzeichen seit dem letzten Blick in die Übersicht. */
    fun newlyUnlocked(badges: List<Badge>): List<Badge> {
        val seen = Stats.unlocked(context)
        return badges.filter { it.unlocked && it.id !in seen }
    }
}
