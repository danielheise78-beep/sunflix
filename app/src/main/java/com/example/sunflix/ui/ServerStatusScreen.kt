package com.example.sunflix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.NowPlaying
import com.example.sunflix.data.ServerInfo
import com.example.sunflix.data.SessionInfo
import com.example.sunflix.ui.theme.NightSurface
import com.example.sunflix.ui.theme.NightSurfaceHigh
import com.example.sunflix.ui.theme.SunYellow
import kotlinx.coroutines.delay

/** Server-Status: was läuft gerade, wer schaut auf welchem Gerät, Direkt oder umgewandelt, Bitrate. */
@Composable
fun ServerStatusScreen(client: EmbyClient, onBack: () -> Unit) {
    var info by remember { mutableStateOf<ServerInfo?>(null) }
    var sessions by remember { mutableStateOf<List<SessionInfo>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(client) {
        info = runCatching { client.serverInfo() }.getOrNull()
        while (true) {
            try {
                sessions = client.sessions()
                error = null
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message
            }
            delay(5_000) // alle 5 Sekunden aktualisieren
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(title = "📡 Server-Status", onBack = onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            info?.let { ServerCard(it, client.isJellyfin) }

            error?.let { Text(it, Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.error) }

            val list = sessions
            if (list == null && error == null) {
                Text("Lade …", Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (list != null) {
                val playing = list.filter { it.nowPlaying != null }
                val idle = list.filter { it.nowPlaying == null }

                SectionLabel("▶ Läuft gerade (${playing.size})")
                if (playing.isEmpty()) Text("Niemand schaut gerade.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                playing.forEach { PlayingCard(client, it, it.nowPlaying!!) }

                if (idle.isNotEmpty()) {
                    SectionLabel("Verbundene Geräte (${idle.size})")
                    idle.forEach { s ->
                        Text(
                            "${s.device} · ${s.client}${s.user?.let { " · $it" } ?: ""}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 3.dp)
                        )
                    }
                }
                Text(
                    "Aktualisiert sich alle 5 Sekunden.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))
}

@Composable
private fun ServerCard(info: ServerInfo, jellyfin: Boolean = false) {
    Column(
        Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(NightSurface)
            .tvFocus(RoundedCornerShape(14.dp)).focusable().padding(14.dp)
    ) {
        Text(info.name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
        Text(
            listOfNotNull("${if (jellyfin) "Jellyfin" else "Emby"} ${info.version}", info.os).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        val counts = listOfNotNull(
            info.movies?.let { "🎬 $it Filme" },
            info.series?.let { "📺 $it Serien" },
            info.episodes?.let { "🎞 $it Folgen" },
        )
        if (counts.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(counts.joinToString("   "), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun PlayingCard(client: EmbyClient, session: SessionInfo, np: NowPlaying) {
    Column(
        Modifier.padding(bottom = 10.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(NightSurface)
            .tvFocus(RoundedCornerShape(14.dp)).focusable().padding(12.dp)
    ) {
        Row {
            Box(Modifier.width(64.dp).height(96.dp).clip(RoundedCornerShape(8.dp)).background(NightSurfaceHigh)) {
                if (np.imageTag != null) AsyncImage(
                    model = client.imageUrl(np.imageItemId, np.imageTag, maxHeight = 200),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(np.title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                np.subtitle?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "👤 ${session.user ?: "?"}",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "📱 ${session.device} · ${session.client}${session.appVersion?.let { " $it" } ?: ""}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                session.remoteAddress?.let {
                    Text("🌐 $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (np.paused) "⏸" else "▶", fontSize = 14.sp)
            Spacer(Modifier.width(6.dp))
            LinearProgressIndicator(
                progress = { np.progress },
                color = SunYellow,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Text("${clock(np.positionMs)} / ${clock(np.runtimeMs)}", style = MaterialTheme.typography.labelSmall)
        }

        Spacer(Modifier.height(8.dp))
        Row {
            MethodBadge(np.playMethod)
            np.bitrate?.let {
                Spacer(Modifier.width(8.dp))
                Badge("%.1f Mbit/s".format(java.util.Locale.GERMANY, it / 1_000_000.0), NightSurfaceHigh, Color.White)
            }
        }
        Spacer(Modifier.height(6.dp))
        DetailLine("Video", np.sourceVideo, np.targetVideo)
        DetailLine("Audio", np.sourceAudio, np.targetAudio)
        if (np.transcodeReasons.isNotEmpty()) {
            Text(
                "Grund: " + np.transcodeReasons.joinToString(", "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        np.transcodeProgress?.let {
            Text(
                "Umwandlung: %.0f %%".format(it),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DetailLine(label: String, source: String?, target: String?) {
    if (source.isNullOrBlank() && target.isNullOrBlank()) return
    Text(
        "$label: ${source ?: "?"}" + (target?.let { "  →  $it" } ?: ""),
        style = MaterialTheme.typography.bodySmall
    )
}

@Composable
private fun MethodBadge(method: String) {
    when (method) {
        "DirectPlay" -> Badge("✓ Direkt", Color(0xFF2E7D32), Color.White)
        "DirectStream" -> Badge("≈ Direkt-Stream", Color(0xFF1565C0), Color.White)
        "Transcode" -> Badge("⚙ Wird umgewandelt", Color(0xFFE65100), Color.White)
        else -> Badge(method, NightSurfaceHigh, Color.White)
    }
}

@Composable
private fun Badge(text: String, bg: Color, fg: Color) {
    Text(
        text,
        Modifier.clip(RoundedCornerShape(6.dp)).background(bg).padding(horizontal = 8.dp, vertical = 3.dp),
        color = fg,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold
    )
}

private fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
