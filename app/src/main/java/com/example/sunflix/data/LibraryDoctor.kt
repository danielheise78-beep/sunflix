package com.example.sunflix.data

import org.json.JSONArray
import org.json.JSONObject

/** Ein Befund des Mediathek-Doktors. */
data class Finding(val item: EmbyItem, val detail: String)

/** Eine Kategorie von Befunden. */
data class Diagnosis(
    val id: String,
    val title: String,
    val emoji: String,
    val explanation: String,
    val findings: List<Finding>,
    val canRefresh: Boolean = false,
)

/** Untersucht die Sammlung auf typische Probleme – ganz ohne KI. */
class LibraryDoctor(private val client: EmbyClient) {

    /** Technische Daten zu einem Film/einer Folge. */
    private data class Tech(
        val item: EmbyItem,
        val providerIds: Map<String, String>,
        val sizeBytes: Long?,
        val bitrate: Long?,
        val width: Int?,
        val height: Int?,
        val subtitleCount: Int,
        val hasPrimary: Boolean,
    )

    suspend fun examine(onStatus: (String) -> Unit): List<Diagnosis> {
        val all = mutableListOf<Tech>()
        var start = 0
        val page = 300
        while (true) {
            onStatus("Lese Mediathek … ${all.size}")
            val json = JSONObject(
                client.rawGet(
                    "/Users/${client.userId}/Items?Recursive=true&IncludeItemTypes=Movie,Episode" +
                        "&Fields=Path,ProviderIds,MediaSources,Overview,ProductionYear,OfficialRating" +
                        "&EnableImages=true&ImageTypeLimit=1&EnableImageTypes=Primary" +
                        "&SortBy=SortName&StartIndex=$start&Limit=$page"
                )
            )
            val arr = json.optJSONArray("Items") ?: JSONArray()
            for (i in 0 until arr.length()) all += tech(arr.getJSONObject(i))
            val total = json.optInt("TotalRecordCount", 0)
            start += arr.length()
            if (arr.length() == 0 || start >= total) break
        }
        onStatus("Untersuche ${all.size} Titel …")
        val movies = all.filter { it.item.type == "Movie" }

        val result = mutableListOf<Diagnosis>()

        // 1) Doppelte Filme (gleiche TMDB/IMDb-ID oder gleicher Name + Jahr)
        val dupes = movies.groupBy { t ->
            t.providerIds["Tmdb"]?.let { "tmdb:$it" }
                ?: t.providerIds["Imdb"]?.let { "imdb:$it" }
                ?: "name:${t.item.name.lowercase().trim()}|${t.item.year}"
        }.filter { it.value.size > 1 }
        result += Diagnosis(
            "dupes", "Doppelte Filme", "👯",
            "Der gleiche Film liegt mehrfach vor – oft in unterschiedlicher Qualität.",
            dupes.values.flatMap { group ->
                group.map { t -> Finding(t.item, listOfNotNull(resolution(t), size(t.sizeBytes), t.item.path?.substringAfterLast('/')?.substringAfterLast('\\')).joinToString(" · ")) }
            }
        )

        // 2) Nicht erkannt (keine Online-ID) – Metadaten fehlen meist
        result += Diagnosis(
            "unmatched", "Nicht erkannt", "❓",
            "Emby hat diese Filme keiner Online-Datenbank zugeordnet. Oft hilft ein besserer Dateiname: „Titel (Jahr)“.",
            movies.filter { it.providerIds.isEmpty() }.map { Finding(it.item, it.item.path?.substringAfterLast('/') ?: "") },
            canRefresh = true,
        )

        // 3) Fehlende Cover
        result += Diagnosis(
            "nocover", "Ohne Cover", "🖼️",
            "Für diese Titel gibt es kein Cover-Bild.",
            all.filter { !it.hasPrimary }.map { Finding(it.item, it.item.subtitle ?: "") },
            canRefresh = true,
        )

        // 4) Ohne Beschreibung
        result += Diagnosis(
            "nooverview", "Ohne Beschreibung", "📝",
            "Filme ohne Inhaltsangabe – meist unvollständige Metadaten.",
            movies.filter { it.item.overview.isNullOrBlank() }.map { Finding(it.item, it.item.year?.toString() ?: "") },
            canRefresh = true,
        )

        // 5) Verdächtig kleine Dateien / sehr niedrige Bitrate
        result += Diagnosis(
            "small", "Verdächtig kleine Dateien", "⚠️",
            "Sehr kleine Datei oder sehr niedrige Bitrate im Verhältnis zur Laufzeit – evtl. defekt oder abgebrochen.",
            all.filter { t ->
                val minutes = t.item.runtimeMinutes ?: 0
                val tooSmall = t.sizeBytes != null && minutes >= 30 && t.sizeBytes < minutes * 2_000_000L // < ~2 MB/Min
                val noRuntime = t.item.runtimeMinutes == null
                val lowRate = t.bitrate != null && t.bitrate in 1L..400_000L
                tooSmall || lowRate || noRuntime
            }.map { t ->
                Finding(
                    t.item,
                    listOfNotNull(
                        size(t.sizeBytes),
                        t.item.runtimeMinutes?.let { "$it Min." } ?: "keine Laufzeit",
                        t.bitrate?.let { "%.1f Mbit/s".format(java.util.Locale.GERMANY, it / 1_000_000.0) },
                    ).joinToString(" · ")
                )
            },
            canRefresh = true,
        )

        // 6) Ohne Untertitel
        result += Diagnosis(
            "nosubs", "Filme ohne Untertitel", "💬",
            "Keine Untertitel – Szenen-Suche, X-Ray und KI-Übersetzung funktionieren hier nicht.",
            movies.filter { it.subtitleCount == 0 }.map { Finding(it.item, it.item.year?.toString() ?: "") }
        )

        // 7) Niedrige Auflösung
        result += Diagnosis(
            "sd", "SD-Qualität (unter 720p)", "📼",
            "Filme mit geringer Auflösung – Kandidaten für eine bessere Version.",
            movies.filter { t -> (t.height ?: 9999) < 700 && (t.width ?: 9999) < 1200 }
                .map { Finding(it.item, resolution(it) ?: "") }
        )

        return result
    }

