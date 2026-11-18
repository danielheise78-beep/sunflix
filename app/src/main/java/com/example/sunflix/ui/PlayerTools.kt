package com.example.sunflix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** „Stats for Nerds“: Technik-Infos zur laufenden Wiedergabe (alle Player). */
object PlayerStats {
    var visible by mutableStateOf(false)
}

@Composable
fun StatsPanel(lines: () -> List<String>, modifier: Modifier = Modifier) {
    if (!PlayerStats.visible) return
    var text by remember { mutableStateOf(lines()) }
    LaunchedEffect(Unit) { while (true) { text = runCatching { lines() }.getOrDefault(emptyList()); delay(1000) } }
    Column(
        modifier.padding(12.dp).widthIn(max = 420.dp)
            .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(10.dp)).padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("ⓘ Statistik", color = Color(0xFFFFC93C), fontSize = 13.sp)
            androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
            TextButton(onClick = { PlayerStats.visible = false }) { Text("✕", color = Color.White) }
        }
        text.forEach { Text(it, color = Color.White, fontSize = 12.sp, fontFamily = FontFamily.Monospace) }
    }
}

@Composable
fun StatsToggle() {
    TextButton(onClick = { PlayerStats.visible = !PlayerStats.visible }) {
        Text(if (PlayerStats.visible) "ⓘ aus" else "ⓘ Statistik", color = Color.White)
    }
}

/** Untertitel-Verschiebung in Schritten von 0,1 bzw. 0,5 Sekunden. */
@Composable
fun SubtitleSyncBar(delayMs: Long, onChange: (Long) -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(12.dp)).padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            "💬 Untertitel " + when {
                delayMs == 0L -> "synchron"
                delayMs > 0 -> "%.1f s später".format(java.util.Locale.GERMANY, delayMs / 1000f)
                else -> "%.1f s früher".format(java.util.Locale.GERMANY, -delayMs / 1000f)
            },
            color = Color.White, fontSize = 14.sp
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf(-500L to "−0,5", -100L to "−0,1", 100L to "+0,1", 500L to "+0,5").forEach { (d, label) ->
                FilledTonalButton(onClick = { onChange(delayMs + d) }) { Text(label) }
            }
            TextButton(onClick = { onChange(0) }) { Text("0", color = Color.White) }
            TextButton(onClick = onClose) { Text("✕", color = Color.White) }
        }
        Text("„−“ = Untertitel kommen früher, „+“ = später", color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp)
    }
}

/** Kurzbeschreibung von Codec/Format für Anzeigen. */
fun prettyCodec(c: String?): String = when (c?.lowercase()) {
    null -> "?"
    "h264", "avc", "video/avc" -> "H.264"
    "hevc", "h265", "video/hevc" -> "HEVC"
    "av1", "video/av01" -> "AV1"
    "vp9", "video/x-vnd.on2.vp9" -> "VP9"
    "mpeg2video", "video/mpeg2" -> "MPEG-2"
    "ac3", "audio/ac3" -> "Dolby Digital"
    "eac3", "audio/eac3" -> "Dolby Digital+"
    "truehd", "audio/true-hd" -> "Dolby TrueHD"
    "dts", "dca", "audio/vnd.dts" -> "DTS"
    "aac", "audio/mp4a-latm" -> "AAC"
    "mp3", "audio/mpeg" -> "MP3"
    "flac", "audio/flac" -> "FLAC"
    "opus", "audio/opus" -> "Opus"
    else -> c.substringAfter('/').uppercase()
}

/** Nach einem Absturz: Bericht anbieten. */
@Composable
fun CrashDialog() {
    val context = androidx.compose.ui.platform.LocalContext.current
    var open by remember { mutableStateOf(com.example.sunflix.data.CrashReporter.unseen(context).isNotEmpty()) }
    if (!open) return
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { open = false; com.example.sunflix.data.CrashReporter.markSeen(context) },
        title = { Text("Sunflix ist abgestürzt") },
        text = { Text("Entschuldigung! Ein Bericht wurde gespeichert. Kopiere ihn und füge ihn im Chat bei Claude ein – dann kann der Fehler behoben werden.") },
        confirmButton = {
            TextButton(onClick = {
                val text = com.example.sunflix.data.CrashReporter.unseen(context).take(3).joinToString("\n\n-----\n\n") { it.readText() }
                clipboard.setText(androidx.compose.ui.text.AnnotatedString(text))
                android.widget.Toast.makeText(context, "Bericht kopiert", android.widget.Toast.LENGTH_SHORT).show()
                com.example.sunflix.data.CrashReporter.markSeen(context); open = false
            }) { Text("📋 Bericht kopieren") }
        },
        dismissButton = { TextButton(onClick = { com.example.sunflix.data.CrashReporter.markSeen(context); open = false }) { Text("Schließen") } }
    )
}
