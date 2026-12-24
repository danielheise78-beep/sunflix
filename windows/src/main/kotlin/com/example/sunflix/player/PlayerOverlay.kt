package com.example.sunflix.player

import android.content.AppContext
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sunflix.data.IntroSkip
import com.example.sunflix.data.SessionStore
import com.example.sunflix.ui.theme.Night
import com.example.sunflix.ui.theme.SunYellow
import kotlinx.coroutines.delay
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import androidx.compose.ui.input.pointer.pointerHoverIcon

/** Steuert das Hauptfenster (Vollbild) aus dem Player heraus. */
object WindowControl {
    var toggleFullscreen: () -> Unit = {}
    var setFullscreen: (Boolean) -> Unit = {}
    var isFullscreen: () -> Boolean = { false }
}

private class PlayerUi {
    var playing by mutableStateOf(false)
    var buffering by mutableStateOf(true)
    var timeMs by mutableLongStateOf(0L)
    var lengthMs by mutableLongStateOf(0L)
    var volume by mutableIntStateOf(100)
    var muted by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var aspect by mutableFloatStateOf(0f)
    var subDelayMs by mutableLongStateOf(0L)
}

/** Eingebauter Player über dem ganzen Fenster. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun PlayerOverlay(req: PlayRequest, onClose: () -> Unit) {
    val context = AppContext
    val ui = remember(req) { PlayerUi() }
    val frames = remember(req) { VideoFrames() }
    val player = remember(req) { VlcEngine.newPlayer() }
    val seriesId = remember(req) { mutableStateOf<String?>(null) }
    val reporter = remember(req) { req.itemId?.let { PlaybackReporter(context, it, req.url) } }
    val wasFullscreen = remember { WindowControl.isFullscreen() }

    if (player == null) {
        ExternalFallback(req, VlcEngine.error, onClose)
        return
    }

    DisposableEffect(req) {
        WindowControl.setFullscreen(true)
        player.videoSurface().set(frames.surface)
        VlcEngine.applyNight(player, com.example.sunflix.data.Settings(context).nightMode)
        player.events().addMediaPlayerEventListener(object : MediaPlayerEventAdapter() {
            override fun playing(mediaPlayer: MediaPlayer) {
                ui.playing = true; ui.buffering = false
                reporter?.start({ ui.timeMs }, { !ui.playing })
                reporter?.pauseChanged(ui.timeMs, false)
            }
            override fun paused(mediaPlayer: MediaPlayer) { ui.playing = false; reporter?.pauseChanged(ui.timeMs, true) }
            override fun stopped(mediaPlayer: MediaPlayer) { ui.playing = false }
            override fun buffering(mediaPlayer: MediaPlayer, newCache: Float) { ui.buffering = newCache < 100f }
            override fun timeChanged(mediaPlayer: MediaPlayer, newTime: Long) { ui.timeMs = newTime }
            override fun lengthChanged(mediaPlayer: MediaPlayer, newLength: Long) { ui.lengthMs = newLength }
            override fun videoOutput(mediaPlayer: MediaPlayer, newCount: Int) {
                mediaPlayer.submit { ui.aspect = displayAspect(mediaPlayer) }
            }
            override fun finished(mediaPlayer: MediaPlayer) { javax.swing.SwingUtilities.invokeLater { onClose() } }
            override fun error(mediaPlayer: MediaPlayer) {
                ui.buffering = false
                ui.error = if (req.disc) "Die Disc konnte nicht geöffnet werden.\nPrüfe, ob dein Benutzer „Medien herunterladen“ darf " +
                    "und ob die Disc nicht kopiergeschützt ist." else "Wiedergabe fehlgeschlagen."
            }
        })
        val options = buildList {
            addAll(req.options)
            if (req.startMs > 0) add(":start-time=${req.startMs / 1000}")
            req.subtitleFile?.let { add(":sub-file=$it") }
        }
        player.media().play(req.url, *options.toTypedArray())
        onDispose {
            reporter?.stop(ui.timeMs)
            val p = player
            Thread { runCatching { p.controls().stop(); p.release() } }.start()
            if (!wasFullscreen) WindowControl.setFullscreen(false)
        }
    }
    LaunchedEffect(req) {
        req.itemId?.let { id ->
            seriesId.value = runCatching { SessionStore(context).client()?.item(id)?.seriesId }.getOrNull()
        }
    }

    fun togglePause() { if (ui.playing) player.controls().pause() else player.controls().play() }
    fun seekTo(ms: Long) {
        val from = ui.timeMs
        player.controls().setTime(ms)
        ui.timeMs = ms
        IntroSkip.learnFromSeek(context, seriesId.value, from, ms)
    }
    fun seekBy(delta: Long) { if (ui.lengthMs > 0) seekTo((ui.timeMs + delta).coerceIn(0L, ui.lengthMs)) }
    fun setVolume(v: Int) { ui.volume = v.coerceIn(0, 150); player.audio().setVolume(ui.volume) }
    fun openDiscMenu() {
        val idx = runCatching {
            player.titles().titleDescriptions().indexOfFirst { t ->
                t.javaClass.methods.firstOrNull { it.name == "isMenu" || it.name == "menu" }?.invoke(t) == true
            }
        }.getOrDefault(-1)
        player.titles().setTitle(if (idx >= 0) idx else 0)
    }

    val inMenuLikely = req.disc && ui.lengthMs < 10 * 60 * 1000L
    val osd = remember(req) {
        lateinit var state: com.example.sunflix.ui.OsdState
        state = com.example.sunflix.ui.OsdState(osdPlayer(req, ui, player, ::togglePause, ::seekTo) { state.hide(); openDiscMenu() })
        state.show()
        state
    }
    LaunchedEffect(ui.playing) { osd.show() }
    fun moveSubtitles(ms: Long) { ui.subDelayMs = ms; player.subpictures().setDelay(ms * 1000) }
    fun openSync() { osd.show(); osd.open(com.example.sunflix.ui.subtitleDelayPanel({ ui.subDelayMs }, ::moveSubtitles)) }

    BackHandler { if (osd.panel != null) osd.back() else onClose() }
    val focus = remember { FocusRequester() }
    // Nach dem Schließen einer Einblendung (Textfeld!) gehören die Tasten wieder dem Player
    LaunchedEffect(com.example.sunflix.ui.PlayerSheet.open == null) { if (com.example.sunflix.ui.PlayerSheet.open == null) focus.requestFocus() }

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .focusRequester(focus).focusable()
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                osd.show()
                val menu = com.example.sunflix.ui.PlayerMenu
                if (com.example.sunflix.data.SleepTimer.prompt) {
                    when (e.key) {
                        Key.Enter, Key.NumPadEnter, Key.Spacebar -> menu.keepWatching()
                        Key.Escape, Key.Backspace -> menu.stopWatching()
                    }
                    return@onPreviewKeyEvent true
                }
                if (menu.open) {
                    when (e.key) {
                        Key.DirectionUp -> menu.move(-1)
                        Key.DirectionDown -> menu.move(1)
                        Key.Enter, Key.NumPadEnter -> menu.select()
                        Key.Escape, Key.Backspace, Key.T -> menu.hide()
                    }
                    return@onPreviewKeyEvent true
                }
                val sheet = com.example.sunflix.ui.PlayerSheet
                if (sheet.open != null) {
                    when (e.key) {
                        Key.Escape -> sheet.back()
                        else -> if (sheet.typing) return@onPreviewKeyEvent false else when (e.key) {
                            Key.DirectionUp -> sheet.key(com.example.sunflix.ui.OsdKey.Up)
                            Key.DirectionDown -> sheet.key(com.example.sunflix.ui.OsdKey.Down)
                            Key.DirectionLeft -> sheet.key(com.example.sunflix.ui.OsdKey.Left)
                            Key.DirectionRight -> sheet.key(com.example.sunflix.ui.OsdKey.Right)
                            Key.Enter, Key.NumPadEnter -> sheet.key(com.example.sunflix.ui.OsdKey.Ok)
                            Key.Backspace -> sheet.back()
                        }
                    }
                    return@onPreviewKeyEvent true
                }
                when (e.key) {
                    Key.T -> { menu.show(); true }
                    Key.Spacebar, Key.MediaPlayPause, Key.K -> { togglePause(); true }
                    Key.DirectionLeft -> { if (req.disc && inMenuLikely) player.menu().left() else seekBy(if (e.isShiftPressed) -60_000 else -10_000); true }
                    Key.DirectionRight -> { if (req.disc && inMenuLikely) player.menu().right() else seekBy(if (e.isShiftPressed) 60_000 else 30_000); true }
                    Key.DirectionUp -> { if (req.disc && inMenuLikely) player.menu().up() else setVolume(ui.volume + 10); true }
                    Key.DirectionDown -> { if (req.disc && inMenuLikely) player.menu().down() else setVolume(ui.volume - 10); true }
                    Key.Enter, Key.NumPadEnter -> { if (req.disc) player.menu().activate() else togglePause(); true }
                    Key.M -> { ui.muted = !ui.muted; player.audio().setMute(ui.muted); true }
                    Key.I -> { com.example.sunflix.ui.PlayerStats.visible = !com.example.sunflix.ui.PlayerStats.visible; true }
                    // Untertitel verschieben: G = früher, H = später (wie in VLC)
                    Key.G -> { moveSubtitles(ui.subDelayMs - 100); openSync(); true }
                    Key.H -> { moveSubtitles(ui.subDelayMs + 100); openSync(); true }
                    Key.F, Key.F11 -> { WindowControl.toggleFullscreen(); true }
                    Key.Escape, Key.Backspace -> { if (osd.panel != null) osd.back() else onClose(); true }
                    else -> false
                }
            }
            .onPointerEvent(PointerEventType.Move) { osd.show() }
            .pointerInput(req) {
                detectTapGestures(
                    onTap = { if (osd.panel != null) osd.back() else { togglePause(); osd.show() } },
                    onDoubleTap = { WindowControl.toggleFullscreen() }
                )
            }
            .then(if (osd.visible || !ui.playing) Modifier else Modifier.pointerHoverIcon(hiddenCursor))
    ) {
        // Video
        frames.frame?.let { img ->
            val aspect = if (ui.aspect > 0f) ui.aspect else frames.width.toFloat() / frames.height.coerceAtLeast(1)
            Image(
                img, null,
                Modifier.align(Alignment.Center).fillMaxSize().wrapContentSize().aspectRatio(aspect.coerceIn(0.5f, 4f)),
                contentScale = ContentScale.FillBounds,
                filterQuality = FilterQuality.Medium
            )
        }

        if (ui.buffering && ui.error == null) CircularProgressIndicator(Modifier.align(Alignment.Center), color = SunYellow)
        ui.error?.let {
            Text(it, Modifier.align(Alignment.Center).padding(32.dp).background(Night.copy(alpha = 0.9f), RoundedCornerShape(12.dp)).padding(16.dp), color = Color.White)
        }

        com.example.sunflix.ui.PlayerOsd(
            osd, req.title, req.itemId.takeIf { !req.disc }, onClose = onClose,
            onPlayItem = { next -> SessionStore(context).client()?.let { Playback.play(context, it, next) } },
            onRestart = { ms -> restart(req, ms) },
            gestures = false,
            keepOpen = !ui.playing || inMenuLikely,
            centerFrom = 1080.dp,
            leading = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { ui.muted = !ui.muted; player.audio().setMute(ui.muted) }) {
                        Text(if (ui.muted || ui.volume == 0) "🔇" else "🔊", fontSize = 18.sp)
                    }
                    Slider(value = ui.volume / 150f, onValueChange = { setVolume((it * 150).toInt()) }, modifier = Modifier.width(130.dp))
                    Text("${ui.volume} %", Modifier.padding(start = 8.dp), color = Color.White, fontSize = 12.sp)
                }
            },
            trailing = { TextButton(onClick = { WindowControl.toggleFullscreen() }) { Text("⛶", color = Color.White, fontSize = 20.sp) } },
            footer = {
                Text(
                    "Leertaste Pause · ←/→ spulen · ↑/↓ Lautstärke · F Vollbild · M stumm · G/H Untertitel früher/später · I Statistik · T Nachtmodus/Timer · Esc schließen" + if (req.disc) " · Pfeile/Enter im Disc-Menü" else "",
                    Modifier.padding(top = 6.dp), color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
            },
        )
        if (req.disc && osd.visible && osd.panel == null) DiscPad(player, Modifier.align(Alignment.CenterEnd).padding(end = 28.dp))

        // Wiedergabe-Informationen
        com.example.sunflix.ui.StatsPanel({
            listOf(
                "Wiedergabe: VLC-Engine · " + when {
                    req.url.startsWith("file:") -> "Datei/Freigabe"
                    req.url.contains("master.m3u8") -> "vom Server umgewandelt (HLS)"
                    req.disc -> "Disc"
                    else -> "direkt"
                },
                "Video: ${frames.width}×${frames.height}" + (if (ui.aspect > 0) " · Format %.2f:1".format(java.util.Locale.GERMANY, ui.aspect) else ""),
                "Ton-Durchleitung: " + if (com.example.sunflix.data.Settings(context).audioPassthrough) "an" else "aus",
                "Lautstärke: ${ui.volume} %",
                "Untertitel-Verschiebung: ${ui.subDelayMs} ms",
                "Position: ${fmt(ui.timeMs)} / ${fmt(ui.lengthMs)}",
            )
        }, Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 86.dp))

        // Intro überspringen / Nächste Folge
        if (req.itemId != null && !req.disc) {
            Box(Modifier.align(Alignment.BottomEnd).padding(end = 32.dp, bottom = if (osd.visible) 180.dp else 40.dp)) {
                com.example.sunflix.ui.PlayerExtras(
                    itemId = req.itemId,
                    position = { ui.timeMs },
                    duration = { ui.lengthMs.coerceAtLeast(0) },
                    onSeek = { player.controls().setTime(it) },
                    onPlayNext = { next ->
                        SessionStore(context).client()?.let { Playback.play(context, it, next) }
                    }
                )
            }
        }

        // X-Ray beim Pausieren
        var xrayClosed by remember { mutableStateOf(false) }
        val paused = !ui.playing && !ui.buffering && ui.error == null && ui.timeMs > 0
        if (!paused) xrayClosed = false
        if (req.itemId != null && !req.disc && paused && !xrayClosed && osd.panel == null && com.example.sunflix.ui.PlayerSheet.open == null && !com.example.sunflix.data.SleepTimer.prompt) {
            Box(Modifier.align(Alignment.CenterEnd).padding(top = 90.dp, bottom = 170.dp)) {
                com.example.sunflix.ui.XRayPanel(req.itemId, ui.timeMs, onClose = { xrayClosed = true }, onSeek = { ms ->
                    player.controls().setTime(ms); xrayClosed = true; player.controls().play()
                })
            }
        }

        // 🌙 Nachtmodus und 😴 Einschlaf-Timer
        com.example.sunflix.ui.PlayerMenuHost(
            nightOn = { com.example.sunflix.data.Settings(context).nightMode },
            onToggleNight = {
                val s = com.example.sunflix.data.Settings(context)
                s.nightMode = !s.nightMode
                VlcEngine.applyNight(player, s.nightMode)
                // Durchgeleiteter Ton lässt sich nicht bearbeiten → an derselben Stelle neu starten und selbst dekodieren
                if (s.nightMode && s.audioPassthrough && !req.disc) Playback.current = req.copy(startMs = ui.timeMs)
            },
            onPause = { player.controls().setPause(true) },
            onContinue = { player.controls().play() },
            onExit = onClose,
            modifier = Modifier.align(Alignment.Center),
            itemId = req.itemId.takeIf { !req.disc },
            position = { ui.timeMs },
            playing = { ui.playing },
        )
    }
}

private val hiddenCursor by lazy {
    androidx.compose.ui.input.pointer.PointerIcon(
        java.awt.Toolkit.getDefaultToolkit().createCustomCursor(
            java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_ARGB), java.awt.Point(0, 0), "leer"
        )
    )
}

/** Seitenverhältnis inkl. nicht-quadratischer Pixel (DVD). */
private fun displayAspect(mp: MediaPlayer): Float = runCatching {
    val t = mp.media().info().videoTracks().firstOrNull() ?: return 0f
    val sar = if (t.sampleAspectRatio() > 0 && t.sampleAspectRatioBase() > 0) t.sampleAspectRatio().toFloat() / t.sampleAspectRatioBase() else 1f
    if (t.height() > 0) t.width() * sar / t.height() else 0f
}.getOrDefault(0f)

