package com.example.sunflix.ui

import androidx.compose.foundation.background
import androidx.compose.material3.TextButton
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.player.Playback
import com.example.sunflix.ui.theme.Night
import com.example.sunflix.ui.theme.NightSurface
import com.example.sunflix.ui.theme.SunYellow

@Composable
fun DetailScreen(
    client: EmbyClient,
    itemId: String,
    onBack: () -> Unit,
    onSimilar: ((EmbyItem) -> Unit)? = null,
    onSceneSearch: ((EmbyItem) -> Unit)? = null,
    onPerson: ((com.example.sunflix.data.Person) -> Unit)? = null,
    onQuiz: ((EmbyItem) -> Unit)? = null,
    onImages: ((EmbyItem, String) -> Unit)? = null,
) {
    val refresh = rememberResumeCounter()
    val state by rememberLoad(itemId, refresh) { client.itemWithPeople(itemId) }
    Column(Modifier.fillMaxSize()) {
        TopBar(title = state.valueOrNull?.name ?: "", onBack = onBack)
        LoadView(state) { item ->
            // Farbstimmung des Covers übernehmen
            val tint = rememberCoverColor(item.coverImage?.let { (id, tag) -> client.imageUrl(id, tag, maxHeight = 200) })
            CoverTinted(tint) {
                Box(Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf((tint ?: Color.Transparent).copy(alpha = 0.22f), Color.Transparent))
                )) {
                    DetailContent(client, item, onSimilar, onSceneSearch, onPerson, onQuiz, onImages)
                }
            }
        }
    }
}

