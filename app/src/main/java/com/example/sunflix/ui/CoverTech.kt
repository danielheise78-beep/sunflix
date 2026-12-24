package com.example.sunflix.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Technische Daten für die Cover-Plaketten (4K, HDR, 5.1 …). Der Server braucht dafür lange, deshalb lädt die
 * Bibliothek ohne sie – hier werden sie nur für gerade sichtbare Cover gebündelt nachgereicht.
 * Alles läuft im Oberflächen-Thread, nur Netzwerk und Auswertung nicht.
 */
object CoverTech {
    private const val BATCH = 50
    private val known = mutableStateMapOf<String, EmbyItem>()
    private val requested = HashSet<String>()
    private val waiting = LinkedHashSet<String>()
    private var running = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private fun wanted(item: EmbyItem): Boolean {
        val s = CoverArt.style
        if (s == "off" || item.videoHeight != null) return false
        if (item.type != "Movie" && item.type != "Episode" && item.type != "Video") return false
        return s == "case" || s == "slim" || CoverArt.showRes || CoverArt.showHdr || CoverArt.showAudio || CoverArt.showSubs
    }

    private fun request(client: EmbyClient, id: String) {
        if (!requested.add(id)) return
        waiting += id
        if (running) return
        running = true
        scope.launch {
            try {
                while (waiting.isNotEmpty()) {
                    delay(120)
                    val ids = waiting.take(BATCH)
                    waiting -= ids.toSet()
                    try {
                        client.techInfo(ids).forEach { known[it.id] = it }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        requested -= ids.toSet()   // beim nächsten Anzeigen erneut versuchen
                    }
                }
            } finally { running = false }
        }
    }

    /** Titel samt technischer Daten; fehlen sie noch, werden sie angefordert, sobald das Cover kurz sichtbar ist. */
    @Composable
    fun withTech(item: EmbyItem, client: EmbyClient): EmbyItem {
        if (!wanted(item)) return item
        val t = known[item.id]
        if (t == null) {
            LaunchedEffect(item.id) { delay(200); request(client, item.id) }
            return item
        }
        return item.copy(
            videoWidth = t.videoWidth, videoHeight = t.videoHeight, hdrLabel = t.hdrLabel,
            audioLabel = t.audioLabel, hasSubtitles = t.hasSubtitles, is3D = item.is3D || t.is3D
        )
    }
}
