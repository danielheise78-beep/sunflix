package com.example.sunflix.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.sunflix.data.Chapter
import com.example.sunflix.data.Chapters
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.data.EpisodeMarkers
import com.example.sunflix.data.IntroSkip
import com.example.sunflix.data.SessionStore
import com.example.sunflix.data.Settings
import com.example.sunflix.data.Song
import com.example.sunflix.data.SongId
import com.example.sunflix.data.Subtitles
import com.example.sunflix.ui.theme.SunYellow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Einblendungen während der Wiedergabe:
 * „⏭ Intro überspringen“ und am Ende „Nächste Folge in 10 s“.
 */
@Composable
fun PlayerExtras(
    itemId: String,
    position: () -> Long,
    duration: () -> Long,
    onSeek: (Long) -> Unit,
    onPlayNext: (EmbyItem) -> Unit,
    /** Film: Abspann erreicht → Wiedergabe beenden */
    onFinish: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val client = remember { SessionStore(context).client() } ?: return
    val item by rememberLoad(itemId) { client.item(itemId) }
    val loaded = item.valueOrNull ?: return
    val queueNext = remember(itemId) { com.example.sunflix.data.PlaybackQueue.nextAfter(itemId) }
    // Filme ohne aktive Wiedergabeliste: nur der Abspann-Knopf (Marker z. B. vom Emby-Plugin EmbyCredits)
    if (loaded.type == "Movie" && queueNext == null) { MovieCredits(context, client, loaded, position, onFinish); return }
    val episode = loaded.takeIf { it.type == "Episode" }
    val markers by rememberLoad(itemId) { if (episode != null) IntroSkip.markers(context, client, episode) else IntroSkip.markers(context, client, loaded) }
    val seriesNext by rememberLoad(itemId, queueNext) {
        if (queueNext == null && episode != null) IntroSkip.nextEpisode(client, episode) else null
    }

    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) { pos = position(); dur = duration(); delay(500) } }

    val m: EpisodeMarkers? = markers.valueOrNull
    val introEnd = if (episode != null) m?.introEndMs else null
    val showIntro = introEnd != null && pos in ((m?.introStartMs ?: 0L) - 1_000)..(introEnd - 2_000)

    val nextEp = queueNext ?: seriesNext.valueOrNull
    // 2 Minuten vor Schluss: nächsten Titel vorbereiten
    val warm = nextEp != null && dur > 0 && pos > dur - 120_000
    LaunchedEffect(warm) { if (warm && nextEp != null) client.warmUp(nextEp) }
    val creditsAt = m?.creditsStartMs ?: (dur - if (queueNext != null && episode == null) 20_000 else 35_000)
    var dismissed by remember { mutableStateOf(false) }
    val showNext = nextEp != null && dur > 60_000 && pos >= creditsAt && !dismissed &&
        !com.example.sunflix.data.SleepTimer.atEnd
    var countdown by remember { mutableIntStateOf(10) }
    LaunchedEffect(showNext) {
        countdown = 10
        while (showNext && countdown > 0) { delay(1_000); countdown-- }
        if (showNext && countdown == 0 && nextEp != null) onPlayNext(nextEp)
    }

    // Fernbedienung: OK löst den eingeblendeten Knopf aus (statt Pause)
    val okAction: (() -> Unit)? = remember(showIntro, introEnd, showNext, nextEp) {
        when {
            showIntro && introEnd != null -> { { onSeek(introEnd) } }
            showNext && nextEp != null -> { { onPlayNext(nextEp) } }
            else -> null
        }
    }
    androidx.compose.runtime.DisposableEffect(okAction) {
        PlayerOk.action = okAction
        onDispose { if (PlayerOk.action === okAction) PlayerOk.action = null }
    }

    Column(horizontalAlignment = Alignment.End) {
        if (showIntro && introEnd != null) {
            Button(onClick = { onSeek(introEnd) }) {
                Text((if (m?.learned == true) "⏭ Intro überspringen (gelernt)" else "⏭ Intro überspringen") +
                    if (isTvDevice()) "  · OK" else "", fontWeight = FontWeight.Bold)
            }
        }
        if (showNext && nextEp != null) {
            Row(
                Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xDD000000)).padding(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.widthIn(max = 260.dp)) {
                    val heading = if (queueNext != null && nextEp.type != "Episode") "Nächster Titel in $countdown s" else "Nächste Folge in $countdown s"
                    Text(heading, color = SunYellow, fontWeight = FontWeight.Bold)
                    Text(listOfNotNull(nextEp.subtitle, nextEp.name).joinToString(" · "), color = Color.White,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.width(8.dp))
                Button(onClick = { onPlayNext(nextEp) }) { Text(if (isTvDevice()) "▶ Jetzt · OK" else "▶ Jetzt") }
                TextButton(onClick = { dismissed = true }) { Text("✕", color = Color.White) }
            }
        }
    }
}

