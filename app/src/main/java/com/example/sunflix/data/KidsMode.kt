package com.example.sunflix.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Kinder-Modus: blendet alles über der gewählten Altersfreigabe aus.
 * Gilt app-weit (Startseite, Bibliotheken, Suche, KI, TV-Sender).
 */
object KidsMode {
    var active by mutableStateOf(false)
    var maxAge by mutableIntStateOf(6)
    var showUnrated by mutableStateOf(false)

    val AGE_OPTIONS = listOf(0, 6, 12, 16)

    fun load(settings: Settings) {
        active = settings.kidsActive
        maxAge = settings.kidsMaxAge
        showUnrated = settings.kidsShowUnrated
    }

    /** Darf der Eintrag im Kinder-Modus angezeigt werden? */
    fun allows(item: EmbyItem): Boolean {
        if (!active) return true
        // Ordner, Bibliotheken, Staffeln: Inhalt wird einzeln geprüft
        if (item.isFolder && item.type != "Series" && item.type != "BoxSet") return true
        // Folgen haben selten eine eigene Freigabe – die Serie wurde schon geprüft
        if (item.type == "Episode" && item.officialRating == null) return true
        return allowsRating(item.officialRating)
    }

    fun allowsRating(rating: String?): Boolean {
        if (!active) return true
        val age = ageOf(rating) ?: return showUnrated
        return age <= maxAge
    }

    /** Wandelt Freigaben (FSK, USA, UK, TV) in ein Mindestalter um. */
    fun ageOf(rating: String?): Int? {
        val r = rating?.trim()?.uppercase()?.replace("_", "-") ?: return null
        if (r.isEmpty()) return null
        when (r) {
            "G", "TV-Y", "TV-G", "U", "UC", "E", "ALL", "APPROVED" -> return 0
            "PG", "TV-Y7", "TV-Y7-FV", "TV-PG" -> return 6
            "PG-13", "12A" -> return 12
            "TV-14" -> return 14
            "R", "M", "MA15+" -> return 16
            "NC-17", "TV-MA", "X", "XXX", "AO", "R18+" -> return 18
            "NR", "UNRATED", "NOT RATED" -> return null
        }
        // FSK-12, DE-12, FSK 16, „ab 6“, „12“ …
        return Regex("""(\d{1,2})""").find(r)?.groupValues?.get(1)?.toIntOrNull()
    }
}
