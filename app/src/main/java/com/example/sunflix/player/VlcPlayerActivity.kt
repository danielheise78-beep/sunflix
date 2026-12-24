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

    /** Springen – und dabei lernen, wo das Intro einer Serie endet. */
    private fun seekTo(ms: Long) {
        val from = player.time
        player.setTime(ms)
        ui.timeMs = ms
        com.example.sunflix.data.IntroSkip.learnFromSeek(this, seriesId, from, ms)
    }

    // Einblendungen (für „Zurück blendet erst alles aus“)
    private val osd: com.example.sunflix.ui.OsdState by lazy { com.example.sunflix.ui.OsdState(osdPlayer).also { it.show() } }
    private val xrayFocus = XRayFocus()
    private var xrayHidden by mutableStateOf(false)
    private var backConsumed = false

    /** Zurück: erst Einblendungen ausblenden – erst wenn nichts mehr zu sehen ist, den Player verlassen. */
    private fun hideOverlay(): Boolean = when {
        // Im Disc-Menü auf dem Handy bleibt die Steuerung stehen → Zurück schließt den Player
        !(discMode && osd.panel == null && inDiscMenu()) && osd.back() -> true
        com.example.sunflix.ui.PlayerStats.visible -> { com.example.sunflix.ui.PlayerStats.visible = false; true }
        paused() && !xrayHidden && !discMode -> { xrayHidden = true; true }
        else -> false
    }

    private fun paused() = !ui.playing && !ui.buffering && ui.error == null && ui.timeMs > 0

    /** Vermutlich gerade im Menü der Disc (kurzer Titel) */
    private fun inDiscMenu() = discMode && ui.lengthMs < 10 * 60 * 1000L

    private fun xrayOpen() = intent.getStringExtra(EXTRA_ITEM) != null && !discMode && paused() && !xrayHidden &&
        !osd.visible && !com.example.sunflix.data.SleepTimer.prompt

    /** Verbindet die gemeinsame Steuerung mit libVLC. */
    private val osdPlayer: com.example.sunflix.ui.OsdPlayer = object : com.example.sunflix.ui.OsdPlayer {
        override val playing get() = ui.playing
        override val positionMs get() = ui.timeMs
        override val durationMs get() = ui.lengthMs.coerceAtLeast(0)
        override fun togglePause() = this@VlcPlayerActivity.togglePause()
        override fun seekTo(ms: Long) = this@VlcPlayerActivity.seekTo(ms)

        private fun audioTracks() = player.audioTracks?.filter { it.id >= 0 }.orEmpty()
        /** Wandelt der Server um, enthält der Stream nur die eine angeforderte Tonspur. */
        private fun converted() = intent.getStringExtra(EXTRA_URL)?.contains("master.m3u8") == true

        override fun audioOrdinal() = if (converted()) intent.getIntExtra(EXTRA_AUDIO_ORDINAL, -1)
        else audioTracks().indexOfFirst { it.id == player.audioTrack }

        override fun selectAudio(ordinal: Int): Boolean {
            if (converted()) return false
            val t = audioTracks().getOrNull(ordinal) ?: return false
            return player.setAudioTrack(t.id)
        }

        override fun ownAudioTracks() = audioTracks().map { t ->
            com.example.sunflix.ui.OsdOption(com.example.sunflix.ui.vlcTrackLabel(t.name), selected = t.id == player.audioTrack) { player.setAudioTrack(t.id) }
        }

        override fun subtitleTracks() = listOf(com.example.sunflix.ui.OsdOption("Aus", selected = player.spuTrack < 0) { player.setSpuTrack(-1) }) +
            player.spuTracks?.filter { it.id >= 0 }.orEmpty().map { t ->
                com.example.sunflix.ui.OsdOption(com.example.sunflix.ui.vlcTrackLabel(t.name), selected = t.id == player.spuTrack) { player.setSpuTrack(t.id) }
            }

        override fun speed() = player.rate
        override fun setSpeed(speed: Float) { player.rate = speed }

        override fun extraOptions(open: (com.example.sunflix.ui.OsdPanel) -> Unit) = buildList {
            if (discMode) add(com.example.sunflix.ui.OsdOption("Disc-Menü") { osd.hide(); openDiscMenu() })
            val modes = listOf(
                MediaPlayer.ScaleType.SURFACE_BEST_FIT to "Original",
                MediaPlayer.ScaleType.SURFACE_FIT_SCREEN to "Zoom (Ränder abschneiden)",
                MediaPlayer.ScaleType.SURFACE_FILL to "Strecken",
            )
            add(com.example.sunflix.ui.OsdOption("Bildformat", modes.firstOrNull { it.first == player.videoScale }?.second?.substringBefore(" (")) {
                open(com.example.sunflix.ui.OsdPanel("Bildformat") {
                    modes.map { (m, name) -> com.example.sunflix.ui.OsdOption(name, selected = m == player.videoScale) { player.videoScale = m } }
                })
            })
            add(com.example.sunflix.ui.OsdOption("Untertitel verschieben") {
                open(com.example.sunflix.ui.subtitleDelayPanel({ ui.subDelayMs }) { ms -> ui.subDelayMs = ms; player.spuDelay = ms * 1000 })
            })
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
        // Disc: Im Menü gehören die Pfeiltasten der Disc; im Film öffnet ▼ die Steuerung
        if (discMode && !(osd.visible && !inDiscMenu())) {
            val dir = when (osdKey(event.keyCode)) {
                com.example.sunflix.ui.OsdKey.Up -> MediaPlayer.Navigate.Up
                com.example.sunflix.ui.OsdKey.Down -> if (inDiscMenu()) MediaPlayer.Navigate.Down else null
                com.example.sunflix.ui.OsdKey.Left -> MediaPlayer.Navigate.Left
                com.example.sunflix.ui.OsdKey.Right -> MediaPlayer.Navigate.Right
                com.example.sunflix.ui.OsdKey.Ok -> MediaPlayer.Navigate.Activate
                null -> null
            }
            if (dir != null && osd.panel == null) {
                if (event.action == KeyEvent.ACTION_DOWN) navigate(dir)
                return true
            }
            if (event.keyCode == KeyEvent.KEYCODE_MENU || event.keyCode == KeyEvent.KEYCODE_GUIDE) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) openDiscMenu()
                return true
            }
        }
        if (osd.remoteKey(event, xrayOpen(), xrayFocus)) return true
        return super.dispatchKeyEvent(event)
    }

    // ---------- Oberfläche ----------

    @Composable
    private fun PlayerScreen(title: String) {
        val itemId0 = intent.getStringExtra(EXTRA_ITEM)
        val playItem: (com.example.sunflix.data.EmbyItem) -> Unit = { next ->
            if (!nextLaunched) {
                nextLaunched = true
                com.example.sunflix.data.SleepTimer.handOver()
                com.example.sunflix.data.SessionStore(this).client()?.let { Playback.play(this, it, next) }
            }
            finish()
        }

        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(factory = { videoLayout }, modifier = Modifier.fillMaxSize())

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

            // Im Disc-Menü bleibt die Steuerung auf dem Handy stehen (Steuerkreuz)
            val touchDisc = discMode && !com.example.sunflix.ui.isTvDevice()
            com.example.sunflix.ui.PlayerOsd(
                osd, title, itemId0, onClose = ::finish, onPlayItem = playItem,
                onRestart = { ms ->
                    if (itemId0 != null && !nextLaunched) Playback.restart(this@VlcPlayerActivity, itemId0, ms) {
                        nextLaunched = true
                        com.example.sunflix.data.SleepTimer.handOver()
                        finish()
                    }
                },
                keepOpen = touchDisc && inDiscMenu(),
            )
            if (touchDisc && osd.visible && osd.panel == null) DPad(Modifier.align(Alignment.CenterEnd).padding(end = 24.dp))
            com.example.sunflix.ui.StatsPanel({ vlcStats() }, Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 76.dp))

            // Intro überspringen / Nächste Folge
            if (itemId0 != null && !discMode) {
                Box(Modifier.align(Alignment.BottomEnd).padding(end = 28.dp, bottom = if (osd.visible) 156.dp else 40.dp)) {
                    com.example.sunflix.ui.PlayerExtras(
                        itemId = itemId0,
                        position = { player.time },
                        duration = { player.length.coerceAtLeast(0) },
                        onSeek = { player.setTime(it) },
                        onFinish = { finish() },
                        onPlayNext = playItem
                    )
                }
            }

            // X-Ray beim Pausieren (nicht im Disc-Menü – dort gibt es keine Text-Untertitel)
            val itemId = intent.getStringExtra(EXTRA_ITEM)
            val paused = paused()
            LaunchedEffect(paused) { if (!paused) xrayHidden = false }
            if (itemId != null && !discMode && paused && !osd.visible) {
                Box(Modifier.align(Alignment.CenterStart)) {
                    com.example.sunflix.ui.PauseInfo(itemId, ui.timeMs, player.length.coerceAtLeast(0))
                }
            }
            if (itemId != null && xrayOpen()) {
                Box(Modifier.align(Alignment.CenterEnd)) { xrayFocus.Host {
                    com.example.sunflix.ui.XRayPanel(itemId, ui.timeMs, onClose = { xrayHidden = true }, onSeek = { ms ->
                        player.setTime(ms); xrayHidden = true; player.play()
                    })
                } }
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
}
