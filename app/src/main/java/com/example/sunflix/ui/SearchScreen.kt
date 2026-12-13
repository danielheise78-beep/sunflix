package com.example.sunflix.ui

import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.example.sunflix.ui.theme.SunYellow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.data.PlaybackQueue
import com.example.sunflix.data.SearchPlaylistStore
import com.example.sunflix.data.SortOption
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun SearchScreen(client: EmbyClient, onOpen: (EmbyItem) -> Unit, onBack: (() -> Unit)? = null) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val saved = remember(client.baseUrl, client.userId) { SearchPlaylistStore.load(context, client, "search") }
    var query by remember { mutableStateOf(saved?.query ?: "") }
    var sort by remember { mutableStateOf(SortOption.Name) }
    var descending by remember { mutableStateOf(false) }
    var result by remember {
        mutableStateOf<Load<List<EmbyItem>>?>(saved?.takeIf { it.items.isNotEmpty() }?.let { Load.Ok(it.items) })
    }
    var skipInitialAutoSearch by remember(client.baseUrl, client.userId) { mutableStateOf(saved != null) }
    var voiceResult by remember { mutableStateOf<VoiceResult?>(null) }
    var voiceStatus by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    LaunchedEffect(query, sort, descending) {
        if (skipInitialAutoSearch) { skipInitialAutoSearch = false; return@LaunchedEffect }
        if (query.isBlank()) { result = null; return@LaunchedEffect }
        delay(350) // erst suchen, wenn kurz nicht getippt wird
        result = Load.Loading
        result = try {
            val found = client.search(query.trim(), sort, descending)
            if (found.isNotEmpty()) {
                SearchPlaylistStore.save(context, client, "search", query.trim(), found)
                PlaybackQueue.set(found)
            }
            Load.Ok(found)
        } catch (e: Exception) {
            Load.Err(e.message ?: "Suche fehlgeschlagen")
        }
    }

    /** Satz verstehen (gesprochen oder getippt) und ausführen */
    fun understand(spoken: String) {
        if (spoken.isBlank() || busy) return
        busy = true
        voiceResult = null
        voiceStatus = "🎙 „$spoken“ – wird verstanden …"
        scope.launch {
            try {
                when (val r = runVoiceCommand(context, client, spoken) { voiceStatus = it }) {
                    is VoiceResult.Played -> { voiceStatus = "▶ Spiele ${r.title}" }
                    is VoiceResult.Open -> { voiceStatus = null; onOpen(r.item) }
                    is VoiceResult.Search -> { voiceStatus = null; query = r.query }
                    is VoiceResult.Results -> {
                        voiceStatus = null
                        voiceResult = r
                        if (r.items.isNotEmpty()) {
                            SearchPlaylistStore.save(context, client, "search", spoken, r.items)
                            PlaybackQueue.set(r.items)
                        }
                    }
                    else -> { voiceStatus = null; voiceResult = r }
                }
            } catch (e: Exception) {
                voiceStatus = "Sprachsuche: ${e.message}"
                query = spoken
            } finally { busy = false }
        }
    }

    val listen = rememberVoiceInput { spoken -> understand(spoken) }
    // Kurzbefehl „Sprachsuche“ / Mikrofon-Knopf an anderer Stelle: sofort zuhören
    LaunchedEffect(Unit) {
        if (com.example.sunflix.data.DeepLink.voice) { com.example.sunflix.data.DeepLink.voice = false; listen() }
        else runCatching { focus.requestFocus() }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(title = "Suche", onBack = onBack)
        val hPad = if (isTvDevice() || isWideLayout()) 24.dp else 16.dp
        Row(Modifier.fillMaxWidth().padding(horizontal = hPad, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            SunflixTextField(
                value = query,
                onValueChange = { query = it; voiceResult = null; voiceStatus = null },
                placeholder = { Text("Titel – oder einfach einen Satz") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                // Enter bei einem ganzen Satz: KI-Suche
                keyboardActions = KeyboardActions(onSearch = { if (query.trim().split(" ").size >= 3) understand(query.trim()) }),
                modifier = Modifier.weight(1f).focusRequester(focus)
            )
            Spacer(Modifier.width(10.dp))
            MicButton(onClick = listen)
        }
        // Getippter Satz → per KI verstehen
        if (query.trim().split(" ").filter { it.isNotBlank() }.size >= 3 && voiceResult == null && !busy) {
            TextButton(
                onClick = { understand(query.trim()) },
                modifier = Modifier.padding(horizontal = 8.dp).tvFocus(RoundedCornerShape(10.dp))
            ) {
                Text("✨ Verstehen: „${query.trim()}“", color = SunYellow, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (VoiceState.listening) ListeningCard(onStop = listen)
        voiceStatus?.let {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (busy) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = SunYellow); Spacer(Modifier.width(8.dp)) }
                Text(it, color = SunYellow, style = MaterialTheme.typography.bodyMedium)
            }
        }

        when (val v = voiceResult) {
            is VoiceResult.Results -> {
                VoiceHeading("🎙 ${v.heading}", "${v.items.size} Treffer") { voiceResult = null }
                SearchPlaylistRow(
                    items = v.items,
                    client = client,
                    onClear = {
                        SearchPlaylistStore.clear(context, client, "search")
                        PlaybackQueue.clear()
                        voiceResult = null
                        result = null
                        query = ""
                    }
                )
                ItemGrid(v.items, client) { item ->
                    PlaybackQueue.set(v.items, item.id)
                    onOpen(item)
                }
            }
            is VoiceResult.Scenes -> {
                VoiceHeading("🎬 „${v.heading}“", if (v.results.isEmpty()) "nichts gefunden" else "${v.results.size} Titel") { voiceResult = null }
                SceneResultList(client, v.results)
            }
            is VoiceResult.Request -> {
                VoiceHeading("🙋 ${v.title}", "nicht in deiner Sammlung") { voiceResult = null }
                SeerrSuggestions(v.title, onOpenLibraryItem = { id -> onOpen(client.stub(id)) })
            }
            else -> when {
                query.isBlank() && !VoiceState.listening && voiceStatus == null -> VoiceExamples(onPick = { understand(it) })
                else -> result?.let { state ->
                    if (state.valueOrNull?.isNotEmpty() == true) {
                        SortPillsBar(
                            sort = sort,
                            descending = descending,
                            onSort = { option ->
                                if (option == sort) {
                                    if (option != SortOption.Random) descending = !descending
                                } else {
                                    sort = option
                                    descending = option.defaultDescending
                                }
                            },
                            onToggleDirection = { descending = !descending }
                        )
                        SearchPlaylistRow(
                            items = state.valueOrNull.orEmpty(),
                            client = client,
                            onClear = {
                                SearchPlaylistStore.clear(context, client, "search")
                                PlaybackQueue.clear()
                                result = null
                                query = ""
                            }
                        )
                    }
                    LoadView(state) { list ->
                        val tv = isTvDevice()
                        val wide = remember(list) { list.count { it.isWide } > list.size / 2 }
                        androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                            columns = androidx.compose.foundation.lazy.grid.GridCells.Adaptive(
                                when {
                                    wide && tv -> 224.dp
                                    wide -> 190.dp
                                    tv -> 136.dp
                                    else -> 112.dp
                                }
                            ),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                                horizontal = if (tv) 28.dp else 16.dp,
                                vertical = 12.dp
                            ),
                            horizontalArrangement = Arrangement.spacedBy(if (tv) 16.dp else 12.dp),
                            verticalArrangement = Arrangement.spacedBy(if (tv) 20.dp else 16.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            if (list.isEmpty()) item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                                Text("Nicht in deiner Sammlung.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                                Column {
                                    SeerrSuggestions(query.trim(), onOpenLibraryItem = { id -> onOpen(client.stub(id)) }, hideAvailable = list.isNotEmpty())
                                    YouTubeSearchSection(query.trim())
                                    if (list.isNotEmpty()) {
                                        Text("In deiner Sammlung (${list.size})", Modifier.padding(top = 8.dp), fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                            if (list.isNotEmpty()) {
                                items(list.size, key = { list[it].id }) { idx ->
                                    val item = list[idx]
                                    PosterCard(
                                        item,
                                        client,
                                        onClick = {
                                            PlaybackQueue.set(list, item.id)
                                            onOpen(item)
                                        },
                                        width = null,
                                        modifier = Modifier,
                                        wide = wide
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Großer runder Mikrofon-Knopf */
@Composable
private fun MicButton(onClick: () -> Unit) {
    val listening = VoiceState.listening
    val scale by androidx.compose.animation.core.animateFloatAsState(if (listening) 1f + VoiceState.level * 0.35f else 1f, label = "mic")
    Box(
        Modifier.size(54.dp).scale(scale).clip(CircleShape)
            .background(if (listening) MaterialTheme.colorScheme.error else SunYellow)
            .tvFocus(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(if (listening) "■" else "🎙", fontSize = 24.sp, color = Color.Black) }
}

/** Während des Sprechens: Live-Text und Pegel */
@Composable
private fun ListeningCard(onStop: () -> Unit) {
    val pulse by androidx.compose.animation.core.rememberInfiniteTransition(label = "p").animateFloat(
        initialValue = 0.6f, targetValue = 1f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween<Float>(700), androidx.compose.animation.core.RepeatMode.Reverse
        ),
        label = "a"
    )
    Column(
        Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant).tvFocus(RoundedCornerShape(16.dp)).clickable(onClick = onStop).padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(7) { i ->
                val h = 8f + 34f * (VoiceState.level * (0.5f + ((i * 37) % 10) / 20f)).coerceIn(0.1f, 1f) * pulse
                Box(Modifier.width(6.dp).height(h.dp).clip(RoundedCornerShape(3.dp)).background(SunYellow))
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            VoiceState.partial.ifBlank { "Ich höre zu …" },
            style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center
        )
        Text("Tippen zum Beenden", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun VoiceHeading(title: String, sub: String, onClear: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(sub, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = onClear, modifier = Modifier.tvFocus(RoundedCornerShape(10.dp))) { Text("✕") }
    }
}

/** Beispiele, was man sagen kann – antippen probiert es aus */
@Composable
private fun VoiceExamples(onPick: (String) -> Unit) {
    val examples = listOf(
        "Komödien aus den 90ern",
        "Filme mit Tom Hanks",
        "Ungesehene Actionfilme unter 100 Minuten",
        "Gut bewertete Thriller",
        "Spiel meine Serie weiter",
        "Die Szene, in der der Hai auftaucht",
        "Etwas Lustiges für heute Abend",
    )
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("🎙 Einfach fragen – z. B.:", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        examples.forEach { ex ->
            Text(
                "„$ex“",
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).tvFocus(RoundedCornerShape(10.dp))
                    .clickable { onPick(ex) }.padding(vertical = 8.dp, horizontal = 8.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** Gefundene Szenen mit direktem Abspielen an der Stelle */
@Composable
private fun SceneResultList(client: EmbyClient, results: List<com.example.sunflix.data.SceneResult>) {
    val context = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.foundation.lazy.LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
        results.forEach { r ->
            item {
                Text(
                    if (r.item.type == "Episode") "${r.item.seriesName ?: ""} – ${r.item.subtitle ?: ""} ${r.item.name}" else r.item.name,
                    fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp)
                )
            }
            r.hits.forEach { h ->
                item {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).tvFocus(RoundedCornerShape(10.dp))
                            .clickable { com.example.sunflix.player.Playback.play(context, client, r.item, h.positionMs) }
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("▶ " + "%d:%02d".format(h.positionMs / 60000, (h.positionMs / 1000) % 60), color = SunYellow)
                        Spacer(Modifier.width(10.dp))
                        Text(h.description, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** Treffer aus Seerr, wenn die eigene Sammlung nichts hat – mit „Anfragen“. */
@Composable
private fun SeerrSuggestions(query: String, onOpenLibraryItem: (String) -> Unit, hideAvailable: Boolean = false) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val seerr = remember { com.example.sunflix.data.SeerrClient.fromSettings(com.example.sunflix.data.Settings(context)) } ?: return
    val hits by rememberLoad(query) { seerr.search(query).take(40) }
    var selected by remember { mutableStateOf<com.example.sunflix.data.SeerrMedia?>(null) }
    // Schon vorhandene Titel ausblenden, wenn sie oben in der Sammlung stehen
    val list = hits.valueOrNull.orEmpty().filter { !hideAvailable || !it.available }
    if (list.isNotEmpty()) SeerrRow(
        "Nicht in deiner Sammlung – anfragen", list, highlight = true,
        subtitle = "Treffer von Seerr · antippen zum Anfragen"
    ) { selected = it }
    selected?.let { m -> SeerrDetailDialog(seerr, m, onOpenLibraryItem) { selected = null } }
}
