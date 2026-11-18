package com.example.sunflix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.example.sunflix.data.Person
import com.example.sunflix.player.Playback
import com.example.sunflix.ui.theme.Night
import com.example.sunflix.ui.theme.SunYellow
import kotlinx.coroutines.launch

/**
 * Serien-Übersicht wie in Emby: großes Hintergrundbild, Infos, „Weiterschauen“,
 * Staffel-Reiter und die Folgen der gewählten Staffel.
 */
@Composable
fun SeriesScreen(
    client: EmbyClient,
    seriesId: String,
    initialSeason: Int? = null,
    onBack: () -> Unit,
    onEpisode: (EmbyItem) -> Unit,
    onPerson: (Person) -> Unit,
) {
    val resume = rememberResumeCounter()
    val series by rememberLoad(seriesId) { client.itemWithPeople(seriesId) }
    val episodes by rememberLoad(seriesId, resume) { client.episodes(seriesId) }
    val nextUp by rememberLoad(seriesId, resume) { client.nextUp(seriesId) }

    Box(Modifier.fillMaxSize()) {
        LoadView(series) { s ->
            val all = episodes.valueOrNull.orEmpty()
            // Staffeln aus den Folgen (Specials = Staffel 0 ans Ende)
            val seasons = remember(all) {
                all.mapNotNull { it.parentIndexNumber }.distinct().sortedBy { if (it == 0) Int.MAX_VALUE else it }
            }
            var season by rememberSaveable(seriesId) { mutableStateOf(initialSeason) }
            val next = nextUp.valueOrNull
            LaunchedEffect(seasons, next) {
                if (season == null && seasons.isNotEmpty()) season = next?.parentIndexNumber?.takeIf { it in seasons } ?: seasons.first()
            }
            val list = all.filter { it.parentIndexNumber == season }
            val tint = rememberCoverColor(s.coverImage?.let { (id, tag) -> client.imageUrl(id, tag, maxHeight = 200) })

            CoverTinted(tint) {
                LazyColumn(Modifier.fillMaxSize(), state = rememberLazyListState()) {
                    item { Header(client, s, next, all) }
                    if (seasons.isNotEmpty()) item {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(seasons) { nr ->
                                val eps = all.filter { it.parentIndexNumber == nr }
                                val done = eps.isNotEmpty() && eps.all { it.played }
                                FilterChip(
                                    selected = nr == season,
                                    onClick = { season = nr },
                                    label = { Text((if (nr == 0) "Specials" else "Staffel $nr") + if (done) " ✓" else "") },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                    ),
                                    modifier = Modifier.tvFocus(RoundedCornerShape(8.dp))
                                )
                            }
                        }
                    }
                    if (episodes is Load.Loading) item { LoadView(episodes) {} }
                    if (list.isNotEmpty()) item {
                        val seen = list.count { it.played }
                        Text(
                            "${list.size} Folgen · $seen gesehen",
                            Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    items(list, key = { it.id }) { ep -> EpisodeRow(client, ep, highlight = ep.id == next?.id, onOpen = { onEpisode(ep) }) }
                    if (s.people.isNotEmpty()) item {
                        SectionTitle("Besetzung")
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(s.people.filter { it.type == "Actor" }.take(25), key = { it.id }) { p -> PersonChip(client, p) { onPerson(p) } }
                        }
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
        }
        TopBarOverlay(onBack)
    }
}

@Composable
private fun TopBarOverlay(onBack: () -> Unit) {
    Box(
        Modifier.statusBarsPadding().padding(10.dp).size(40.dp).clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.5f)).tvFocus(CircleShape).clickable(onClick = onBack),
        contentAlignment = Alignment.Center
    ) { Text("←", color = Color.White, style = MaterialTheme.typography.titleLarge) }
}

