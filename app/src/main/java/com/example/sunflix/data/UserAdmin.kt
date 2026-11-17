package com.example.sunflix.data

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject
import java.time.Duration
import java.time.OffsetDateTime

/** Ein Emby-Benutzer mit Rechten und Statistik (nur für Administratoren lesbar). */
data class ServerUser(
    val id: String,
    val name: String,
    val imageTag: String?,
    val isAdmin: Boolean,
    val isDisabled: Boolean,
    val isHidden: Boolean,
    val hasPassword: Boolean,
    val lastLogin: OffsetDateTime?,
    val lastActivity: OffsetDateTime?,
    /** Rechte: Anzeigename → erlaubt? */
    val permissions: List<Pair<String, Boolean>>,
    val allLibraries: Boolean,
    val libraries: List<String>,
    val maxParentalRating: Int?,
    val remoteBitrateLimit: Long?,
    val streamLimit: Int?,
    var moviesPlayed: Int? = null,
    var episodesPlayed: Int? = null,
    var nowPlaying: String? = null,
    var device: String? = null,
)

class UserAdmin(private val client: EmbyClient) {

    suspend fun load(): List<ServerUser> = coroutineScope {
        val usersJson = try {
            JSONArray(client.rawGet("/Users"))
        } catch (e: EmbyException) {
            throw EmbyException("Die Benutzerverwaltung sehen nur Administratoren des Emby-Servers")
        }
        // Bibliotheksnamen für die Zugriffsrechte
        val folders = runCatching {
            val o = JSONObject(client.rawGet("/Library/MediaFolders"))
            val items = o.optJSONArray("Items") ?: JSONArray()
            (0 until items.length()).associate { i ->
                val f = items.getJSONObject(i)
                f.optString("Guid", f.optString("Id")) to f.optString("Name")
            } + (0 until items.length()).associate { i ->
                val f = items.getJSONObject(i)
                f.optString("Id") to f.optString("Name")
            }
        }.getOrDefault(emptyMap())

        val users = (0 until usersJson.length()).map { parse(usersJson.getJSONObject(it), folders) }

        // Statistik pro Benutzer parallel holen
        users.map { u ->
            async {
                u.moviesPlayed = count(u.id, "Movie")
                u.episodesPlayed = count(u.id, "Episode")
            }
        }.awaitAll()

        // Wer schaut gerade?
        runCatching { client.sessions() }.getOrNull()?.forEach { s ->
            val u = users.firstOrNull { it.name == s.user } ?: return@forEach
            if (s.nowPlaying != null) {
                u.nowPlaying = listOfNotNull(s.nowPlaying.title, s.nowPlaying.subtitle).joinToString(" – ")
            }
            u.device = "${s.device} · ${s.client}"
        }
        users.sortedWith(compareByDescending<ServerUser> { it.nowPlaying != null }.thenByDescending { it.lastActivity })
    }

    private suspend fun count(userId: String, type: String): Int? = runCatching {
        JSONObject(
            client.rawGet("/Users/$userId/Items?Recursive=true&IsPlayed=true&IncludeItemTypes=$type&Limit=0&EnableImages=false")
        ).optInt("TotalRecordCount")
    }.getOrNull()

    private fun parse(o: JSONObject, folders: Map<String, String>): ServerUser {
        val p = o.optJSONObject("Policy") ?: JSONObject()
        fun flag(key: String, default: Boolean = false) = p.optBoolean(key, default)
        val enabledFolders = p.optJSONArray("EnabledFolders")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList()
        return ServerUser(
            id = o.getString("Id"),
            name = o.optString("Name"),
            imageTag = o.str("PrimaryImageTag"),
            isAdmin = flag("IsAdministrator"),
            isDisabled = flag("IsDisabled"),
            isHidden = flag("IsHidden") || flag("IsHiddenRemotely"),
            hasPassword = o.optBoolean("HasPassword", o.optBoolean("HasConfiguredPassword", true)),
            lastLogin = o.str("LastLoginDate")?.let { runCatching { OffsetDateTime.parse(it) }.getOrNull() },
            lastActivity = o.str("LastActivityDate")?.let { runCatching { OffsetDateTime.parse(it) }.getOrNull() },
            permissions = listOf(
                "Medien abspielen" to flag("EnableMediaPlayback", true),
                "Video umwandeln (Transcoding)" to flag("EnableVideoPlaybackTranscoding", true),
                "Audio umwandeln" to flag("EnableAudioPlaybackTranscoding", true),
                "Medien herunterladen" to flag("EnableContentDownloading"),
                "Fernzugriff (außerhalb des Heimnetzes)" to flag("EnableRemoteAccess", true),
                "Live-TV" to flag("EnableLiveTvAccess"),
                "Live-TV verwalten" to flag("EnableLiveTvManagement"),
                "Medien löschen" to flag("EnableContentDeletion"),
                "Untertitel herunterladen" to flag("EnableSubtitleDownloading"),
                "Eigene Einstellungen ändern" to flag("EnableUserPreferenceAccess", true),
                "Alle Geräte erlaubt" to flag("EnableAllDevices", true),
            ),
            allLibraries = flag("EnableAllFolders", true),
            libraries = enabledFolders.map { folders[it] ?: it },
            maxParentalRating = if (p.has("MaxParentalRating") && !p.isNull("MaxParentalRating")) p.optInt("MaxParentalRating") else null,
            remoteBitrateLimit = p.optLong("RemoteClientBitrateLimit").takeIf { it > 0 },
            streamLimit = p.optInt("SimultaneousStreamLimit").takeIf { it > 0 },
        )
    }

    companion object {
        /** „vor 5 Min.“, „vor 3 Std.“, „vor 2 Tagen“ … */
        fun ago(t: OffsetDateTime?): String {
            if (t == null) return "nie"
            val d = Duration.between(t, OffsetDateTime.now())
            return when {
                d.toMinutes() < 2 -> "gerade eben"
                d.toMinutes() < 60 -> "vor ${d.toMinutes()} Min."
                d.toHours() < 24 -> "vor ${d.toHours()} Std."
                d.toDays() < 30 -> "vor ${d.toDays()} Tagen"
                d.toDays() < 365 -> "vor ${d.toDays() / 30} Monaten"
                else -> "vor ${d.toDays() / 365} Jahren"
            }
        }
    }
}
