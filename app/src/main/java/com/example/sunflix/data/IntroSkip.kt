package com.example.sunflix.data

import android.content.Context
import androidx.core.content.edit
import org.json.JSONObject

/** Intro- und Abspann-Zeiten einer Folge. */
data class EpisodeMarkers(
    val introStartMs: Long?,
    val introEndMs: Long?,
    val creditsStartMs: Long?,
    val learned: Boolean,
)

/**
 * Intro überspringen – OHNE die Premiere-Funktion von Emby:
 * 1. Kapitelmarken aus der Datei (falls vorhanden),
 * 2. sonst lernt Sunflix pro Serie: Spult man in den ersten Minuten einer Folge vor,
 *    merkt sich die App diese Stelle und bietet sie bei den nächsten Folgen an.
 */
object IntroSkip {
    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("sunflix_intro", Context.MODE_PRIVATE)

    suspend fun markers(context: Context, client: EmbyClient, item: EmbyItem): EpisodeMarkers {
        var introStart: Long? = null
        var introEnd: Long? = null
        var credits: Long? = null
        runCatching {
            val o = JSONObject(client.rawGet("/Users/${client.userId}/Items/${item.id}?Fields=Chapters"))
            val arr = o.optJSONArray("Chapters")
            if (arr != null) for (i in 0 until arr.length()) {
                val c = arr.getJSONObject(i)
                val ms = c.optLong("StartPositionTicks") / 10_000
                val type = c.optString("MarkerType")
                val name = c.optString("Name").lowercase()
                when {
                    type == "IntroStart" || name == "intro" || name == "opening" -> introStart = ms
                    type == "IntroEnd" -> introEnd = ms
                    type == "CreditsStart" || name == "credits" || name == "abspann" || name == "ending" -> credits = ms
                }
                // Kapitel „Intro“ endet beim nächsten Kapitel
                if ((name == "intro" || name == "opening") && i + 1 < arr.length() && introEnd == null) {
                    introEnd = arr.getJSONObject(i + 1).optLong("StartPositionTicks") / 10_000
                }
            }
        }
        // Jellyfin 10.10+: Media-Segmente (z. B. vom Intro-Skipper-Plugin)
        if (client.isJellyfin && introEnd == null) runCatching {
            val arr = JSONObject(client.rawGet("/MediaSegments/${item.id}")).optJSONArray("Items")
            if (arr != null) for (i in 0 until arr.length()) {
                val s = arr.getJSONObject(i)
                val start = s.optLong("StartTicks") / 10_000
                val end = s.optLong("EndTicks") / 10_000
                when (s.optString("Type")) {
                    "Intro" -> { introStart = start; introEnd = end }
                    "Outro" -> if (credits == null) credits = start
                }
            }
        }
        if (introEnd == null && item.seriesId != null) {
            val p = prefs(context)
            val end = p.getLong("end_${item.seriesId}", -1)
            if (end > 0) return EpisodeMarkers(p.getLong("start_${item.seriesId}", 0), end, credits, learned = true)
        }
        return EpisodeMarkers(introStart, introEnd, credits, learned = false)
    }

    /**
     * Vom Player aufgerufen, wenn manuell gespult wurde. Sprung nach vorne um 20 s – 3 Min.
     * innerhalb der ersten 8 Minuten einer Folge = sehr wahrscheinlich das Intro übersprungen.
     */
    fun learnFromSeek(context: Context, seriesId: String?, fromMs: Long, toMs: Long) {
        if (seriesId == null) return
        val jump = toMs - fromMs
        if (fromMs < 8 * 60_000 && jump in 20_000..180_000) {
            prefs(context).edit {
                putLong("start_$seriesId", fromMs)
                putLong("end_$seriesId", toMs)
            }
        }
    }

    fun forget(context: Context, seriesId: String) = prefs(context).edit {
        remove("start_$seriesId"); remove("end_$seriesId")
    }

    /** Nächste Folge der Serie (für „Nächste Folge in 10 s“). */
    suspend fun nextEpisode(client: EmbyClient, item: EmbyItem): EmbyItem? {
        val seriesId = item.seriesId ?: return null
        val episodes = client.episodes(seriesId)
        val i = episodes.indexOfFirst { it.id == item.id }
        return if (i >= 0) episodes.getOrNull(i + 1) else null
    }
}
