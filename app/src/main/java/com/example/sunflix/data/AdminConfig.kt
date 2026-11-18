package com.example.sunflix.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import org.json.JSONObject

/** Ist der angemeldete Benutzer Administrator auf dem Emby-/Jellyfin-Server? */
object AdminState {
    var isAdmin by mutableStateOf(false)
        private set
    /** Benutzer-Id des aktiven Profils */
    var userId: String? = null
        private set

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("sunflix_admin", Context.MODE_PRIVATE)

    /** Sofort den zuletzt bekannten Stand nehmen (kein Aufblitzen der Admin-Bereiche). */
    fun init(context: Context, client: EmbyClient) {
        userId = client.userId
        isAdmin = prefs(context).getBoolean("admin_${client.baseUrl}_${client.userId}", false)
    }

    suspend fun refresh(context: Context, client: EmbyClient) {
        val o = JSONObject(client.rawGet("/Users/${client.userId}"))
        val admin = o.optJSONObject("Policy")?.optBoolean("IsAdministrator") ?: false
        userId = client.userId
        isAdmin = admin
        prefs(context).edit { putBoolean("admin_${client.baseUrl}_${client.userId}", admin) }
    }
}

/**
 * Schlüssel für Seerr, Sonarr, Radarr, SABnzbd, AudD und KI werden im Admin-Konto auf dem
 * Medienserver gespeichert (Anzeige-Einstellungen von Sunflix). Jedes Gerät, auf dem sich der
 * Admin anmeldet, holt sie automatisch. Andere Benutzer können dieses Konto nicht lesen.
 */
object ConfigSync {
    private const val PREF_ID = "sunflix-config"
    val KEYS = listOf(
        "seerrUrl", "seerrKey", "sonarrUrl", "sonarrKey", "radarrUrl", "radarrKey",
        "sabUrl", "sabKey", "auddKey", "openRouterKey", "aiModel",
        "aiProvider", "anthropicKey", "anthropicModel",
    )

    private fun settingsPrefs(c: Context) = c.applicationContext.getSharedPreferences("sunflix_settings", Context.MODE_PRIVATE)

    fun snapshot(context: Context): Map<String, String> {
        val p = settingsPrefs(context)
        return KEYS.associateWith { p.getString(it, "") ?: "" }
    }

    private fun path(client: EmbyClient) = "/DisplayPreferences/$PREF_ID?userId=${client.userId}&client=sunflix"

    private suspend fun load(client: EmbyClient): JSONObject = runCatching { JSONObject(client.rawGet(path(client))) }
        .getOrElse { JSONObject() }

    /** Vom Server holen. Liefert die Anzahl übernommener Werte. */
    suspend fun pull(context: Context, client: EmbyClient): Int {
        if (!AdminState.isAdmin) return 0
        val custom = load(client).optJSONObject("CustomPrefs") ?: return 0
        val p = settingsPrefs(context)
        var changed = 0
        p.edit {
            KEYS.forEach { k ->
                val v = custom.optString(k, "")
                if (v.isNotBlank() && v != p.getString(k, "")) { putString(k, v); changed++ }
            }
        }
        return changed
    }

    /** Aktuelle Werte dieses Geräts auf den Server schreiben. */
    suspend fun push(context: Context, client: EmbyClient) {
        if (!AdminState.isAdmin) return
        val o = load(client)
        if (!o.has("Id")) o.put("Id", PREF_ID)
        o.put("Client", "sunflix")
        listOf("SortBy" to "SortName", "SortOrder" to "Ascending", "ScrollDirection" to "Horizontal").forEach { (k, v) ->
            if (!o.has(k) || o.isNull(k)) o.put(k, v)
        }
        val custom = o.optJSONObject("CustomPrefs") ?: JSONObject()
        snapshot(context).forEach { (k, v) -> if (v.isNotBlank()) custom.put(k, v) else custom.remove(k) }
        custom.put("sunflixUpdated", System.currentTimeMillis().toString())
        o.put("CustomPrefs", custom)
        client.rawPost(path(client), o)
    }
}
