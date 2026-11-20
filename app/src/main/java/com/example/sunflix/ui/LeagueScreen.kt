package com.example.sunflix.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sunflix.data.League
import com.example.sunflix.ui.theme.SunYellow

/** 🏆 Familien-Liga: Rangliste des Monats und Filmkönig des Vormonats. */
@Composable
fun LeagueScreen(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        TopBar(title = "🏆 Familien-Liga", onBack = onBack)
        if (!League.available) {
            Text(
                "Die Familien-Liga braucht den Sunflix-Server (Docker) – dort werden die Punkte aller Familienmitglieder gezählt.",
                Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            return@Column
        }
        val state by rememberLoad("league") { League.table() }
        LoadView(state) { t ->
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                t.champion?.let { ch ->
                    val pulse by rememberInfiniteTransition(label = "crown").animateFloat(
                        0.92f, 1.08f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "crown"
                    )
                    Text("👑", fontSize = 64.sp, modifier = Modifier.graphicsLayer { scaleX = pulse; scaleY = pulse })
                    Text("Filmkönig ${t.lastMonth}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(ch.user, fontSize = 30.sp, fontWeight = FontWeight.Black, color = SunYellow)
                    Text("${ch.points} Punkte", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(22.dp))
                }
                Text(t.month, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                if (t.ranking.isEmpty()) Text(
                    "Noch keine Punkte diesen Monat – Film schauen, Quiz oder Bingo spielen!",
                    textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val medals = listOf("🥇", "🥈", "🥉")
                Column(Modifier.widthIn(max = 620.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    t.ranking.forEachIndexed { i, e ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                .background(if (i == 0) SunYellow.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceVariant)
                                .tvFocus(RoundedCornerShape(12.dp))
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(medals.getOrElse(i) { "${i + 1}." }, fontSize = 26.sp, modifier = Modifier.width(44.dp))
                            Column(Modifier.weight(1f)) {
                                Text(e.user, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    e.parts.joinToString("  ·  ") { p -> "${p.label} ${p.count}× (${p.points})" },
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text("${e.points}", fontSize = 24.sp, fontWeight = FontWeight.Black, color = if (i == 0) SunYellow else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))
                Text(
                    "Punkte: Film zu Ende 10 · Folge 3 · Quiz 5 je richtige Antwort · Bingo 20",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
