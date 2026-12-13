package com.example.sunflix.data

import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit

/** Ein Eintrag in einer anpassbaren Liste (Reihenfolge + sichtbar). */
data class LayoutEntry(val id: String, val visible: Boolean)

/**
 * Anpassbares Layout: Reihenfolge/Sichtbarkeit der Startseiten-Reihen und der Reiter
 * sowie die Skalierung der Oberfläche. Änderungen wirken sofort (Compose-State).
 */
object AppLayout {
    const val HERO = "hero"
    const val RESUME = "resume"
    const val ANNIVERSARY = "anniversary"
    const val BIRTH_YEAR = "birthyear"
    const val FAVORITES = "favorites"
    const val LIBRARIES = "libraries"
    const val CHRISTMAS = "christmas"
    const val LATEST_PREFIX = "latest:"

    var home by mutableStateOf<List<LayoutEntry>>(emptyList())
    var tabs by mutableStateOf<List<LayoutEntry>>(emptyList())
    /** Reiter unter dem Banner (Bibliotheken): Reihenfolge + sichtbar */
    var libTabs by mutableStateOf<List<LayoutEntry>>(emptyList())
    /** 0 = automatisch, sonst Faktor (0.8 … 1.4) */
    var scale by mutableFloatStateOf(0f)

    val SCALES = listOf(0f to "Automatisch", 0.7f to "Sehr klein (70 %)", 0.8f to "Klein (80 %)", 0.9f to "Etwas kleiner (90 %)",
        1f to "Normal (100 %)", 1.15f to "Größer (115 %)", 1.3f to "Groß (130 %)", 1.45f to "Sehr groß (145 %)")

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("sunflix_layout", Context.MODE_PRIVATE)

    fun load(context: Context) {
        val p = prefs(context)
        home = decode(p.getString("home", "") ?: "")
        tabs = decode(p.getString("tabs", "") ?: "")
        libTabs = decode(p.getString("libTabs", "") ?: "")
        scale = p.getFloat("scale", 0f)
    }

    fun saveHome(context: Context, list: List<LayoutEntry>) {
        home = list
        prefs(context).edit { putString("home", encode(list)) }
    }

    fun saveTabs(context: Context, list: List<LayoutEntry>) {
        tabs = list
        prefs(context).edit { putString("tabs", encode(list)) }
    }

    fun saveLibTabs(context: Context, list: List<LayoutEntry>) {
        libTabs = list
        prefs(context).edit { putString("libTabs", encode(list)) }
    }

    fun saveScale(context: Context, value: Float) {
        scale = value
        prefs(context).edit { putFloat("scale", value) }
    }

    fun reset(context: Context) {
        prefs(context).edit { clear() }
        load(context)
    }

    private fun encode(list: List<LayoutEntry>) = list.joinToString(";") { "${it.id}=${if (it.visible) 1 else 0}" }

    private fun decode(s: String): List<LayoutEntry> = s.split(";").mapNotNull { part ->
        val i = part.lastIndexOf('=')
        if (i <= 0) null else LayoutEntry(part.substring(0, i), part.substring(i + 1) == "1")
    }

    /**
     * Gespeicherte Reihenfolge auf die tatsächlich vorhandenen Einträge anwenden:
     * unbekannte (neue Bibliotheken) kommen sichtbar ans Ende, verschwundene fallen weg.
     */
    fun merge(saved: List<LayoutEntry>, available: List<String>): List<LayoutEntry> {
        val result = saved.filter { it.id in available }.toMutableList()
        // Neue Einträge an ihrer Standardposition einfügen (z. B. Banner oben, neue Bibliothek hinten)
        available.forEachIndexed { defaultPos, id ->
            if (result.none { it.id == id }) result.add(defaultPos.coerceAtMost(result.size), LayoutEntry(id, true))
        }
        return result
    }

    /** Standard-Reihen der Startseite für die vorhandenen Bibliotheken. */
    fun homeIds(libraries: List<EmbyItem>): List<String> =
        listOf(HERO, RESUME, CHRISTMAS, FAVORITES, ANNIVERSARY, BIRTH_YEAR, LIBRARIES) + libraries
            .filter { it.type != "BoxSet" && (it.collectionType in setOf("movies", "tvshows", "homevideos", "boxsets") || it.collectionType == null) }
            .map { LATEST_PREFIX + it.id }

    /** Automatische Skalierung: optimiert für NVIDIA Shield Pro, Android TV (Full HD & 4K), Tablet & Handy. */
    fun effectiveScale(context: Context): Float {
        if (scale > 0f) return scale
        val cfg = context.resources.configuration
        val tv = (cfg.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION
        return when {
            tv -> {
                // Shield / Android TV meldet meist 540 dp Höhe (1080p @ 320dpi bzw. 4K @ 640dpi);
                // auf 4K-Boxen mit 1080 dp @ 320dpi wird proportional mitskaliert.
                val minDp = cfg.smallestScreenWidthDp
                if (minDp >= 900) (0.96f * (minDp / 540f)).coerceIn(0.96f, 1.85f) else 0.96f
            }
            com.example.sunflix.data.Platform.isDesktop -> 0.9f
            cfg.smallestScreenWidthDp >= 600 -> 0.95f
            else -> 0.92f
        }
    }
}