@Composable
private fun DetailContent(
    client: EmbyClient,
    item: EmbyItem,
    onSimilar: ((EmbyItem) -> Unit)?,
    onSceneSearch: ((EmbyItem) -> Unit)?,
    onPerson: ((com.example.sunflix.data.Person) -> Unit)?,
    onQuiz: ((EmbyItem) -> Unit)?,
    onImages: ((EmbyItem, String) -> Unit)? = null,
) {
    val context = LocalContext.current
    Column(Modifier.verticalScroll(rememberScrollState())) {
        // Hintergrundbild mit Verlauf
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
            item.backdropImage?.let { (type, imageId, tag) ->
                AsyncImage(
                    model = client.imageUrl(imageId, tag, type, 720),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            // Stummer Trailer, falls vorhanden
            TrailerBackdrop(client, item, Modifier.fillMaxSize())
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(Color.Transparent, Night), startY = 200f)
                )
            )
        }

        Column(Modifier.padding(horizontal = 16.dp).widthIn(max = 900.dp)) {
            Text(item.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val meta = listOfNotNull(
                    item.subtitle,
                    item.runtimeMinutes?.let { "$it Min." }
                ).joinToString(" · ")
                if (meta.isNotEmpty()) Text(meta, color = MaterialTheme.colorScheme.onSurfaceVariant)
                item.discLabel?.let { DiscBadge(it) }
            }
            Spacer(Modifier.height(16.dp))

            val canResume = item.resumeMs > 60_000 && !item.isIso
            Button(
                onClick = { Playback.play(context, client, item, if (canResume) item.resumeMs else 0L) },
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) {
                Text(
                    when {
                        item.isIso -> "▶  Disc mit Menü abspielen"
                        canResume -> "▶  Fortsetzen ab ${com.example.sunflix.data.Subtitles.formatTime(item.resumeMs)}"
                        else -> "▶  Abspielen"
                    },
                    fontWeight = FontWeight.Bold
                )
            }
            if (canResume) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { Playback.play(context, client, item, 0L) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("↺ Von vorne") }
            }
            if (item.played) {
                Text("✓ Gesehen", color = SunYellow, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 6.dp))
            }
            // Technik-Info: Format und ob direkt abgespielt werden kann
            if ((item.type == "Movie" || item.type == "Episode") && !item.isIso && !item.isDiscFolder) {
                val src by rememberLoad(item.id) { client.mediaSource(item.id) }
                src.valueOrNull?.let { s ->
                    val verdict = com.example.sunflix.data.CodecSupport.check(context, s)
                    val res = s.height?.let { h -> when { h >= 2000 -> "4K"; h >= 1000 -> "1080p"; h >= 700 -> "720p"; else -> "${h}p" } }
                    val audio = listOfNotNull(com.example.sunflix.ui.prettyCodec(s.audioCodec).takeIf { s.audioCodec != null },
                        s.audioChannels?.let { c -> when (c) { 8 -> "7.1"; 6 -> "5.1"; 2 -> "Stereo"; else -> "${c} Kan." } }).joinToString(" ")
                    val line = listOfNotNull(
                        res, com.example.sunflix.ui.prettyCodec(s.videoCodec).takeIf { s.videoCodec != null },
                        s.bitDepth?.takeIf { it > 8 }?.let { "$it-Bit" },
                        when { s.isDolbyVision -> "Dolby Vision"; s.isHdr -> "HDR"; else -> null },
                        audio.ifBlank { null },
                        s.bitrate?.let { "%.0f Mbit/s".format(java.util.Locale.GERMANY, it / 1e6) },
                    ).joinToString(" · ")
                    Text(
                        (if (verdict.direct) "▶ Direkt" else "⚙ VLC-Engine (${verdict.reason})") + if (line.isNotBlank()) "  ·  $line" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (verdict.direct) MaterialTheme.colorScheme.onSurfaceVariant else SunYellow,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                    verdict.note?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }

            // VLC nur noch versteckt im „⋯“-Menü (unter Windows ist der Player ohnehin VLC)
            if (!item.isIso && !com.example.sunflix.data.Platform.isDesktop) {
                var more by remember { mutableStateOf(false) }
                Box(Modifier.fillMaxWidth().padding(top = 2.dp), contentAlignment = Alignment.CenterEnd) {
                    androidx.compose.material3.TextButton(onClick = { more = true }) {
                        Text("⋯ Weitere", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    androidx.compose.material3.DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text("▶ Mit VLC-Engine abspielen") },
                            onClick = { more = false; Playback.playWithVlc(context, client, item) }
                        )
                    }
                }
            }

            DownloadSection(client, item)

            // KI-Kapitel
            if ((item.type == "Movie" || item.type == "Episode") && !item.isIso && !item.isDiscFolder) {
                var chaptersOpen by remember { mutableStateOf(false) }
                OutlinedButton(onClick = { chaptersOpen = true }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Text("📑 Kapitel")
                }
                if (chaptersOpen) ChaptersDialog(client, item, onPlayFrom = { ms ->
                    chaptersOpen = false
                    Playback.play(context, client, item, ms)
                }, onDismiss = { chaptersOpen = false })
            }

            // Verwaltung (Administrator)
            var editing by remember { mutableStateOf(false) }
            if (com.example.sunflix.data.AdminState.isAdmin) Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { editing = true }) { Text("✏️ Bearbeiten") }
                if (onImages != null) {
                    TextButton(onClick = { onImages(item, "Primary") }) { Text("🖼 Cover") }
                    TextButton(onClick = { onImages(item, "Backdrop") }) { Text("🖼 Hintergrund") }
                }
            }
            if (editing) EditMetadataDialog(client, item.id) { saved ->
                editing = false
                if (saved) android.widget.Toast.makeText(context, "✓ Gespeichert", android.widget.Toast.LENGTH_SHORT).show()
            }

            if (!item.isIso && !item.isDiscFolder) SubtitleTranslateRow(client, item)

            if (onSceneSearch != null && (item.type == "Movie" || item.type == "Episode" || item.type == "Video")) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { onSceneSearch(item) }, modifier = Modifier.fillMaxWidth()) {
                    Text("🎬 Szene finden")
                }
            }
            if (onQuiz != null && (item.type == "Movie" || item.type == "Episode") && !item.isIso && !item.isDiscFolder) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { onQuiz(item) }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (item.played) "❓ Quiz zum Film – teste dich!" else "❓ Film-Quiz")
                }
            }
            if (onSimilar != null) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { onSimilar(item) }, modifier = Modifier.fillMaxWidth()) {
                    Text("✨ Ähnliches finden")
                }
            }

            discHint(item)?.let {
                Spacer(Modifier.height(12.dp))
                Text(
                    it,
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(NightSurface)
                        .padding(12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = SunYellow
                )
            }

            item.overview?.let {
                Spacer(Modifier.height(16.dp))
                Text(it, style = MaterialTheme.typography.bodyMedium)
            }

            // Besetzung – antippen zeigt, woher man die Person kennt
            val cast = item.people.filter { it.type == "Actor" || it.type == "GuestStar" }
            if (cast.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                Text("Besetzung", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                androidx.compose.foundation.lazy.LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(cast.size) { i ->
                        val p = cast[i]
                        PersonChip(client, p) { onPerson?.invoke(p) }
                    }
                }
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

private fun discHint(item: EmbyItem): String? = when {
    item.isIso && item.isBluRay ->
        "Blu-ray-ISO: Einfache Menüs werden angezeigt. Java-Menüs (BD-J, bei vielen Kauf-Blu-rays) gehen noch nicht – dann startet direkt der Hauptfilm."
    item.isIso ->
        "DVD-Menü: Tippe aufs Bild für die Steuerung und wähle mit den Pfeiltasten und OK. Auf dem TV geht das mit der Fernbedienung."
    item.isDiscFolder ->
        "Menüs gibt es nur bei ISO-Dateien. Bei diesem Ordner wird der Hauptfilm abgespielt."
    else -> null
}

/** Untertitel-Bereich: zeigt immer, was es gibt – und bietet die KI-Übersetzung an, wo sie sinnvoll ist. */
@Composable
private fun SubtitleTranslateRow(client: EmbyClient, item: EmbyItem) {
    val context = LocalContext.current
    val tr = com.example.sunflix.data.SubtitleTranslator
    val overview by rememberLoad(item.id) { client.subtitleOverview(item.id) }

    val running = tr.progress[item.id]
    val ready = tr.finished[item.id] == true || tr.exists(context, item.id)

    Spacer(Modifier.height(10.dp))
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(NightSurface)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        var open by remember(item.id) { mutableStateOf(false) }
        // Kopfzeile: kurz zusammengefasst, Antippen klappt die Details auf
        Row(Modifier.fillMaxWidth().clickable { open = !open }, verticalAlignment = Alignment.CenterVertically) {
            Text("💬 Untertitel", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.width(8.dp))
            val short = when (val o = overview) {
                is Load.Ok -> {
                    val (text, imageCount) = o.value
                    val langs = text.map { com.example.sunflix.data.Subtitles.languageName(it) }.distinct()
                    val total = text.size + imageCount
                    when {
                        ready -> "KI-Deutsch ✓"
                        total == 0 -> "keine"
                        else -> (langs.take(3).joinToString(", ") + if (langs.size > 3) " +${langs.size - 3}" else "")
                            .ifBlank { "$total Bild-Untertitel" }
                    }
                }
                is Load.Loading -> "…"
                else -> ""
            }
            Text(short, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (running != null) Text("${(running * 100).toInt()} %", style = MaterialTheme.typography.labelSmall, color = SunYellow)
            Text(if (open) " ▲" else " ▼", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (open || running != null) when (val o = overview) {
            is Load.Loading -> Text("Prüfe …", style = MaterialTheme.typography.bodySmall)
            is Load.Err -> Text("Konnte Untertitel nicht prüfen: ${o.message}", color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall)
            is Load.Ok -> {
                val (text, imageCount) = o.value
                val german = text.filter { com.example.sunflix.data.Subtitles.isGerman(it) }
                val foreign = text.filterNot { com.example.sunflix.data.Subtitles.isGerman(it) }
                val summary = buildList {
                    if (text.isNotEmpty()) add("Text (${text.size}): " + text.joinToString(", ") { it.title })
                    if (imageCount > 0) add("Bild-Untertitel: $imageCount (nicht übersetzbar)")
                }
                Text(
                    if (summary.isEmpty()) "Keine Untertitel vorhanden." else summary.joinToString("\n"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                when {
                    ready -> Text("✓ Deutsche KI-Untertitel sind bereit und werden automatisch eingeblendet",
                        color = SunYellow, style = MaterialTheme.typography.bodySmall)
                    running != null -> Column {
                        Text("🌍 Übersetze … ${(running * 100).toInt()} %", style = MaterialTheme.typography.bodySmall)
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { running },
                            color = SunYellow,
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                        )
                    }
                    foreign.isNotEmpty() -> {
                        if (german.isNotEmpty()) Text(
                            "Deutsche Untertitel gibt es schon – du kannst trotzdem neu übersetzen lassen.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        OutlinedButton(onClick = { tr.start(context, client, item) }, modifier = Modifier.fillMaxWidth()) {
                            Text("🌍 Deutsche Untertitel per KI erstellen")
                        }
                    }
                    german.isNotEmpty() -> Text("✓ Deutsche Untertitel vorhanden", style = MaterialTheme.typography.bodySmall)
                    else -> Text(
                        "Für die KI-Übersetzung braucht der Film fremdsprachige Text-Untertitel (z. B. eine .srt-Datei " +
                            "neben dem Film oder über Emby heruntergeladen).",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                tr.errors[item.id]?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

/** Rundes Personenfoto mit Name und Rolle. */
@Composable
fun PersonChip(client: EmbyClient, person: com.example.sunflix.data.Person, onClick: () -> Unit) {
    Column(
        Modifier.width(84.dp).tvFocus().clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.size(72.dp).clip(androidx.compose.foundation.shape.CircleShape).background(NightSurface),
            contentAlignment = Alignment.Center
        ) {
            Text(person.name.take(1), style = MaterialTheme.typography.titleLarge)
            if (person.imageTag != null) AsyncImage(
                model = client.imageUrl(person.id, person.imageTag, maxHeight = 200),
                contentDescription = person.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(person.name, style = MaterialTheme.typography.labelMedium, maxLines = 2,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        person.role?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
}
