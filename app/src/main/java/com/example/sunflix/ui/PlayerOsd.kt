package com.example.sunflix.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sunflix.data.AudioTrackInfo
import com.example.sunflix.data.Chapter
import com.example.sunflix.data.Chapters
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.data.MediaSourceInfo
import com.example.sunflix.data.ScrubPreview
import com.example.sunflix.data.SessionStore
import com.example.sunflix.data.Settings
import com.example.sunflix.data.Subtitles
import com.example.sunflix.data.versionDetail
import com.example.sunflix.data.versionLabel
import com.example.sunflix.ui.theme.SunYellow
import kotlinx.coroutines.delay

/** Ein Eintrag in einer Auswahlliste der Player-Steuerung. */
class OsdOption(
    val label: String,
    val detail: String? = null,
    val selected: Boolean = false,
    /** false = Liste bleibt nach dem Auswählen offen (z. B. zum Verschieben der Untertitel) */
    val closes: Boolean = true,
    val onClick: () -> Unit,
)

/** Was die gemeinsame Steuerung vom jeweiligen Player braucht (ExoPlayer, VLC, Windows). */
interface OsdPlayer {
    val playing: Boolean
    val positionMs: Long
    val durationMs: Long
    val bufferedMs: Long get() = 0L
    fun togglePause()
    fun seekTo(ms: Long)

    /** Laufende Tonspur (0-basiert unter den Tonspuren), −1 = unbekannt */
    fun audioOrdinal(): Int

    /** Tonspur sofort umschalten; false = geht nur mit Neustart (Server wandelt um und liefert nur eine Spur) */
    fun selectAudio(ordinal: Int): Boolean

    /** Tonspuren laut Player – nur genutzt, wenn der Server keine Liste liefert (Disc, offline) */
    fun ownAudioTracks(): List<OsdOption>
    fun subtitleTracks(): List<OsdOption>
    fun speed(): Float
    fun setSpeed(speed: Float)

    /** Weitere Punkte im ⚙-Menü (Bildformat, Untertitel verschieben, Disc-Menü …) */
    fun extraOptions(open: (OsdPanel) -> Unit): List<OsdOption> = emptyList()
}

class OsdPanel(val title: String, val options: () -> List<OsdOption>)

enum class OsdKey { Left, Right, Up, Down, Ok }

enum class OsdButton(val glyph: Glyph, val label: String) {
    Previous(Glyph.Previous, "Vorherige Folge"),
    Rewind(Glyph.Rewind, "10 Sekunden zurück"),
    Play(Glyph.PlaySmall, "Wiedergabe / Pause"),
    Forward(Glyph.Forward, "30 Sekunden vor"),
    Next(Glyph.Next, "Nächste Folge"),
    Subtitles(Glyph.Subtitles, "Untertitel"),
    Audio(Glyph.Audio, "Tonspur"),
    ChapterList(Glyph.Chapters, "Kapitel"),
    Speed(Glyph.Speed, "Tempo"),
    Ask(Glyph.Ask, "Kinderfrage"),
    More(Glyph.Gear, "Einstellungen"),
}

/**
 * Zustand der Player-Steuerung. Die Auswahl per Fernbedienung wird hier verwaltet statt über den Compose-Fokus –
 * so verhält sie sich in allen Playern gleich und nichts kann den Fokus „klauen“.
 */
class OsdState(val player: OsdPlayer) {
    var visible by mutableStateOf(false)
        private set
    var sliderFocused by mutableStateOf(false)
        private set
    var focused by mutableStateOf(OsdButton.Play)
        private set
    var panel by mutableStateOf<OsdPanel?>(null)
        private set
    var panelIndex by mutableIntStateOf(0)
    internal var options by mutableStateOf<List<OsdOption>>(emptyList())

    /** Vorschau-Position beim Spulen; gesprungen wird kurz nach der letzten Eingabe */
    var scrubMs by mutableStateOf<Long?>(null)

    /** Zählt bei jeder Bedienung hoch – setzt das automatische Ausblenden zurück */
    var activity by mutableIntStateOf(0)
        private set

