package com.example.sunflix.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.player.Playback
import com.example.sunflix.ui.theme.Night
import com.example.sunflix.ui.theme.SunYellow
import kotlinx.coroutines.delay

/** Großes, wechselndes Banner oben auf der Startseite – wie bei Netflix. */
@Composable
fun HeroBanner(client: EmbyClient, onOpen: (EmbyItem) -> Unit) {
    val state by rememberLoad(client) { client.heroItems() }
    val items = state.valueOrNull ?: return
    if (items.isEmpty()) return
    val context = LocalContext.current
    var index by remember { mutableIntStateOf(0) }

    // Alle 8 Sekunden zum nächsten Titel
    LaunchedEffect(items) {
        while (true) {
            delay(8_000)
            index = (index + 1) % items.size
        }
    }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // 16:9, auf großen Bildschirmen höchstens 60 % der Höhe
        val height = (maxWidth * 9f / 16f).coerceAtMost(520.dp)
        Crossfade(targetState = items[index % items.size], animationSpec = tween(900), label = "hero") { item ->
            Box(Modifier.fillMaxWidth().height(height)) {
                AsyncImage(
                    model = client.imageUrl(item.id, item.backdropTag, "Backdrop", 1080),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                // Verläufe für Lesbarkeit
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Night), startY = 120f)))
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Night.copy(alpha = 0.75f), Color.Transparent))))

                Column(
                    Modifier.align(Alignment.BottomStart).padding(16.dp).widthIn(max = 520.dp)
                ) {
                    // Logo-Bild, wenn Emby eins hat – sonst großer Titel
                    if (item.logoTag != null) {
                        AsyncImage(
                            model = client.imageUrl(item.id, item.logoTag, "Logo", 200),
                            contentDescription = item.name,
                            contentScale = ContentScale.Fit,
                            alignment = Alignment.CenterStart,
                            modifier = Modifier.heightIn(max = 80.dp).fillMaxWidth(0.7f)
                        )
                    } else {
                        Text(
                            item.name, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
                            maxLines = 2, overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        listOfNotNull(
                            item.year?.toString(),
                            item.officialRating,
                            item.genres.take(3).joinToString(" · ").ifBlank { null },
                            item.communityRating?.let { "★ %.1f".format(java.util.Locale.GERMANY, it) },
                        ).joinToString("   "),
                        style = MaterialTheme.typography.labelMedium,
                        color = SunYellow
                    )
                    item.overview?.let {
                        Spacer(Modifier.height(4.dp))
                        Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = {
                            if (item.type == "Movie") Playback.play(context, client, item, item.resumeMs) else onOpen(item)
                        }) { Text(if (item.type == "Movie") "▶ Abspielen" else "▶ Ansehen", fontWeight = FontWeight.Bold) }
                        OutlinedButton(onClick = { onOpen(item) }) { Text("ℹ Mehr Infos") }
                    }
                }
            }
        }
        // Punkte unten rechts
        Row(
            Modifier.align(Alignment.BottomEnd).padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            items.indices.forEach { i ->
                Box(
                    Modifier.size(if (i == index % items.size) 9.dp else 6.dp).clip(CircleShape)
                        .background(if (i == index % items.size) SunYellow else Color.White.copy(alpha = 0.5f))
                )
            }
        }
    }
}
