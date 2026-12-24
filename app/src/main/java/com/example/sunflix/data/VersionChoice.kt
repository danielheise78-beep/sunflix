package com.example.sunflix.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import org.json.JSONObject

/**
 * Gewählte Version eines Titels (z. B. 4K oder 1080p), je Gerät gemerkt.
 * [EmbyClient.mediaSource] und die Untertitel richten sich danach; ohne Auswahl gilt die erste Datei des Servers.
 */
object VersionChoice {
    private var prefs: SharedPreferences? = null
    private val chosen = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** Zählt bei jeder Änderung hoch – Seiten laden dann neu. */
    var revision by mutableIntStateOf(0)
        private set

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences("sunflix_versions", Context.MODE_PRIVATE)
        prefs?.all?.forEach { (k, v) -> if (v is String) chosen[k] = v }
    }

    operator fun get(itemId: String): String? = chosen[itemId]

    /** null = wieder die Standard-Version des Servers */
    fun set(itemId: String, sourceId: String?) {
        if (sourceId == null) chosen.remove(itemId) else chosen[itemId] = sourceId
        prefs?.edit { if (sourceId == null) remove(itemId) else putString(itemId, sourceId) }
        revision++
    }

    /** Stelle der gewählten Version in „MediaSources“; 0, wenn nichts gewählt ist oder es sie nicht mehr gibt. */
    fun indexIn(item: JSONObject, wanted: String? = get(item.optString("Id"))): Int {
        val arr = item.optJSONArray("MediaSources") ?: return 0
        if (wanted == null) return 0
        return (0 until arr.length()).firstOrNull { arr.optJSONObject(it)?.optString("Id") == wanted } ?: 0
    }

    fun sourceOf(item: JSONObject): JSONObject? = item.optJSONArray("MediaSources")?.optJSONObject(indexIn(item))
}

/** „4K · HDR · Director's Cut“ – woran man die Version erkennt */
fun MediaSourceInfo.versionLabel(title: String): String {
    val own = name?.trim()?.takeIf { it.isNotEmpty() && !it.equals(title, true) }
        ?.removePrefix(title)?.trim(' ', '-', '–', '.', '_', '[', ']')
        ?.takeIf { it.isNotEmpty() && !Regex("""(?i)^(4k|uhd|2160p|1080p|1080i|720p|576p|480p|hd|sd|hdr|hdr10|dv|\W)+$""").matches(it) }
    return listOfNotNull(if (videoType.equals("Iso", true)) "Disc (ISO)" else null, resolutionLabel, rangeLabel, own).joinToString(" · ").ifBlank { "Version" }
}

/** „HEVC · 58,3 GB“ */
val MediaSourceInfo.versionDetail: String
    get() = listOfNotNull(
        videoCodec?.let { com.example.sunflix.ui.prettyCodec(it) },
        sizeBytes?.let { "%.1f GB".format(java.util.Locale.GERMANY, it / 1e9) }
            ?: bitrate?.let { "%.0f Mbit/s".format(java.util.Locale.GERMANY, it / 1e6) },
    ).joinToString(" · ")
