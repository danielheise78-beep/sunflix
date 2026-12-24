package com.example.sunflix.player

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.sunflix.data.DownloadEntry
import com.example.sunflix.data.Downloads
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.data.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/** Was der eingebaute Player abspielen soll. */
data class PlayRequest(
    val url: String,
    val title: String,
    val itemId: String?,
    val startMs: Long = 0L,
    val disc: Boolean = false,
    val subtitleFile: String? = null,
    val options: List<String> = emptyList(),
)

/** Windows: alles läuft über den eingebauten VLC-Player (Overlay im Hauptfenster). */
object Playback {
    var current by mutableStateOf<PlayRequest?>(null)
    /** Zählt hoch, wenn der Player geschlossen wurde – Bildschirme laden dann neu (Fortschritt). */
    var closedCounter by mutableStateOf(0)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun close() { com.example.sunflix.data.SleepTimer.cancel(); current = null; closedCounter++; com.example.sunflix.data.DataRefresh.bump() }

    private fun languageOptions(
        context: Context, item: EmbyItem? = null, track: com.example.sunflix.data.AudioTrackInfo? = null, singleTrack: Boolean = false,
    ): List<String> {
        val s = Settings(context)
        val pref = item?.let { s.audioPrefFor(it.id, it.seriesId) }
        val audioLang = track?.language ?: pref?.language ?: s.audioLanguage
        return buildList {
            when (audioLang.lowercase()) {
                "de", "deu", "ger" -> add(":audio-language=deu,ger,de")
                "en", "eng" -> add(":audio-language=eng,en")
                "orig" -> Unit
                else -> if (audioLang.isNotBlank()) add(":audio-language=$audioLang")
            }
            // Vom Server umgewandelt: enthält nur noch die gewählte Spur
            if (track != null && !singleTrack) add(":audio-track=${track.audioOrdinal}")
            when (s.subtitleMode) { "de" -> add(":sub-language=deu,ger,de"); "en" -> add(":sub-language=eng,en") }
        }
    }

    /** Server-Pfad → Windows-Pfad (Einstellung „Direkt von der Freigabe“). */
    fun localPath(context: Context, item: EmbyItem): String? {
        val s = Settings(context)
        val from = s.pathFrom.trimEnd('/', '\\').ifEmpty { return null }
        val to = s.pathTo.trimEnd('/', '\\').ifEmpty { return null }
        val p = item.path ?: return null
        if (!p.startsWith(from, ignoreCase = true)) return null
        val local = (to + p.substring(from.length)).replace('/', File.separatorChar)
        return local.takeIf { File(it).exists() }
    }

    /** Andere Tonspur gewählt, die nur der Server liefern kann: denselben Titel an derselben Stelle neu laden. */
    fun reload(context: Context, client: EmbyClient, itemId: String, startMs: Long) {
        scope.launch {
            runCatching { client.item(itemId) }
                .onSuccess { play(context, client, it, startMs) }
                .onFailure { Toast.makeText(context, "Gilt ab der nächsten Wiedergabe", Toast.LENGTH_SHORT).show() }
        }
    }

    /** Gewählte Version (4K, 1080p …) nachschlagen und abspielen. */
    fun play(context: Context, client: EmbyClient, item: EmbyItem, startMs: Long = 0L) {
        val offline = Downloads.completedFile(context, item.id) != null
        if (offline || com.example.sunflix.data.VersionChoice[item.id] == null) { start(context, client, item, null, startMs); return }
        scope.launch { val source = client.mediaSource(item.id); start(context, client, item.withVersion(source), source, startMs) }
    }