    // Vom Titel abhängig, wird von [PlayerOsd] gefüllt
    internal var previous by mutableStateOf<EmbyItem?>(null)
    internal var next by mutableStateOf<EmbyItem?>(null)
    internal var chapters by mutableStateOf<List<Chapter>>(emptyList())
    internal var source by mutableStateOf<MediaSourceInfo?>(null)
    internal var versions: List<MediaSourceInfo> = emptyList()
    internal var title = ""
    /** 🙋 Kinderfragen: nur mit KI-Zugang */
    internal var canAsk by mutableStateOf(false)
    internal var hasPlaces = false
    internal var onVersionChosen: ((MediaSourceInfo) -> Unit)? = null

    /** Finger/Maus hält die Zeitleiste – erst beim Loslassen springen */
    internal var dragging by mutableStateOf(false)
    /** Maus schwebt über der Zeitleiste: Vorschau ohne zu springen */
    internal var hoverMs by mutableStateOf<Long?>(null)
    internal var preview by mutableStateOf<ScrubPreview?>(null)
    internal var language = "de"
    /** Beim Umwandeln durch den Server: diese Spur wurde angefordert */
    internal var expectedOrdinal: Int? = null
    internal var onPlayItem: ((EmbyItem) -> Unit)? = null
    internal var onAudioRestart: ((AudioTrackInfo) -> Unit)? = null
    internal var onAudioChosen: ((AudioTrackInfo) -> Unit)? = null

    val buttons: List<OsdButton>
        get() = OsdButton.entries.filter {
            when (it) {
                OsdButton.Previous -> previous != null
                OsdButton.Next -> next != null
                OsdButton.ChapterList -> chapters.size > 1
                OsdButton.Ask -> canAsk
                else -> true
            }
        }

    fun touch() { activity++ }

    fun show(slider: Boolean = false) {
        if (!visible) { focused = OsdButton.Play; sliderFocused = slider }
        visible = true
        touch()
    }

    fun hide() { visible = false; panel = null; dragging = false; hoverMs = null; commitScrub() }
    fun toggle() { if (visible) hide() else show() }

    /** „Zurück“: erst die Liste, dann die Steuerung schließen. false = es war nichts offen. */
    fun back(): Boolean = when {
        panel != null -> { panel = null; touch(); true }
        visible -> { hide(); true }
        else -> false
    }

    /** Spulen in Schritten; gedrückt halten wird schneller. */
    fun scrub(forward: Boolean, repeat: Int = 0) {
        val duration = player.durationMs
        if (duration <= 0) return
        show(slider = true)
        sliderFocused = true
        val factor = if (repeat > 24) 6 else if (repeat > 8) 3 else 1
        val step = (if (forward) 30_000L else -10_000L) * factor
        scrubMs = ((scrubMs ?: player.positionMs) + step).coerceIn(0L, (duration - 1_000).coerceAtLeast(0L))
    }

    fun commitScrub() { scrubMs?.let { scrubMs = null; player.seekTo(it) } }

    /** Taste bei sichtbarer Steuerung. */
    fun key(key: OsdKey, repeat: Int = 0) {
        touch()
        if (panel != null) {
            val n = options.size.coerceAtLeast(1)
            when (key) {
                OsdKey.Up -> panelIndex = (panelIndex - 1).mod(n)
                OsdKey.Down -> panelIndex = (panelIndex + 1).mod(n)
                OsdKey.Ok -> if (repeat == 0) choose(panelIndex)
                OsdKey.Left -> if (repeat == 0) panel = null
                OsdKey.Right -> Unit
            }
            return
        }
        if (sliderFocused) {
            when (key) {
                OsdKey.Left -> scrub(false, repeat)
                OsdKey.Right -> scrub(true, repeat)
                OsdKey.Down -> sliderFocused = false
                OsdKey.Up -> Unit
                OsdKey.Ok -> if (repeat == 0) { if (scrubMs != null) commitScrub() else player.togglePause() }
            }
            return
        }
        val row = buttons
        val i = row.indexOf(focused).coerceAtLeast(0)
        when (key) {
            OsdKey.Left -> focused = row[(i - 1).coerceAtLeast(0)]
            OsdKey.Right -> focused = row[(i + 1).coerceAtMost(row.lastIndex)]
            OsdKey.Up -> sliderFocused = true
            OsdKey.Down -> Unit
            OsdKey.Ok -> if (repeat == 0 || focused == OsdButton.Rewind || focused == OsdButton.Forward) press(focused)
        }
    }

