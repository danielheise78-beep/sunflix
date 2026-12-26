package com.example.sunflix.data

import android.content.Context
import androidx.core.content.edit

/** App-Einstellungen (lokal auf dem Gerät gespeichert). */
class Settings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("sunflix_settings", Context.MODE_PRIVATE)

    /** auto = ExoPlayer, VLC nur für Discs · vlc = immer VLC-Engine */
    var player: String
        get() = prefs.getString("player", "auto") ?: "auto"
        set(v) = prefs.edit { putString("player", v) }

    /** 0 = Original (direkt abspielen), sonst Bitrate in bit/s für die Umwandlung */
    var maxBitrate: Int
        get() = prefs.getInt("maxBitrate", 0)
        set(v) = prefs.edit { putInt("maxBitrate", v) }

    var sort: SortOption
        get() = runCatching { SortOption.valueOf(prefs.getString("sort", "Name") ?: "Name") }.getOrDefault(SortOption.Name)
        set(v) = prefs.edit { putString("sort", v.name) }

    var sortDescending: Boolean
        get() = prefs.getBoolean("sortDesc", false)
        set(v) = prefs.edit { putBoolean("sortDesc", v) }

    var unwatchedOnly: Boolean
        get() = prefs.getBoolean("unwatchedOnly", false)
        set(v) = prefs.edit { putBoolean("unwatchedOnly", v) }

    /** standard | christmas | auto (Weihnachten im Dezember) */
    var skin: String
        get() = prefs.getString("skin", "auto") ?: "auto"
        set(v) = prefs.edit { putString("skin", v) }

    var kidsActive: Boolean
        get() = prefs.getBoolean("kidsActive", false)
        set(v) = prefs.edit { putBoolean("kidsActive", v) }

    var kidsMaxAge: Int
        get() = prefs.getInt("kidsMaxAge", 6)
        set(v) = prefs.edit { putInt("kidsMaxAge", v) }

    var kidsShowUnrated: Boolean
        get() = prefs.getBoolean("kidsShowUnrated", false)
        set(v) = prefs.edit { putBoolean("kidsShowUnrated", v) }

    var kidsPin: String
        get() = prefs.getString("kidsPin", "") ?: ""
        set(v) = prefs.edit { putString("kidsPin", v) }

    var sonarrUrl: String
        get() = prefs.getString("sonarrUrl", "") ?: ""
        set(v) = prefs.edit { putString("sonarrUrl", v.trim()) }
    var sonarrKey: String
        get() = prefs.getString("sonarrKey", "") ?: ""
        set(v) = prefs.edit { putString("sonarrKey", v.trim()) }
    var radarrUrl: String
        get() = prefs.getString("radarrUrl", "") ?: ""
        set(v) = prefs.edit { putString("radarrUrl", v.trim()) }
    var radarrKey: String
        get() = prefs.getString("radarrKey", "") ?: ""
        set(v) = prefs.edit { putString("radarrKey", v.trim()) }
    var sabUrl: String
        get() = prefs.getString("sabUrl", "") ?: ""
        set(v) = prefs.edit { putString("sabUrl", v.trim()) }
    var sabKey: String
        get() = prefs.getString("sabKey", "") ?: ""
        set(v) = prefs.edit { putString("sabKey", v.trim()) }

    /** Seerr-Anmeldung normaler Benutzer (Sitzungs-Cookie, nur für diesen Benutzer) */
    var seerrCookie: String
        get() = prefs.getString("seerrCookie", "") ?: ""
        set(v) = prefs.edit { putString("seerrCookie", v) }

    var seerrCookieUser: String
        get() = prefs.getString("seerrCookieUser", "") ?: ""
        set(v) = prefs.edit { putString("seerrCookieUser", v) }

    /** Hinweis „Neues Abzeichen“ oben auf der Startseite */
    var badgeHint: Boolean
        get() = prefs.getBoolean("badgeHint", false)
        set(v) = prefs.edit { putBoolean("badgeHint", v) }

    /** 🎵 Titelmusik abspielen, wenn eine Serie geöffnet wird */
    var themeMusic: Boolean
        get() = prefs.getBoolean("themeMusic", true)
        set(v) = prefs.edit { putBoolean("themeMusic", v) }

    /** 🍿 Kino-Vorfilm (Vorhang, Gong, Ansage) vor Filmen */
    var cinemaIntro: Boolean
        get() = prefs.getBoolean("cinemaIntro", true)
        set(v) = prefs.edit { putBoolean("cinemaIntro", v) }

    /** 🍿 Kino-Vorfilm: gesprochene Ansage (Kinostimme vom Sunflix-Server, sonst Systemstimme – die klingt je nach Gerät blechern, daher aus) */
    var cinemaVoice: Boolean
        get() = prefs.getBoolean("cinemaVoice", false)
        set(v) = prefs.edit { putBoolean("cinemaVoice", v) }

    /** Adresse des Sunflix-Servers (Docker). Leer = automatisch suchen, siehe [ServerPlugin.candidates]. */
    var sunflixServer: String
        get() = prefs.getString("sunflixServer", "") ?: ""
        set(v) = prefs.edit { putString("sunflixServer", v.trim().trimEnd('/')) }

    var seerrUrl: String
        get() = prefs.getString("seerrUrl", "") ?: ""
        set(v) = prefs.edit { putString("seerrUrl", v.trim()) }

    var seerrKey: String
        get() = prefs.getString("seerrKey", "") ?: ""
        set(v) = prefs.edit { putString("seerrKey", v.trim()) }

    /** de | en | orig */
    var audioLanguage: String
        get() = prefs.getString("audioLang", "de") ?: "de"
        set(v) = prefs.edit { putString("audioLang", v) }

    /** off | forced | de | en */
    var subtitleMode: String
        get() = prefs.getString("subMode", "forced") ?: "forced"
        set(v) = prefs.edit { putString("subMode", v) }

    var notifyNew: Boolean
        get() = prefs.getBoolean("notifyNew", true)
        set(v) = prefs.edit { putBoolean("notifyNew", v) }

    /** API-Schlüssel für die Song-Erkennung (audd.io) */
    var auddKey: String
        get() = prefs.getString("auddKey", "") ?: ""
        set(v) = prefs.edit { putString("auddKey", v.trim()) }

    /** Geburtsjahr für „Dein Jahrgang im Kino“ (0 = nicht gesetzt) */
    var birthYear: Int
        get() = prefs.getInt("birthYear", 0)
        set(v) = prefs.edit { putInt("birthYear", v) }

    /** Windows: Pfad-Ersetzung Server → PC (z. B. /mnt/media → \\NAS\media) für Direktwiedergabe mit Disc-Menüs */
    var pathFrom: String
        get() = prefs.getString("pathFrom", "") ?: ""
        set(v) = prefs.edit { putString("pathFrom", v.trim()) }

    var pathTo: String
        get() = prefs.getString("pathTo", "") ?: ""
        set(v) = prefs.edit { putString("pathTo", v.trim()) }

    /** Dolby Digital / DTS / TrueHD unverändert an den AV-Receiver */
    var audioPassthrough: Boolean
        get() = prefs.getBoolean("audioPassthrough", false)
        set(v) = prefs.edit { putBoolean("audioPassthrough", v) }

    /** 🌙 Nachtmodus: Dialoge lauter, Explosionen leiser */
    var nightMode: Boolean
        get() = prefs.getBoolean("nightMode", false)
        set(v) = prefs.edit { putBoolean("nightMode", v) }

    /** Bildwiederholrate des Fernsehers an den Film anpassen (24p/25p/50p) */
    var matchFrameRate: Boolean
        get() = prefs.getBoolean("matchFrameRate", true)
        set(v) = prefs.edit { putBoolean("matchFrameRate", v) }

    var autoTrailer: Boolean
        get() = prefs.getBoolean("autoTrailer", true)
        set(v) = prefs.edit { putBoolean("autoTrailer", v) }

    var startAnimation: Boolean
        get() = prefs.getBoolean("startAnimation", true)
        set(v) = prefs.edit { putBoolean("startAnimation", v) }

    var startSound: Boolean
        get() = prefs.getBoolean("startSound", true)
        set(v) = prefs.edit { putBoolean("startSound", v) }

    var openRouterKey: String
        get() = prefs.getString("openRouterKey", null)?.takeIf { it.isNotBlank() } ?: ""
        set(v) = prefs.edit { putString("openRouterKey", v.trim()) }

    /** KI-Anbieter: openrouter oder anthropic (Claude direkt) */
    var aiProvider: String
        get() = prefs.getString("aiProvider", null)?.takeIf { it.isNotBlank() }
            ?: if (openRouterKey.isNotBlank() && anthropicKey.isBlank()) "openrouter" else "anthropic"
        set(v) = prefs.edit { putString("aiProvider", v) }

    var anthropicKey: String
        get() = prefs.getString("anthropicKey", null)?.takeIf { it.isNotBlank() } ?: ""
        set(v) = prefs.edit { putString("anthropicKey", v.trim()) }

    var anthropicModel: String
        get() = prefs.getString("anthropicModel", null)?.takeIf { it.isNotBlank() } ?: "claude-haiku-5-5"
        set(v) = prefs.edit { putString("anthropicModel", v.trim()) }

    /** Schlüssel und Modell des gewählten Anbieters */
    val aiKey: String get() = when {
        ServerPlugin.aiReady -> "server"          // KI läuft über das Sunflix-Plugin auf dem Server
        aiProvider == "anthropic" -> anthropicKey
        else -> openRouterKey
    }
    val aiActiveModel: String get() = if (aiProvider == "anthropic") anthropicModel else aiModel

    var aiModel: String
        // Das frühere Standardmodell bietet OpenRouter seit Dezember 2026 nicht mehr an
        get() = currentModel(prefs.getString("aiModel", null))
        set(v) = prefs.edit { putString("aiModel", v.trim().ifBlank { DEFAULT_MODEL }) }

    fun sortFor(folderId: String): SortOption =
        runCatching { SortOption.valueOf(prefs.getString("sort_$folderId", null) ?: sort.name) }.getOrDefault(sort)

    fun setSortFor(folderId: String, option: SortOption) {
        sort = option
        prefs.edit { putString("sort_$folderId", option.name) }
    }

    fun sortDescendingFor(folderId: String): Boolean =
        if (prefs.contains("sortDesc_$folderId")) prefs.getBoolean("sortDesc_$folderId", sortDescending) else sortDescending

    fun setSortDescendingFor(folderId: String, desc: Boolean) {
        sortDescending = desc
        prefs.edit { putBoolean("sortDesc_$folderId", desc) }
    }

    fun unwatchedFor(folderId: String): Boolean =
        if (prefs.contains("unwatched_$folderId")) prefs.getBoolean("unwatched_$folderId", unwatchedOnly) else unwatchedOnly

    fun setUnwatchedFor(folderId: String, unwatched: Boolean) {
        unwatchedOnly = unwatched
        prefs.edit { putBoolean("unwatched_$folderId", unwatched) }
    }

    /** Gespeicherte Tonspur-Auswahl für einen Film, eine Folge oder eine ganze Serie. */
    data class AudioTrackPref(val streamIndex: Int, val audioOrdinal: Int, val language: String?, val label: String)

    fun audioPrefFor(itemId: String, seriesId: String? = null): AudioTrackPref? {
        val raw = prefs.getString("audioPref_$itemId", null)
            ?: seriesId?.let { prefs.getString("audioPref_series_$it", null) }
            ?: return null
        val parts = raw.split("|", limit = 4)
        if (parts.size < 4) return null
        val idx = parts[0].toIntOrNull() ?: return null
        val ord = parts[1].toIntOrNull() ?: return null
        return AudioTrackPref(idx, ord, parts[2].ifBlank { null }, parts[3])
    }

    fun setAudioPref(itemId: String, track: AudioTrackInfo?, forSeries: Boolean = false) {
        val key = if (forSeries) "audioPref_series_$itemId" else "audioPref_$itemId"
        prefs.edit {
            if (track == null) remove(key)
            else putString(key, "${track.streamIndex}|${track.audioOrdinal}|${track.language.orEmpty()}|${track.shortLabel}")
        }
    }

    /** Im Player umgeschaltet: gilt bei Folgen für die ganze Serie. true = Serie, false = nur dieser Titel */
    fun setAudioFromPlayer(itemId: String, seriesId: String?, track: AudioTrackInfo): Boolean {
        if (seriesId == null) { setAudioPref(itemId, track); return false }
        setAudioPref(seriesId, track, forSeries = true)
        setAudioPref(itemId, null)          // sonst würde eine ältere Auswahl dieser Folge vorgehen
        return true
    }

    companion object {
        const val DEFAULT_MODEL = "google/gemini-3.1-flash-lite"

        internal fun currentModel(saved: String?): String = saved?.trim()?.takeUnless { it.isEmpty() || it == "google/gemini-2.5-flash" } ?: DEFAULT_MODEL

        val QUALITIES = listOf(
            -1 to "Automatisch (misst die Verbindung)",
            0 to "Original",
            20_000_000 to "20 Mbit/s",
            10_000_000 to "10 Mbit/s",
            4_000_000 to "4 Mbit/s",
            1_500_000 to "1,5 Mbit/s (mobil)",
        )
    }
}
