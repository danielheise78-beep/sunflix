package com.example.sunflix.data

import org.json.JSONObject

/** Text-Untertitelspur eines Videos. */
data class SubtitleTrack(
    val index: Int,
    val mediaSourceId: String,
    val language: String?,
    val title: String,
    val forced: Boolean,
    val external: Boolean = false,
)

/** Einzelner Untertitel mit Startzeit. */
data class Cue(val startMs: Long, val text: String, val endMs: Long = startMs + 3_000)

object Subtitles {
    private val TEXT_CODECS = setOf("srt", "subrip", "ass", "ssa", "vtt", "webvtt", "mov_text", "text", "sub", "smi")
    private val GERMAN = setOf("ger", "deu", "de", "german", "deutsch")
    private val ENGLISH = setOf("eng", "en", "english")

    /** Liest die Text-Untertitel aus der Emby-Antwort (Bild-Untertitel wie PGS/VobSub gehen nicht). */
    fun tracksFrom(item: JSONObject): List<SubtitleTrack> {
        val source = item.optJSONArray("MediaSources")?.optJSONObject(0) ?: return emptyList()
        val sourceId = source.optString("Id").ifBlank { item.getString("Id") }
        val streams = source.optJSONArray("MediaStreams") ?: item.optJSONArray("MediaStreams") ?: return emptyList()
        return (0 until streams.length()).mapNotNull { i ->
            val s = streams.getJSONObject(i)
            if (s.optString("Type") != "Subtitle") return@mapNotNull null
            val codec = s.optString("Codec").lowercase()
            val isText = s.optBoolean("IsTextSubtitleStream", codec in TEXT_CODECS)
            if (!isText) return@mapNotNull null
            SubtitleTrack(
                index = s.getInt("Index"),
                mediaSourceId = sourceId,
                language = s.str("Language")?.lowercase(),
                title = s.str("DisplayTitle") ?: s.str("Title") ?: "Untertitel ${s.getInt("Index")}",
                forced = s.optBoolean("IsForced", false),
                external = s.optBoolean("IsExternal", false),
            )
        }
    }

    /** Anzahl der Bild-Untertitel (PGS, VobSub …) – die können weder durchsucht noch übersetzt werden. */
    fun imageTrackCount(item: JSONObject): Int {
        val source = item.optJSONArray("MediaSources")?.optJSONObject(0) ?: return 0
        val streams = source.optJSONArray("MediaStreams") ?: item.optJSONArray("MediaStreams") ?: return 0
        return (0 until streams.length()).count { i ->
            val s = streams.getJSONObject(i)
            s.optString("Type") == "Subtitle" &&
                !s.optBoolean("IsTextSubtitleStream", s.optString("Codec").lowercase() in TEXT_CODECS)
        }
    }

    /** Kurzer Sprachname für die Übersicht */
    fun languageName(track: SubtitleTrack): String = when (track.language?.lowercase()?.take(3)) {
        "ger", "deu", "de" -> "Deutsch"
        "eng", "en" -> "Englisch"
        "fre", "fra", "fr" -> "Französisch"
        "spa", "es" -> "Spanisch"
        "ita", "it" -> "Italienisch"
        "jpn", "ja" -> "Japanisch"
        "dut", "nld", "nl" -> "Niederländisch"
        "pol", "pl" -> "Polnisch"
        "tur", "tr" -> "Türkisch"
        "rus", "ru" -> "Russisch"
        "por", "pt" -> "Portugiesisch"
        "swe", "sv" -> "Schwedisch"
        "dan", "da" -> "Dänisch"
        "nor", "no" -> "Norwegisch"
        "fin", "fi" -> "Finnisch"
        "chi", "zho", "zh" -> "Chinesisch"
        "kor", "ko" -> "Koreanisch"
        null, "", "und" -> track.title.take(14)
        else -> track.language!!.uppercase()
    }

    fun isGerman(track: SubtitleTrack) = track.language in GERMAN || track.title.contains("deutsch", true)

    /** Beste fremdsprachige Spur als Vorlage für die Übersetzung (Englisch bevorzugt). */
    fun pickForTranslation(tracks: List<SubtitleTrack>): SubtitleTrack? {
        val foreign = tracks.filter { !isGerman(it) }
        val full = foreign.filter { !it.forced && !it.title.contains("forced", true) }.ifEmpty { foreign }
        return full.firstOrNull { it.language in ENGLISH } ?: full.firstOrNull()
    }

    /** Beste Spur: vollständige deutsche, sonst englische, sonst irgendeine. */
    fun pickBest(tracks: List<SubtitleTrack>): SubtitleTrack? {
        val full = tracks.filter { !it.forced && !it.title.contains("forced", true) }.ifEmpty { tracks }
        return full.firstOrNull { it.language in GERMAN }
            ?: full.firstOrNull { it.language in ENGLISH }
            ?: full.firstOrNull()
    }

    private val TIME = Regex("""(\d+):(\d{2}):(\d{2})[,.](\d{1,3})\s*-->""")

    private val RANGE_END = Regex("""-->\s*(\d+):(\d{2}):(\d{2})[,.](\d{1,3})""")

    /** Schreibt Untertitel im SRT-Format. */
    fun toSrt(cues: List<Cue>): String = buildString {
        cues.forEachIndexed { i, c ->
            append(i + 1).append('\n')
            append(srtTime(c.startMs)).append(" --> ").append(srtTime(c.endMs)).append('\n')
            append(c.text).append("\n\n")
        }
    }

    private fun srtTime(ms: Long) = "%02d:%02d:%02d,%03d".format(ms / 3_600_000, (ms / 60_000) % 60, (ms / 1000) % 60, ms % 1000)

    fun parseSrt(srt: String): List<Cue> =
        srt.replace("\r", "").split(Regex("\n\\s*\n")).mapNotNull { block ->
            val lines = block.trim().lines()
            val timeIdx = lines.indexOfFirst { TIME.containsMatchIn(it) }
            if (timeIdx < 0) return@mapNotNull null
            val m = TIME.find(lines[timeIdx])!!.groupValues
            val ms = ((m[1].toLong() * 60 + m[2].toLong()) * 60 + m[3].toLong()) * 1000 + m[4].padEnd(3, '0').toLong()
            val end = RANGE_END.find(lines[timeIdx])?.groupValues?.let { e ->
                ((e[1].toLong() * 60 + e[2].toLong()) * 60 + e[3].toLong()) * 1000 + e[4].padEnd(3, '0').toLong()
            } ?: (ms + 3_000)
            val text = lines.drop(timeIdx + 1).joinToString(" ")
                .replace(Regex("<[^>]+>"), "")
                .replace(Regex("""\{\\[^}]*\}"""), "")
                .trim()
            if (text.isEmpty()) null else Cue(ms, text, end)
        }

    /** Kompaktes Transkript: Untertitel innerhalb von 5 s werden zu einer Zeile zusammengefasst. */
    fun transcript(cues: List<Cue>): String {
        val out = StringBuilder()
        var lineStart = -1L
        var last = -100_000L
        for (cue in cues) {
            if (cue.startMs - last > 5_000 || lineStart < 0) {
                if (out.isNotEmpty()) out.append('\n')
                out.append('[').append(formatTime(cue.startMs)).append("] ")
                lineStart = cue.startMs
            } else {
                out.append(' ')
            }
            out.append(cue.text)
            last = cue.startMs
        }
        return out.toString()
    }

    fun formatTime(ms: Long): String {
        val s = ms / 1000
        return "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60)
    }
}