/** Denselben Titel an derselben Stelle neu starten (andere Tonspur vom Server anfordern). */
private fun restart(req: PlayRequest, ms: Long) {
    val client = SessionStore(AppContext).client() ?: return
    val id = req.itemId ?: return
    Playback.reload(AppContext, client, id, ms)
}

/** Verbindet die gemeinsame Steuerung mit VLC. */
private fun osdPlayer(
    req: PlayRequest, ui: PlayerUi, player: uk.co.caprica.vlcj.player.embedded.EmbeddedMediaPlayer,
    toggle: () -> Unit, seek: (Long) -> Unit, discMenu: () -> Unit,
) = object : com.example.sunflix.ui.OsdPlayer {
    override val playing get() = ui.playing
    override val positionMs get() = ui.timeMs
    override val durationMs get() = ui.lengthMs.coerceAtLeast(0)
    override fun togglePause() = toggle()
    override fun seekTo(ms: Long) = seek(ms)

    private fun audioTracks() = runCatching { player.audio().trackDescriptions().filter { it.id() >= 0 } }.getOrDefault(emptyList())
    private fun converted() = req.url.contains("master.m3u8")

    override fun audioOrdinal() = if (converted()) -1 else audioTracks().indexOfFirst { it.id() == player.audio().track() }
    override fun selectAudio(ordinal: Int): Boolean {
        if (converted()) return false
        val t = audioTracks().getOrNull(ordinal) ?: return false
        player.audio().setTrack(t.id())
        return true
    }

    override fun ownAudioTracks() = audioTracks().map { t ->
        com.example.sunflix.ui.OsdOption(com.example.sunflix.ui.vlcTrackLabel(t.description()), selected = t.id() == player.audio().track()) { player.audio().setTrack(t.id()) }
    }

    override fun subtitleTracks(): List<com.example.sunflix.ui.OsdOption> {
        val now = runCatching { player.subpictures().track() }.getOrDefault(-1)
        val list = runCatching { player.subpictures().trackDescriptions().filter { it.id() >= 0 } }.getOrDefault(emptyList())
        return listOf(com.example.sunflix.ui.OsdOption("Aus", selected = now < 0) { player.subpictures().setTrack(-1) }) +
            list.map { t -> com.example.sunflix.ui.OsdOption(com.example.sunflix.ui.vlcTrackLabel(t.description()), selected = t.id() == now) { player.subpictures().setTrack(t.id()) } }
    }

    override fun speed() = runCatching { player.status().rate() }.getOrDefault(1f)
    override fun setSpeed(speed: Float) { player.controls().setRate(speed) }

    override fun extraOptions(open: (com.example.sunflix.ui.OsdPanel) -> Unit) = buildList {
        if (req.disc) add(com.example.sunflix.ui.OsdOption("Disc-Menü") { discMenu() })
        add(com.example.sunflix.ui.OsdOption("Untertitel verschieben") {
            open(com.example.sunflix.ui.subtitleDelayPanel({ ui.subDelayMs }) { ms -> ui.subDelayMs = ms; player.subpictures().setDelay(ms * 1000) })
        })
    }
}

