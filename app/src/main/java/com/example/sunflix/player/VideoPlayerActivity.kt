package com.example.sunflix.player

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.app.AlertDialog
import android.view.Gravity
import androidx.lifecycle.lifecycleScope
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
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
        private const val EXTRA_AUDIO_ORDINAL = "audioOrdinal"
        private const val EXTRA_AUDIO_LANG = "audioLang"

        fun intent(
            context: Context, url: String, title: String, fallbackUrl: String? = null,
            startMs: Long = 0L, itemId: String? = null, vlcUrl: String? = null,
            channelId: String? = null, audioOrdinal: Int = -1, audioLang: String? = null,
        ) =
            Intent(context, VideoPlayerActivity::class.java)
                .putExtra(EXTRA_URL, url)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_FALLBACK, fallbackUrl)
                .putExtra(EXTRA_START, startMs)
                .putExtra(EXTRA_ITEM, itemId)
                .putExtra(EXTRA_VLC, vlcUrl)
                .putExtra(EXTRA_CHANNEL, channelId)
                .putExtra(EXTRA_AUDIO_ORDINAL, audioOrdinal)
                .putExtra(EXTRA_AUDIO_LANG, audioLang)

        private fun languageCodes(lang: String?): Array<String> = when (lang?.lowercase()?.trim()) {
            "de", "deu", "ger" -> arrayOf("de", "deu", "ger")
            "en", "eng" -> arrayOf("en", "eng")
            "fr", "fra", "fre" -> arrayOf("fr", "fra", "fre")
            "es", "spa" -> arrayOf("es", "spa")
            "it", "ita" -> arrayOf("it", "ita")
            "ja", "jpn" -> arrayOf("ja", "jpn")
            null, "" -> emptyArray()
            else -> arrayOf(lang.lowercase())
        }
    }

    private var player: ExoPlayer? = null
    private var mediaSession: SunflixSession? = null
    /** Position beim Pausieren → X-Ray-Panel (null = ausgeblendet) */
    private var xrayAt by mutableStateOf<Long?>(null)
    private var usedFallback = false
    private var reporter: PlaybackReporter? = null
    private var playerView: PlayerView? = null
    private var seriesId: String? = null
    private var errorDialog: AlertDialog? = null
    private var grabberFn: (suspend () -> Any?)? = null

    private lateinit var osd: com.example.sunflix.ui.OsdState
    private val xrayFocus = XRayFocus()
    private var droppedFrames = 0
    private var nextLaunched = false

    @OptIn(UnstableApi::class)
    private fun addDroppedFrameCounter(exo: ExoPlayer) {
        exo.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onDroppedVideoFrames(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
                this@VideoPlayerActivity.droppedFrames += droppedFrames
            }
        })
    }

    @OptIn(UnstableApi::class)
    private fun statsLines(exo: ExoPlayer, url: String): List<String> {
        val v = exo.videoFormat
        val a = exo.audioFormat
        val hdr = when (v?.colorInfo?.colorTransfer) {
            androidx.media3.common.C.COLOR_TRANSFER_ST2084 -> " · HDR10/DV"
            androidx.media3.common.C.COLOR_TRANSFER_HLG -> " · HLG"
            else -> ""
        }
        val mode = when {
            url.contains("master.m3u8") -> "vom Server umgewandelt (HLS)"
            url.startsWith("file:") -> "heruntergeladene Datei"
            else -> "direkt (keine Umwandlung)"
        }
        val net = runCatching { androidx.media3.exoplayer.upstream.DefaultBandwidthMeter.getSingletonInstance(this).bitrateEstimate }.getOrDefault(0L)
        return listOf(
            "Wiedergabe: $mode",
            "Video: ${com.example.sunflix.ui.prettyCodec(v?.sampleMimeType)} ${v?.width ?: "?"}×${v?.height ?: "?"} @ ${"%.3f".format(java.util.Locale.GERMANY, v?.frameRate ?: 0f)} fps$hdr",
            "Decoder: ${v?.codecs ?: "–"}",
            "Ton: ${com.example.sunflix.ui.prettyCodec(a?.sampleMimeType)} · ${a?.channelCount ?: "?"} Kanäle · ${a?.sampleRate ?: "?"} Hz",
            "Bitrate: " + ((v?.bitrate ?: -1).takeIf { it > 0 }?.let { "%.1f Mbit/s".format(java.util.Locale.GERMANY, it / 1e6) } ?: "unbekannt"),
            "Puffer: ${exo.totalBufferedDuration / 1000} s",
            "Verworfene Bilder: $droppedFrames",
            "Netz (geschätzt): " + (if (net > 0) "%.1f Mbit/s".format(java.util.Locale.GERMANY, net / 1e6) else "–"),
            "Bildschirm: ${"%.2f".format(java.util.Locale.GERMANY, DisplayModes.refreshRate(this))} Hz",
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.example.sunflix.ui.theme.SkinState.setting = com.example.sunflix.data.Settings(this).skin
        enterFullscreen()

        val title = intent.getStringExtra(EXTRA_TITLE) ?: ""
        val fallback = intent.getStringExtra(EXTRA_FALLBACK)
        val startMs = intent.getLongExtra(EXTRA_START, 0L)
        val nightAtStart = com.example.sunflix.data.Settings(this).nightMode
        val night = NightAudioProcessor(nightAtStart)
        val exo = ExoPlayer.Builder(this, NightRenderersFactory(this, night, decodeAll = nightAtStart)).build()
        player = exo
        // Wiedergabe-Status an Android melden (Google Home „Kino-Modus“, Assistant, Medientasten)
        val session = SunflixSession(this, title.ifBlank { "Sunflix" },
            onPlay = { exo.play() }, onPause = { exo.pause() }, onSeek = { exo.seekTo(it) }, onStop = { finish() })
        mediaSession = session
        exo.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) = session.update(isPlaying, exo.currentPosition)
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) session.update(false, exo.currentPosition, ended = true)
            }
        })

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
                    if (xrayAt != null) xrayAt = newPosition.positionMs
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playerView?.keepScreenOn = isPlaying
                val firstStart = isPlaying && reporter?.start({ exo.currentPosition }, { !exo.isPlaying }) == true
                if (!firstStart) reporter?.pauseChanged(exo.currentPosition, !isPlaying)
                xrayAt = if (!isPlaying && !exo.playWhenReady && exo.playbackState == Player.STATE_READY)
                    exo.currentPosition else null
            }

            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                exo.videoFormat?.frameRate?.takeIf { it > 0 }?.let { DisplayModes.match(this@VideoPlayerActivity, it) }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    val ch = intent.getStringExtra(EXTRA_CHANNEL)
                    if (com.example.sunflix.data.SleepTimer.atEnd) {
                        // Einschlaf-Timer „Am Ende dieses Titels“: nichts Neues starten
                    } else if (ch != null) {
                        com.example.sunflix.data.SleepTimer.handOver()
                        Playback.playChannel(applicationContext, ch)
                    } else if (!nextLaunched) {
                        val currentId = intent.getStringExtra(EXTRA_ITEM)
                        val nextItem = currentId?.let { com.example.sunflix.data.PlaybackQueue.nextAfter(it) }
                        val client = com.example.sunflix.data.SessionStore(this@VideoPlayerActivity).client()
                        if (nextItem != null && client != null) {
                            nextLaunched = true
                            com.example.sunflix.data.SleepTimer.handOver()
                            Playback.play(this@VideoPlayerActivity, client, nextItem)
                        }
                    }
                    finish()
                }
            }
        })

        addDroppedFrameCounter(exo)

        // Bevorzugte Ton- und Untertitelsprache (erst Auswahl am Titel/Serie, sonst globale Einstellungen)
        val prefs = com.example.sunflix.data.Settings(this)
        val wantedOrdinal = intent.getIntExtra(EXTRA_AUDIO_ORDINAL, -1)
        val wantedLang = intent.getStringExtra(EXTRA_AUDIO_LANG)
        var appliedAudioOrdinal = false
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon().apply {
            val langList = languageCodes(wantedLang)
            if (langList.isNotEmpty()) setPreferredAudioLanguages(*langList)
            else when (prefs.audioLanguage) {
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
        if (wantedOrdinal >= 0) {
            exo.addListener(object : Player.Listener {
                override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                    if (appliedAudioOrdinal) return
                    var seen = 0
                    for (group in tracks.groups) {
                        if (group.type != androidx.media3.common.C.TRACK_TYPE_AUDIO) continue
                        for (i in 0 until group.length) {
                            if (seen == wantedOrdinal) {
                                appliedAudioOrdinal = true
                                // Kann das Gerät diese Spur nicht, wählt ExoPlayer selbst eine passende in der Wunschsprache
                                if (!group.isTrackSupported(i)) return
                                exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                                    .setOverrideForType(androidx.media3.common.TrackSelectionOverride(group.mediaTrackGroup, i))
                                    .build()
                                return
                            }
                            seen++
                        }
                    }
                }
            })
        }
        exo.setMediaItem(mediaItem(intent.requireString(EXTRA_URL), title), startMs)
        exo.prepare()
        exo.playWhenReady = true

        val playerView = PlayerView(this).apply {
            this.player = exo
            useController = false         // eigene Steuerung: PlayerOsd
            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
            isFocusable = true
            isFocusableInTouchMode = true
            keepScreenOn = true
            setBackgroundColor(Color.BLACK)
        }
        val itemId = intent.getStringExtra(EXTRA_ITEM)
        if (itemId != null) reporter = PlaybackReporter(this, itemId, intent.requireString(EXTRA_URL))
        val root = FrameLayout(this).apply { addView(playerView) }
        val playItem: (com.example.sunflix.data.EmbyItem) -> Unit = { next ->
            if (!nextLaunched) {
                nextLaunched = true
                com.example.sunflix.data.SleepTimer.handOver()
                com.example.sunflix.data.SessionStore(this).client()?.let { Playback.play(this, it, next) }
            }
            finish()
        }
        osd = com.example.sunflix.ui.OsdState(osdPlayer(exo, playerView, wantedOrdinal))
        root.addView(
            ComposeView(this).apply {
                setContent {
                    SunflixTheme {
                        com.example.sunflix.ui.PlayerOsd(
                            osd, title, itemId, onClose = ::finish, onPlayItem = playItem,
                            onRestart = { ms ->
                                if (itemId != null && !nextLaunched) Playback.restart(this@VideoPlayerActivity, itemId, ms) {
                                    nextLaunched = true
                                    com.example.sunflix.data.SleepTimer.handOver()
                                    finish()
                                }
                            },
                        )
                    }
                }
            },
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        )
        osd.show()
        if (itemId != null) {
            // X-Ray-Panel rechts über dem Video, erscheint beim Pausieren
            root.addView(
                ComposeView(this).apply {
                    setContent {
                        SunflixTheme {
                            xrayAt?.takeIf { xrayOpen() }?.let { pos ->
                                xrayFocus.Host {
                                    XRayPanel(itemId, pos, onClose = { xrayAt = null }, onSeek = { ms ->
                                        exo.seekTo(ms); xrayAt = null; exo.play()
                                    })
                                }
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
            // Pause-Bildschirm links: Titel, Restzeit, Kurzinhalt
            root.addView(
                ComposeView(this).apply {
                    setContent {
                        SunflixTheme {
                            xrayAt?.takeIf { !osd.visible }?.let { pos -> com.example.sunflix.ui.PauseInfo(itemId, pos, exo.duration.coerceAtLeast(0)) }
                        }
                    }
                },
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    Gravity.START
                )
            )
        }
        if (itemId != null) {
            // „Intro überspringen“ / „Nächste Folge“ unten rechts
            root.addView(
                ComposeView(this).apply {
                    setContent {
                        SunflixTheme {
                            // Über der Steuerung, solange sie zu sehen ist
                            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.padding(end = 28.dp, bottom = if (osd.visible) 156.dp else 40.dp)) {
                            com.example.sunflix.ui.PlayerExtras(
                                itemId = itemId,
                                position = { exo.currentPosition },
                                duration = { exo.duration.coerceAtLeast(0) },
                                onSeek = { exo.seekTo(it) },
                                onFinish = { finish() },
                                onPlayNext = playItem
                            )
                            }
                        }
                    }
                },
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.END
                )
            )
            // Serie merken, damit Intro-Sprünge gelernt werden können
            lifecycleScope.launch {
                seriesId = runCatching { com.example.sunflix.data.SessionStore(this@VideoPlayerActivity).client()?.item(itemId)?.seriesId }.getOrNull()
            }
        }
        // Wiedergabe-Informationen („Stats for Nerds“), an- und abschaltbar im ⚙-Menü der Steuerung
        val url = intent.requireString(EXTRA_URL)
        root.addView(
            ComposeView(this).apply {
                setContent {
                    SunflixTheme {
                        com.example.sunflix.ui.StatsPanel({ statsLines(exo, url) }, androidx.compose.ui.Modifier.padding(start = 12.dp, top = 76.dp))
                    }
                }
            },
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START)
        )
        // 🌙 Nachtmodus und 😴 Einschlaf-Timer
        root.addView(
            ComposeView(this).apply {
                setContent {
                    SunflixTheme {
                        com.example.sunflix.ui.PlayerMenuHost(
                            nightOn = { com.example.sunflix.data.Settings(this@VideoPlayerActivity).nightMode },
                            onToggleNight = {
                                val on = !prefs.nightMode
                                prefs.nightMode = on
                                night.enabled = on
                                Toast.makeText(this@VideoPlayerActivity, if (on) "🌙 Nachtmodus an" else "Nachtmodus aus", Toast.LENGTH_SHORT).show()
                                // Der Ton könnte gerade unbearbeitet an den Receiver gehen → neu starten und selbst dekodieren
                                if (on && !nightAtStart && itemId != null && intent.getStringExtra(EXTRA_CHANNEL) == null && !nextLaunched)
                                    Playback.restart(this@VideoPlayerActivity, itemId, exo.currentPosition) {
                                        nextLaunched = true
                                        com.example.sunflix.data.SleepTimer.handOver()
                                        finish()
                                    }
                            },
                            onPause = { exo.pause() },
                            onContinue = { exo.play() },
                            onExit = { finish() },
                        )
                    }
                }
            },
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        )
        setContentView(root)
        this.playerView = playerView
        // Standbild für die X-Ray-Gesichtserkennung
        val grabber: suspend () -> Any? = { com.example.sunflix.data.FaceId.grabFrom(playerView) }
        grabberFn = grabber
        com.example.sunflix.data.FaceId.grabber = grabber
        playerView.requestFocus()
    }

    /** Verbindet die gemeinsame Steuerung mit ExoPlayer. */
    @OptIn(UnstableApi::class)
    private fun osdPlayer(exo: ExoPlayer, view: PlayerView, startOrdinal: Int) = object : com.example.sunflix.ui.OsdPlayer {
        private val audio = androidx.media3.common.C.TRACK_TYPE_AUDIO
        private val text = androidx.media3.common.C.TRACK_TYPE_TEXT

        override val playing get() = exo.playWhenReady && exo.playbackState != Player.STATE_ENDED
        override val positionMs get() = exo.currentPosition
        override val durationMs get() = exo.duration.coerceAtLeast(0)
        override val bufferedMs get() = exo.bufferedPosition
        override fun togglePause() { if (playing) exo.pause() else exo.play() }
        override fun seekTo(ms: Long) = exo.seekTo(ms)

        /** Alle Spuren einer Art in der Reihenfolge der Datei */
        private fun tracks(type: Int) = exo.currentTracks.groups.filter { it.type == type }
            .flatMap { g -> (0 until g.length).map { g to it } }

        /** Wandelt der Server um, enthält der Stream nur die eine angeforderte Tonspur. */
        private fun converted() = usedFallback || intent.getStringExtra(EXTRA_URL)?.contains("master.m3u8") == true

        private fun select(type: Int, group: androidx.media3.common.Tracks.Group, index: Int) {
            exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon().setTrackTypeDisabled(type, false)
                .setOverrideForType(androidx.media3.common.TrackSelectionOverride(group.mediaTrackGroup, index)).build()
        }

        override fun audioOrdinal() = if (converted()) startOrdinal else tracks(audio).indexOfFirst { (g, i) -> g.isTrackSelected(i) }
        override fun selectAudio(ordinal: Int): Boolean {
            if (converted()) return false
            val (g, i) = tracks(audio).getOrNull(ordinal) ?: return false
            if (!g.isTrackSupported(i)) return false
            select(audio, g, i)
            return true
        }

        private fun label(f: androidx.media3.common.Format, n: Int): String {
            val lang = com.example.sunflix.data.languageLabelOf(f.language)
            return listOfNotNull(lang, f.label?.takeIf { !it.equals(lang, true) }).joinToString(" · ").ifBlank { "Spur ${n + 1}" }
        }

        override fun ownAudioTracks() = tracks(audio).mapIndexed { n, (g, i) ->
            val f = g.getTrackFormat(i)
            com.example.sunflix.ui.OsdOption(label(f, n), com.example.sunflix.ui.prettyCodec(f.sampleMimeType), g.isTrackSelected(i)) { select(audio, g, i) }
        }

        override fun subtitleTracks(): List<com.example.sunflix.ui.OsdOption> {
            val list = tracks(text).filter { (g, i) -> g.isTrackSupported(i) }
            return listOf(com.example.sunflix.ui.OsdOption("Aus", selected = list.none { (g, i) -> g.isTrackSelected(i) }) {
                exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon().clearOverridesOfType(text).setTrackTypeDisabled(text, true).build()
            }) + list.mapIndexed { n, (g, i) ->
                com.example.sunflix.ui.OsdOption(label(g.getTrackFormat(i), n), selected = g.isTrackSelected(i)) { select(text, g, i) }
            }
        }

        override fun speed() = exo.playbackParameters.speed
        override fun setSpeed(speed: Float) = exo.setPlaybackSpeed(speed)

        override fun extraOptions(open: (com.example.sunflix.ui.OsdPanel) -> Unit): List<com.example.sunflix.ui.OsdOption> {
            val modes = listOf(
                androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT to "Original",
                androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM to "Zoom (Ränder abschneiden)",
                androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL to "Strecken",
            )
            return listOf(com.example.sunflix.ui.OsdOption("Bildformat", modes.firstOrNull { it.first == view.resizeMode }?.second?.substringBefore(" (")) {
                open(com.example.sunflix.ui.OsdPanel("Bildformat") {
                    modes.map { (m, name) -> com.example.sunflix.ui.OsdOption(name, selected = m == view.resizeMode) { view.resizeMode = m } }
                })
            })
        }
    }

    /** X-Ray erscheint beim Pausieren, sobald die Steuerung ausgeblendet ist. */
    private fun xrayOpen() = xrayAt != null && !osd.visible && !com.example.sunflix.data.SleepTimer.prompt

    private var backConsumed = false

    /** Zurück: erst Einblendungen ausblenden – erst wenn nichts mehr zu sehen ist, den Player verlassen. */
    private fun hideOverlay(): Boolean = when {
        !::osd.isInitialized -> false
        osd.back() -> true
        com.example.sunflix.ui.PlayerStats.visible -> { com.example.sunflix.ui.PlayerStats.visible = false; true }
        xrayAt != null -> { xrayAt = null; playerView?.requestFocus(); true }
        else -> false
    }

    private var menuKeyDown = 0

    /** Tasten für Schnellmenü und „Schaust du noch?“; true = verarbeitet. */
    private fun menuKey(event: android.view.KeyEvent): Boolean {
        val menu = com.example.sunflix.ui.PlayerMenu
        val prompt = com.example.sunflix.data.SleepTimer.prompt
        val k = event.keyCode
        // Loslassen einer hier verarbeiteten Taste nicht weitergeben
        if (event.action == android.view.KeyEvent.ACTION_UP && k == menuKeyDown) { menuKeyDown = 0; return true }
        if (event.action != android.view.KeyEvent.ACTION_DOWN || (!prompt && !menu.open)) return false
        val ok = k == android.view.KeyEvent.KEYCODE_DPAD_CENTER || k == android.view.KeyEvent.KEYCODE_ENTER ||
            k == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER
        val back = k == android.view.KeyEvent.KEYCODE_BACK || k == android.view.KeyEvent.KEYCODE_ESCAPE
        val up = k == android.view.KeyEvent.KEYCODE_DPAD_UP
        val down = k == android.view.KeyEvent.KEYCODE_DPAD_DOWN
        val side = k == android.view.KeyEvent.KEYCODE_DPAD_LEFT || k == android.view.KeyEvent.KEYCODE_DPAD_RIGHT
        if (!ok && !back && !up && !down && !side) return false
        menuKeyDown = k
        val first = event.repeatCount == 0
        when {
            prompt -> if (first && ok) menu.keepWatching() else if (first && back) menu.stopWatching()
            up -> menu.move(-1)
            down -> menu.move(1)
            first && ok -> menu.select()
            first && back -> menu.hide()
        }
        return true
    }

    @OptIn(UnstableApi::class)
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        // Schnellmenü und „Schaust du noch?“ haben Vorrang vor allen anderen Tasten
        if (menuKey(event)) return true
        if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK || event.keyCode == android.view.KeyEvent.KEYCODE_ESCAPE) {
            if (event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0) backConsumed = hideOverlay()
            if (backConsumed) { if (event.action == android.view.KeyEvent.ACTION_UP) backConsumed = false; return true }
        }
        if (::osd.isInitialized && osd.remoteKey(event, xrayOpen(), xrayFocus)) return true
        return super.dispatchKeyEvent(event)
    }

    /** Zeigt die genaue Fehlerursache und bietet die VLC-Engine als Ausweg an. */
    @OptIn(UnstableApi::class)
    private fun showError(error: PlaybackException, title: String, startMs: Long) {
        if (isFinishing || isDestroyed) return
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
        errorDialog?.dismiss()
        errorDialog = AlertDialog.Builder(this)
            .setTitle("Wiedergabe fehlgeschlagen")
            .setMessage("$reason\n\nTechnisch: ${error.errorCodeName}${http?.let { " · HTTP ${it.responseCode}" } ?: ""}")
            .setNegativeButton("Schließen") { _, _ -> finish() }
            .apply {
                if (vlcUrl != null) setPositiveButton("Mit VLC versuchen") { _, _ ->
                    com.example.sunflix.data.SleepTimer.handOver()
                    startActivity(
                        VlcPlayerActivity.intent(
                            this@VideoPlayerActivity, vlcUrl, title, discMode = false,
                            startMs = player?.currentPosition?.coerceAtLeast(startMs) ?: startMs,
                            itemId = intent.getStringExtra(EXTRA_ITEM),
                            audioOrdinal = intent.getIntExtra(EXTRA_AUDIO_ORDINAL, -1),
                            audioLang = intent.getStringExtra(EXTRA_AUDIO_LANG),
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

    override fun onPause() {
        super.onPause()
        player?.pause()
    }

    override fun onDestroy() {
        errorDialog?.dismiss()
        errorDialog = null
        if (isFinishing) com.example.sunflix.data.SleepTimer.playerClosed()
        if (com.example.sunflix.data.FaceId.grabber === grabberFn) {
            com.example.sunflix.data.FaceId.grabber = null
        }
        player?.let { reporter?.stop(it.currentPosition) }
        mediaSession?.release()
        mediaSession = null
        player?.release()
        player = null
        super.onDestroy()
    }
}
