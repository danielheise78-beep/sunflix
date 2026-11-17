package com.example.sunflix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sunflix.data.AchievementEngine
import com.example.sunflix.data.Badge
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.Stats
import com.example.sunflix.ui.theme.NightSurface
import com.example.sunflix.ui.theme.NightSurfaceHigh
import com.example.sunflix.ui.theme.SunYellow

/** Übersicht aller Erfolge und Abzeichen. */
@Composable
fun AchievementsScreen(client: EmbyClient, onBack: () -> Unit) {
    val context = LocalContext.current
    val engine = remember { AchievementEngine(client, context) }
    val state by rememberLoad(client) { engine.compute() }
    // Was einmal hier angezeigt wurde, gilt als gesehen (kein „Neu“-Hinweis mehr auf der Startseite)
    val fresh = remember(state) { state.valueOrNull?.let { engine.newlyUnlocked(it).map { b -> b.id }.toSet() } ?: emptySet() }
    LaunchedEffect(state) {
        state.valueOrNull?.let { list -> Stats.markSeen(context, list.filter { it.unlocked }.map { it.id }.toSet()) }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(title = "🏅 Erfolge", onBack = onBack)
        LoadView(state) { badges ->
            val done = badges.count { it.unlocked }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(150.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column {
                        Text("$done von ${badges.size} Abzeichen", style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold)
                        LinearProgressIndicator(
                            progress = { done.toFloat() / badges.size }, color = SunYellow,
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                        )
                    }
                }
                // Freigeschaltete zuerst, dann nach Fortschritt
                items(badges.sortedWith(compareByDescending<Badge> { it.unlocked }.thenByDescending { it.fraction }), key = { it.id }) { b ->
                    BadgeCard(b, isNew = b.id in fresh)
                }
            }
        }
    }
}

@Composable
private fun BadgeCard(b: Badge, isNew: Boolean) {
    Column(
        Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (b.unlocked) NightSurfaceHigh else NightSurface)
            .border(if (b.unlocked) 2.dp else 0.dp, if (b.unlocked) SunYellow else Color.Transparent, RoundedCornerShape(14.dp))
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(b.emoji, fontSize = 40.sp, modifier = Modifier.alpha(if (b.unlocked) 1f else 0.35f))
        if (isNew) Text("NEU!", color = SunYellow, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall)
        Text(b.title, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(
            b.description, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant, minLines = 2
        )
        Spacer(Modifier.height(6.dp))
        if (b.unlocked) Text("✓ Geschafft", color = SunYellow, style = MaterialTheme.typography.labelMedium)
        else {
            LinearProgressIndicator(progress = { b.fraction }, color = SunYellow, modifier = Modifier.fillMaxWidth())
            Text("${b.progress.coerceAtMost(b.target)} / ${b.target}", style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** Hinweis auf der Startseite, wenn es neue Abzeichen gibt. */
@Composable
fun NewBadgeHint(client: EmbyClient, onOpen: () -> Unit) {
    val context = LocalContext.current
    val engine = remember { AchievementEngine(client, context) }
    val state by rememberLoad(client, rememberResumeCounter()) { engine.newlyUnlocked(engine.compute()) }
    val fresh = state.valueOrNull ?: return
    if (fresh.isEmpty()) return
    Row(
        Modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(NightSurfaceHigh)
            .border(2.dp, SunYellow, RoundedCornerShape(14.dp))
            .tvFocus(RoundedCornerShape(14.dp))
            .clickable(onClick = onOpen)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(fresh.first().emoji, fontSize = 32.sp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (fresh.size == 1) "Neues Abzeichen: ${fresh.first().title}!" else "${fresh.size} neue Abzeichen!",
                fontWeight = FontWeight.Bold
            )
            Text(fresh.first().description, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("›", fontSize = 28.sp, color = SunYellow)
    }
}
