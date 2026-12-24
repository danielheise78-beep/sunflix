package com.example.sunflix.player

import android.content.Context
import android.net.Uri
import com.example.sunflix.data.SessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.UUID

/**
 * Meldet die Wiedergabe an Emby: Start, Fortschritt alle 10 s, Pause, Ende.
 * Dadurch klappt „Weiterschauen“ geräteübergreifend und Emby markiert Titel als gesehen.
 * Fehler werden ignoriert (z. B. offline).
 */
class PlaybackReporter(context: Context, private val itemId: String, url: String) {

    private val client = SessionStore(context).client()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var loop: Job? = null
    private var started = false

    private val uri = Uri.parse(url)
    private val transcoding = url.contains("master.m3u8")
    private val mediaSourceId: String? = runCatching { uri.getQueryParameter("MediaSourceId") }.getOrNull()
    val playSessionId: String = runCatching { uri.getQueryParameter("PlaySessionId") }.getOrNull()
        ?: UUID.randomUUID().toString()

    private fun body(positionMs: Long, paused: Boolean, event: String? = null) = JSONObject().apply {
        put("ItemId", itemId)
        mediaSourceId?.let { put("MediaSourceId", it) }
        put("PlaySessionId", playSessionId)
        put("PositionTicks", positionMs.coerceAtLeast(0) * 10_000)
        put("IsPaused", paused)
        put("CanSeek", true)
        put("PlayMethod", if (transcoding) "Transcode" else "DirectPlay")
        event?.let { put("EventName", it) }
    }

    /** Startet das Melden. [position]/[paused] werden im Hauptthread abgefragt. Liefert true beim ersten Start. */
    fun start(position: () -> Long, paused: () -> Boolean): Boolean {
        val c = client ?: return false
        if (started) return false
        started = true
        loop = scope.launch {
            runCatching { c.reportPlaying(body(position(), paused())) }
            while (isActive) {
                delay(10_000)
                runCatching { c.reportProgress(body(position(), paused(), "timeupdate")) }
            }
        }
        return true
    }

    fun pauseChanged(positionMs: Long, paused: Boolean) {
        val c = client ?: return
        if (!started) return
        scope.launch { runCatching { c.reportProgress(body(positionMs, paused, if (paused) "pause" else "unpause")) } }
    }

    /** Ende melden – läuft auch noch, wenn die Activity schon zerstört wird. */
    fun stop(positionMs: Long) {
        val c = client ?: return
        loop?.cancel()
        val wasStarted = started
        started = false
        scope.cancel()
        if (!wasStarted) return
        CoroutineScope(Dispatchers.IO).launch {
            withContext(NonCancellable) {
                runCatching { c.reportStopped(body(positionMs, false)) }
                // Erst jetzt kennt der Server die neue Stelle → Seiten neu laden, damit „Fortsetzen“ sofort erscheint
                withContext(Dispatchers.Main) { com.example.sunflix.data.DataRefresh.bump() }
                if (transcoding) c.stopEncoding(playSessionId)
                // 🏆 Familien-Liga: Punkte, wenn zu Ende geschaut
                com.example.sunflix.data.League.afterPlayback(c, itemId)
            }
        }
    }
}