@Composable
private fun Header(client: EmbyClient, s: EmbyItem, next: EmbyItem?, all: List<EmbyItem>) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var fav by remember(s.id) { mutableStateOf(s.favorite) }
    var expanded by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
        s.backdropImage?.let { (type, imageId, tag) ->
            AsyncImage(client.imageUrl(imageId, tag, type, maxHeight = 1080), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        TrailerBackdrop(client, s, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Night), startY = 150f)))
        // Logo oder Titel unten links
        Box(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
            if (s.logoTag != null) AsyncImage(
                client.imageUrl(s.id, s.logoTag, "Logo", maxHeight = 200), s.name,
                Modifier.height(70.dp).widthIn(max = 280.dp), contentScale = ContentScale.Fit
            ) else Text(s.name, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black, color = Color.White)
        }
    }
    Column(Modifier.padding(horizontal = 16.dp)) {
        val seasonsCount = all.mapNotNull { it.parentIndexNumber }.filter { it > 0 }.distinct().size
        Text(
            listOfNotNull(
                s.year?.toString(), s.officialRating,
                seasonsCount.takeIf { it > 0 }?.let { "$it ${if (it == 1) "Staffel" else "Staffeln"}" },
                all.size.takeIf { it > 0 }?.let { "$it Folgen" },
                s.communityRating?.let { "★ %.1f".format(java.util.Locale.GERMANY, it) },
            ).joinToString("  ·  "),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (s.genres.isNotEmpty()) Text(s.genres.joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val target = next ?: all.firstOrNull()
            if (target != null) Button(
                onClick = { Playback.play(context, client, target, if (target.resumeMs > 60_000) target.resumeMs else 0L) },
                modifier = Modifier.tvFocus(RoundedCornerShape(24.dp))
            ) {
                val label = "S${target.parentIndexNumber ?: "?"} F${target.indexNumber ?: "?"}"
                Text(
                    when {
                        next == null -> "▶ Abspielen"
                        target.resumeMs > 60_000 -> "▶ $label fortsetzen"
                        else -> "▶ $label ansehen"
                    },
                    fontWeight = FontWeight.Bold
                )
            }
            OutlinedButton(
                onClick = { scope.launch { runCatching { client.setFavorite(s.id, !fav) }.onSuccess { fav = !fav } } },
                modifier = Modifier.tvFocus(RoundedCornerShape(24.dp))
            ) { Text(if (fav) "★" else "☆") }
        }
        next?.let {
            Text(
                "Als Nächstes: ${it.name}",
                Modifier.padding(top = 6.dp),
                style = MaterialTheme.typography.labelMedium,
                color = SunYellow,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        s.overview?.let {
            Text(
                it,
                Modifier.padding(top = 10.dp).clickable { expanded = !expanded },
                style = MaterialTheme.typography.bodyMedium,
                maxLines = if (expanded) Int.MAX_VALUE else 4,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun EpisodeRow(client: EmbyClient, ep: EmbyItem, highlight: Boolean, onOpen: () -> Unit) {
    val context = LocalContext.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (highlight) SunYellow.copy(alpha = 0.10f) else Color.Transparent)
            .tvFocus(RoundedCornerShape(12.dp))
            .clickable(onClick = onOpen)
            .padding(6.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(Modifier.width(150.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
            val img = ep.primaryTag?.let { client.imageUrl(ep.id, it, maxHeight = 300) }
                ?: ep.backdropImage?.let { (t, id, tag) -> client.imageUrl(id, tag, t, maxHeight = 300) }
            if (img != null) AsyncImage(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            // Direkt abspielen
            Box(
                Modifier.align(Alignment.Center).size(38.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f))
                    .clickable { Playback.play(context, client, ep, if (ep.resumeMs > 60_000) ep.resumeMs else 0L) },
                contentAlignment = Alignment.Center
            ) { Text("▶", color = Color.White) }
            if (ep.played) Box(
                Modifier.align(Alignment.TopEnd).padding(4.dp).size(20.dp).clip(CircleShape).background(SunYellow),
                contentAlignment = Alignment.Center
            ) { Text("✓", color = Color.Black, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold) }
            val total = ep.runTimeTicks?.div(10_000) ?: 0L
            if (!ep.played && ep.resumeMs > 0 && total > 0) Box(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.Black.copy(alpha = 0.6f))
            ) { Box(Modifier.fillMaxHeight().fillMaxWidth((ep.resumeMs.toFloat() / total).coerceIn(0f, 1f)).background(SunYellow)) }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "${ep.indexNumber?.let { "$it. " } ?: ""}${ep.name}",
                fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis
            )
            Text(
                listOfNotNull(ep.runtimeMinutes?.let { "$it Min." }, ep.premiereDate?.take(4)).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            ep.overview?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