    fun press(button: OsdButton) {
        touch()
        when (button) {
            OsdButton.Previous -> previous?.let { onPlayItem?.invoke(it) }
            OsdButton.Next -> next?.let { onPlayItem?.invoke(it) }
            OsdButton.Rewind -> jump(-10_000)
            OsdButton.Forward -> jump(30_000)
            OsdButton.Play -> { commitScrub(); player.togglePause() }
            OsdButton.Subtitles -> open(OsdPanel("Untertitel") { player.subtitleTracks() })
            OsdButton.Audio -> open(OsdPanel("Tonspur") { audioOptions() })
            OsdButton.ChapterList -> open(OsdPanel("Kapitel") {
                val pos = player.positionMs
                chapters.mapIndexed { i, c ->
                    val now = pos >= c.startMs && pos < (chapters.getOrNull(i + 1)?.startMs ?: Long.MAX_VALUE)
                    OsdOption(c.title, Subtitles.formatTime(c.startMs), selected = now) { player.seekTo(c.startMs) }
                }
            })
            OsdButton.Speed -> open(OsdPanel("Tempo") {
                SPEEDS.map { s -> OsdOption(speedLabel(s), selected = kotlin.math.abs(player.speed() - s) < 0.01f) { player.setSpeed(s) } }
            })
            OsdButton.Ask -> { hide(); PlayerSheet.show(PlayerSheet.Kind.Ask) }
            OsdButton.More -> open(OsdPanel("Einstellungen") {
                (if (versions.size > 1) listOf(OsdOption("Version", source?.versionLabel(title)) { open(versionPanel()) }) else emptyList()) +
                player.extraOptions(::open) + listOf(
                    OsdOption("Schauplätze auf der Karte") { hide(); PlayerSheet.show(PlayerSheet.Kind.Places) }.takeIf { hasPlaces },
                    OsdOption("Nachtmodus & Einschlaf-Timer") { hide(); PlayerMenu.show() },
                    OsdOption("Wiedergabe-Informationen", if (PlayerStats.visible) "an" else "aus") { PlayerStats.visible = !PlayerStats.visible },
                ).filterNotNull()
            })
        }
    }

    private fun jump(delta: Long) {
        val duration = player.durationMs
        if (duration > 0) player.seekTo((player.positionMs + delta).coerceIn(0L, duration))
    }

    private fun versionPanel() = OsdPanel("Version") {
        versions.map { v ->
            OsdOption(v.versionLabel(title), v.versionDetail, selected = v.id == source?.id) { if (v.id != source?.id) onVersionChosen?.invoke(v) }
        }
    }

    private fun audioOptions(): List<OsdOption> {
        val tracks = source?.tracksFor(language).orEmpty()
        if (tracks.isEmpty()) return player.ownAudioTracks()
        val current = player.audioOrdinal().takeIf { it >= 0 } ?: expectedOrdinal ?: (tracks.firstOrNull { it.isDefault } ?: tracks.minBy { it.audioOrdinal }).audioOrdinal
        return tracks.map { t ->
            OsdOption(t.nameLabel, audioFormatLabel(t), selected = t.audioOrdinal == current) {
                if (t.audioOrdinal != current) {
                    onAudioChosen?.invoke(t)
                    if (!player.selectAudio(t.audioOrdinal)) onAudioRestart?.invoke(t)
                }
            }
        }
    }

    fun open(p: OsdPanel) {
        options = p.options()
        if (options.isEmpty()) options = listOf(OsdOption("Nichts auszuwählen") {})
        panelIndex = options.indexOfFirst { it.selected }.coerceAtLeast(0)
        panel = p
        touch()
    }

    fun choose(index: Int) {
        val o = options.getOrNull(index) ?: return
        val before = panel
        touch()
        o.onClick()
        if (panel !== before) return              // hat selbst eine andere Liste geöffnet oder alles geschlossen
        if (o.closes) panel = null else { options = before?.options?.invoke().orEmpty(); panelIndex = index }
    }

