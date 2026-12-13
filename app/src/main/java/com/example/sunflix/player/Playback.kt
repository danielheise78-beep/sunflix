package com.example.sunflix.player

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.data.MediaSourceInfo
import com.example.sunflix.data.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Entscheidet, welcher Player für ein Emby-Item genutzt wird. */
object Playback {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Pfad zu zusätzlichen (KI-übersetzten) Untertiteln für den Player. */
    const val EXTRA_SUBTITLE = "subtitle"

    /** Externe Emby-Untertitel: Liste aus „URL|Sprache|Name“. */
    const val EXTRA_EXTERNAL_SUBS = "externalSubs"

    private fun launchIntent(context: Context, intent: Intent) {
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    private fun Intent.withSubtitles(context: Context, itemId: String): Intent {
        val f = com.example.sunflix.data.SubtitleTranslator.file(context, itemId)
        if (f.exists() && f.length() > 0) putExtra(EXTRA_SUBTITLE, f.absolutePath)
        return this
    }

    fun play(context: Context, client: EmbyClient, item: EmbyItem, startMs: Long = 0L) {
        // Heruntergeladen? Dann immer die lokale Datei (kein Netz nötig)
        com.example.sunflix.data.Downloads.find(context, item.id)?.let { entry ->
            if (com.example.sunflix.data.Downloads.completedFile(context, item.id) != null) {
                playOffline(context, entry, startMs)
                return
            }
        }
        // ISO braucht keine Medienquelle – direkt starten
        if (item.isIso) {
            context.startActivity(
                VlcPlayerActivity.intent(context, client.discUrl(item), item.name, discMode = true, startMs = startMs, itemId = item.id)
            )
            return
        }
        scope.launch {
            try {
                val settings = Settings(context)
                val source = client.mediaSource(item.id)
                val pref = settings.audioPrefFor(item.id, item.seriesId)
                val chosenTrack = pickTrack(source, pref)
                val effectiveSource = chosenTrack?.let { source?.withTrack(it) } ?: source
                // Externe Text-Untertitel (z. B. .srt neben der Datei) – sonst sieht ExoPlayer sie nicht
                val external = runCatching { client.subtitleTracks(item.id) }.getOrDefault(emptyList())
                    .filter { it.external }
                    .map { "${client.subtitleUrl(item.id, it)}|${it.language ?: ""}|${it.title}" }
                // Qualität (Automatisch misst die Verbindung) und Format-Prüfung
                val bitrate = com.example.sunflix.data.NetSpeed.bitrateFor(context, client, effectiveSource)
                val verdict = com.example.sunflix.data.CodecSupport.check(context, effectiveSource)
                start(
                    context, client, item, startMs, effectiveSource, ArrayList(external), bitrate, verdict,
                    audioStreamIndex = chosenTrack?.streamIndex ?: pref?.streamIndex,
                    audioOrdinal = chosenTrack?.audioOrdinal ?: pref?.audioOrdinal ?: -1,
                    audioLang = chosenTrack?.language ?: pref?.language,
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, "Wiedergabe konnte nicht gestartet werden: ${e.message ?: "Fehler"}", Toast.LENGTH_LONG).show()
            }
        }
    }

    /** TV-Sender einschalten: startet die gerade laufende Sendung an der „Live“-Position. */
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
                val source = client.mediaSource(item.id)
                val offset = program.offsetAt(System.currentTimeMillis())
                context.startActivity(
                    VideoPlayerActivity.intent(
                        context, client.directStreamUrl(item, source), "${channel.emoji} ${channel.name} · ${item.name}",
                        client.hlsUrl(item, source = source), offset, item.id,
                        vlcUrl = client.directStreamUrl(item, source), channelId = channel.id
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).withSubtitles(context, item.id)
                )
            } catch (e: Exception) {
                Toast.makeText(context, "Sender konnte nicht starten: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun pickTrack(source: MediaSourceInfo?, pref: Settings.AudioTrackPref?): com.example.sunflix.data.AudioTrackInfo? {
        if (pref == null || source == null || source.audioTracks.isEmpty()) return null
        return source.audioTracks.firstOrNull { it.streamIndex == pref.streamIndex }
            ?: source.audioTracks.firstOrNull { it.audioOrdinal == pref.audioOrdinal && (pref.language == null || it.language == pref.language) }
            ?: pref.language?.let { lang -> source.audioTracks.firstOrNull { it.language.equals(lang, true) } }
            ?: source.audioTracks.getOrNull(pref.audioOrdinal)
    }

    private fun start(
        context: Context, client: EmbyClient, item: EmbyItem, startMs: Long, source: MediaSourceInfo?,
        externalSubs: ArrayList<String> = arrayListOf(),
        bitrate: Int = Settings(context).maxBitrate.coerceAtLeast(0),
        verdict: com.example.sunflix.data.CodecSupport.Verdict? = null,
        audioStreamIndex: Int? = null,
        audioOrdinal: Int = -1,
        audioLang: String? = null,
    ) {
        val settings = Settings(context)
        val direct = client.directStreamUrl(item, source)
        val hls = client.hlsUrl(item, bitrate.takeIf { it > 0 } ?: 10_000_000, source, audioStreamIndex = audioStreamIndex)
        val intent = when {
            // VIDEO_TS-/BDMV-Ordner → Server wandelt den Hauptfilm um
            item.isDiscFolder -> {
                Toast.makeText(context, "Menüs nur bei ISO – Hauptfilm wird abgespielt", Toast.LENGTH_LONG).show()
                VideoPlayerActivity.intent(
                    context, client.hlsUrl(item, bitrate.takeIf { it > 0 } ?: 20_000_000, source, audioStreamIndex = audioStreamIndex), item.name,
                    startMs = startMs, itemId = item.id, audioOrdinal = audioOrdinal, audioLang = audioLang
                )
            }
            // Format kann dieses Gerät nicht → VLC-Engine (dekodiert per Software)
            settings.player == "auto" && bitrate == 0 && verdict?.direct == false -> {
                Toast.makeText(context, "${verdict.reason} – spiele mit VLC-Engine", Toast.LENGTH_LONG).show()
                VlcPlayerActivity.intent(context, direct, item.name, discMode = false, startMs = startMs, itemId = item.id, audioOrdinal = audioOrdinal, audioLang = audioLang)
            }
            // Einstellung „immer VLC“
            settings.player == "vlc" && bitrate == 0 ->
                VlcPlayerActivity.intent(context, direct, item.name, discMode = false, startMs = startMs, itemId = item.id, audioOrdinal = audioOrdinal, audioLang = audioLang)
            // Begrenzte Qualität → vom Server umwandeln lassen
            bitrate > 0 -> VideoPlayerActivity.intent(
                context, client.hlsUrl(item, bitrate, source, audioStreamIndex = audioStreamIndex), item.name,
                startMs = startMs, itemId = item.id, vlcUrl = direct, audioOrdinal = audioOrdinal, audioLang = audioLang
            )
            // Normale Datei → direkt; bei Fehler automatisch umgewandelter Stream, dann VLC anbieten
            else -> VideoPlayerActivity.intent(
                context, direct, item.name, hls,
                startMs, item.id, vlcUrl = direct, audioOrdinal = audioOrdinal, audioLang = audioLang
            )
        }
        if (externalSubs.isNotEmpty()) intent.putStringArrayListExtra(EXTRA_EXTERNAL_SUBS, externalSubs)
        val player = intent.withSubtitles(context, item.id)
        // 🍿 Kino-Vorfilm vor Filmen (nicht beim Fortsetzen)
        if (item.type == "Movie" && startMs < 60_000 && com.example.sunflix.data.Settings(context).cinemaIntro)
            launchIntent(context, CinemaIntroActivity.intent(context, player, item.name, item.year))
        else launchIntent(context, player)
    }

    /** Heruntergeladenen Titel abspielen (ISO mit Disc-Menü über VLC). */
    fun playOffline(context: Context, entry: com.example.sunflix.data.DownloadEntry, startMs: Long = 0L) {
        val url = android.net.Uri.fromFile(java.io.File(entry.filePath)).toString()
        val intent = if (entry.iso)
            VlcPlayerActivity.intent(context, url, entry.name, discMode = true, itemId = entry.itemId)
        else
            VideoPlayerActivity.intent(context, url, "⬇ ${entry.name}", startMs = startMs, itemId = entry.itemId)
        context.startActivity(intent.withSubtitles(context, entry.itemId))
    }

    /** Ausweich-Player für Formate, die ExoPlayer nicht kann (z. B. DTS-Ton, MPEG-2). */
    fun playWithVlc(context: Context, client: EmbyClient, item: EmbyItem, startMs: Long = 0L) {
        scope.launch {
            try {
                val source = client.mediaSource(item.id)
                val pref = Settings(context).audioPrefFor(item.id, item.seriesId)
                val chosen = pickTrack(source, pref)
                launchIntent(
                    context,
                    VlcPlayerActivity.intent(
                        context, client.directStreamUrl(item, source), item.name,
                        discMode = false, startMs = startMs, itemId = item.id,
                        audioOrdinal = chosen?.audioOrdinal ?: pref?.audioOrdinal ?: -1,
                        audioLang = chosen?.language ?: pref?.language,
                    ).withSubtitles(context, item.id)
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, "Wiedergabe konnte nicht gestartet werden: ${e.message ?: "Fehler"}", Toast.LENGTH_LONG).show()
            }
        }
    }
}

internal fun Activity.enterFullscreen() {
    WindowCompat.setDecorFitsSystemWindows(window, false)
    WindowCompat.getInsetsController(window, window.decorView).apply {
        hide(WindowInsetsCompat.Type.systemBars())
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
}

internal fun Intent.requireString(key: String): String =
    getStringExtra(key) ?: error("Intent-Extra $key fehlt")
