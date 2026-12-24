package com.example.sunflix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sunflix.data.SessionStore
import com.example.sunflix.ui.theme.Night
import com.example.sunflix.ui.theme.SunYellow

/**
 * Pause-Bildschirm (wie bei Prime Video): links groß Titel, Folge, Restzeit mit Ende-Uhrzeit und
 * Kurzinhalt. Rechts daneben läuft wie gehabt X-Ray (Gesichter, Song, Kapitel, Besetzung).
 */
@Composable
fun PauseInfo(itemId: String, positionMs: Long, durationMs: Long) {
    val context = LocalContext.current
    val client = remember { SessionStore(context).client() } ?: return
    val state by rememberLoad(itemId) { client.item(itemId) }
    val item = state.valueOrNull ?: return
    val tv = isTvDevice()
    Column(
        Modifier
            .fillMaxHeight()
            .width(if (tv) 520.dp else 380.dp)
            .background(Brush.horizontalGradient(listOf(Night.copy(alpha = 0.9f), Night.copy(alpha = 0.55f), Color.Transparent)))
            .padding(start = 40.dp, end = 32.dp, top = 40.dp, bottom = 40.dp),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center
    ) {
        Text("⏸  Pausiert", color = SunYellow, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        if (item.type == "Episode" && item.seriesName != null) {
            Text(item.seriesName!!, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.titleMedium, maxLines = 1)
            val se = item.parentIndexNumber?.let { s -> item.indexNumber?.let { "Staffel $s · Folge $it" } }
            se?.let { Text(it, color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.labelLarge) }
        }
        Text(
            item.name, color = Color.White, fontSize = if (tv) 34.sp else 26.sp, fontWeight = FontWeight.Bold,
            maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = if (tv) 38.sp else 30.sp
        )
        Spacer(Modifier.height(8.dp))
        // Restzeit und wann es zu Ende ist
        val total = durationMs.takeIf { it > 0 } ?: item.runtimeMinutes?.let { it * 60_000L } ?: 0L
        if (total > 0) {
            val left = (total - positionMs).coerceAtLeast(0)
            val end = java.time.LocalTime.now().plusSeconds(left / 1000)
            val leftMin = (left / 60_000).toInt()
            Text(
                (if (leftMin >= 60) "noch ${leftMin / 60} Std. ${leftMin % 60} Min." else "noch $leftMin Min.") +
                    "  ·  endet um %02d:%02d".format(end.hour, end.minute),
                color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodyLarge
            )
            // Fortschritt
            Spacer(Modifier.height(8.dp))
            androidx.compose.material3.LinearProgressIndicator(
                progress = { (positionMs.toFloat() / total).coerceIn(0f, 1f) },
                color = SunYellow, trackColor = Color.White.copy(alpha = 0.2f),
                modifier = Modifier.width(260.dp)
            )
        }
        item.overview?.let {
            Spacer(Modifier.height(14.dp))
            Text(it, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodyMedium, maxLines = 5, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(16.dp))
        Text(
            if (tv) "OK = weiter  ·  ◀ = zurückspulen  ·  ▼ = Steuerung  ·  ▶ = X-Ray" else "Tippen = Steuerung",
            color = Color.White.copy(alpha = 0.5f), style = MaterialTheme.typography.labelMedium
        )
    }
}