    companion object {
        val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
        fun speedLabel(s: Float) = if (s == 1f) "Normal" else "%s×".format(s.toString().removeSuffix(".0").replace('.', ','))
    }
}

/** „Dolby Digital+ · 5.1“ */
fun audioFormatLabel(t: AudioTrackInfo): String = listOfNotNull(
    when {
        t.profile?.contains("DTS-HD", true) == true || t.profile?.contains("DTS:X", true) == true -> t.profile
        t.profile?.contains("Atmos", true) == true -> "Dolby Atmos"
        t.codec != null -> prettyCodec(t.codec)
        else -> null
    },
    t.channelLabel,
).joinToString(" · ")

/**
 * Player-Steuerung im Stil von Emby: oben Titel und Uhrzeit, unten Zeitleiste mit Restzeit und eine Knopfreihe
 * (Folgen, Spulen, Pause · Untertitel, Tonspur, Kapitel, Tempo, Einstellungen).
 */
@Composable
fun PlayerOsd(
    state: OsdState,
    title: String,
    itemId: String?,
    onClose: () -> Unit,
    onPlayItem: (EmbyItem) -> Unit,
    /** Neu starten, weil die gewählte Tonspur nur so zu haben ist */
    onRestart: (Long) -> Unit,
    modifier: Modifier = Modifier,
    /** Tippen/Doppeltippen auf dem Bild (Windows regelt das selbst) */
    gestures: Boolean = true,
    keepOpen: Boolean = false,
    /** Ab dieser Breite stehen die Wiedergabe-Knöpfe in der Mitte */
    centerFrom: Dp = if (isTvDevice()) 950.dp else 1080.dp,
    /** Zusätzliches links bzw. rechts in der Knopfreihe (Windows: Lautstärke, Vollbild) */
    leading: @Composable () -> Unit = {},
    trailing: @Composable () -> Unit = {},
    footer: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    val client = remember { SessionStore(context).client() }
    var item by remember(itemId) { mutableStateOf<EmbyItem?>(null) }
    val play by rememberUpdatedState(onPlayItem)
    val restart by rememberUpdatedState(onRestart)
    LaunchedEffect(state, itemId) {
        state.onPlayItem = { play(it) }
        state.language = Settings(context).audioLanguage
        state.previous = null; state.next = null; state.chapters = emptyList(); state.source = null; state.versions = emptyList(); state.preview = null
        state.canAsk = false; state.hasPlaces = false
        if (itemId == null || client == null) return@LaunchedEffect
        state.onAudioChosen = { t ->
            // Bei Folgen gilt die Wahl für die ganze Serie
            if (Settings(context).setAudioFromPlayer(itemId, item?.seriesId, t))
                android.widget.Toast.makeText(context, "${t.nameLabel} gilt jetzt für die ganze Serie", android.widget.Toast.LENGTH_SHORT).show()
        }
        state.onVersionChosen = { v ->
            com.example.sunflix.data.VersionChoice.set(itemId, v.id.takeIf { v.alternate })
            restart(state.player.positionMs)
        }
        state.onAudioRestart = { restart(state.player.positionMs) }
        val base = runCatching { client.item(itemId) }.getOrNull() ?: return@LaunchedEffect
        val offline = com.example.sunflix.data.Downloads.completedFile(context, itemId) != null
        val all = runCatching { client.mediaSources(itemId) }.getOrDefault(emptyList())
        val chosen = if (offline) all.firstOrNull() else all.firstOrNull { it.id == com.example.sunflix.data.VersionChoice[itemId] } ?: all.firstOrNull()
        val loaded = base.withVersion(chosen)
        item = loaded
        state.title = loaded.name
        // Discs haben eigene Menüs, dort gibt es diese Einblendungen nicht
        if (!loaded.isIso && !loaded.isDiscFolder) {
            state.hasPlaces = true
            state.canAsk = com.example.sunflix.data.AiClient.from(Settings(context)).configured
        }
        if (!loaded.isIso && !loaded.isDiscFolder) state.source = chosen
        // Heruntergeladen: Es gibt nur diese eine Datei
        if (!offline && (loaded.type == "Movie" || loaded.type == "Episode")) state.versions = all
        state.expectedOrdinal = state.source?.resolveTrack(Settings(context).audioPrefFor(itemId, loaded.seriesId), state.language)?.audioOrdinal
        state.chapters = runCatching { Chapters.forPlayer(context, client, itemId) }.getOrDefault(emptyList())
        // Nachbarfolgen: aktive Wiedergabeliste, sonst die Serie
        val queue = com.example.sunflix.data.PlaybackQueue.items
        val list = if (queue.any { it.id == itemId }) queue
        else loaded.seriesId?.takeIf { loaded.type == "Episode" }?.let { s ->
            runCatching { client.episodes(s) }.getOrNull()?.filter { (it.parentIndexNumber == 0) == (loaded.parentIndexNumber == 0) }
        }.orEmpty()
        val i = list.indexOfFirst { it.id == itemId }
        if (i >= 0) { state.previous = list.getOrNull(i - 1); state.next = list.getOrNull(i + 1) }
    }

    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(0L) }
    var buffered by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(true) }
    LaunchedEffect(state, state.visible) {
        while (state.visible) {
            pos = state.player.positionMs; dur = state.player.durationMs
            buffered = state.player.bufferedMs; playing = state.player.playing
            delay(200)
        }
    }
    // Erst springen, wenn kurz nichts mehr gedrückt wurde (mit Vorschaubild etwas mehr Zeit zum Hinsehen)
    LaunchedEffect(state.scrubMs, state.dragging) {
        if (state.scrubMs != null && !state.dragging) {
            delay(if (state.preview != null) 900 else 450)
            pos = state.scrubMs ?: pos
            state.commitScrub()
        }
    }
    // Vorschaubilder: beim ersten Spulen, sonst nach kurzer Zeit im Hintergrund (nicht über Mobilfunk)
    val peek = state.scrubMs != null || state.hoverMs != null
    var wanted by remember(itemId) { mutableStateOf(false) }
    LaunchedEffect(itemId, peek) {
        if (!peek) { if (com.example.sunflix.data.Platform.isMetered(context)) return@LaunchedEffect; delay(8_000) }
        wanted = true
    }
    LaunchedEffect(itemId, wanted, state.source?.id) {
        val source = state.source
        if (wanted && itemId != null && client != null && source != null)
            state.preview = runCatching { ScrubPreview.load(context, client, itemId, source) }.getOrNull()
    }
    LaunchedEffect(state.activity, state.visible, state.panel, playing, keepOpen) {
        if (state.visible && state.panel == null && !keepOpen) { delay(4_500); state.hide() }
    }

    Box(modifier.fillMaxSize()) {
        if (gestures) Box(
            Modifier.fillMaxSize().pointerInput(state) {
                detectTapGestures(
                    onTap = { if (state.panel != null) state.back() else state.toggle() },
                    onDoubleTap = { o ->
                        when {
                            o.x < size.width / 3f -> state.scrub(false)
                            o.x > size.width * 2 / 3f -> state.scrub(true)
                            else -> { state.player.togglePause(); state.show() }
                        }
                    }
                )
            }
        )
        AnimatedVisibility(state.visible, enter = fadeIn(), exit = fadeOut()) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val full = maxWidth
                val big = maxWidth >= centerFrom
                val narrow = maxWidth < 620.dp
                val side = if (big) 40.dp else if (narrow) 14.dp else 24.dp
                val shown = state.scrubMs ?: pos

                // Kopf: Zurück, Titel, Uhrzeit
                Row(
                    Modifier.align(Alignment.TopCenter).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.82f), Color.Transparent)))
                        .padding(start = side, end = side, top = if (big) 26.dp else 14.dp, bottom = 44.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OsdRound(Glyph.Back, "Player schließen", false, 42.dp, onClose)
                    Spacer(Modifier.width(14.dp))
                    val ep = item?.takeIf { it.type == "Episode" && it.seriesName != null }
                    Column(Modifier.weight(1f)) {
                        Text(ep?.seriesName ?: item?.name ?: title, color = Color.White, fontSize = if (big) 24.sp else 18.sp, lineHeight = if (big) 28.sp else 22.sp,
                            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val sub = if (ep != null) listOfNotNull(
                            ep.parentIndexNumber?.let { s -> ep.indexNumber?.let { "S$s F$it" } }, ep.name
                        ).joinToString(" · ") else item?.year?.toString()
                        if (!sub.isNullOrBlank()) Text(sub, color = Color.White.copy(alpha = 0.75f), fontSize = if (big) 16.sp else 13.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val clock = java.time.LocalTime.now()
                    Text("%02d:%02d".format(clock.hour, clock.minute), Modifier.padding(start = 16.dp), color = Color.White,
                        fontSize = if (big) 20.sp else 15.sp, fontWeight = FontWeight.SemiBold)
                }

                // Fuß: Zeitleiste und Knöpfe
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f), Color.Black.copy(alpha = 0.92f))))
                        // Klicks neben die Knöpfe sollen die Steuerung nicht schließen
                        .pointerInput(Unit) { detectTapGestures { state.touch() } }
                        .padding(start = side, end = side, top = 46.dp, bottom = if (big) 24.dp else 12.dp)
                ) {
                    if (dur > 0) {
                        val left = (dur - shown).coerceAtLeast(0)
                        val end = java.time.LocalTime.now().plusSeconds((left / 1000f / state.player.speed().coerceAtLeast(0.1f)).toLong())
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(Subtitles.formatTime(shown), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.weight(1f))
                            Text("endet um %02d:%02d".format(end.hour, end.minute), color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
                            Text("   −" + Subtitles.formatTime(left), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                        OsdSlider(state, shown, dur, buffered)
                    }
                    val all = state.buttons
                    val transport = all.filter { it <= OsdButton.Next }
                    val optionsRow = all.filter { it > OsdButton.Next }
                    // Sechs Knöpfe passen am Fernseher nur etwas kleiner neben die Wiedergabe-Knöpfe
                    val tight = optionsRow.size > 5 && full < 1180.dp
                    if (narrow) {
                        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                            transport.forEach { OsdButtonView(state, it, playing, 46.dp) }
                        }
                        Row(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                            optionsRow.forEach { OsdButtonView(state, it, playing, 42.dp) }
                            trailing()
                        }
                    } else Box(Modifier.fillMaxWidth()) {
                        if (big) Box(Modifier.align(Alignment.CenterStart)) { leading() }
                        Row(Modifier.align(if (big) Alignment.Center else Alignment.CenterStart), Arrangement.spacedBy(if (big) 14.dp else 8.dp), Alignment.CenterVertically) {
                            transport.forEach { OsdButtonView(state, it, playing, if (big) 50.dp else 44.dp) }
                        }
                        Row(Modifier.align(Alignment.CenterEnd), Arrangement.spacedBy(if (big && !tight) 10.dp else 6.dp), Alignment.CenterVertically) {
                            optionsRow.forEach { OsdButtonView(state, it, playing, if (tight) 40.dp else if (big) 46.dp else 42.dp) }
                            trailing()
                        }
                    }
                    footer()
                }

                val at = state.scrubMs ?: state.hoverMs
                if (at != null && dur > 0 && state.panel == null) {
                    val w = if (big) 256.dp else if (narrow) 150.dp else 176.dp
                    val x = side + (maxWidth - side * 2) * (at.toFloat() / dur).coerceIn(0f, 1f) - w / 2
                    PreviewBubble(state, at, w, Modifier.align(Alignment.BottomStart).padding(
                        start = x.coerceIn(side, (maxWidth - side - w).coerceAtLeast(side)),
                        bottom = if (big) 150.dp else if (narrow) 196.dp else 132.dp))
                }
                state.panel?.let { OsdPanelView(state, it, Modifier.align(Alignment.BottomEnd).padding(end = side, bottom = if (big) 150.dp else if (narrow) 196.dp else 132.dp, top = 12.dp)) }
            }
        }
    }
}

