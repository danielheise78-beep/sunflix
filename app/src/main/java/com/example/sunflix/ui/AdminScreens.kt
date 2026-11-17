package com.example.sunflix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.example.sunflix.data.AiClient
import com.example.sunflix.data.CatalogCache
import com.example.sunflix.data.CleanupCandidate
import com.example.sunflix.data.Downloads
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.data.MediaAdmin
import com.example.sunflix.data.RemoteImage
import com.example.sunflix.data.Settings
import com.example.sunflix.data.UserAdmin
import com.example.sunflix.ui.theme.NightSurface
import com.example.sunflix.ui.theme.NightSurfaceHigh
import com.example.sunflix.ui.theme.SunYellow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ---------------- Metadaten bearbeiten ----------------

/** Titel, Jahr, Beschreibung und Altersfreigabe ändern (Administrator). */
@Composable
fun EditMetadataDialog(client: EmbyClient, itemId: String, onDone: (Boolean) -> Unit) {
    val admin = remember { MediaAdmin(client) }
    val scope = rememberCoroutineScope()
    val raw by rememberLoad(itemId) { admin.rawItem(itemId) }
    var name by remember { mutableStateOf<String?>(null) }
    var year by remember { mutableStateOf("") }
    var overview by remember { mutableStateOf("") }
    var rating by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(raw) {
        raw.valueOrNull?.let { o ->
            name = o.optString("Name"); year = if (o.has("ProductionYear")) o.optInt("ProductionYear").toString() else ""
            overview = o.optString("Overview"); rating = o.optString("OfficialRating")
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDone(false) },
        title = { Text("✏️ Metadaten bearbeiten") },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                if (name == null) CircularProgressIndicator() else {
                    OutlinedTextField(value = name ?: "", onValueChange = { name = it }, label = { Text("Titel") }, singleLine = true)
                    OutlinedTextField(value = year, onValueChange = { year = it.filter(Char::isDigit).take(4) }, label = { Text("Jahr") },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    OutlinedTextField(value = rating, onValueChange = { rating = it }, label = { Text("Altersfreigabe (z. B. FSK-12)") }, singleLine = true)
                    OutlinedTextField(value = overview, onValueChange = { overview = it }, label = { Text("Beschreibung") }, minLines = 4)
                    Text("Geänderte Felder werden gesperrt, damit Emby sie nicht wieder überschreibt.",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                (raw as? Load.Err)?.let { Text(it.message, color = MaterialTheme.colorScheme.error) }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && name != null, onClick = {
                val o = raw.valueOrNull ?: return@TextButton
                busy = true
                scope.launch {
                    try {
                        admin.saveItem(o, name ?: "", year.toIntOrNull(), overview, rating)
                        onDone(true)
                    } catch (e: Exception) {
                        error = "Speichern fehlgeschlagen: ${e.message} (Admin-Rechte nötig)"
                    } finally { busy = false }
                }
            }) { Text("Speichern") }
        },
        dismissButton = { TextButton(onClick = { onDone(false) }) { Text("Abbrechen") } }
    )
}

// ---------------- Cover / Hintergrund wählen ----------------

@Composable
fun ImagePickerScreen(client: EmbyClient, itemId: String, type: String, onBack: () -> Unit) {
    val admin = remember { MediaAdmin(client) }
    val scope = rememberCoroutineScope()
    val images by rememberLoad(itemId, type) { admin.remoteImages(itemId, type) }
    var chosen by remember { mutableStateOf<RemoteImage?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    val wide = type != "Primary"

    Column(Modifier.fillMaxSize()) {
        TopBar(title = if (wide) "🖼 Hintergrund wählen" else "🖼 Cover wählen", onBack = onBack)
        status?.let { Text(it, Modifier.padding(horizontal = 16.dp), color = SunYellow) }
        LoadView(images) { list ->
            if (list.isEmpty()) Text("Keine Alternativen gefunden.", Modifier.padding(16.dp))
            LazyVerticalGrid(
                columns = GridCells.Adaptive(if (wide) 220.dp else 120.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(list, key = { it.url }) { img ->
                    Column(Modifier.tvFocus().clickable { chosen = img }) {
                        AsyncImage(
                            model = img.url, contentDescription = null, contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().aspectRatio(if (wide) 16f / 9f else 2f / 3f)
                                .clip(RoundedCornerShape(8.dp)).background(NightSurfaceHigh)
                        )
                        Text(
                            listOfNotNull(img.provider, img.language?.uppercase(), "${img.width}×${img.height}").joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
    chosen?.let { img ->
        AlertDialog(
            onDismissRequest = { chosen = null },
            title = { Text("Dieses Bild verwenden?") },
            text = { AsyncImage(model = img.url, contentDescription = null, modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp)) },
            confirmButton = {
                TextButton(onClick = {
                    chosen = null
                    status = "Wird übernommen …"
                    scope.launch {
                        status = runCatching { admin.applyImage(itemId, type, img); "✓ Übernommen – kann einen Moment dauern" }
                            .getOrElse { "Fehler: ${it.message}" }
                    }
                }) { Text("Übernehmen") }
            },
            dismissButton = { TextButton(onClick = { chosen = null }) { Text("Abbrechen") } }
        )
    }
}

// ---------------- KI-Sammlungen ----------------

@Composable
fun CollectionsScreen(client: EmbyClient, onBack: () -> Unit) {
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    val admin = remember { MediaAdmin(client) }
    val scope = rememberCoroutineScope()
    var plans by remember { mutableStateOf<List<Triple<String, String, List<EmbyItem>>>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val selected = remember { mutableStateMapOf<String, Boolean>() }
    val created = remember { mutableStateMapOf<String, String>() }

    fun plan() {
        busy = true; error = null
        scope.launch {
            try {
                plans = AiClient(settings.openRouterKey, settings.aiModel).planCollections(CatalogCache.get(client).filter { it.type == "Movie" })
                selected.clear(); plans?.forEach { selected[it.first] = true }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { error = e.message } finally { busy = false }
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(title = "🗂 KI-Sammlungen", onBack = onBack)
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text("Die KI schlägt Sammlungen vor – Filmreihen in richtiger Reihenfolge, Studios, Anlässe. " +
                "Ausgewählte werden in Emby angelegt und erscheinen dort unter „Sammlungen“.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = ::plan, enabled = !busy) { Text(if (plans == null) "Vorschläge holen" else "Neue Vorschläge") }
                val todo = plans.orEmpty().filter { selected[it.first] == true && it.first !in created }
                if (todo.isNotEmpty()) OutlinedButton(onClick = {
                    todo.forEach { (name, _, items) ->
                        created[name] = "…"
                        scope.launch { created[name] = runCatching { admin.createCollection(name, items); "✓ angelegt" }.getOrElse { "Fehler: ${it.message}" } }
                    }
                }) { Text("${todo.size} anlegen") }
            }
            if (busy) CircularProgressIndicator(Modifier.padding(12.dp), color = SunYellow)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        LazyColumn(contentPadding = PaddingValues(16.dp)) {
            items(plans.orEmpty(), key = { it.first }) { (name, desc, items) ->
                Row(
                    Modifier.padding(vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(NightSurface).padding(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Checkbox(checked = selected[name] == true, onCheckedChange = { selected[name] = it }, enabled = name !in created)
                    Column(Modifier.weight(1f)) {
                        Text(name, fontWeight = FontWeight.Bold)
                        if (desc.isNotBlank()) Text(desc, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(items.joinToString(" → ") { it.name }, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                        created[name]?.let { Text(it, color = SunYellow, style = MaterialTheme.typography.labelMedium) }
                    }
                }
            }
        }
    }
}

// ---------------- Aufräumen ----------------

@Composable
fun CleanupScreen(client: EmbyClient, onBack: () -> Unit) {
    val admin = remember { MediaAdmin(client) }
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    val state by rememberLoad(reload) { admin.cleanupCandidates() }
    val deleted = remember { mutableStateMapOf<String, String>() }
    var confirm by remember { mutableStateOf<CleanupCandidate?>(null) }

    Column(Modifier.fillMaxSize()) {
        TopBar(title = "🧹 Aufräumen", onBack = onBack)
        LoadView(state) { list ->
            val open = list.filter { deleted[it.item.id]?.startsWith("✓") != true }
            Text(
                if (list.isEmpty()) "Nichts zum Aufräumen gefunden. 🎉"
                else "${open.size} Vorschläge · zusammen ${Downloads.formatSize(open.sumOf { it.sizeBytes })} frei machbar",
                Modifier.padding(horizontal = 16.dp, vertical = 6.dp), fontWeight = FontWeight.SemiBold
            )
            Text("Gesehen vor über 1½ Jahren oder seit über 3 Jahren ungesehen. Löschen entfernt die Datei vom Server!",
                Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyColumn(contentPadding = PaddingValues(16.dp)) {
                items(list, key = { it.item.id }) { c ->
                    Row(
                        Modifier.padding(vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(NightSurface).padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(
                            model = c.item.primaryTag?.let { client.imageUrl(c.item.id, it, maxHeight = 200) }, contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.width(44.dp).height(66.dp).clip(RoundedCornerShape(6.dp)).background(NightSurfaceHigh)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("${c.item.name}${c.item.year?.let { " ($it)" } ?: ""}", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${Downloads.formatSize(c.sizeBytes)} · ${c.reason}", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            deleted[c.item.id]?.let { Text(it, color = SunYellow, style = MaterialTheme.typography.labelMedium) }
                        }
                        if (deleted[c.item.id] == null) TextButton(onClick = { confirm = c }) { Text("🗑", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }
    }
    confirm?.let { c ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Wirklich löschen?") },
            text = { Text("„${c.item.name}“ (${Downloads.formatSize(c.sizeBytes)}) wird samt Datei vom Server gelöscht. Das lässt sich nicht rückgängig machen.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    deleted[c.item.id] = "Lösche …"
                    scope.launch {
                        deleted[c.item.id] = runCatching { admin.delete(c.item.id); "✓ Gelöscht" }
                            .getOrElse { "Fehler: ${it.message} (Recht „Medien löschen“ nötig)" }
                    }
                }) { Text("Löschen", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Abbrechen") } }
        )
    }
}

// ---------------- Server-Werkzeuge ----------------

@Composable
fun ServerToolsScreen(client: EmbyClient, onBack: () -> Unit) {
    val admin = remember { MediaAdmin(client) }
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    val tasks by rememberLoad(tick) { admin.tasks() }
    var message by remember { mutableStateOf<String?>(null) }
    var confirmRestart by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { while (true) { delay(3_000); tick++ } }

    Column(Modifier.fillMaxSize()) {
        TopBar(title = "⚙️ Server-Werkzeuge", onBack = onBack)
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                scope.launch { message = runCatching { admin.scanLibraries(); "✓ Scan gestartet" }.getOrElse { "Fehler: ${it.message}" } }
            }) { Text("🔄 Bibliotheken scannen") }
            OutlinedButton(onClick = { confirmRestart = true }) { Text("⏻ Neustart") }
        }
        message?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = SunYellow) }
        LoadView(tasks) { list ->
            LazyColumn(contentPadding = PaddingValues(16.dp)) {
                items(list, key = { it.id }) { t ->
                    Row(
                        Modifier.padding(vertical = 3.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(NightSurface).padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(t.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (t.running) {
                                LinearProgressIndicator(progress = { ((t.progress ?: 0.0) / 100).toFloat() }, color = SunYellow,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp))
                                Text("läuft … %.0f %%".format(t.progress ?: 0.0), style = MaterialTheme.typography.labelSmall)
                            } else Text(
                                "${t.category} · zuletzt ${UserAdmin.ago(t.lastRun)}" + (t.lastResult?.let { " · ${if (it == "Completed") "✓" else it}" } ?: ""),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (!t.running) TextButton(onClick = { scope.launch { runCatching { admin.runTask(t.id) }; tick++ } }) { Text("▶") }
                    }
                }
            }
        }
    }
    if (confirmRestart) AlertDialog(
        onDismissRequest = { confirmRestart = false },
        title = { Text("Server neu starten?") },
        text = { Text("Laufende Wiedergaben werden kurz unterbrochen.") },
        confirmButton = {
            TextButton(onClick = {
                confirmRestart = false
                scope.launch { message = runCatching { admin.restartServer(); "✓ Server startet neu …" }.getOrElse { "Fehler: ${it.message}" } }
            }) { Text("Neu starten") }
        },
        dismissButton = { TextButton(onClick = { confirmRestart = false }) { Text("Abbrechen") } }
    )
}