    private fun start(context: Context, client: EmbyClient, item: EmbyItem, version: com.example.sunflix.data.MediaSourceInfo?, startMs: Long) {
        Downloads.find(context, item.id)?.let { entry ->
            if (Downloads.completedFile(context, item.id) != null) { playOffline(context, entry, startMs); return }
        }
        val title = if (item.type == "Episode") "${item.seriesName ?: ""} – ${item.name}" else item.name
        val local = localPath(context, item)
        val langs = languageOptions(context, item)
        // Disc direkt von der Freigabe: echtes Menü, auch bei Ordnern
        if (local != null && (item.isIso || item.isDiscFolder)) {
            val mrl = when {
                item.isIso -> File(local).toURI().toString()
                item.isBluRay -> "bluray:///$local"
                else -> "dvd:///$local"
            }
            current = PlayRequest(mrl, title, item.id, 0L, disc = true, options = langs)
            return
        }
        if (item.isIso) {
            current = PlayRequest(client.discUrl(item, version), title, item.id, 0L, disc = true, options = langs)
            return
        }
        scope.launch {
            try {
                val sub = subtitleFor(context, client, item)
                val media = client.mediaSource(item.id)
                val source = if (local == null) media else null
                val settings = Settings(context)
                val track = media?.resolveTrack(settings.audioPrefFor(item.id, item.seriesId), settings.audioLanguage)
                val bitrate = if (local == null) com.example.sunflix.data.NetSpeed.bitrateFor(context, client, source) else 0
                val url = when {
                    local != null -> File(local).toURI().toString()
                    item.isDiscFolder -> {
                        Toast.makeText(context, "Menüs nur bei ISO oder mit Pfad-Ersetzung – Hauptfilm wird abgespielt", Toast.LENGTH_LONG).show()
                        client.hlsUrl(item, 20_000_000, media, audioStreamIndex = track?.streamIndex)
                    }
                    bitrate > 0 -> client.hlsUrl(item, bitrate, source, audioStreamIndex = track?.streamIndex)
                    else -> client.directStreamUrl(item, source)
                }
                current = PlayRequest(url, title, item.id, startMs, subtitleFile = sub,
                    options = languageOptions(context, item, track, singleTrack = local == null && (item.isDiscFolder || bitrate > 0)))
            } catch (e: Exception) {
                Toast.makeText(context, "Abspielen fehlgeschlagen: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    /** KI-übersetzte Untertitel, sonst externe Untertitel vom Server (als Datei für VLC). */
    private suspend fun subtitleFor(context: Context, client: EmbyClient, item: EmbyItem): String? {
        val translated = com.example.sunflix.data.SubtitleTranslator.file(context, item.id)
        if (translated.exists() && translated.length() > 0) return translated.absolutePath
        return runCatching {
            // Nur wenn Untertitel ausdrücklich gewünscht (Deutsch/Englisch)
            val want = Settings(context).subtitleMode
            val codes = when (want) { "de" -> listOf("de", "ger", "deu"); "en" -> listOf("en", "eng"); else -> return@runCatching null }
            val track = client.subtitleTracks(item.id).filter { it.external }
                .firstOrNull { t -> codes.any { c -> t.language?.startsWith(c, true) == true } } ?: return@runCatching null
            val f = File(File(context.cacheDir, "subs").apply { mkdirs() }, "${item.id}-${track.index}.srt")
            f.writeText(client.subtitleSrt(item.id, track))
            f.absolutePath
        }.getOrNull()
    }

    fun playChannel(context: Context, channelId: String) {
        val client = com.example.sunflix.data.SessionStore(context).client() ?: return
        val channel = com.example.sunflix.data.ChannelStore(context).byId(channelId) ?: return
        scope.launch {
            val program = com.example.sunflix.data.TvSchedule.now(channel)
            if (program == null) {
                Toast.makeText(context, "Auf diesem Sender läuft gerade nichts", Toast.LENGTH_SHORT).show()
                return@launch
            }
            try {
                val item = client.item(program.entry.id)
                val media = client.mediaSource(item.id)
                val settings = Settings(context)
                val track = media?.resolveTrack(settings.audioPrefFor(item.id, item.seriesId), settings.audioLanguage)
                val url = localPath(context, item)?.let { File(it).toURI().toString() }
                    ?: client.directStreamUrl(item, media)
                current = PlayRequest(
                    url, "${channel.emoji} ${channel.name} · ${item.name}", item.id,
                    program.offsetAt(System.currentTimeMillis()), options = languageOptions(context, item, track)
                )
            } catch (e: Exception) {
                Toast.makeText(context, "Sender konnte nicht starten: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun playOffline(context: Context, entry: DownloadEntry, startMs: Long = 0L) {
        val translated = com.example.sunflix.data.SubtitleTranslator.file(context, entry.itemId)
        current = PlayRequest(
            File(entry.filePath).toURI().toString(), "⬇ ${entry.name}", entry.itemId,
            if (entry.iso) 0L else startMs, disc = entry.iso,
            subtitleFile = translated.takeIf { it.exists() }?.absolutePath, options = languageOptions(context)
        )
    }

    /** Unter Windows ist der eingebaute Player bereits VLC. */
    fun playWithVlc(context: Context, client: EmbyClient, item: EmbyItem, startMs: Long = 0L) = play(context, client, item, startMs)
}
