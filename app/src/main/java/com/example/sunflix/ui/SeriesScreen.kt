package com.example.sunflix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.ui.focus.focusRestorer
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
import com.example.sunflix.data.Settings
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
    // 🎵 Titelmusik der Serie, solange die Serienseite offen ist
    val themeCtx = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.LaunchedEffect(seriesId) {
        if (com.example.sunflix.data.Settings(themeCtx).themeMusic)
            client.themeSongUrl(seriesId)?.let { com.example.sunflix.data.Platform.playTheme(themeCtx, it) }
    }
    androidx.compose.runtime.DisposableEffect(seriesId) {
        onDispose { com.example.sunflix.data.Platform.playTheme(themeCtx, null) }
    }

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
            val list = remember(all, season) { all.filter { it.parentIndexNumber == season } }
            val completedSeasons = remember(all, seasons) {
                seasons.associateWith { nr ->
                    val eps = all.filter { it.parentIndexNumber == nr }
                    eps.isNotEmpty() && eps.all { it.played }
                }
            }
            val actors = remember(s.people) { s.people.filter { it.type == "Actor" }.distinctBy { it.id }.take(25) }
            val tint = rememberCoverColor(s.coverImage?.let { (id, tag) -> client.imageUrl(id, tag, maxHeight = 200) })
            val tv = isTvDevice()
            val wide = isWideLayout()

            CoverTinted(tint) {
                LazyColumn(Modifier.fillMaxSize(), state = rememberLazyListState()) {
                    item { Header(client, s, next, all, onDeleted = onBack) }
                    if (seasons.isNotEmpty()) item {
                        LazyRow(
                            modifier = if (tv) Modifier.focusRestorer() else Modifier,
                            contentPadding = PaddingValues(horizontal = if (wide) 40.dp else 16.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(if (tv) 10.dp else 8.dp)
                        ) {
                            items(seasons, key = { it }) { nr ->
                                val done = completedSeasons[nr] == true
                                PillButton(
                                    (if (nr == 0) "Specials" else "Staffel $nr") + if (done) " ✓" else "",
                                    onClick = { season = nr },
                                    primary = nr == season
                                )
                            }
                        }
                    }
                    if (episodes is Load.Loading) item { LoadView(episodes) {} }
                    if (list.isNotEmpty()) item {
                        val seen = remember(list) { list.count { it.played } }
                        Row(
                            Modifier.padding(horizontal = if (wide) 40.dp else 16.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Text(
                                "${list.size} Folgen · $seen gesehen",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            WatchedButton(client, s, list, if (season == 0) "Specials" else "Staffel $season")
                        }
                    }
                    items(list, key = { it.id }) { ep -> EpisodeRow(client, ep, highlight = ep.id == next?.id, onOpen = { onEpisode(ep) }) }
                    if (actors.isNotEmpty()) item {
                        Spacer(Modifier.height(10.dp))
                        SectionTitle("Besetzung")
                        LazyRow(
                            modifier = if (tv) Modifier.focusRestorer() else Modifier,
                            contentPadding = PaddingValues(horizontal = if (wide) 40.dp else 16.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(if (tv) 16.dp else 12.dp)
                        ) {
                            items(actors, key = { it.id }) { p -> PersonChip(client, p) { onPerson(p) } }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }
            }
        }
        BackOverlay(onBack)
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Header(client: EmbyClient, s: EmbyItem, next: EmbyItem?, all: List<EmbyItem>, onDeleted: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var fav by remember(s.id, s.favorite) { mutableStateOf(s.favorite) }
    var expanded by remember { mutableStateOf(false) }
    var more by rememberSaveable(s.id) { mutableStateOf(false) }
    var mapOpen by remember { mutableStateOf(false) }

    DetailHero(client, s) {
        HeroTitle(client, s)
        Spacer(Modifier.height(6.dp))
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
        if (s.genres.isNotEmpty()) Text(s.genres.take(4).joinToString(" · "), style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        Spacer(Modifier.height(12.dp))
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val target = next ?: all.firstOrNull()
            val playFocus = remember { androidx.compose.ui.focus.FocusRequester() }
            TvInitialFocus(playFocus, s.id)
            if (target != null) {
                val label = "S${target.parentIndexNumber ?: "?"} F${target.indexNumber ?: "?"}"
                PillButton(
                    when {
                        next == null -> "▶  Abspielen"
                        target.canResume -> "▶  $label fortsetzen"
                        else -> "▶  $label ansehen"
                    },
                    onClick = { Playback.play(context, client, target, target.startMs) },
                    primary = true,
                    focusRequester = playFocus
                )
            }
            TrailerButton(client, s)
            MoreButton(more) { more = !more }
        }
        if (mapOpen) FilmMapDialog(client, s.id, s.name) { mapOpen = false }
        MorePanel(more) {
            WatchedButton(client, s, all)
            PillButton(if (fav) "★ Favorit" else "☆ Favorit", {
                scope.launch { runCatching { client.setFavorite(s.id, !fav) }.onSuccess { fav = !fav } }
            })
            PillButton("🌍 Schauplätze", { mapOpen = true })
            DeleteButton(client, s, episodes = all.size, onDeleted = onDeleted)
        }
        next?.let {
            Text(
                "Als Nächstes: ${it.name}",
                Modifier.padding(top = 8.dp),
                style = MaterialTheme.typography.labelMedium,
                color = SunYellow,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        s.overview?.let {
            Text(
                it,
                Modifier
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .tvFocus(RoundedCornerShape(8.dp))
                    .clickable { expanded = !expanded }
                    .padding(4.dp),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = if (expanded) Int.MAX_VALUE else 3,
                overflow = TextOverflow.Ellipsis
            )
        }
        val sampleEp = next ?: all.firstOrNull()
        val settings = remember(context) { Settings(context) }
        val sampleSource by rememberLoad(s.id, sampleEp?.id) {
            sampleEp?.let { client.mediaSource(it.id) }
        }
        var seriesAudioPref by remember(s.id) { mutableStateOf(settings.audioPrefFor(s.id, s.id)) }
        AudioTrackSelector(
            title = "Tonspur für alle Folgen",
            sourceState = sampleSource,
            selected = seriesAudioPref,
            onSelect = { track ->
                settings.setAudioPref(s.id, track, forSeries = true)
                seriesAudioPref = settings.audioPrefFor(s.id, s.id)
            }
        )
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun EpisodeRow(client: EmbyClient, ep: EmbyItem, highlight: Boolean, onOpen: () -> Unit) {
    val context = LocalContext.current
    val tv = isTvDevice()
    val wide = isWideLayout()
    val back = rememberReturnFocus("folge", ep.id)
    var menu by remember(ep.id) { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = if (wide) 36.dp else 12.dp, vertical = 4.dp)
            .widthIn(max = if (tv) 1180.dp else 1000.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (highlight) SunYellow.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.55f))
            .border(
                1.dp,
                if (highlight) SunYellow.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.07f),
                RoundedCornerShape(12.dp)
            )
            .tvFocus(RoundedCornerShape(12.dp))
            .then(back.modifier)
            .onLongOk { menu = true }
            .combinedClickable(onLongClick = { menu = true }) { back.mark(); onOpen() }
            .padding(8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            Modifier
                .width(if (tv) 176.dp else 140.dp)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            QuickMenu(ep, client, expanded = menu, onDismiss = { menu = false }, onOpen = { back.mark(); onOpen() })
            val maxH = if (tv) 480 else 300
            val img = ep.primaryTag?.let { client.imageUrl(ep.id, it, maxHeight = maxH) }
                ?: ep.backdropImage?.let { (t, id, tag) -> client.imageUrl(id, tag, t, maxHeight = maxH) }
            if (img != null) AsyncImage(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            // Direkt abspielen (auf Touch-Geräten tippbar; auf TV öffnet OK die Folge ohne doppelten Fokus)
            Box(
                Modifier.align(Alignment.Center).size(38.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f))
                    .then(if (!tv) Modifier.clickable { Playback.play(context, client, ep, ep.startMs) } else Modifier),
                contentAlignment = Alignment.Center
            ) { Text("▶", color = Color.White) }
            if (ep.played && tv) Box(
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
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall
            )
            Text(
                listOfNotNull(ep.runtimeMinutes?.let { "$it Min." }, ep.premiereDate?.take(4)).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            ep.overview?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (!tv) WatchedCheck(client, ep)
    }
}