@Composable
private fun DiscPad(player: uk.co.caprica.vlcj.player.embedded.EmbeddedMediaPlayer, modifier: Modifier) {
    val colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color.Black.copy(alpha = 0.6f), contentColor = Color.White)
    @Composable
    fun K(label: String, highlight: Boolean = false, action: () -> Unit) {
        if (highlight) Button(onClick = action, modifier = Modifier.size(64.dp), shape = CircleShape) { Text(label, fontWeight = FontWeight.Bold) }
        else FilledTonalButton(onClick = action, modifier = Modifier.size(64.dp), shape = CircleShape, colors = colors) { Text(label, fontSize = 20.sp) }
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        K("▲") { player.menu().up() }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            K("◀") { player.menu().left() }
            K("OK", highlight = true) { player.menu().activate() }
            K("▶") { player.menu().right() }
        }
        K("▼") { player.menu().down() }
    }
}

/** Falls die eingebaute Engine fehlt: installiertes VLC extern starten. */
@Composable
private fun ExternalFallback(req: PlayRequest, error: String?, onClose: () -> Unit) {
    LaunchedEffect(req) {
        val vlc = listOfNotNull(
            System.getenv("ProgramFiles")?.let { "$it\\VideoLAN\\VLC\\vlc.exe" },
            System.getenv("ProgramFiles(x86)")?.let { "$it\\VideoLAN\\VLC\\vlc.exe" },
        ).firstOrNull { java.io.File(it).exists() }
        if (vlc != null) {
            runCatching {
                ProcessBuilder(buildList {
                    add(vlc); add(req.url); add("--fullscreen"); add("--meta-title=${req.title}")
                    if (req.startMs > 0) add("--start-time=${req.startMs / 1000}")
                    req.subtitleFile?.let { add("--sub-file=$it") }
                }).start()
            }
            onClose()
        }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Player nicht verfügbar") },
        text = { Text("Die eingebaute VLC-Engine konnte nicht geladen werden${error?.let { ":\n$it" } ?: "."}\nInstalliere VLC (64 Bit) von videolan.org.") },
        confirmButton = { TextButton(onClick = onClose) { Text("OK") } }
    )
}

private fun fmt(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}