/** Untertitel in Schritten verschieben (VLC-Engine); die Liste bleibt dabei offen. */
fun subtitleDelayPanel(get: () -> Long, set: (Long) -> Unit) = OsdPanel("Untertitel verschieben") {
    val now = get()
    fun sec(ms: Long) = "%.1f s".format(java.util.Locale.GERMANY, kotlin.math.abs(ms) / 1000f)
    listOf(OsdOption(if (now == 0L) "Synchron" else sec(now) + if (now > 0) " später" else " früher", if (now == 0L) null else "zurücksetzen", selected = true, closes = false) { set(0L) }) +
        listOf(-500L, -100L, 100L, 500L).map { d ->
            OsdOption(sec(d) + if (d < 0) " früher" else " später", closes = false) { set(get() + d) }
        }
}

/** „Track 1 - [German]“ → „Deutsch“ */
fun vlcTrackLabel(raw: String?): String {
    val name = raw?.trim().orEmpty().ifBlank { return "Spur" }
    val m = Regex("""^(.*?)\s*-?\s*\[([^\]]+)]$""").find(name) ?: return name
    val lang = when (m.groupValues[2].lowercase()) {
        "german", "deutsch" -> "Deutsch"; "english" -> "Englisch"; "french" -> "Französisch"; "spanish" -> "Spanisch"
        "italian" -> "Italienisch"; "japanese" -> "Japanisch"; "turkish" -> "Türkisch"; "polish" -> "Polnisch"
        "russian" -> "Russisch"; "dutch" -> "Niederländisch"; "portuguese" -> "Portugiesisch"; "korean" -> "Koreanisch"
        else -> m.groupValues[2]
    }
    val own = m.groupValues[1].trim()
    return if (own.isBlank() || Regex("""(?i)^(track|spur)\s*\d+$""").matches(own)) lang else "$lang · $own"
}

