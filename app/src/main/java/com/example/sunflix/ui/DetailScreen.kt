package com.example.sunflix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.TextButton
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.example.sunflix.data.AudioTrackInfo
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.data.MediaSourceInfo
import com.example.sunflix.data.Settings
import com.example.sunflix.data.versionDetail
import com.example.sunflix.data.versionLabel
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
    onImages: ((EmbyItem, String) -> Unit)? = null,
) {
    val refresh = rememberResumeCounter()
    val state by rememberLoad(itemId, refresh) { client.itemWithPeople(itemId) }
    Box(Modifier.fillMaxSize()) {
        LoadView(state) { item ->
            val tint = rememberCoverColor(item.coverImage?.let { (id, tag) -> client.imageUrl(id, tag, maxHeight = 200) })
            CoverTinted(tint) {
                DetailContent(client, item, onSimilar, onSceneSearch, onPerson, onImages, onDeleted = onBack)
            }
        }
        BackOverlay(onBack)
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun DetailContent(
    client: EmbyClient,
    base: EmbyItem,
    onSimilar: ((EmbyItem) -> Unit)?,
    onSceneSearch: ((EmbyItem) -> Unit)?,
    onPerson: ((com.example.sunflix.data.Person) -> Unit)?,
    onImages: ((EmbyItem, String) -> Unit)? = null,
    onDeleted: () -> Unit = {},
) {
    val context = LocalContext.current
    val wide = isWideLayout()
    val tv = isTvDevice()
    val versionRevision = com.example.sunflix.data.VersionChoice.revision
    val hasSource = base.type == "Movie" || base.type == "Episode"
    val versions by rememberLoad(base.id, hasSource) { if (hasSource) client.mediaSources(base.id) else emptyList() }
    val chosen = remember(versions, versionRevision) {
        versions.valueOrNull?.let { l -> l.firstOrNull { it.id == com.example.sunflix.data.VersionChoice[base.id] } ?: l.firstOrNull() }
    }
    // Eine andere Version kann z. B. eine Disc sein
    val item = remember(base, chosen) { base.withVersion(chosen) }
    val isVideo = hasSource && !item.isIso && !item.isDiscFolder
    val settings = remember(context) { Settings(context) }
    val src: Load<MediaSourceInfo?> = when (val v = versions) {
        is Load.Ok -> Load.Ok(chosen.takeIf { isVideo })
        is Load.Err -> Load.Err(v.message)
        else -> Load.Loading
    }
    var audioPref by remember(item.id, item.seriesId) { mutableStateOf(settings.audioPrefFor(item.id, item.seriesId)) }
    var chaptersOpen by remember { mutableStateOf(false) }
    var mapOpen by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var more by androidx.compose.runtime.saveable.rememberSaveable(item.id) { mutableStateOf(false) }
    Column(Modifier.verticalScroll(rememberReturnScrollState())) {
        DetailHero(client, item) {
            if (item.type == "Episode" && item.seriesName != null) Text(item.seriesName!!, style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            HeroTitle(client, item)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val meta = listOfNotNull(
                    if (item.type == "Episode") item.parentIndexNumber?.let { sn -> item.indexNumber?.let { "S$sn E$it" } } else item.subtitle,
                    item.officialRating,
                    item.runtimeMinutes?.let { "$it Min." },
                    item.communityRating?.let { "★ %.1f".format(java.util.Locale.GERMANY, it) },
                ).joinToString("  ·  ")
                if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                item.discLabel?.let { DiscBadge(it) }
                if (item.played) Text("✓ Gesehen", color = SunYellow, style = MaterialTheme.typography.labelMedium)
            }
            if (item.genres.isNotEmpty()) Text(item.genres.take(4).joinToString(" · "), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Spacer(Modifier.height(12.dp))

            val canResume = item.canResume
            val playFocus = remember { androidx.compose.ui.focus.FocusRequester() }
            TvInitialFocus(playFocus, item.id)
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PillButton(
                    when {
                        item.isIso -> "▶  Disc mit Menü"
                        canResume -> "▶  Fortsetzen ${com.example.sunflix.data.Subtitles.formatTime(item.resumeMs)}"
                        else -> "▶  Abspielen"
                    },
                    onClick = { Playback.play(context, client, item, item.startMs) },
                    primary = true,
                    focusRequester = playFocus
                )
                if (canResume) PillButton("↺ Von vorne", { Playback.play(context, client, item, 0L) })
                if (item.type == "Movie") TrailerButton(client, item)
                MoreButton(more) { more = !more }
            }
            MorePanel(more) {
                if (!item.isFolder || item.isDiscFolder) WatchedButton(client, base)
                DownloadSection(client, item)
                if (isVideo) PillButton("📑 Kapitel", { chaptersOpen = true })
                if (onSceneSearch != null && (item.type == "Movie" || item.type == "Episode" || item.type == "Video"))
                    PillButton("🎬 Szene", { onSceneSearch(item) })
                if (isVideo) PillButton("🌍 Schauplätze", { mapOpen = true })
                if (onSimilar != null) PillButton("✨ Ähnliches", { onSimilar(item) })
                // Unter Windows ist der Player ohnehin VLC
                if (!item.isIso && !com.example.sunflix.data.Platform.isDesktop)
                    PillButton("▶ Mit VLC abspielen", { Playback.playWithVlc(context, client, item) })
                if (com.example.sunflix.data.AdminState.isAdmin) {
                    PillButton("✏️ Bearbeiten", { editing = true })
                    if (onImages != null) {
                        PillButton("🖼 Cover", { onImages(item, "Primary") })
                        PillButton("🖼 Hintergrund", { onImages(item, "Backdrop") })
                    }
                }
                DeleteButton(client, item, onDeleted = onDeleted)
            }
            if (mapOpen) FilmMapDialog(client, item.id, item.seriesName ?: item.name) { mapOpen = false }
            if (chaptersOpen) ChaptersDialog(client, item, onPlayFrom = { ms ->
                chaptersOpen = false
                Playback.play(context, client, item, ms)
            }, onDismiss = { chaptersOpen = false })

            // Technik-Info: Format und ob direkt abgespielt werden kann (berücksichtigt gewählte Tonspur)
            if (isVideo) {
                src.valueOrNull?.let { s ->
                    val track = s.resolveTrack(audioPref, settings.audioLanguage)
                    val eff = track?.let { s.withTrack(it) } ?: s
                    val verdict = com.example.sunflix.data.CodecSupport.check(context, eff)
                    val res = eff.resolutionLabel
                    val audio = listOfNotNull(com.example.sunflix.ui.prettyCodec(eff.audioCodec).takeIf { eff.audioCodec != null },
                        eff.audioChannels?.let { c -> when (c) { 8 -> "7.1"; 6 -> "5.1"; 2 -> "Stereo"; else -> "${c} Kan." } }).joinToString(" ")
                    val line = listOfNotNull(
                        res, com.example.sunflix.ui.prettyCodec(eff.videoCodec).takeIf { eff.videoCodec != null },
                        eff.bitDepth?.takeIf { it > 8 }?.let { "$it-Bit" },
                        eff.rangeLabel,
                        audio.ifBlank { null },
                        eff.bitrate?.let { "%.0f Mbit/s".format(java.util.Locale.GERMANY, it / 1e6) },
                    ).joinToString(" · ")
                    Text(
                        (if (verdict.direct) "Direkt" else "VLC-Engine (${verdict.reason})") + if (line.isNotBlank()) "  ·  $line" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (verdict.direct) MaterialTheme.colorScheme.onSurfaceVariant else SunYellow,
                        modifier = Modifier.padding(top = 10.dp)
                    )
                    verdict.note?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }

            item.overview?.let {
                var expanded by remember { mutableStateOf(false) }
                Text(
                    it,
                    Modifier.padding(top = 10.dp).clip(RoundedCornerShape(8.dp)).tvFocus(RoundedCornerShape(8.dp))
                        .clickable { expanded = !expanded }.padding(4.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = if (expanded) Int.MAX_VALUE else 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Column(Modifier.padding(horizontal = if (wide) 40.dp else 16.dp).widthIn(max = if (tv) 920.dp else 720.dp)) {
            VersionSelector(item, versions.valueOrNull.orEmpty(), chosen)
            if (!item.isIso && !item.isDiscFolder) {
                AudioTrackSelector(
                    sourceState = src,
                    selected = audioPref,
                    onSelect = { track ->
                        settings.setAudioPref(item.id, track, forSeries = false)
                        audioPref = settings.audioPrefFor(item.id, item.seriesId)
                    }
                )
            }
            if (editing) EditMetadataDialog(client, item.id) { saved ->
                editing = false
                if (saved) android.widget.Toast.makeText(context, "✓ Gespeichert", android.widget.Toast.LENGTH_SHORT).show()
            }

            if (!item.isIso && !item.isDiscFolder) SubtitleTranslateRow(client, item)

            discHint(item)?.let {
                Spacer(Modifier.height(12.dp))
                Text(
                    it,
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(NightSurface)
                        .tvFocus(RoundedCornerShape(8.dp))
                        .focusable()
                        .padding(12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = SunYellow
                )
            }
        }

        // Besetzung – antippen zeigt, woher man die Person kennt
        val cast = remember(item.people) { item.people.filter { it.type == "Actor" || it.type == "GuestStar" }.distinctBy { it.id } }
        if (cast.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            Text("Besetzung", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(horizontal = if (wide) 40.dp else 16.dp))
            Spacer(Modifier.height(8.dp))
            LazyRow(
                modifier = if (tv) Modifier.focusRestorer() else Modifier,
                contentPadding = PaddingValues(horizontal = if (wide) 40.dp else 16.dp),
                horizontalArrangement = Arrangement.spacedBy(if (tv) 16.dp else 12.dp)
            ) {
                items(cast, key = { it.id }) { p ->
                    PersonChip(client, p) { onPerson?.invoke(p) }
                }
            }
        }
        Spacer(Modifier.height(32.dp))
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

/** Kopfzeile der Karten „Ton“ und „Untertitel“: Symbol, Überschrift, aktueller Stand, Pfeil. */
@Composable
private fun MediaCardHeader(glyph: Glyph, title: String, value: String, open: Boolean?, extra: String? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).tvFocus(shape, grow = 1f)
            .then(if (open != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GlyphIcon(glyph, MaterialTheme.colorScheme.onSurfaceVariant, 22.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (extra != null) Text(extra, Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.labelMedium, color = SunYellow)
        if (open != null) GlyphIcon(if (open) Glyph.Up else Glyph.Down, MaterialTheme.colorScheme.onSurfaceVariant, 20.dp)
    }
}

@Composable
private fun Modifier.mediaCard(): Modifier = fillMaxWidth().clip(RoundedCornerShape(14.dp))
    .background(NightSurface.copy(alpha = 0.72f)).border(1.dp, Color.White.copy(alpha = 0.09f), RoundedCornerShape(14.dp)).padding(4.dp)

/** Tonspur-Auswahl unter Film, Folge oder Serie: zeigt die laufende Spur, Antippen/OK klappt die Liste auf. */
@Composable
fun AudioTrackSelector(
    sourceState: Load<MediaSourceInfo?>,
    selected: Settings.AudioTrackPref?,
    onSelect: (AudioTrackInfo?) -> Unit,
    modifier: Modifier = Modifier,
    title: String = "Tonspur",
) {
    val context = LocalContext.current
    val lang = remember(context) { Settings(context).audioLanguage }
    val source = sourceState.valueOrNull
    val tracks = source?.tracksFor(lang).orEmpty()
    // Diese Spur läuft wirklich: eigene Auswahl, sonst Deutsch (bzw. die Sprache aus den Einstellungen)
    val active = source?.resolveTrack(selected, lang) ?: tracks.firstOrNull { it.isDefault } ?: tracks.firstOrNull()
    val value = when {
        active != null -> listOf(active.nameLabel, audioFormatLabel(active)).filter { it.isNotBlank() }.joinToString("  ·  ")
        sourceState is Load.Loading -> "Wird geladen …"
        selected != null -> selected.label
        else -> "Automatisch"
    }
    // Bei nur einer Spur gibt es nichts auszuwählen
    val choice = tracks.size > 1 || selected != null
    var open by remember { mutableStateOf(false) }
    Column(modifier.padding(top = 12.dp).mediaCard()) {
        MediaCardHeader(Glyph.Audio, if (tracks.size > 1) "$title  ·  ${tracks.size} verfügbar" else title, value, if (choice) open else null) { open = !open }
        if (open && choice) {
            val auto = when (lang) { "orig" -> "Originalton der Datei"; "en" -> "Englisch, wenn vorhanden"; else -> "Deutsch, wenn vorhanden" }
            TrackRow("Automatisch", auto, selected == null) { onSelect(null); open = false }
            tracks.forEach { t ->
                TrackRow(t.nameLabel, audioFormatLabel(t), selected != null && t.streamIndex == active?.streamIndex) { onSelect(t); open = false }
            }
        }
    }
}

/** Auswahl zwischen mehreren Dateien desselben Titels (4K, 1080p, Director's Cut …). */
@Composable
private fun VersionSelector(item: EmbyItem, versions: List<MediaSourceInfo>, chosen: MediaSourceInfo?) {
    if (versions.size < 2 || chosen == null) return
    val context = LocalContext.current
    var open by remember(item.id) { mutableStateOf(false) }
    // Heruntergeladen: Dann läuft immer die lokale Datei
    val offline = remember(item.id, open) { com.example.sunflix.data.Downloads.completedFile(context, item.id) != null }
    Column(Modifier.padding(top = 12.dp).mediaCard()) {
        val value = if (offline) "Heruntergeladene Datei"
        else listOf(chosen.versionLabel(item.name), chosen.versionDetail).filter { it.isNotBlank() }.joinToString("  ·  ")
        MediaCardHeader(Glyph.Film, "Version  ·  ${versions.size} verfügbar", value, if (offline) null else open) { open = !open }
        if (open && !offline) versions.forEach { v ->
            TrackRow(v.versionLabel(item.name), v.versionDetail, v.id == chosen.id) {
                com.example.sunflix.data.VersionChoice.set(item.id, v.id.takeIf { v.alternate })
                open = false
            }
        }
    }
}

@Composable
private fun TrackRow(label: String, detail: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 1.dp).clip(shape)
            .background(if (selected) Color.White.copy(alpha = 0.09f) else Color.Transparent)
            .tvFocus(shape, grow = 1f).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(36.dp)) { if (selected) GlyphIcon(Glyph.Check, SunYellow, 19.dp) }
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
        if (detail.isNotBlank()) Text(detail, Modifier.padding(start = 10.dp), style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

/** Untertitel-Bereich: zeigt immer, was es gibt – und bietet die KI-Übersetzung an, wo sie sinnvoll ist. */
@Composable
private fun SubtitleTranslateRow(client: EmbyClient, item: EmbyItem) {
    val context = LocalContext.current
    val tr = com.example.sunflix.data.SubtitleTranslator
    val overview by rememberLoad(item.id, com.example.sunflix.data.VersionChoice.revision) { client.subtitleOverview(item.id) }

    val running = tr.progress[item.id]
    val ready = tr.finished[item.id] == true || tr.exists(context, item.id)

    Spacer(Modifier.height(10.dp))
    Column(Modifier.mediaCard()) {
        var open by remember(item.id) { mutableStateOf(false) }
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
        MediaCardHeader(Glyph.Subtitles, "Untertitel", short.ifBlank { "–" }, open, running?.let { "${(it * 100).toInt()} %" }) { open = !open }
        if (open || running != null) Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp)) { when (val o = overview) {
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
        } }
    }
}

/** Rundes Personenfoto mit Name und Rolle. */
@Composable
fun PersonChip(client: EmbyClient, person: com.example.sunflix.data.Person, onClick: () -> Unit) {
    val back = rememberReturnFocus("person", person.id)
    Column(
        Modifier.width(84.dp).tvFocus().then(back.modifier).clickable { back.mark(); onClick() },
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