    private fun tech(o: JSONObject): Tech {
        val item = EmbyItem.from(o)
        val ids = o.optJSONObject("ProviderIds")?.let { p -> p.keys().asSequence().associateWith { p.optString(it) } }
            ?.filterValues { it.isNotBlank() } ?: emptyMap()
        val source = o.optJSONArray("MediaSources")?.optJSONObject(0)
        val streams = source?.optJSONArray("MediaStreams")
        var w: Int? = null
        var h: Int? = null
        var subs = 0
        if (streams != null) for (i in 0 until streams.length()) {
            val s = streams.getJSONObject(i)
            when (s.optString("Type")) {
                "Video" -> if (w == null) { w = s.optInt("Width").takeIf { it > 0 }; h = s.optInt("Height").takeIf { it > 0 } }
                "Subtitle" -> subs++
            }
        }
        return Tech(
            item = item,
            providerIds = ids,
            sizeBytes = source?.optLong("Size")?.takeIf { it > 0 },
            bitrate = source?.optLong("Bitrate")?.takeIf { it > 0 },
            width = w,
            height = h,
            subtitleCount = subs,
            hasPrimary = item.primaryTag != null,
        )
    }

    private fun resolution(t: Tech): String? {
        val h = t.height ?: return null
        return when {
            h >= 2000 -> "4K"
            h >= 1000 -> "1080p"
            h >= 700 -> "720p"
            else -> "${h}p"
        }
    }

    private fun size(bytes: Long?): String? = bytes?.let {
        if (it >= 1_000_000_000) "%.1f GB".format(java.util.Locale.GERMANY, it / 1e9) else "%d MB".format(it / 1_000_000)
    }
}
