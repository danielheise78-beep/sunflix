package com.example.sunflix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.example.sunflix.data.DownloadEntry
import com.example.sunflix.data.Downloads
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.data.KidsMode
import com.example.sunflix.player.Playback
import com.example.sunflix.ui.theme.NightSurface
import com.example.sunflix.ui.theme.NightSurfaceHigh
import com.example.sunflix.ui.theme.SunYellow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/** Reiter „Downloads“ – funktioniert auch ohne Verbindung zum Server. */
@Composable
fun DownloadsScreen() {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    // Fortschritt alle 2 s aktualisieren
    LaunchedEffect(Unit) { while (true) { delay(2_000); tick++ } }
    val entries = remember(tick) { Downloads.list(context).filter { KidsMode.allowsRating(it.rating) || it.rating == null } }

    Column(Modifier.fillMaxSize()) {
        TopBar(title = "⬇ Downloads", onBack = null)
        if (entries.isEmpty()) {
            Text(
                "Noch nichts heruntergeladen. Auf der Detailseite eines Films oder einer Folge findest du „⬇ Herunterladen“ – " +
                    "danach kannst du ihn hier auch ohne Internet schauen.",
                Modifier.padding(16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        LazyColumn {
            items(entries, key = { it.itemId }) { e -> DownloadCard(e, tick, onDeleted = { tick++ }) }
        }
    }
}

@Composable
private fun DownloadCard(e: DownloadEntry, tick: Int, onDeleted: () -> Unit) {
    val context = LocalContext.current
    val state = remember(e, tick) { Downloads.state(context, e) }
    var confirmDelete by remember { mutableStateOf(false) }

    Row(
        Modifier
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(NightSurface)
            .tvFocus(RoundedCornerShape(12.dp))
            .clickable(enabled = state.done) { Playback.playOffline(context, e) }
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(54.dp).height(80.dp).clip(RoundedCornerShape(6.dp)).background(NightSurfaceHigh)) {
            e.posterPath?.let { p ->
                AsyncImage(model = File(p), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(e.name, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(e.subtitle, if (e.compact) "kompakt" else "Original", if (state.total > 0) Downloads.formatSize(state.total) else null)
                    .joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            when {
                state.done -> Text("▶ Offline verfügbar", color = SunYellow, style = MaterialTheme.typography.labelMedium)
                state.failed -> Text("Fehlgeschlagen", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                else -> {
                    Text(
                        if (state.total > 0) "Lädt … ${(state.progress * 100).toInt()} %" else "Lädt … ${Downloads.formatSize(state.bytes)}",
                        style = MaterialTheme.typography.labelMedium
                    )
                    if (state.total > 0) LinearProgressIndicator(
                        progress = { state.progress }, color = SunYellow, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                    )
                }
            }
        }
        TextButton(onClick = { confirmDelete = true }) { Text("🗑") }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Download löschen?") },
            text = { Text("„${e.name}“ wird von diesem Gerät entfernt. Auf dem Server bleibt alles erhalten.") },
            confirmButton = { TextButton(onClick = { Downloads.delete(context, e.itemId); confirmDelete = false; onDeleted() }) { Text("Löschen") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Abbrechen") } }
        )
    }
}

/** Download-Bereich auf der Detailseite. */
@Composable
fun DownloadSection(client: EmbyClient, item: EmbyItem) {
    if (item.isFolder || (item.isDiscFolder)) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    var choose by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val entry = remember(tick) { Downloads.find(context, item.id) }
    val state = remember(entry, tick) { entry?.let { Downloads.state(context, it) } }
    LaunchedEffect(entry, state?.done) { while (entry != null && state?.done != true) { delay(2_000); tick++ } }

    when {
        entry == null -> PillButton("⬇ Herunterladen", { choose = true })
        state?.done == true -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text("✓ Offline", color = SunYellow, style = MaterialTheme.typography.labelLarge)
            TextButton(onClick = { Downloads.delete(context, item.id); tick++ }) { Text("Löschen", style = MaterialTheme.typography.labelMedium) }
        }
        state?.failed == true -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Download fehlgeschlagen", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelLarge)
            TextButton(onClick = { Downloads.delete(context, item.id); tick++ }) { Text("Entfernen", style = MaterialTheme.typography.labelMedium) }
        }
        else -> Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(150.dp)) {
                Text(
                    "⬇ Lädt … " + if ((state?.total ?: 0) > 0) "${((state?.progress ?: 0f) * 100).toInt()} %" else "",
                    style = MaterialTheme.typography.labelLarge
                )
                if ((state?.total ?: 0) > 0) LinearProgressIndicator(
                    progress = { state?.progress ?: 0f }, color = SunYellow, modifier = Modifier.fillMaxWidth()
                )
            }
            TextButton(onClick = { Downloads.delete(context, item.id); tick++ }) { Text("Abbrechen", style = MaterialTheme.typography.labelMedium) }
        }
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

    if (choose) {
        val hours = (item.runTimeTicks ?: 0L) / 36_000_000_000.0
        AlertDialog(
            onDismissRequest = { choose = false },
            title = { Text("Herunterladen") },
            text = {
                Text(
                    "Original: volle Qualität, so groß wie die Datei auf dem Server.\n\n" +
                        "Kompakt: 720p, ca. ${"%.1f".format(java.util.Locale.GERMANY, (if (hours > 0) hours else 1.5) * 0.95)} GB – " +
                        "der Server wandelt dafür um, das dauert etwas länger." +
                        if (item.isIso) "\n\nDisc-Menüs gibt es nur bei „Original“." else ""
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    choose = false
                    scope.launch {
                        error = runCatching { Downloads.start(context, client, item, compact = false) }.exceptionOrNull()?.message
                        tick++
                    }
                }) { Text("Original") }
            },
            dismissButton = {
                TextButton(onClick = {
                    choose = false
                    scope.launch {
                        error = runCatching { Downloads.start(context, client, item, compact = true) }.exceptionOrNull()?.message
                        tick++
                    }
                }) { Text("Kompakt") }
            }
        )
    }
}
