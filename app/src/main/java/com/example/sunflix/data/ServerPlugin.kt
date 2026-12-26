package com.example.sunflix.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/**
 * Sunflix-Plugin auf dem Emby-Server: KI, Seerr, Sonarr, Radarr, SABnzbd und AudD laufen darüber.
 * Die Schlüssel liegen nur auf dem Server – die App braucht keine.
 */
object ServerPlugin {
    data class Info(
        val version: String,
        val ai: Boolean,
        val aiProvider: String,
        val aiModel: String,
        val seerr: Boolean,
        val seerrUrl: String,
        val sonarr: Boolean,
        val radarr: Boolean,
        val sab: Boolean,
        val songId: Boolean,
        val youTube: Boolean = false,
        val youTubeChannels: List<String> = emptyList(),
        /** "server" = eigener Docker-Container, sonst Emby-Plugin */
        val kind: String = "plugin",
        val christmasServer: Boolean = false,
        /** Kinostimme für den Vorfilm */
        val voice: Boolean = false,
    )

    /** Adresse des Docker-Containers, falls gefunden (sonst läuft alles über das Emby-Plugin). */
    @Volatile private var base: String? = null
    val isContainer: Boolean get() = info?.kind == "server"
    val containerUrl: String? get() = base

    @Volatile private var client: EmbyClient? = null
    var info by mutableStateOf<Info?>(null)
        private set

    val installed: Boolean get() = info != null
    val aiReady: Boolean get() = info?.ai == true && client != null
    val seerr: Boolean get() = info?.seerr == true && AdminState.isAdmin
    val sonarr: Boolean get() = info?.sonarr == true && AdminState.isAdmin
    val radarr: Boolean get() = info?.radarr == true && AdminState.isAdmin
    val sab: Boolean get() = info?.sab == true && AdminState.isAdmin
    val songId: Boolean get() = info?.songId == true

    /** Beim Start: ist das Plugin installiert und was ist eingerichtet? */
    suspend fun detect(c: EmbyClient, configured: String = "") {
        client = c
        // 1) Eigener Sunflix-Server (Docker)
        for (cand in candidates(configured, c.origin)) {
            val i = runCatching { parse(JSONObject(c.plugin("/Info", timeoutMs = 6_000, base = cand))) }.getOrNull()
            if (i != null && i.kind == "server") { base = cand; info = i; return }
        }
        // 2) Emby-Plugin
        base = null
        info = runCatching { parse(JSONObject(c.plugin("/Info"))) }.getOrNull()
    }

    /**
     * Wo der Sunflix-Server gesucht wird: eingetragene Adresse, dann server.sunflix.org, dann <Emby-Adresse>/sunflix.
     * Die Abfrage schickt die Emby-Anmeldung mit – die feste Adresse gilt darum nur für Emby unter derselben Domain.
     */
    internal fun candidates(configured: String, embyOrigin: String): List<String> = listOfNotNull(
        configured.trim().trimEnd('/').ifBlank { null }?.let { if (it.startsWith("http")) it else "https://$it" },
        "https://server.sunflix.org".takeIf { runCatching { java.net.URI(embyOrigin).host }.getOrNull()?.lowercase()?.endsWith(".sunflix.org") == true },
        "$embyOrigin/sunflix",
    ).distinct()

    private fun parse(o: JSONObject) = Info(
        version = o.optString("Version"),
        ai = o.optBoolean("Ai"),
        aiProvider = o.optString("AiProvider"),
        aiModel = o.optString("AiModel"),
        seerr = o.optBoolean("Seerr"),
        seerrUrl = o.optString("SeerrUrl"),
        sonarr = o.optBoolean("Sonarr"),
        radarr = o.optBoolean("Radarr"),
        sab = o.optBoolean("Sab"),
        songId = o.optBoolean("SongId"),
        youTube = o.optBoolean("YouTube"),
        youTubeChannels = o.optJSONArray("YouTubeChannels")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty(),
        kind = o.optString("Kind").ifBlank { "plugin" },
        christmasServer = o.optBoolean("ChristmasServer"),
        voice = o.optBoolean("Voice"),
    )

    private fun c(): EmbyClient = client ?: throw EmbyException("Nicht mit dem Server verbunden")

    /** KI-Anfrage (Nachrichten im OpenAI-Format) → Antworttext. Blockierend – nur im IO-Thread aufrufen. */
    fun askBlocking(body: JSONObject): String {
        val msgs = body.optJSONArray("messages") ?: JSONArray()
        val out = JSONArray()
        for (i in 0 until msgs.length()) {
            val m = msgs.getJSONObject(i)
            val content = m.opt("content")
            val text = if (content is JSONArray)
                (0 until content.length()).joinToString("\n") { content.getJSONObject(it).optString("text") }
            else content?.toString() ?: ""
            out.put(JSONObject().put("Role", m.optString("role")).put("Content", text))
        }
        val req = JSONObject().put("Messages", out)
        if (body.has("temperature")) req.put("Temperature", body.optDouble("temperature"))
        val r = JSONObject(c().pluginBlocking("/Ai", req, 180_000, base))
        r.optString("Error").takeIf { it.isNotBlank() && it != "null" }?.let { throw EmbyException(it) }
        return r.optString("Text")
    }

    /** Seerr/Sonarr/Radarr/SABnzbd über den Server. Liefert HTTP-Status und Antworttext. Blockierend. */
    fun proxyBlocking(service: String, method: String, path: String, body: String? = null): Pair<Int, String> {
        val req = JSONObject().put("Service", service).put("Method", method).put("Path", path)
        if (body != null) req.put("Body", body)
        val r = JSONObject(c().pluginBlocking("/Proxy", req, 60_000, base))
        return r.optInt("Status") to r.optString("Body")
    }

    /** YouTube Data API über den Server (Schlüssel bleibt dort). Liefert Status und Antwort. */
    fun youTubeBlocking(path: String): Pair<Int, String> {
        val r = JSONObject(c().pluginBlocking("/YouTube", JSONObject().put("Path", path), 30_000, base))
        return r.optInt("Status") to r.optString("Body")
    }

    /** 🩺 Qualitäts-Wächter (nur Sunflix-Server, Admins). */
    fun qualityBlocking(body: JSONObject? = null): String = c().pluginBlocking("/Quality", body, 60_000, base)

    /** 🏆 Familien-Liga (nur Sunflix-Server): GET ohne body, POST mit body. */
    fun leagueBlocking(body: JSONObject? = null): String = c().pluginBlocking("/League", body, 15_000, base)

    /** 🎙 Kinostimme (nur Sunflix-Server): Text → WAV. */
    fun voiceBlocking(text: String): ByteArray {
        val r = JSONObject(c().pluginBlocking("/Voice", JSONObject().put("Text", text), 25_000, base))
        r.optString("Error").takeIf { it.isNotBlank() && it != "null" }?.let { throw EmbyException(it) }
        return java.util.Base64.getDecoder().decode(r.getString("Audio"))
    }

    /** Song-Erkennung: MP3-Schnipsel an den Server, der fragt AudD. Liefert die AudD-Antwort. */
    fun songIdBlocking(audio: ByteArray): JSONObject {
        val req = JSONObject().put("AudioBase64", java.util.Base64.getEncoder().encodeToString(audio))
        val r = JSONObject(c().pluginBlocking("/SongId", req, 60_000, base))
        val status = r.optInt("Status")
        if (status !in 200..299) throw EmbyException(r.optString("Body").ifBlank { "Song-Erkennung fehlgeschlagen ($status)" })
        return JSONObject(r.optString("Body").ifBlank { "{}" })
    }
}
