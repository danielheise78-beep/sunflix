package com.example.sunflix.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.sunflix.ui.theme.Night
import com.example.sunflix.ui.theme.SunYellow
import com.example.sunflix.ui.theme.SunflixTheme
import kotlinx.coroutines.delay
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout

/**
 * Player auf Basis von libVLC.
 * discMode = true: DVD-/Blu-ray-ISO mit Menü + Steuerkreuz zur Menübedienung.
 */
class VlcPlayerActivity : ComponentActivity() {

    companion object {
        private const val EXTRA_URL = "url"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_DISC = "disc"
        private const val EXTRA_START = "start"
        private const val EXTRA_ITEM = "item"
        private const val EXTRA_AUDIO_ORDINAL = "audioOrdinal"
        private const val EXTRA_AUDIO_LANG = "audioLang"

        fun intent(
            context: Context, url: String, title: String, discMode: Boolean,
            startMs: Long = 0L, itemId: String? = null,
            audioOrdinal: Int = -1, audioLang: String? = null,
        ) =
            Intent(context, VlcPlayerActivity::class.java)
                .putExtra(EXTRA_URL, url)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_DISC, discMode)
                .putExtra(EXTRA_START, startMs)
                .putExtra(EXTRA_ITEM, itemId)
                .putExtra(EXTRA_AUDIO_ORDINAL, audioOrdinal)
                .putExtra(EXTRA_AUDIO_LANG, audioLang)
    }

    /** Zustand, den die Oberfläche anzeigt (wird von libVLC-Events aktualisiert). */
    private class UiState {
        var playing by mutableStateOf(false)
        var buffering by mutableStateOf(true)
        var timeMs by mutableLongStateOf(0L)
        var lengthMs by mutableLongStateOf(0L)
        var hasMenu by mutableStateOf(false)
        var error by mutableStateOf<String?>(null)
        var syncOpen by mutableStateOf(false)
        var subDelayMs by mutableStateOf(0L)
    }

    private lateinit var libVlc: LibVLC
    private lateinit var player: MediaPlayer
    private lateinit var videoLayout: VLCVideoLayout
    private val ui = UiState()
    private var discMode = false
    private var reporter: PlaybackReporter? = null
    private var seriesId: String? = null
    private var shouldAutoPlay = true
    private var nextLaunched = false
    private var grabberFn: (suspend () -> Any?)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.example.sunflix.ui.theme.SkinState.setting = com.example.sunflix.data.Settings(this).skin
        enterFullscreen()

        val url = intent.requireString(EXTRA_URL)
        val title = intent.getStringExtra(EXTRA_TITLE) ?: ""
        discMode = intent.getBooleanExtra(EXTRA_DISC, false)

        libVlc = LibVLC(
            this,
            arrayListOf(
                "--network-caching=3000",   // ISO kommt übers Netz – großzügig puffern
                "--audio-time-stretch",
            ).apply {
                // Ton unverändert an den AV-Receiver (Dolby/DTS)
                val s = com.example.sunflix.data.Settings(this@VlcPlayerActivity)
                if (s.audioPassthrough && !s.nightMode) add("--spdif")
            }
        )
        player = MediaPlayer(libVlc)
        applyNight(com.example.sunflix.data.Settings(this).nightMode)
        mediaSession = SunflixSession(this, intent.getStringExtra(EXTRA_TITLE) ?: "Sunflix",
            onPlay = { player.play() }, onPause = { player.pause() },
            onSeek = { seekTo(it) }, onStop = { finish() })
        val wantedOrdinal = intent.getIntExtra(EXTRA_AUDIO_ORDINAL, -1)
        val wantedLang = intent.getStringExtra(EXTRA_AUDIO_LANG)
        var appliedAudioOrdinal = false
        player.setEventListener { event ->
            when (event.type) {
                MediaPlayer.Event.Playing -> {
                    val firstStart = reporter?.start({ player.time }, { !player.isPlaying }) == true
                    if (!firstStart) reporter?.pauseChanged(player.time, false)
                    ui.playing = true
                    ui.buffering = false
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    refreshTitles()
                    if (wantedOrdinal >= 0 && !appliedAudioOrdinal) {
                        val valid = player.audioTracks?.filter { it.id >= 0 }.orEmpty()
                        valid.getOrNull(wantedOrdinal)?.let {
                            player.setAudioTrack(it.id)
                            appliedAudioOrdinal = true
                        }
                    }
                    mediaSession.update(true, player.time)
                }
                MediaPlayer.Event.Paused, MediaPlayer.Event.Stopped -> {
                    if (ui.playing) reporter?.pauseChanged(player.time, true)
                    ui.playing = false
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    mediaSession.update(false, player.time, ended = event.type == MediaPlayer.Event.Stopped)
                }
                MediaPlayer.Event.Buffering -> ui.buffering = event.buffering < 100f
                MediaPlayer.Event.TimeChanged -> ui.timeMs = event.timeChanged
                MediaPlayer.Event.LengthChanged -> {
                    ui.lengthMs = event.lengthChanged
                    refreshTitles()
                }
                MediaPlayer.Event.Vout -> {
                    refreshTitles()
                    player.currentVideoTrack?.let { t ->
                        if (t.frameRateDen > 0) DisplayModes.match(this, t.frameRateNum.toFloat() / t.frameRateDen)
                    }
                }
                MediaPlayer.Event.EncounteredError -> {
                    ui.buffering = false
                    ui.error = if (discMode)
                        "Die Disc konnte nicht geöffnet werden.\nPrüfe, ob dein Emby-Benutzer „Medien herunterladen“ darf " +
                            "und ob die ISO nicht kopiergeschützt ist."
                    else "Wiedergabe fehlgeschlagen."
                }
                MediaPlayer.Event.EndReached -> {
                    val currentId = intent.getStringExtra(EXTRA_ITEM)
                    val nextItem = if (!discMode && !com.example.sunflix.data.SleepTimer.atEnd) currentId?.let { com.example.sunflix.data.PlaybackQueue.nextAfter(it) } else null
                    val client = com.example.sunflix.data.SessionStore(this@VlcPlayerActivity).client()
                    if (nextItem != null && client != null && !nextLaunched) {
                        nextLaunched = true
                        com.example.sunflix.data.SleepTimer.handOver()
                        Playback.play(this@VlcPlayerActivity, client, nextItem)
                    }
                    finish()
                }
            }
        }

        videoLayout = VLCVideoLayout(this)
        intent.getStringExtra(EXTRA_ITEM)?.let { id ->
            reporter = PlaybackReporter(this, id, url)
            lifecycleScope.launch {
                seriesId = runCatching { com.example.sunflix.data.SessionStore(this@VlcPlayerActivity).client()?.item(id)?.seriesId }.getOrNull()
            }
        }

        Media(libVlc, Uri.parse(url)).also { media ->
            media.setHWDecoderEnabled(true, false)
            val startMs = intent.getLongExtra(EXTRA_START, 0L)
            if (startMs > 0) media.addOption(":start-time=${startMs / 1000}")
            val prefs = com.example.sunflix.data.Settings(this)
            val audioPref = wantedLang?.lowercase()?.trim()?.takeIf { it.isNotBlank() } ?: prefs.audioLanguage
            when (audioPref) {
                "de", "deu", "ger" -> media.addOption(":audio-language=deu,ger,de")
                "en", "eng" -> media.addOption(":audio-language=eng,en")
                "orig" -> Unit
                else -> media.addOption(":audio-language=$audioPref")
            }
            when (prefs.subtitleMode) {
                "de" -> media.addOption(":sub-language=deu,ger,de")
                "en" -> media.addOption(":sub-language=eng,en")
            }
            player.media = media
            media.release()
            // KI-übersetzte deutsche Untertitel
            intent.getStringExtra(Playback.EXTRA_SUBTITLE)?.let { path ->
                player.addSlave(
                    org.videolan.libvlc.interfaces.IMedia.Slave.Type.Subtitle,
                    Uri.fromFile(java.io.File(path)),
                    true
                )
            }
        }

        setContent {
            SunflixTheme {
                PlayerScreen(title)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        player.attachViews(videoLayout, null, false, false)
        val grabber: suspend () -> Any? = { com.example.sunflix.data.FaceId.grabFrom(videoLayout) }
        grabberFn = grabber
        com.example.sunflix.data.FaceId.grabber = grabber
        if (shouldAutoPlay) player.play()
    }

    override fun onStop() {
        super.onStop()
        if (::player.isInitialized) {
            shouldAutoPlay = player.isPlaying
            player.pause()
            player.detachViews()
        }
    }

    private lateinit var mediaSession: SunflixSession

    override fun onDestroy() {
        if (com.example.sunflix.data.FaceId.grabber === grabberFn) {
            com.example.sunflix.data.FaceId.grabber = null
        }
        if (isFinishing) com.example.sunflix.data.SleepTimer.playerClosed()
        if (::mediaSession.isInitialized) mediaSession.release()
        val finalPos = if (::player.isInitialized) player.time.coerceAtLeast(0L) else ui.timeMs
        reporter?.stop(finalPos)
        if (::player.isInitialized) {
            player.setEventListener(null)
            player.detachViews()
        }
        val p = if (::player.isInitialized) player else null
        val v = if (::libVlc.isInitialized) libVlc else null
        if (p != null || v != null) {
            kotlin.concurrent.thread(name = "vlc-release", isDaemon = true) {
                runCatching { p?.stop() }
                runCatching { p?.release() }
                runCatching { v?.release() }
            }
        }
        super.onDestroy()
    }

    // ---------- Steuerung ----------

    private fun applyNight(on: Boolean) {
        runCatching {
            player.setEqualizer(if (!on) null else MediaPlayer.Equalizer.create().apply {
                preAmp = com.example.sunflix.data.NightEq.PREAMP
                com.example.sunflix.data.NightEq.AMPS.forEachIndexed { i, a -> setAmp(i, a) }
            })
        }
    }

    private fun vlcStats(): List<String> {
        val t = player.currentVideoTrack
        val st = runCatching { player.media?.stats }.getOrNull()
        val url = intent.getStringExtra(EXTRA_URL) ?: ""
        return listOf(
            "Wiedergabe: VLC-Engine · " + when {
                url.startsWith("file:") -> "heruntergeladene Datei"
                url.contains("master.m3u8") -> "umgewandelt (HLS)"
                else -> "direkt"
            },
            "Video: ${t?.codec ?: "?"} ${t?.width ?: "?"}×${t?.height ?: "?"}" +
                (t?.takeIf { it.frameRateDen > 0 }?.let { " @ %.3f fps".format(java.util.Locale.GERMANY, it.frameRateNum.toFloat() / it.frameRateDen) } ?: ""),
            "Eingang: " + (st?.let { "%.1f Mbit/s".format(java.util.Locale.GERMANY, it.inputBitrate * 8) } ?: "–"),
            "Bilder: ${st?.displayedPictures ?: 0} gezeigt · ${st?.lostPictures ?: 0} verloren",
            "Ton-Durchleitung: " + if (com.example.sunflix.data.Settings(this).audioPassthrough) "an" else "aus",
            "Untertitel-Verschiebung: ${ui.subDelayMs} ms",
            "Bildschirm: ${"%.2f".format(java.util.Locale.GERMANY, DisplayModes.refreshRate(this))} Hz",
        )
    }

    private fun refreshTitles() {
        ui.hasMenu = player.titles?.any { it.isMenu } == true
    }

    private fun navigate(direction: Int) = player.navigate(direction)

    /** Springt ins Hauptmenü der Disc. */
    private fun openDiscMenu() {
        val index = player.titles?.indexOfFirst { it.isMenu } ?: -1
        if (index >= 0) {
            player.setTitle(index)
        } else {
            android.widget.Toast.makeText(this, "Diese Disc hat kein Menü", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun togglePause() {
        if (player.isPlaying) player.pause() else player.play()
    }

    private fun seekBy(deltaMs: Long) {
        val length = player.length
        if (length <= 0) return
        seekTo((player.time + deltaMs).coerceIn(0L, length))
    }

    /** Springen – und dabei lernen, wo das Intro einer Serie endet. */
    private fun seekTo(ms: Long) {
        val from = player.time
        player.setTime(ms)
        com.example.sunflix.data.IntroSkip.learnFromSeek(this, seriesId, from, ms)
    }

    // Einblendungen (für „Zurück blendet erst alles aus“)
    private var controlsShown by mutableStateOf(true)
    private var xrayHidden by mutableStateOf(false)
    private var backConsumed = false

    /** Zurück: erst Einblendungen ausblenden – erst wenn nichts mehr zu sehen ist, den Player verlassen. */
    private fun hideOverlay(): Boolean {
        val paused = !ui.playing && !ui.buffering && ui.timeMs > 0
        return when {
            com.example.sunflix.ui.PlayerStats.visible -> { com.example.sunflix.ui.PlayerStats.visible = false; true }
            ui.syncOpen -> { ui.syncOpen = false; true }
            controlsShown -> { controlsShown = false; true }
            paused && !xrayHidden && !discMode -> { xrayHidden = true; true }
            else -> false
        }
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

    /** Fernbedienung / Tastatur: Pfeiltasten steuern das Disc-Menü bzw. spulen. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Schnellmenü und „Schaust du noch?“ haben Vorrang vor allen anderen Tasten
        if (menuKey(event)) return true
        if (event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) backConsumed = hideOverlay()
            if (backConsumed) { if (event.action == KeyEvent.ACTION_UP) backConsumed = false; return true }
        }
        val paused = !ui.playing && !ui.buffering && ui.error == null && ui.timeMs > 0
        val xrayVisible = intent.getStringExtra(EXTRA_ITEM) != null && !discMode && paused && !xrayHidden
        val uiOverlayActive = controlsShown || ui.syncOpen || com.example.sunflix.ui.PlayerStats.visible || xrayVisible
        if (event.action == KeyEvent.ACTION_DOWN && !uiOverlayActive) {
            val handled = when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (discMode) navigate(MediaPlayer.Navigate.Up) else { com.example.sunflix.ui.PlayerMenu.show(); menuKeyDown = event.keyCode }
                    true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> if (discMode) { navigate(MediaPlayer.Navigate.Down); true } else false
                KeyEvent.KEYCODE_DPAD_LEFT -> { if (discMode) navigate(MediaPlayer.Navigate.Left) else seekBy(-10_000); true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { if (discMode) navigate(MediaPlayer.Navigate.Right) else seekBy(30_000); true }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    val ok = com.example.sunflix.ui.PlayerOk.action
                    when {
                        discMode -> navigate(MediaPlayer.Navigate.Activate)
                        ok != null -> ok()   // Intro überspringen / Nächste Folge
                        else -> togglePause()
                    }
                    true
                }
                KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_GUIDE -> { if (discMode) openDiscMenu(); discMode }
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_SPACE -> { togglePause(); true }
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { seekBy(30_000); true }
                KeyEvent.KEYCODE_MEDIA_REWIND -> { seekBy(-10_000); true }
                else -> false
            }
            if (handled) return true
        }
        return super.dispatchKeyEvent(event)
    }

    // ---------- Oberfläche ----------

    @Composable
    private fun PlayerScreen(title: String) {
        val itemId0 = intent.getStringExtra(EXTRA_ITEM)
        var controlsVisible by ::controlsShown

        // Ausblenden nach 5 s – aber nicht, solange ein Disc-Menü, Sync oder Stats offen sind
        val inMenuLikely = discMode && ui.lengthMs < 10 * 60 * 1000L
        val keepControlsOpen = inMenuLikely || ui.syncOpen || com.example.sunflix.ui.PlayerStats.visible
        LaunchedEffect(controlsVisible, ui.playing, keepControlsOpen) {
            if (controlsVisible && ui.playing && !keepControlsOpen) {
                delay(5000)
                controlsVisible = false
            }
        }

        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(factory = { videoLayout }, modifier = Modifier.fillMaxSize())

            // Durchsichtige Ebene über dem Video: Tippen blendet die Steuerung ein/aus
            Box(
                Modifier.fillMaxSize().pointerInput(Unit) {
                    detectTapGestures(onTap = { controlsVisible = !controlsVisible })
                }
            )

            if (ui.buffering && ui.error == null) {
                CircularProgressIndicator(Modifier.align(Alignment.Center), color = SunYellow)
            }
            ui.error?.let {
                Text(
                    it,
                    Modifier
                        .align(Alignment.Center)
                        .padding(32.dp)
                        .background(Night.copy(alpha = 0.9f), RoundedCornerShape(12.dp))
                        .padding(16.dp),
                    color = Color.White
                )
            }

            if (controlsVisible) {
                Controls(title, onClose = ::finish)
            }

            // Intro überspringen / Nächste Folge
            if (itemId0 != null && !discMode) {
                Box(Modifier.align(Alignment.BottomEnd).padding(end = 24.dp, bottom = 110.dp)) {
                    com.example.sunflix.ui.PlayerExtras(
                        itemId = itemId0,
                        position = { player.time },
                        duration = { player.length.coerceAtLeast(0) },
                        onSeek = { player.setTime(it) },
                        onFinish = { finish() },
                        onPlayNext = { next ->
                            if (!nextLaunched) {
                                nextLaunched = true
                                com.example.sunflix.data.SleepTimer.handOver()
                                com.example.sunflix.data.SessionStore(this@VlcPlayerActivity).client()?.let {
                                    Playback.play(this@VlcPlayerActivity, it, next)
                                }
                            }
                            finish()
                        }
                    )
                }
            }

            // X-Ray beim Pausieren (nicht im Disc-Menü – dort gibt es keine Text-Untertitel)
            val itemId = intent.getStringExtra(EXTRA_ITEM)
            var xrayClosed by ::xrayHidden
            val paused = !ui.playing && !ui.buffering && ui.error == null && ui.timeMs > 0
            LaunchedEffect(paused) { if (!paused) xrayClosed = false }
            if (itemId != null && !discMode && paused) {
                Box(Modifier.align(Alignment.CenterStart)) {
                    com.example.sunflix.ui.PauseInfo(itemId, ui.timeMs, player.length.coerceAtLeast(0))
                }
            }
            if (itemId != null && !discMode && paused && !xrayClosed && !com.example.sunflix.data.SleepTimer.prompt) {
                Box(Modifier.align(Alignment.CenterEnd).padding(top = 64.dp, bottom = 96.dp)) {
                    com.example.sunflix.ui.XRayPanel(itemId, ui.timeMs, onClose = { xrayClosed = true }, onSeek = { ms ->
                        player.setTime(ms); xrayClosed = true; player.play()
                    })
                }
            }

            // 🌙 Nachtmodus und 😴 Einschlaf-Timer
            com.example.sunflix.ui.PlayerMenuHost(
                nightOn = { com.example.sunflix.data.Settings(this@VlcPlayerActivity).nightMode },
                onToggleNight = {
                    val s = com.example.sunflix.data.Settings(this@VlcPlayerActivity)
                    s.nightMode = !s.nightMode
                    val msg = if (s.nightMode) "🌙 Nachtmodus an" else "Nachtmodus aus"
                    applyNight(s.nightMode)
                    // Durchgeleiteter Ton lässt sich nicht bearbeiten → an derselben Stelle neu starten und selbst dekodieren
                    if (s.nightMode && s.audioPassthrough && itemId != null && !discMode && !nextLaunched) Playback.restart(this@VlcPlayerActivity, itemId, player.time.coerceAtLeast(0)) {
                        nextLaunched = true
                        com.example.sunflix.data.SleepTimer.handOver()
                        finish()
                    }
                    android.widget.Toast.makeText(this@VlcPlayerActivity,
                        if (discMode && s.nightMode && s.audioPassthrough) "$msg – gilt ab der nächsten Wiedergabe" else msg, android.widget.Toast.LENGTH_SHORT).show()
                },
                onPause = { player.pause() },
                onContinue = { player.play() },
                onExit = { finish() },
                modifier = Modifier.align(Alignment.Center)
            )
        }
    }

    @Composable
    private fun Controls(title: String, onClose: () -> Unit) {
        val scrim = Color.Black.copy(alpha = 0.55f)
        Box(Modifier.fillMaxSize()) {
            // Kopfzeile
            Row(
                Modifier.fillMaxWidth().background(scrim).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onClose) { Text("✕", color = Color.White, fontSize = 20.sp) }
                Text(title, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                Spacer(Modifier.weight(1f))
                TrackMenu("🔊 Ton", audio = true)
                TrackMenu("💬 Untertitel", audio = false)
                TextButton(onClick = { ui.syncOpen = !ui.syncOpen }) { Text("⏱ Sync", color = Color.White) }
                com.example.sunflix.ui.StatsToggle()
                com.example.sunflix.ui.PlayerMenuToggle()
                if (discMode) {
                    Button(onClick = ::openDiscMenu) { Text("Disc-Menü", fontWeight = FontWeight.Bold) }
                }
            }

            com.example.sunflix.ui.StatsPanel({ vlcStats() }, Modifier.align(Alignment.TopStart).padding(top = 64.dp))
            if (ui.syncOpen) com.example.sunflix.ui.SubtitleSyncBar(
                ui.subDelayMs,
                onChange = { ms -> ui.subDelayMs = ms; player.spuDelay = ms * 1000 },
                onClose = { ui.syncOpen = false },
                modifier = Modifier.align(Alignment.Center)
            )

            // Steuerkreuz fürs Disc-Menü (rechts)
            if (discMode) {
                DPad(Modifier.align(Alignment.CenterEnd).padding(end = 24.dp))
            }

            // Fortschritt und Wiedergabe (unten)
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(scrim)
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                if (ui.lengthMs > 0) {
                    var dragging by remember { mutableStateOf(false) }
                    var dragValue by remember { mutableFloatStateOf(0f) }
                    val progress = if (dragging) dragValue else ui.timeMs.toFloat() / ui.lengthMs
                    Slider(
                        value = progress.coerceIn(0f, 1f),
                        onValueChange = { dragging = true; dragValue = it },
                        onValueChangeFinished = {
                            seekTo((dragValue * ui.lengthMs).toLong())
                            dragging = false
                        }
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalButton(onClick = { seekBy(-10_000) }) { Text("−10 s") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = ::togglePause) { Text(if (ui.playing) "❚❚ Pause" else "▶ Weiter") }
                    Spacer(Modifier.width(8.dp))
                    FilledTonalButton(onClick = { seekBy(30_000) }) { Text("+30 s") }
                    Spacer(Modifier.weight(1f))
                    Text("${fmt(ui.timeMs)} / ${fmt(ui.lengthMs)}", color = Color.White)
                }
            }
        }
    }

    /** Auswahl von Ton- bzw. Untertitelspur der VLC-Engine. */
    @Composable
    private fun TrackMenu(label: String, audio: Boolean) {
        var open by remember { mutableStateOf(false) }
        var tracks by remember { mutableStateOf<List<Pair<Int, String>>>(emptyList()) }
        var selected by remember { mutableStateOf(-1) }
        Box {
            TextButton(onClick = {
                val list = if (audio) player.audioTracks else player.spuTracks
                tracks = list?.map { it.id to it.name }.orEmpty()
                selected = if (audio) player.audioTrack else player.spuTrack
                open = true
            }) { Text(label, color = Color.White) }
            androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                if (tracks.isEmpty()) {
                    androidx.compose.material3.DropdownMenuItem(text = { Text("Keine weiteren Spuren") }, onClick = { open = false })
                }
                tracks.forEach { (id, name) ->
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text((if (id == selected) "✓ " else "    ") + (if (id == -1) "Aus" else name)) },
                        onClick = {
                            if (audio) player.setAudioTrack(id) else player.setSpuTrack(id)
                            open = false
                        }
                    )
                }
            }
        }
    }

    @Composable
    private fun DPad(modifier: Modifier) {
        val btn = Modifier.size(64.dp)
        val colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color.Black.copy(alpha = 0.6f), contentColor = Color.White)
        @Composable
        fun Key(label: String, dir: Int, highlight: Boolean = false) {
            if (highlight) {
                Button(onClick = { navigate(dir) }, modifier = btn, shape = CircleShape) {
                    Text(label, fontWeight = FontWeight.Bold)
                }
            } else {
                FilledTonalButton(onClick = { navigate(dir) }, modifier = btn, shape = CircleShape, colors = colors) {
                    Text(label, fontSize = 20.sp)
                }
            }
        }
        Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Key("▲", MediaPlayer.Navigate.Up)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Key("◀", MediaPlayer.Navigate.Left)
                Key("OK", MediaPlayer.Navigate.Activate, highlight = true)
                Key("▶", MediaPlayer.Navigate.Right)
            }
            Key("▼", MediaPlayer.Navigate.Down)
        }
    }

    private fun fmt(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
    }
}
