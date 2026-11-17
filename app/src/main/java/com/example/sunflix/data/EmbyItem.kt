package com.example.sunflix.data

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
) {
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
        )
    }
}

internal fun JSONObject.str(key: String): String? =
    if (has(key) && !isNull(key)) getString(key).takeIf { it.isNotBlank() } else null

internal fun JSONObject.int(key: String): Int? =
    if (has(key) && !isNull(key)) getInt(key) else null
