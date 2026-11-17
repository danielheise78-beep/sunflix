package com.example.sunflix.data

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Ein gespeichertes Profil (Emby-Benutzer mit Anmeldung). */
data class Profile(
    val server: String,
    val userId: String,
    val token: String,
    val name: String,
    val imageTag: String?,
)

/**
 * Speichert Server, Anmeldungen (mehrere Profile) und Geräte-ID lokal auf dem Gerät.
 * Das aktive Profil steht zusätzlich in den einfachen Schlüsseln (server/userId/token).
 */
class SessionStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("sunflix", Context.MODE_PRIVATE)

    val deviceId: String
        get() = prefs.getString("deviceId", null)
            ?: UUID.randomUUID().toString().also { id -> prefs.edit { putString("deviceId", id) } }

    val lastServer: String get() = prefs.getString("server", "") ?: ""
    val lastUser: String get() = prefs.getString("userName", "") ?: ""
    val userName: String get() = lastUser
    val activeUserId: String? get() = prefs.getString("userId", null)

    /** „Wer schaut?“ beim Start zeigen (nur wenn mehrere Profile gespeichert sind). */
    var pickerOnStart: Boolean
        get() = prefs.getBoolean("pickerOnStart", true)
        set(v) = prefs.edit { putBoolean("pickerOnStart", v) }

    fun profiles(): List<Profile> = runCatching {
        val arr = JSONArray(prefs.getString("profiles", "[]"))
        List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            Profile(o.getString("server"), o.getString("userId"), o.getString("token"), o.getString("name"),
                o.optString("imageTag").ifBlank { null })
        }
    }.getOrDefault(emptyList()).let { list ->
        // Ältere Versionen kannten nur ein Profil – das übernehmen
        if (list.isEmpty()) {
            val s = prefs.getString("server", null); val u = prefs.getString("userId", null); val t = prefs.getString("token", null)
            if (s != null && u != null && t != null) listOf(Profile(s, u, t, lastUser, null)) else emptyList()
        } else list
    }

    private fun saveProfiles(list: List<Profile>) {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(JSONObject().put("server", p.server).put("userId", p.userId).put("token", p.token)
                .put("name", p.name).put("imageTag", p.imageTag ?: ""))
        }
        prefs.edit { putString("profiles", arr.toString()) }
    }

    /** Neue Anmeldung speichern und aktiv machen. */
    fun save(server: String, result: LoginResult) {
        val profile = Profile(server, result.userId, result.token, result.userName, result.imageTag)
        saveProfiles(profiles().filterNot { it.userId == profile.userId && it.server == profile.server } + profile)
        activate(profile)
    }

    fun activate(p: Profile) = prefs.edit {
        putString("server", p.server)
        putString("userId", p.userId)
        putString("token", p.token)
        putString("userName", p.name)
    }

    fun client(): EmbyClient? {
        val server = prefs.getString("server", null) ?: return null
        val userId = prefs.getString("userId", null) ?: return null
        val token = prefs.getString("token", null) ?: return null
        return EmbyClient(server, deviceId, userId, token)
    }

    fun clientFor(p: Profile) = EmbyClient(p.server, deviceId, p.userId, p.token)

    /** Aktives Profil abmelden (und aus der Liste entfernen). */
    fun logout() {
        val id = activeUserId
        saveProfiles(profiles().filterNot { it.userId == id })
        prefs.edit {
            remove("userId")
            remove("token")
        }
    }

    fun removeProfile(p: Profile) {
        saveProfiles(profiles().filterNot { it.userId == p.userId && it.server == p.server })
        if (p.userId == activeUserId) prefs.edit { remove("userId"); remove("token") }
    }
}