@Composable
private fun OsdButtonView(state: OsdState, b: OsdButton, playing: Boolean, size: Dp) {
    val focused = isTvDevice() && !state.sliderFocused && state.panel == null && state.focused == b
    val main = b == OsdButton.Play
    val glyph = if (main && playing) Glyph.Pause else b.glyph
    OsdRound(glyph, b.label, focused, if (main) size + 10.dp else size, { state.press(b) }, solid = main)
}

/** Runder Knopf der Steuerung; Fokus = weiß mit schwarzem Symbol. */
@Composable
private fun OsdRound(glyph: Glyph, label: String, focused: Boolean, size: Dp, onClick: () -> Unit, solid: Boolean = false) {
    val number = when (glyph) { Glyph.Rewind -> "10"; Glyph.Forward -> "30"; else -> null }
    val fg = if (focused) Color.Black else Color.White
    Box(
        Modifier.size(size).clip(CircleShape)
            .background(if (focused) Color.White else Color.White.copy(alpha = if (solid) 0.24f else 0.10f))
            .clickable(onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        GlyphIcon(glyph, fg, size * if (number != null) 0.66f else 0.5f)
        if (number != null) Text(number, Modifier.padding(top = 2.dp), color = fg, fontSize = (size.value * 0.19f).sp, lineHeight = (size.value * 0.21f).sp, fontWeight = FontWeight.Bold)
    }
}

/** Vorschaubild mit Uhrzeit und Kapitelname über der Zeitleiste. */
@Composable
private fun PreviewBubble(state: OsdState, ms: Long, width: Dp, modifier: Modifier) {
    val preview = state.preview
    var image by remember(preview) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    val index = preview?.index(ms)
    // Beim schnellen Spulen bleibt das letzte Bild stehen, bis das neue da ist
    LaunchedEffect(preview, index) { if (preview != null && index != null) preview.image(index)?.let { image = it } }
    Column(modifier.width(width), horizontalAlignment = Alignment.CenterHorizontally) {
        image?.let {
            androidx.compose.foundation.Image(
                it, null, Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color.Black)
                    .border(2.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(12.dp)),
                contentScale = androidx.compose.ui.layout.ContentScale.FillWidth
            )
            Spacer(Modifier.height(6.dp))
        }
        val chapter = state.chapters.lastOrNull { it.startMs <= ms }?.title?.takeIf { state.chapters.size > 1 }
        Column(
            Modifier.clip(RoundedCornerShape(9.dp)).background(Color.Black.copy(alpha = 0.72f)).padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(Subtitles.formatTime(ms), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            if (chapter != null) Text(chapter, color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Zeitleiste mit Puffer, Kapitelmarken und Griff; ziehbar und per Fernbedienung bedienbar. */
@Composable
private fun OsdSlider(state: OsdState, shown: Long, duration: Long, buffered: Long) {
    val focused = isTvDevice() && state.sliderFocused && state.panel == null
    val accent = SunYellow
    Canvas(
        Modifier.fillMaxWidth().height(34.dp)
            .pointerInput(state, duration) {
                detectTapGestures { o -> state.touch(); state.player.seekTo((o.x / size.width * duration).toLong().coerceIn(0, duration)) }
            }
            .pointerInput(state, duration) {
                detectHorizontalDragGestures(
                    onDragStart = { state.dragging = true; state.hoverMs = null },
                    onDragEnd = { state.dragging = false; state.commitScrub() },
                    onDragCancel = { state.dragging = false; state.scrubMs = null },
                ) { change, _ ->
                    change.consume(); state.touch()
                    state.scrubMs = (change.position.x / size.width * duration).toLong().coerceIn(0L, duration)
                }
            }
            .pointerInput(state, duration) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent()
                        val c = e.changes.firstOrNull() ?: continue
                        if (c.type != androidx.compose.ui.input.pointer.PointerType.Mouse) continue
                        state.hoverMs = when {
                            e.type == androidx.compose.ui.input.pointer.PointerEventType.Exit || c.pressed -> null
                            else -> (c.position.x / size.width * duration).toLong().coerceIn(0L, duration)
                        }
                    }
                }
            }
    ) {
        val h = (if (focused || state.scrubMs != null) 7.dp else 4.dp).toPx()
        val y = size.height / 2
        fun bar(to: Float, color: Color) = drawRoundRect(color, Offset(0f, y - h / 2), Size(size.width * to.coerceIn(0f, 1f), h), CornerRadius(h / 2))
        bar(1f, Color.White.copy(alpha = 0.26f))
        if (buffered > 0) bar(buffered.toFloat() / duration, Color.White.copy(alpha = 0.30f))
        val p = (shown.toFloat() / duration).coerceIn(0f, 1f)
        bar(p, accent)
        state.chapters.forEach { c ->
            if (c.startMs > 1_000 && c.startMs < duration) drawRect(Color.Black.copy(alpha = 0.75f), Offset(size.width * c.startMs / duration - 1.dp.toPx(), y - h / 2), Size(2.dp.toPx(), h))
        }
        if (focused) drawCircle(Color.White.copy(alpha = 0.28f), 16.dp.toPx(), Offset(size.width * p, y))
        drawCircle(if (focused) Color.White else accent, (if (focused) 9.dp else 7.dp).toPx(), Offset(size.width * p, y))
    }
}

@Composable
private fun OsdPanelView(state: OsdState, panel: OsdPanel, modifier: Modifier) {
    val list = rememberLazyListState()
    LaunchedEffect(panel, state.panelIndex) { list.animateScrollToItem((state.panelIndex - 2).coerceAtLeast(0)) }
    Column(
        modifier.widthIn(min = 260.dp, max = 400.dp).heightIn(max = 380.dp)
            .background(Color(0xF21A1A1E), RoundedCornerShape(18.dp))
            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(18.dp))
            .pointerInput(Unit) { detectTapGestures { } }
            .padding(10.dp)
    ) {
        Text(panel.title, Modifier.padding(start = 12.dp, top = 4.dp, bottom = 6.dp), color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        LazyColumn(state = list) {
            itemsIndexed(state.options) { i, o ->
                val focused = isTvDevice() && i == state.panelIndex
                val fg = if (focused) Color.Black else Color.White
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(11.dp))
                        .background(if (focused) Color.White else Color.Transparent)
                        .clickable { state.choose(i) }.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.width(26.dp)) { if (o.selected) GlyphIcon(Glyph.Check, if (focused) Color.Black else SunYellow, 17.dp) }
                    Text(o.label, Modifier.weight(1f), color = fg, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontWeight = if (o.selected) FontWeight.Bold else FontWeight.Medium)
                    if (!o.detail.isNullOrBlank()) Text(o.detail, Modifier.padding(start = 10.dp), color = fg.copy(alpha = 0.62f), fontSize = 12.sp, maxLines = 1)
                }
            }
        }
    }
}