/** Film: Ab dem Abspann-Marker „⏭ Abspann – Beenden“ (OK auf der Fernbedienung). */
@Composable
private fun MovieCredits(context: android.content.Context, client: EmbyClient, movie: EmbyItem, position: () -> Long, onFinish: (() -> Unit)?) {
    if (onFinish == null) return
    val markers by rememberLoad(movie.id) { IntroSkip.markers(context, client, movie) }
    val creditsAt = markers.valueOrNull?.creditsStartMs ?: return
    var pos by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) { pos = position(); delay(500) } }
    var dismissed by remember { mutableStateOf(false) }
    val show = pos >= creditsAt && !dismissed
    val okAction: (() -> Unit)? = remember(show, onFinish) { if (show) onFinish else null }
    androidx.compose.runtime.DisposableEffect(okAction) {
        PlayerOk.action = okAction
        onDispose { if (PlayerOk.action === okAction) PlayerOk.action = null }
    }
    if (show) Row(
        Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xDD000000)).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Abspann", color = SunYellow, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(8.dp))
        Button(onClick = onFinish) { Text(if (isTvDevice()) "⏹ Beenden · OK" else "⏹ Beenden") }
        TextButton(onClick = { dismissed = true }) { Text("Weiterschauen", color = Color.White) }
    }
}

/** Kapitel-Liste (Pause-Panel und Detailseite). Erstellt sie bei Bedarf per KI. */
@Composable
fun ChapterList(client: EmbyClient, item: EmbyItem, currentMs: Long?, onSeek: (Long) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var chapters by remember(item.id) { mutableStateOf(Chapters.cached(context, item.id)) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(item.id) {
        if (chapters == null) chapters = runCatching { Chapters.load(context, client, item, allowAi = false) }.getOrNull()?.takeIf { it.isNotEmpty() }
    }
    val list = chapters
    if (list.isNullOrEmpty()) {
        OutlinedButton(enabled = !busy, onClick = {
            busy = true; error = null
            scope.launch {
                try { chapters = Chapters.load(context, client, item, allowAi = true) }
                catch (e: Exception) { error = e.message } finally { busy = false }
            }
        }) { Text(if (busy) "KI erstellt Kapitel …" else "📑 Kapitel per KI erstellen") }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        return
    }
    val currentIndex = currentMs?.let { now -> list.indexOfLast { it.startMs <= now } } ?: -1
    list.forEachIndexed { i, c: Chapter ->
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                .background(if (i == currentIndex) SunYellow.copy(alpha = 0.18f) else Color.Transparent)
                .tvFocus(RoundedCornerShape(8.dp))
                .clickable { onSeek(c.startMs) }
                .padding(horizontal = 6.dp, vertical = 5.dp)
        ) {
            Text(Subtitles.formatTime(c.startMs), color = SunYellow, style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.width(62.dp))
            Text(c.title, color = Color.White, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Kapitel-Dialog für die Detailseite: Antippen startet die Wiedergabe dort. */
@Composable
fun ChaptersDialog(client: EmbyClient, item: EmbyItem, onPlayFrom: (Long) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("📑 Kapitel") },
        text = { Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) { ChapterList(client, item, null, onPlayFrom) } },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Schließen") } }
    )
}

/** „🎵 Welcher Song läuft gerade?“ */
@Composable
fun SongButton(client: EmbyClient, itemId: String, positionMs: Long) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var song by remember { mutableStateOf<Song?>(null) }
    var info by remember { mutableStateOf<String?>(null) }

    OutlinedButton(enabled = !busy, onClick = {
        busy = true; info = null; song = null
        scope.launch {
            try {
                song = SongId.recognize(client, itemId, positionMs, Settings(context).auddKey)
                if (song == null) info = "Kein Song erkannt – vielleicht gerade nur Dialog oder Filmmusik."
            } catch (e: Exception) { info = e.message } finally { busy = false }
        }
    }) {
        if (busy) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
        Text(if (busy) "Höre zu …" else "🎵 Welcher Song läuft?")
    }
    song?.let { s ->
        Column(Modifier.padding(top = 6.dp)) {
            Text("${s.title}", color = SunYellow, fontWeight = FontWeight.Bold)
            Text(listOfNotNull(s.artist, s.album, s.year).joinToString(" · "), color = Color.White, style = MaterialTheme.typography.bodySmall)
            Row {
                (s.spotify)?.let { url -> TextButton(onClick = { open(context, url) }) { Text("Spotify") } }
                TextButton(onClick = {
                    open(context, "https://www.youtube.com/results?search_query=" + Uri.encode("${s.artist} ${s.title}"))
                }) { Text("YouTube") }
                s.link?.let { url -> TextButton(onClick = { open(context, url) }) { Text("Alle Dienste") } }
            }
        }
    }
    info?.let { Text(it, color = Color.White, style = MaterialTheme.typography.bodySmall) }
}

private fun open(context: android.content.Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}


/** Was die OK-Taste der Fernbedienung im Player gerade auslösen soll (Intro überspringen / Nächste Folge). */
object PlayerOk {
    @Volatile var action: (() -> Unit)? = null
}
