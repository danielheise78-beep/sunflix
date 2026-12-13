package com.example.sunflix.ui

import androidx.compose.foundation.border

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.example.sunflix.data.SeerrClient
import com.example.sunflix.data.SeerrMedia
import com.example.sunflix.data.SeerrSeason
import com.example.sunflix.ui.theme.Night
import com.example.sunflix.ui.theme.NightSurfaceHigh
import com.example.sunflix.ui.theme.SunYellow
import kotlinx.coroutines.launch

/** Kachel für einen Seerr-Titel (TMDB-Poster) mit Status-Plakette. */
@Composable
fun SeerrCard(media: SeerrMedia, width: androidx.compose.ui.unit.Dp? = 120.dp, highlight: Boolean = false, onClick: () -> Unit) {
    val sized = if (width != null) Modifier.width(width) else Modifier.fillMaxWidth()
    Column(sized.tvFocus().clickable(onClick = onClick)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp)).background(NightSurfaceHigh)
                .then(if (highlight) Modifier.border(2.dp, SeerrPurple, RoundedCornerShape(10.dp)) else Modifier)
        ) {
            Text(media.title, Modifier.align(Alignment.Center).padding(8.dp), textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodySmall)
            media.posterUrl?.let {
                AsyncImage(model = it, contentDescription = media.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            if (highlight) {
                // Eindeutig als Seerr-Treffer markiert: Kennung oben rechts, Band unten
                Text(
                    "SEERR",
                    Modifier.align(Alignment.TopEnd).padding(6.dp).clip(RoundedCornerShape(6.dp))
                        .background(SeerrPurple).padding(horizontal = 5.dp, vertical = 1.dp),
                    color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Black
                )
                Text(
                    when {
                        media.available -> "✓ Vorhanden"
                        media.partially -> "◐ Teilweise da"
                        media.requested -> "⏳ Angefragt"
                        else -> "＋ Anfragen"
                    },
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(if (media.requested || media.available || media.partially) Color(0xE0000000) else SeerrPurple.copy(alpha = 0.92f))
                        .padding(vertical = 4.dp),
                    color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center
                )
            }
            if (!highlight) media.statusLabel?.let { label ->
                Text(
                    label,
                    Modifier.align(Alignment.TopStart).padding(6.dp).clip(RoundedCornerShape(6.dp))
                        .background(if (media.available) SunYellow else Color(0xCC000000))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    color = if (media.available) Night else Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold
                )
            }
        }
        Text(media.title, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp))
        Text(
            listOfNotNull(media.year?.toString(), if (media.type == "tv") "Serie" else "Film").joinToString(" · "),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun SeerrRow(title: String, items: List<SeerrMedia>, highlight: Boolean = false, subtitle: String? = null, onClick: (SeerrMedia) -> Unit) {
    if (items.isEmpty()) return
    val tv = isTvDevice()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val pin = remember(density) { pinnedBringIntoView(with(density) { 24.dp.toPx() }) }
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides
            (if (tv) pin else androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current)
    ) {
        if (!highlight) {
            SectionTitle(title)
            LazyRow(
                modifier = if (tv) Modifier.focusRestorer() else Modifier,
                contentPadding = PaddingValues(horizontal = if (tv) 28.dp else 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(if (tv) 16.dp else 12.dp)
            ) {
                items(items, key = { it.type + it.tmdbId }) { m -> SeerrCard(m) { onClick(m) } }
            }
            return@CompositionLocalProvider
        }
        // Hervorgehobener Seerr-Bereich (z. B. in der Suche): eigener Kasten in Seerr-Lila
        Column(
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .background(SeerrPurple.copy(alpha = 0.14f)).border(1.dp, SeerrPurple.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
                .padding(vertical = 10.dp)
        ) {
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "SEERR", Modifier.clip(RoundedCornerShape(6.dp)).background(SeerrPurple).padding(horizontal = 6.dp, vertical = 2.dp),
                    color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Black
                )
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                    subtitle?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            Spacer(Modifier.height(8.dp))
            LazyRow(
                modifier = if (tv) Modifier.focusRestorer() else Modifier,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(items, key = { it.type + it.tmdbId }) { m -> SeerrCard(m, highlight = true) { onClick(m) } }
            }
        }
    }
}

/** Erkennungsfarbe für alles, was von Seerr kommt */
val SeerrPurple = Color(0xFF7C5CFF)

/**
 * Details zu einem Seerr-Titel: Beschreibung, bei Serien Staffelwahl, „Anfragen“ –
 * oder „In Sunflix ansehen“, wenn er schon vorhanden ist.
 */
@Composable
fun SeerrDetailDialog(
    seerr: SeerrClient,
    media: SeerrMedia,
    onOpenInLibrary: ((String) -> Unit)?,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val details by rememberLoad(media.type, media.tmdbId) { seerr.details(media.type, media.tmdbId) }
    val chosen = remember(media.type, media.tmdbId) { mutableStateListOf<Int>() }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val m = details.valueOrNull?.first ?: media
    val seasons: List<SeerrSeason> = details.valueOrNull?.second ?: emptyList()
    val requestableSeasons = remember(seasons) { seasons.filter { (it.status ?: 1) !in 2..5 } }
    val canRequest = (!m.available && !m.requested) || (m.type == "tv" && requestableSeasons.isNotEmpty())
    val waitingForSeasons = m.type == "tv" && details is Load.Loading

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${m.title}${m.year?.let { " ($it)" } ?: ""}") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                m.backdropUrl?.let {
                    AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)))
                    Spacer(Modifier.height(8.dp))
                }
                m.statusLabel?.let { Text(it, color = SunYellow, fontWeight = FontWeight.Bold) }
                m.overview?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                if (waitingForSeasons) {
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = SunYellow)
                        Spacer(Modifier.width(8.dp))
                        Text("Lade Staffeln …", style = MaterialTheme.typography.bodySmall)
                    }
                } else if (m.type == "tv" && seasons.isNotEmpty() && (!m.available || requestableSeasons.isNotEmpty())) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        if (requestableSeasons.isEmpty()) "Alle Staffeln bereits vorhanden/angefragt"
                        else if (requestableSeasons.size < seasons.size) "Fehlende Staffeln wählen (keine Auswahl = alle fehlenden):"
                        else "Staffeln wählen (keine Auswahl = alle):",
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(4.dp))
                    seasons.forEach { s ->
                        val st = s.status ?: 1
                        val locked = st in 2..5
                        val suffix = when (st) {
                            5 -> " ✓"
                            4 -> " ◐"
                            3 -> " ⏳ Lädt"
                            2 -> " ⏳ Angefragt"
                            else -> ""
                        }
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .tvFocus(RoundedCornerShape(8.dp))
                                .clickable(enabled = !locked) {
                                    if (s.number in chosen) chosen.remove(s.number) else chosen.add(s.number)
                                }
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = locked || s.number in chosen,
                                enabled = !locked,
                                onCheckedChange = null
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("${s.name} (${s.episodes} Folgen)$suffix", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (busy) CircularProgressIndicator(Modifier.size(22.dp).padding(top = 6.dp), strokeWidth = 2.dp)
                message?.let { Text(it, color = SunYellow, modifier = Modifier.padding(top = 8.dp)) }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if ((m.available || m.partially) && m.serverItemId != null && onOpenInLibrary != null) {
                    TextButton(
                        onClick = { onOpenInLibrary(m.serverItemId); onDismiss() },
                        modifier = Modifier.tvFocus(RoundedCornerShape(10.dp))
                    ) { Text("▶ In Sunflix ansehen") }
                }
                if (canRequest && !waitingForSeasons) {
                    TextButton(
                        enabled = !busy && message == null,
                        onClick = {
                            busy = true
                            scope.launch {
                                val reqSeasons = when {
                                    m.type != "tv" -> emptyList()
                                    chosen.isNotEmpty() -> chosen.sorted()
                                    requestableSeasons.size < seasons.size -> requestableSeasons.map { it.number }
                                    else -> emptyList()
                                }
                                message = try {
                                    seerr.request(m, reqSeasons)
                                    if (reqSeasons.isEmpty()) "✓ Angefragt!"
                                    else "✓ Staffel ${reqSeasons.joinToString(", ")} angefragt!"
                                } catch (e: Exception) { e.message ?: "Fehler" }
                                busy = false
                            }
                        },
                        modifier = Modifier.tvFocus(RoundedCornerShape(10.dp))
                    ) {
                        val label = if (m.type == "tv" && chosen.isNotEmpty()) "${chosen.size} Staffel(n) anfragen" else "Anfragen"
                        Text(label)
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.tvFocus(RoundedCornerShape(10.dp))) { Text("Schließen") }
        }
    )
}
