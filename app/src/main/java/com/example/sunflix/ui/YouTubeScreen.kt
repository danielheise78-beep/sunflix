package com.example.sunflix.ui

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.example.sunflix.data.YouTube
import com.example.sunflix.data.YtVideo
import com.example.sunflix.ui.theme.SunYellow

private val YtRed = Color(0xFFFF3B30)

/** ▶ YouTube-Reiter: Suche, Trends, Lieblingskanäle und Kategorien. */
@Composable
fun YouTubeScreen() {
    if (!YouTube.available) {
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(24.dp)) {
            Text("▶ YouTube", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            Text(
                if (com.example.sunflix.data.ServerPlugin.installed)
                    "Im Sunflix-Plugin ist noch kein YouTube-Schlüssel eingetragen.\n\n" +
                        "Emby-Dashboard → Plugins → Sunflix → „YouTube-API-Schlüssel“. Den Schlüssel gibt es kostenlos in der " +
                        "Google Cloud Console (YouTube Data API v3 aktivieren → API-Schlüssel erstellen)."
                else "Für YouTube wird das Sunflix-Plugin auf dem Emby-Server gebraucht – dort liegt der YouTube-Schlüssel.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    var input by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
        item {
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("▶", color = YtRed, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black)
                Spacer(Modifier.width(6.dp))
                Text("YouTube", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(16.dp))
                SunflixTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("Auf YouTube suchen") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { query = input.trim() }),
                    modifier = Modifier.weight(1f)
                )
                if (query.isNotBlank()) TextButton(onClick = { query = ""; input = "" }, modifier = Modifier.tvFocus(RoundedCornerShape(10.dp))) { Text("✕") }
                else TextButton(onClick = { query = input.trim() }, modifier = Modifier.tvFocus(RoundedCornerShape(10.dp))) { Text("Suchen") }
            }
        }

        if (query.isNotBlank()) {
            item { YtSearchResults(query) }
        } else {
            item { YtRow("🔥 Trends in Deutschland") { YouTube.trending() } }
            YouTube.channels.forEach { ch ->
                item(key = "ch:$ch") { YtChannelRow(ch) }
            }
            YouTube.CATEGORIES.forEach { (id, label) ->
                item(key = "cat:$id") { YtRow(label, hideOnError = true) { YouTube.trending(id) } }
            }
        }
    }
}

@Composable
private fun YtSearchResults(query: String) {
    val state by rememberLoad(query) { YouTube.search(query) }
    when (val s = state) {
        is Load.Loading -> Text("Suche …", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        is Load.Err -> Text(s.message, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
        is Load.Ok -> Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (s.value.isEmpty()) Text("Nichts gefunden.", Modifier.padding(4.dp))
            s.value.forEach { YtListItem(it) }
        }
    }
}

@Composable
private fun YtChannelRow(handle: String) {
    val state by rememberLoad(handle) { YouTube.channel(handle) }
    Column { when (val s = state) {
        is Load.Ok -> if (s.value.second.isNotEmpty()) {
            SectionTitle("📺 ${s.value.first}")
            YtCards(s.value.second)
        }
        is Load.Err -> {
            SectionTitle("📺 $handle")
            Text(s.message, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        else -> {}
    } }
}

@Composable
private fun YtRow(title: String, hideOnError: Boolean = false, load: suspend () -> List<YtVideo>) {
    val state by rememberLoad(title) { load() }
    Column { when (val s = state) {
        is Load.Ok -> if (s.value.isNotEmpty()) {
            SectionTitle(title)
            YtCards(s.value)
        }
        is Load.Err -> if (!hideOnError) {
            SectionTitle(title)
            Text(s.message, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        is Load.Loading -> if (!hideOnError) {
            SectionTitle(title)
            Text("Lädt …", Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    } }
}

@Composable
fun YtCards(videos: List<YtVideo>) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(videos, key = { it.id }) { YtCard(it) }
    }
}

@Composable
private fun YtCard(v: YtVideo) {
    val context = LocalContext.current
    val shape = RoundedCornerShape(8.dp)
    Column(Modifier.width(230.dp).clip(shape).tvFocus(shape).clickable { YouTube.play(context, v) }) {
        YtThumb(v, Modifier.fillMaxWidth())
        Text(v.title, Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp), style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            listOfNotNull(v.channel, v.views?.let(YouTube::prettyViews)).joinToString(" · "),
            Modifier.padding(horizontal = 2.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun YtListItem(v: YtVideo) {
    val context = LocalContext.current
    val shape = RoundedCornerShape(8.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).tvFocus(shape).clickable { YouTube.play(context, v) }.padding(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        YtThumb(v, Modifier.width(170.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(v.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(v.channel, v.views?.let(YouTube::prettyViews)).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1
            )
        }
    }
}

@Composable
private fun YtThumb(v: YtVideo, modifier: Modifier) {
    Box(modifier.aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(Color.Black)) {
        AsyncImage(v.thumb, v.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        val badge = if (v.live) "LIVE" else v.duration
        if (badge != null) Text(
            badge,
            Modifier.align(Alignment.BottomEnd).padding(5.dp).clip(RoundedCornerShape(4.dp))
                .background(if (v.live) YtRed else Color.Black.copy(alpha = 0.8f)).padding(horizontal = 5.dp, vertical = 1.dp),
            style = MaterialTheme.typography.labelSmall, color = Color.White, fontWeight = FontWeight.Bold
        )
    }
}

/** Für die normale Suche: auf Knopfdruck YouTube-Treffer (spart Kontingent). */
@Composable
fun YouTubeSearchSection(query: String) {
    if (!YouTube.available || query.isBlank()) return
    var show by remember(query) { mutableStateOf(false) }
    if (!show) {
        TextButton(onClick = { show = true }, modifier = Modifier.padding(horizontal = 8.dp).tvFocus(RoundedCornerShape(10.dp))) {
            Text("▶ „$query“ auf YouTube suchen", color = SunYellow)
        }
        return
    }
    val state by rememberLoad(query) { YouTube.search(query) }
    SectionTitle("▶ YouTube")
    when (val s = state) {
        is Load.Ok -> YtCards(s.value)
        is Load.Err -> Text(s.message, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error)
        else -> Text("Suche …", Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
