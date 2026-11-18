package com.example.sunflix.player

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.app.AlertDialog
import android.view.Gravity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import com.example.sunflix.ui.XRayPanel
import com.example.sunflix.ui.theme.SunflixTheme
import androidx.activity.ComponentActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

/**
 * Normaler Player (Media3/ExoPlayer).
 * Schlägt die Direktwiedergabe fehl, wird automatisch auf den vom Server
 * umgewandelten HLS-Stream gewechselt.
 */
class VideoPlayerActivity : ComponentActivity() {

    companion object {
        private const val EXTRA_URL = "url"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_FALLBACK = "fallback"
        private const val EXTRA_START = "start"
        private const val EXTRA_ITEM = "item"
        private const val EXTRA_VLC = "vlc"
        private const val EXTRA_CHANNEL = "channel"

        fun intent(
            context: Context, url: String, title: String, fallbackUrl: String? = null,
            startMs: Long = 0L, itemId: String? = null, vlcUrl: String? = null,
            channelId: String? = null,
        ) =
            Intent(context, VideoPlayerActivity::class.java)
                .putExtra(EXTRA_URL, url)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_FALLBACK, fallbackUrl)
                .putExtra(EXTRA_START, startMs)
                .putExtra(EXTRA_ITEM, itemId)
                .putExtra(EXTRA_VLC, vlcUrl)
                .putExtra(EXTRA_CHANNEL, channelId)
    }

    private var player: ExoPlayer? = null
    /** Position beim Pausieren → X-Ray-Panel (null = ausgeblendet) */
    private var xrayAt by mutableStateOf<Long?>(null)
    private var usedFallback = false
    private var reporter: PlaybackReporter? = null
    private var playerView: PlayerView? = null
    private var seriesId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.example.sunflix.ui.theme.SkinState.setting = com.example.sunflix.data.Settings(this).skin
        enterFullscreen()

        val title = intent.getStringExtra(EXTRA_TITLE) ?: ""
        val fallback = intent.getStringExtra(EXTRA_FALLBACK)
        val startMs = intent.getLongExtra(EXTRA_START, 0L)
        val exo = ExoPlayer.Builder(this).build()
        player = exo

        exo.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (fallback != null && !usedFallback) {
                    usedFallback = true
                    Toast.makeText(this@VideoPlayerActivity, "Wechsle auf umgewandelten Stream …", Toast.LENGTH_SHORT).show()
                    exo.setMediaItem(mediaItem(fallback, title), exo.currentPosition.coerceAtLeast(startMs))
                    exo.prepare()
                    exo.play()
                } else {
                    showError(error, title, startMs)
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                    com.example.sunflix.data.IntroSkip.learnFromSeek(
                        this@VideoPlayerActivity, seriesId, oldPosition.positionMs, newPosition.positionMs
                    )
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) reporter?.start({ exo.currentPosition }, { !exo.isPlaying })
                reporter?.pauseChanged(exo.currentPosition, !isPlaying)
                xrayAt = if (!isPlaying && !exo.playWhenReady && exo.playbackState == Player.STATE_READY)
                    exo.currentPosition else null
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    // TV-Sender: nahtlos mit der nächsten Sendung weiter
                    intent.getStringExtra(EXTRA_CHANNEL)?.let { Playback.playChannel(applicationContext, it) }
                    finish()
                }
            }
        })

        // Bevorzugte Ton- und Untertitelsprache aus den Einstellungen
        val prefs = com.example.sunflix.data.Settings(this)
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon().apply {
            when (prefs.audioLanguage) {
                "de" -> setPreferredAudioLanguages("de", "deu", "ger")
                "en" -> setPreferredAudioLanguages("en", "eng")
            }
            when {
                intent.hasExtra(Playback.EXTRA_SUBTITLE) -> setPreferredTextLanguage("de")
                prefs.subtitleMode == "de" -> setPreferredTextLanguages("de", "deu", "ger")
                prefs.subtitleMode == "en" -> setPreferredTextLanguages("en", "eng")
                prefs.subtitleMode == "off" -> setIgnoredTextSelectionFlags(androidx.media3.common.C.SELECTION_FLAG_FORCED or androidx.media3.common.C.SELECTION_FLAG_DEFAULT)
            }
        }.build()
        exo.setMediaItem(mediaItem(intent.requireString(EXTRA_URL), title), startMs)
        exo.prepare()
        exo.playWhenReady = true

        val playerView = PlayerView(this).apply {
            this.player = exo
            setShowSubtitleButton(true)   // CC-Knopf; Tonspur über das Zahnrad-Menü
            keepScreenOn = true
            setBackgroundColor(Color.BLACK)
        }
        val itemId = intent.getStringExtra(EXTRA_ITEM)
        if (itemId != null) reporter = PlaybackReporter(this, itemId, intent.requireString(EXTRA_URL))
        val root = FrameLayout(this).apply { addView(playerView) }
        if (itemId != null) {
            // X-Ray-Panel rechts über dem Video, erscheint beim Pausieren
            root.addView(
                ComposeView(this).apply {
                    setContent {
                        SunflixTheme {
                            xrayAt?.let { pos ->
                                XRayPanel(itemId, pos, onClose = { xrayAt = null }, onSeek = { ms ->
                                    exo.seekTo(ms); xrayAt = null; exo.play()
                                })
                            }
                        }
                    }
                },
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    Gravity.END
                )
            )
        }
        if (itemId != null) {
            // „Intro überspringen“ / „Nächste Folge“ unten rechts
            root.addView(
                ComposeView(this).apply {
                    setContent {
                        SunflixTheme {
                            com.example.sunflix.ui.PlayerExtras(
                                itemId = itemId,
                                position = { exo.currentPosition },
                                duration = { exo.duration.coerceAtLeast(0) },
                                onSeek = { exo.seekTo(it) },
                                onPlayNext = { next ->
                                    com.example.sunflix.data.SessionStore(this@VideoPlayerActivity).client()?.let {
                                        Playback.play(this@VideoPlayerActivity, it, next)
                                    }
                                    finish()
                                }
                            )
                        }
                    }
                },
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.END
                ).apply { setMargins(0, 0, 48, 220) }
            )
            // Serie merken, damit Intro-Sprünge gelernt werden können
            lifecycleScope.launch {
                seriesId = runCatching { com.example.sunflix.data.SessionStore(this@VideoPlayerActivity).client()?.item(itemId)?.seriesId }.getOrNull()
            }
        }
        setContentView(root)
        this.playerView = playerView
        // Standbild für die X-Ray-Gesichtserkennung
        com.example.sunflix.data.FaceId.grabber = { com.example.sunflix.data.FaceId.grabFrom(playerView) }
        playerView.requestFocus()
    }

    /** Fernbedienung (Android TV): Tasten an den Player weitergeben, damit Steuerung und Spulen gehen. */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean =
        playerView?.dispatchKeyEvent(event) == true || super.dispatchKeyEvent(event)

    /** Zeigt die genaue Fehlerursache und bietet die VLC-Engine als Ausweg an. */
    @OptIn(UnstableApi::class)
    private fun showError(error: PlaybackException, title: String, startMs: Long) {
        if (isFinishing) return
        val http = generateSequence(error.cause) { it.cause }
            .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
            .firstOrNull()
        val reason = when {
            http != null -> when (http.responseCode) {
                401, 403 -> "Der Server verweigert den Zugriff (HTTP ${http.responseCode}). Darf dein Emby-Benutzer Medien abspielen?"
                404 -> "Datei auf dem Server nicht gefunden (HTTP 404)."
                500 -> "Serverfehler (HTTP 500) – oft kann der Server das Format nicht umwandeln."
                else -> "HTTP-Fehler ${http.responseCode}."
            }
            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                "Keine Verbindung zum Server."
            error.errorCode == PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED ->
                "Unverschlüsselte Verbindung (http) wurde blockiert."
            error.errorCode in 4000..4999 -> "Das Gerät kann dieses Video-/Tonformat nicht abspielen."
            else -> error.message ?: "Unbekannter Fehler"
        }
        val vlcUrl = intent.getStringExtra(EXTRA_VLC)
        AlertDialog.Builder(this)
            .setTitle("Wiedergabe fehlgeschlagen")
            .setMessage("$reason\n\nTechnisch: ${error.errorCodeName}${http?.let { " · HTTP ${it.responseCode}" } ?: ""}")
            .setNegativeButton("Schließen") { _, _ -> finish() }
            .apply {
                if (vlcUrl != null) setPositiveButton("Mit VLC versuchen") { _, _ ->
                    startActivity(
                        VlcPlayerActivity.intent(
                            this@VideoPlayerActivity, vlcUrl, title, discMode = false,
                            startMs = player?.currentPosition?.coerceAtLeast(startMs) ?: startMs,
                            itemId = intent.getStringExtra(EXTRA_ITEM)
                        )
                    )
                    finish()
                }
            }
            .setCancelable(false)
            .show()
    }

    private fun mediaItem(url: String, title: String): MediaItem {
        val builder = MediaItem.Builder()
            .setUri(url)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(title).build())
        val subs = mutableListOf<MediaItem.SubtitleConfiguration>()
        // KI-übersetzte deutsche Untertitel
        intent.getStringExtra(Playback.EXTRA_SUBTITLE)?.let { path ->
            subs += MediaItem.SubtitleConfiguration.Builder(android.net.Uri.fromFile(java.io.File(path)))
                .setMimeType(androidx.media3.common.MimeTypes.APPLICATION_SUBRIP)
                .setLanguage("de")
                .setLabel("Deutsch (KI)")
                .setSelectionFlags(androidx.media3.common.C.SELECTION_FLAG_DEFAULT)
                .build()
        }
        // Externe Untertitel vom Emby-Server (nur bei Direktwiedergabe sinnvoll)
        if (!url.contains("master.m3u8")) {
            intent.getStringArrayListExtra(Playback.EXTRA_EXTERNAL_SUBS)?.forEach { entry ->
                val parts = entry.split("|")
                if (parts.size >= 3) subs += MediaItem.SubtitleConfiguration.Builder(android.net.Uri.parse(parts[0]))
                    .setMimeType(androidx.media3.common.MimeTypes.APPLICATION_SUBRIP)
                    .setLanguage(parts[1].ifBlank { null })
                    .setLabel(parts.drop(2).joinToString("|"))
                    .build()
            }
        }
        if (subs.isNotEmpty()) builder.setSubtitleConfigurations(subs)
        return builder.build()
    }

    override fun onStop() {
        super.onStop()
        player?.pause()
    }

    override fun onDestroy() {
        com.example.sunflix.data.FaceId.grabber = null
        player?.let { reporter?.stop(it.currentPosition) }
        player?.release()
        player = null
        super.onDestroy()
    }
}
