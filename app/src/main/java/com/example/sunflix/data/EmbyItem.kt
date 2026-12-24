package com.example.sunflix.data

import org.json.JSONArray
import org.json.JSONObject

/** Mitwirkende Person (Schauspieler, Gaststar …) aus Emby. */
data class Person(val id: String, val name: String, val role: String?, val type: String, val imageTag: String?)

/** Ein Eintrag aus der Emby-Bibliothek (Film, Serie, Staffel, Folge, Ordner …). */
data class EmbyItem(
    val id: String,
    val name: String,
    val type: String,
    val isFolder: Boolean,
    val overview: String?,
    val year: Int?,
    val runTimeTicks: Long?,
    /** VideoFile | Iso | Dvd | BluRay */
    val videoType: String?,
    /** Dvd | BluRay (nur bei ISO) */
    val isoType: String?,
    val path: String?,
    val primaryTag: String?,
    val backdropTag: String?,
    val collectionType: String?,
    val seriesName: String?,
    val indexNumber: Int?,
    val parentIndexNumber: Int?,
    val seriesId: String? = null,
    val seriesPrimaryTag: String? = null,
    val parentBackdropItemId: String? = null,
    val parentBackdropTag: String? = null,
    val parentThumbItemId: String? = null,
    val parentThumbTag: String? = null,
    val genres: List<String> = emptyList(),
    val communityRating: Double? = null,
    val people: List<Person> = emptyList(),
    val officialRating: String? = null,
    /** Gespeicherte Position (Weiterschauen) */
    val resumeMs: Long = 0L,
    val played: Boolean = false,
    val favorite: Boolean = false,
    val thumbTag: String? = null,
    /** Erscheinungsdatum (yyyy-MM-dd) */
    val premiereDate: String? = null,
    val logoTag: String? = null,
    // Technik für die Cover-Plaketten (aus MediaStreams)
    val videoWidth: Int? = null,
    val videoHeight: Int? = null,
    val hdrLabel: String? = null,
    val audioLabel: String? = null,
    val hasSubtitles: Boolean = false,
    val is3D: Boolean = false,
) {
    /** Schon angefangen? Dann „Fortsetzen“ anbieten (Discs mit Menü starten immer von vorne). */
    val canResume: Boolean get() = resumeMs > 5_000 && !isIso

    /** Hier geht es beim Abspielen weiter; 0 = von vorne */
    val startMs: Long get() = if (canResume) resumeMs else 0L

    /** Angaben der gewählten Version übernehmen: Eine andere Datei kann eine Disc sein oder woanders liegen. */
    fun withVersion(source: MediaSourceInfo?): EmbyItem =
        if (source == null || !source.alternate) this
        else copy(videoType = source.videoType ?: "VideoFile", isoType = source.isoType, path = source.path)

    /** 4K / 1080p / 720p / SD für die Plakette */
    val resLabel: String?
        get() {
            val h = videoHeight ?: return null
            val w = videoWidth ?: 0
            return when {
                h >= 1600 || w >= 3200 -> "4K"
                h >= 1000 || w >= 1900 -> "1080p"
                h >= 700 || w >= 1260 -> "720p"
                h > 0 -> "SD"
                else -> null
            }
        }

    /**
     * Bilder für eine einheitliche Kachel: (Bildtyp, ItemId, Tag) in Reihenfolge.
     * wide = Querformat (Folgen-Bild, Thumb, Hintergrund), sonst Hochformat-Cover.
     */
    fun imageCandidates(wide: Boolean): List<Triple<String, String, String?>> = buildList {
        if (wide) {
            if (type == "Episode") add(Triple("Primary", id, primaryTag))
            if (thumbTag != null) add(Triple("Thumb", id, thumbTag))
            if (backdropTag != null) add(Triple("Backdrop", id, backdropTag))
            if (parentThumbItemId != null) add(Triple("Thumb", parentThumbItemId, parentThumbTag))
            if (parentBackdropItemId != null) add(Triple("Backdrop", parentBackdropItemId, parentBackdropTag))
            if (isWide) add(Triple("Primary", id, primaryTag))
            if (seriesId != null) add(Triple("Backdrop", seriesId, null))
            add(Triple("Primary", id, primaryTag))   // zur Not zugeschnitten
        } else {
            if (type == "Episode" && seriesId != null) add(Triple("Primary", seriesId, seriesPrimaryTag))
            add(Triple("Primary", id, primaryTag))
            if (seriesId != null) add(Triple("Primary", seriesId, seriesPrimaryTag))
        }
    }.distinct()

    /** Bild für die Kachel: eigenes Cover, sonst das der Serie bzw. des Elternelements. */
    val coverImage: Pair<String, String>?
        get() = when {
            primaryTag != null -> id to primaryTag
            seriesId != null && seriesPrimaryTag != null -> seriesId to seriesPrimaryTag
            else -> null
        }

    /**
     * Mögliche Cover in Reihenfolge. Wie die Emby-App wird das eigene Cover auch
     * ohne bekannten Tag angefragt – der Server liefert es, falls vorhanden.
     */
    val coverCandidates: List<Pair<String, String?>>
        get() = buildList {
            add(id to primaryTag)
            if (seriesId != null) add(seriesId to seriesPrimaryTag)
            if (parentThumbItemId != null) add(parentThumbItemId to parentThumbTag)
        }.distinctBy { it.first }

    /** Großes Hintergrundbild für die Detailseite (Typ, ItemId, Tag). */
    val backdropImage: Triple<String, String, String>?
        get() = when {
            backdropTag != null -> Triple("Backdrop", id, backdropTag)
            parentBackdropItemId != null && parentBackdropTag != null ->
                Triple("Backdrop", parentBackdropItemId, parentBackdropTag)
            parentThumbItemId != null && parentThumbTag != null -> Triple("Thumb", parentThumbItemId, parentThumbTag)
            else -> coverImage?.let { Triple("Primary", it.first, it.second) }
        }

    /** ISO-Abbild – hier gehen DVD-/Blu-ray-Menüs über die VLC-Engine. */
    val isIso: Boolean
        get() = videoType.equals("Iso", true) || path?.endsWith(".iso", true) == true

    /** VIDEO_TS- oder BDMV-Ordner – übers Netzwerk ohne Menü (nur Hauptfilm). */
    val isDiscFolder: Boolean
        get() = !isIso && (videoType.equals("Dvd", true) || videoType.equals("BluRay", true))

    val isBluRay: Boolean
        get() = isoType.equals("BluRay", true) || videoType.equals("BluRay", true)

    val discLabel: String?
        get() = when {
            isIso && isBluRay -> "Blu-ray"
            isIso && isoType.equals("Dvd", true) -> "DVD"
            isIso -> "ISO"
            isDiscFolder && isBluRay -> "BD-Ordner"
            isDiscFolder -> "DVD-Ordner"
            else -> null
        }

    val runtimeMinutes: Int?
        get() = runTimeTicks?.let { (it / 600_000_000L).toInt() }?.takeIf { it > 0 }

    /** Querformat-Bild (Bibliotheken, Folgen) statt Hochformat-Cover. */
    val isWide: Boolean
        get() = type == "Episode" || type == "CollectionFolder" || type == "UserView"

    val subtitle: String?
        get() = when (type) {
            "Episode" -> listOfNotNull(
                seriesName,
                if (parentIndexNumber != null && indexNumber != null) "S$parentIndexNumber E$indexNumber" else null
            ).joinToString(" · ").ifBlank { null }
            else -> year?.toString()
        }

    fun toJson(): JSONObject = JSONObject().apply {
        put("Id", id)
        put("Name", name)
        put("Type", type)
        put("IsFolder", isFolder)
        overview?.let { put("Overview", it) }
        year?.let { put("ProductionYear", it) }
        runTimeTicks?.let { put("RunTimeTicks", it) }
        videoType?.let { put("VideoType", it) }
        isoType?.let { put("IsoType", it) }
        path?.let { put("Path", it) }
        collectionType?.let { put("CollectionType", it) }
        seriesName?.let { put("SeriesName", it) }
        indexNumber?.let { put("IndexNumber", it) }
        parentIndexNumber?.let { put("ParentIndexNumber", it) }
        seriesId?.let { put("SeriesId", it) }
        seriesPrimaryTag?.let { put("SeriesPrimaryImageTag", it) }
        parentBackdropItemId?.let { put("ParentBackdropItemId", it) }
        parentBackdropTag?.let { put("ParentBackdropImageTags", JSONArray().put(it)) }
        parentThumbItemId?.let { put("ParentThumbItemId", it) }
        parentThumbTag?.let { put("ParentThumbImageTag", it) }
        if (genres.isNotEmpty()) put("Genres", JSONArray(genres))
        officialRating?.let { put("OfficialRating", it) }
        premiereDate?.let { put("PremiereDate", it) }
        communityRating?.let { put("CommunityRating", it) }
        if (primaryTag != null || thumbTag != null || logoTag != null) {
            put("ImageTags", JSONObject().apply {
                primaryTag?.let { put("Primary", it) }
                thumbTag?.let { put("Thumb", it) }
                logoTag?.let { put("Logo", it) }
            })
        }
        backdropTag?.let { put("BackdropImageTags", JSONArray().put(it)) }
        if (resumeMs > 0L || played || favorite) {
            put("UserData", JSONObject().apply {
                put("PlaybackPositionTicks", resumeMs * 10_000L)
                put("Played", played)
                put("IsFavorite", favorite)
            })
        }
    }

    companion object {
        fun from(o: JSONObject) = EmbyItem(
            id = o.getString("Id"),
            name = o.str("Name") ?: "Unbenannt",
            type = o.str("Type") ?: "",
            isFolder = o.optBoolean("IsFolder", false),
            overview = o.str("Overview"),
            year = o.int("ProductionYear"),
            runTimeTicks = if (o.has("RunTimeTicks") && !o.isNull("RunTimeTicks")) o.getLong("RunTimeTicks") else null,
            videoType = o.str("VideoType"),
            isoType = o.str("IsoType"),
            path = o.str("Path"),
            primaryTag = o.optJSONObject("ImageTags")?.str("Primary"),
            backdropTag = o.optJSONArray("BackdropImageTags")?.takeIf { it.length() > 0 }?.getString(0),
            collectionType = o.str("CollectionType"),
            seriesName = o.str("SeriesName"),
            indexNumber = o.int("IndexNumber"),
            parentIndexNumber = o.int("ParentIndexNumber"),
            seriesId = o.str("SeriesId"),
            seriesPrimaryTag = o.str("SeriesPrimaryImageTag"),
            parentBackdropItemId = o.str("ParentBackdropItemId"),
            parentBackdropTag = o.optJSONArray("ParentBackdropImageTags")?.takeIf { it.length() > 0 }?.getString(0),
            parentThumbItemId = o.str("ParentThumbItemId"),
            parentThumbTag = o.str("ParentThumbImageTag"),
            genres = o.optJSONArray("Genres")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList(),
            officialRating = o.str("OfficialRating"),
            thumbTag = o.optJSONObject("ImageTags")?.str("Thumb"),
            premiereDate = o.str("PremiereDate")?.take(10),
            logoTag = o.optJSONObject("ImageTags")?.str("Logo"),
            resumeMs = o.optJSONObject("UserData")?.optLong("PlaybackPositionTicks")?.div(10_000) ?: 0L,
            played = o.optJSONObject("UserData")?.optBoolean("Played") ?: false,
            favorite = o.optJSONObject("UserData")?.optBoolean("IsFavorite") ?: false,
            people = o.optJSONArray("People")?.let { a ->
                (0 until a.length()).mapNotNull { i ->
                    val p = a.optJSONObject(i) ?: return@mapNotNull null
                    Person(
                        id = p.str("Id") ?: return@mapNotNull null,
                        name = p.str("Name") ?: return@mapNotNull null,
                        role = p.str("Role"),
                        type = p.str("Type") ?: "",
                        imageTag = p.str("PrimaryImageTag"),
                    )
                }
            } ?: emptyList(),
            communityRating = if (o.has("CommunityRating") && !o.isNull("CommunityRating")) o.getDouble("CommunityRating") else null,
        ).withStreams(o)

        /** Auflösung, HDR, Ton und Untertitel aus den MediaStreams lesen (für die Cover-Plaketten). */
        private fun EmbyItem.withStreams(o: JSONObject): EmbyItem {
            val streams = o.optJSONArray("MediaStreams") ?: o.optJSONArray("MediaSources")?.optJSONObject(0)?.optJSONArray("MediaStreams")
            val is3d = o.str("Video3DFormat") != null
            if (streams == null) return if (is3d) copy(is3D = true) else this
            var w: Int? = null; var h: Int? = null; var hdr: String? = null; var audio: String? = null; var subs = false
            var bestCh = 0
            for (i in 0 until streams.length()) {
                val st = streams.optJSONObject(i) ?: continue
                when (st.optString("Type")) {
                    "Video" -> if (h == null) {
                        w = st.optInt("Width").takeIf { it > 0 }; h = st.optInt("Height").takeIf { it > 0 }
                        val range = (st.optString("VideoRange") + " " + st.optString("ExtendedVideoType") + " " + st.optString("VideoRangeType")).lowercase()
                        hdr = when {
                            "dolby" in range || "dovi" in range -> "DV"
                            "hdr10plus" in range || "hdr10+" in range -> "HDR10+"
                            "hdr" in range || "hlg" in range -> "HDR"
                            else -> null
                        }
                    }
                    "Audio" -> {
                        val title = (st.optString("DisplayTitle") + " " + st.optString("Profile") + " " + st.optString("Title")).lowercase()
                        val ch = st.optInt("Channels")
                        val label = when {
                            "atmos" in title -> "Atmos"
                            "dts:x" in title || "dts-x" in title -> "DTS:X"
                            ch >= 8 -> "7.1"
                            ch >= 6 -> "5.1"
                            else -> null
                        }
                        val rank = when (label) { "Atmos" -> 10; "DTS:X" -> 9; "7.1" -> 8; "5.1" -> 6; else -> 0 }
                        if (rank > bestCh) { bestCh = rank; audio = label }
                    }
                    "Subtitle" -> subs = true
                }
            }
            return copy(videoWidth = w, videoHeight = h, hdrLabel = hdr, audioLabel = audio, hasSubtitles = subs, is3D = is3d)
        }
    }
}

internal fun JSONObject.str(key: String): String? =
    if (has(key) && !isNull(key)) getString(key).takeIf { it.isNotBlank() } else null

internal fun JSONObject.int(key: String): Int? =
    if (has(key) && !isNull(key)) getInt(key) else null
