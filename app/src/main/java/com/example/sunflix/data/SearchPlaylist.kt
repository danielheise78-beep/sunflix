package com.example.sunflix.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject

/** Gespeicherte Suche inklusive der gefundenen Treffer-Wiedergabeliste. */
data class SavedSearch(
    val query: String,
    val items: List<EmbyItem>,
)

/**
 * Speichert Suchbegriff und gefundene Titel pro Konto & Suchbereich („search“ / „ai“),
 * bis eine neue Suche gestartet wird oder der Nutzer sie löscht.
 */
object SearchPlaylistStore {
    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences("sunflix_search_store", Context.MODE_PRIVATE)

    private fun key(client: EmbyClient, scope: String): String =
        "${scope}_${client.baseUrl}_${client.userId.orEmpty()}"

    fun load(context: Context, client: EmbyClient, scope: String): SavedSearch? {
        val raw = prefs(context).getString(key(client, scope), null) ?: return null
        return runCatching {
            val o = JSONObject(raw)
            val q = o.optString("query", "")
            val arr = o.optJSONArray("items") ?: JSONArray()
            val list = (0 until arr.length()).mapNotNull { i ->
                runCatching { EmbyItem.from(arr.getJSONObject(i)) }.getOrNull()
            }
            if (q.isBlank() && list.isEmpty()) null else SavedSearch(q, list)
        }.getOrNull()
    }

    fun save(context: Context, client: EmbyClient, scope: String, query: String, items: List<EmbyItem>) {
        val clean = query.trim()
        if (clean.isEmpty() && items.isEmpty()) return
        val o = JSONObject().apply {
            put("query", clean)
            put("items", JSONArray().apply { items.forEach { put(it.toJson()) } })
        }
        prefs(context).edit { putString(key(client, scope), o.toString()) }
    }

    fun clear(context: Context, client: EmbyClient, scope: String) {
        prefs(context).edit { remove(key(client, scope)) }
    }
}

/**
 * Aktive Wiedergabeliste für nahtloses Weiterspielen über gefundene Filme/Serien/Folgen hinweg.
 */
object PlaybackQueue {
    var items by mutableStateOf<List<EmbyItem>>(emptyList())
        private set

    fun set(list: List<EmbyItem>, startItemId: String? = null) {
        val playable = list.filter { !it.isFolder && it.type != "Series" }
        items = if (playable.isNotEmpty() && (startItemId == null || playable.any { it.id == startItemId })) {
            playable
        } else {
            emptyList()
        }
    }

    fun nextAfter(itemId: String): EmbyItem? {
        val idx = items.indexOfFirst { it.id == itemId }
        return if (idx >= 0) items.getOrNull(idx + 1) else null
    }

    fun clear() {
        items = emptyList()
    }
}
