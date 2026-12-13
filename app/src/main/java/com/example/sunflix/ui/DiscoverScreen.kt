package com.example.sunflix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.example.sunflix.data.AiClient
import com.example.sunflix.data.ArrClient
import com.example.sunflix.data.CatalogCache
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.SabClient
import com.example.sunflix.data.SeerrClient
import com.example.sunflix.data.SeerrMedia
import com.example.sunflix.data.Settings
import com.example.sunflix.ui.theme.NightSurface
import com.example.sunflix.ui.theme.NightSurfaceHigh
import com.example.sunflix.ui.theme.SunYellow
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Ziele, die vom Entdecken-Reiter aus geöffnet werden. */
enum class DiscoverTarget { Requests, Downloads, Calendar, Storage, Wishlist }

/** Reiter „Entdecken“: Trends und Neuheiten über Seerr – mit Anfragen. */
@Composable
fun DiscoverScreen(onOpenLibraryItem: (String) -> Unit, onNavigate: (DiscoverTarget) -> Unit) {
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    val seerr = remember { SeerrClient.fromSettings(settings) }
    var selected by remember { mutableStateOf<SeerrMedia?>(null) }

    Column(Modifier.fillMaxSize()) {
        TopBar(title = "🧭 Entdecken", onBack = null)
        if (seerr == null) {
            val navBtn = Modifier.tvFocus(RoundedCornerShape(20.dp))
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item(key = "req") { OutlinedButton(onClick = { onNavigate(DiscoverTarget.Requests) }, modifier = navBtn) { Text("📋 Anfragen") } }
                item(key = "wish") { OutlinedButton(onClick = { onNavigate(DiscoverTarget.Wishlist) }, modifier = navBtn) { Text("🤖 KI-Wunschliste") } }
                if (com.example.sunflix.data.AdminState.isAdmin) {
                    item(key = "dl") { OutlinedButton(onClick = { onNavigate(DiscoverTarget.Downloads) }, modifier = navBtn) { Text("📥 SABnzbd") } }
                    item(key = "cal") { OutlinedButton(onClick = { onNavigate(DiscoverTarget.Calendar) }, modifier = navBtn) { Text("📅 Kalender") } }
                    item(key = "sto") { OutlinedButton(onClick = { onNavigate(DiscoverTarget.Storage) }, modifier = navBtn) { Text("💾 Speicher") } }
                }
            }
            Text(
                if (com.example.sunflix.data.AdminState.isAdmin)
                    "Trag in den Einstellungen deinen Seerr-Server ein – dann siehst du hier Trends, Beliebtes und " +
                        "Kinostarts und kannst alles mit einem Tipp anfragen."
                else "Melde dich in den Einstellungen unter „Wünsche (Seerr)“ mit deinem Konto an – dann kannst du hier " +
                    "Filme und Serien entdecken und dir wünschen.",
                Modifier.padding(16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            return@Column
        }
        val trending by rememberLoad(seerr) { seerr.trending() }
        val movies by rememberLoad(seerr) { seerr.popularMovies() }
        val series by rememberLoad(seerr) { seerr.popularSeries() }
        val upcoming by rememberLoad(seerr) { seerr.upcomingMovies() }
        val anyLoading = trending is Load.Loading && movies is Load.Loading && series is Load.Loading && upcoming is Load.Loading
        val firstError = listOf(trending, movies, series, upcoming).filterIsInstance<Load.Err>().firstOrNull()
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item(key = "nav") {
                val navBtn = Modifier.tvFocus(RoundedCornerShape(20.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = if (isTvDevice()) 28.dp else 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item(key = "req") { OutlinedButton(onClick = { onNavigate(DiscoverTarget.Requests) }, modifier = navBtn) { Text("📋 Anfragen") } }
                    item(key = "wish") { OutlinedButton(onClick = { onNavigate(DiscoverTarget.Wishlist) }, modifier = navBtn) { Text("🤖 KI-Wunschliste") } }
                    if (com.example.sunflix.data.AdminState.isAdmin) {
                        item(key = "dl") { OutlinedButton(onClick = { onNavigate(DiscoverTarget.Downloads) }, modifier = navBtn) { Text("📥 SABnzbd") } }
                        item(key = "cal") { OutlinedButton(onClick = { onNavigate(DiscoverTarget.Calendar) }, modifier = navBtn) { Text("📅 Kalender") } }
                        item(key = "sto") { OutlinedButton(onClick = { onNavigate(DiscoverTarget.Storage) }, modifier = navBtn) { Text("💾 Speicher") } }
                    }
                }
            }
            if (anyLoading) {
                item(key = "loading") {
                    Row(Modifier.padding(24.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(22.dp), color = SunYellow, strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        Text("Lade Entdecken …", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (firstError != null && trending.valueOrNull.isNullOrEmpty() && movies.valueOrNull.isNullOrEmpty()) {
                item(key = "err") {
                    Text("Seerr: ${firstError.message}", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
                }
            }
            trending.valueOrNull?.takeIf { it.isNotEmpty() }?.let { list ->
                item(key = "trending") { SeerrRow("🔥 Gerade angesagt", list) { selected = it } }
            }
            movies.valueOrNull?.takeIf { it.isNotEmpty() }?.let { list ->
                item(key = "movies") { SeerrRow("🎬 Beliebte Filme", list) { selected = it } }
            }
            series.valueOrNull?.takeIf { it.isNotEmpty() }?.let { list ->
                item(key = "series") { SeerrRow("📺 Beliebte Serien", list) { selected = it } }
            }
            upcoming.valueOrNull?.takeIf { it.isNotEmpty() }?.let { list ->
                item(key = "upcoming") { SeerrRow("🗓 Demnächst im Kino", list) { selected = it } }
            }
        }
    }
    selected?.let { m -> SeerrDetailDialog(seerr!!, m, onOpenLibraryItem) { selected = null } }
}

// ---------------- Meine Anfragen ----------------

@Composable
fun RequestsScreen(onOpenLibraryItem: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val seerr = remember { SeerrClient.fromSettings(Settings(context)) }
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    val state by rememberLoad(tick) { seerr?.let { it.withDetails(it.requests()) } ?: emptyList() }
    val actions = remember { mutableStateMapOf<Int, String>() }
    // Fortschritt alle 20 s aktualisieren
    LaunchedEffect(Unit) { while (true) { delay(20_000); tick++ } }

    Column(Modifier.fillMaxSize()) {
        TopBar(title = "📋 Anfragen", onBack = onBack)
        if (seerr == null) { Text("Seerr ist nicht eingerichtet.", Modifier.padding(16.dp)); return@Column }
        LoadView(state) { list ->
            if (list.isEmpty()) Text("Noch keine Anfragen.", Modifier.padding(16.dp))
            LazyColumn {
                items(list, key = { it.id }) { r ->
                    val d = r.details
                    Row(
                        Modifier.padding(horizontal = 16.dp, vertical = 5.dp).fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp)).background(NightSurface).padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(
                            model = d?.posterUrl, contentDescription = null, contentScale = ContentScale.Crop,
                            modifier = Modifier.width(52.dp).height(78.dp).clip(RoundedCornerShape(6.dp)).background(NightSurfaceHigh)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(d?.title ?: "TMDB ${r.tmdbId}", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOfNotNull(
                                    d?.year?.toString(),
                                    if (r.type == "tv") (if (r.seasons.isEmpty()) "Serie" else "Staffel " + r.seasons.joinToString(", ")) else "Film",
                                    "von ${r.requestedBy}"
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(r.statusText, color = if (r.mediaStatus == 5) SunYellow else Color.White, style = MaterialTheme.typography.bodySmall)
                            r.downloads.forEach { dl ->
                                LinearProgressIndicator(progress = { dl.percent }, color = SunYellow, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                                dl.timeLeft?.let { Text("noch $it", style = MaterialTheme.typography.labelSmall) }
                            }
                            actions[r.id]?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = SunYellow) }
                        }
                        when {
                            r.status == 1 && actions[r.id] == null && com.example.sunflix.data.AdminState.isAdmin -> Column {
                                TextButton(onClick = {
                                    scope.launch { actions[r.id] = runCatching { seerr.approve(r.id); "✓ Freigegeben" }.getOrElse { it.message ?: "Fehler" }; tick++ }
                                }, modifier = Modifier.tvFocus(RoundedCornerShape(10.dp))) { Text("✓") }
                                TextButton(onClick = {
                                    scope.launch { actions[r.id] = runCatching { seerr.decline(r.id); "✗ Abgelehnt" }.getOrElse { it.message ?: "Fehler" }; tick++ }
                                }, modifier = Modifier.tvFocus(RoundedCornerShape(10.dp))) { Text("✗", color = MaterialTheme.colorScheme.error) }
                            }
                            r.mediaStatus == 5 && r.serverItemId != null ->
                                TextButton(onClick = { onOpenLibraryItem(r.serverItemId) }, modifier = Modifier.tvFocus(RoundedCornerShape(10.dp))) { Text("▶") }
                            else -> {}
                        }
                    }
                }
            }
        }
    }
}

// ---------------- SABnzbd ----------------

@Composable
fun SabScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val sab = remember { SabClient.fromSettings(Settings(context)) }
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    val state by rememberLoad(tick) { sab?.queue() ?: throw IllegalStateException("SABnzbd ist nicht eingerichtet (Einstellungen)") }
    LaunchedEffect(Unit) { while (true) { delay(3_000); tick++ } }

    fun act(block: suspend (SabClient) -> Unit) { scope.launch { runCatching { sab?.let { block(it) } }; tick++ } }

    Column(Modifier.fillMaxSize()) {
        TopBar(title = "📥 SABnzbd", onBack = onBack)
        LoadView(state) { q ->
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if (q.paused) "⏸ Pausiert" else "⬇ ${q.speed}B/s", fontWeight = FontWeight.Bold)
                        Text("${q.items.size} in der Warteschlange · %.1f GB übrig · ${q.timeLeft}".format(java.util.Locale.GERMANY, q.mbLeft / 1024),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Button(onClick = { act { if (q.paused) it.resumeAll() else it.pauseAll() } }) { Text(if (q.paused) "▶ Weiter" else "⏸ Pause") }
                }
                Spacer(Modifier.height(8.dp))
                q.items.forEach { item ->
                    Column(
                        Modifier.padding(vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(NightSurface).padding(10.dp)
                    ) {
                        Text(item.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                        LinearProgressIndicator(progress = { item.percent }, color = SunYellow, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${(item.percent * 100).toInt()} % · ${item.status} · ${item.timeLeft}",
                                style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                            TextButton(onClick = { act { if (item.status == "Paused") it.resume(item.id) else it.pause(item.id) } }) {
                                Text(if (item.status == "Paused") "▶" else "⏸")
                            }
                            TextButton(onClick = { act { it.priority(item.id, 2) } }) { Text("⏫") }
                        }
                    }
                }
                if (q.history.isNotEmpty()) {
                    SectionTitle("Zuletzt fertig")
                    q.history.forEach { (name, status) ->
                        Text("${if (status == "Completed") "✓" else "✗"} $name", style = MaterialTheme.typography.bodySmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(vertical = 2.dp))
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

// ---------------- Kalender ----------------

@Composable
fun CalendarScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    val state by rememberLoad(Unit) {
        coroutineScope {
            val s = async { ArrClient.sonarr(settings)?.calendar() ?: emptyList() }
            val r = async { ArrClient.radarr(settings)?.calendar() ?: emptyList() }
            (s.await() + r.await()).sortedWith(compareBy({ it.date }, { it.time ?: "" }))
        }
    }
    val days = listOf("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So")
    Column(Modifier.fillMaxSize()) {
        TopBar(title = "📅 Demnächst", onBack = onBack)
        LoadView(state) { list ->
            if (list.isEmpty()) Text(
                "Keine Termine in den nächsten 14 Tagen – oder Sonarr/Radarr sind noch nicht in den Einstellungen eingetragen.",
                Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            LazyColumn(contentPadding = PaddingValues(16.dp)) {
                list.groupBy { it.date }.forEach { (date, entries) ->
                    item(key = date.toString()) {
                        val today = java.time.LocalDate.now()
                        Text(
                            when (date) {
                                today -> "Heute"
                                today.plusDays(1) -> "Morgen"
                                else -> "${days[date.dayOfWeek.value - 1]}, %02d.%02d.".format(date.dayOfMonth, date.monthValue)
                            },
                            fontWeight = FontWeight.Bold, color = SunYellow, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)
                        )
                    }
                    items(entries, key = { date.toString() + it.title + it.detail }) { e ->
                        Row(Modifier.padding(vertical = 3.dp)) {
                            Text(if (e.isMovie) "🎬" else "📺", modifier = Modifier.width(28.dp))
                            Column(Modifier.weight(1f)) {
                                Text(e.title + if (e.hasFile) "  ✓" else "", fontWeight = FontWeight.SemiBold)
                                Text(listOfNotNull(e.time, e.detail).joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------- Speicherplatz ----------------

@Composable
fun StorageScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    val state by rememberLoad(Unit) {
        coroutineScope {
            listOfNotNull(ArrClient.radarr(settings), ArrClient.sonarr(settings))
                .map { c -> async { runCatching { c.diskSpace() }.getOrDefault(emptyList()) } }
                .awaitAll().flatten()
                .filter { it.total > 0 }
                .distinctBy { it.path }
        }
    }
    Column(Modifier.fillMaxSize()) {
        TopBar(title = "💾 Speicherplatz", onBack = onBack)
        LoadView(state) { disks ->
            if (disks.isEmpty()) Text("Keine Daten – Radarr/Sonarr in den Einstellungen eintragen.", Modifier.padding(16.dp))
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                disks.forEach { d ->
                    val warn = d.free < 50L * 1024 * 1024 * 1024 || d.usedFraction > 0.92f
                    Column(
                        Modifier.padding(vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(NightSurface).tvFocus(RoundedCornerShape(12.dp)).focusable().padding(12.dp)
                    ) {
                        Text(d.label?.takeIf { it.isNotBlank() } ?: d.path, fontWeight = FontWeight.Bold)
                        if (d.label != null) Text(d.path, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LinearProgressIndicator(
                            progress = { d.usedFraction },
                            color = if (warn) MaterialTheme.colorScheme.error else SunYellow,
                            modifier = Modifier.fillMaxWidth().height(8.dp).padding(vertical = 6.dp)
                        )
                        Text(
                            "%.0f GB frei von %.0f GB".format(java.util.Locale.GERMANY, d.free / 1e9, d.total / 1e9) +
                                if (warn) "  ⚠ wird knapp" else "",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
    }
}

// ---------------- KI-Wunschliste ----------------

@Composable
fun WishlistScreen(client: EmbyClient, onBack: () -> Unit) {
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    val seerr = remember { SeerrClient.fromSettings(settings) }
    val scope = rememberCoroutineScope()
    var wish by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf<List<Pair<SeerrMedia, String>>>(emptyList()) }
    val checked = remember { mutableStateMapOf<Int, Boolean>() }
    var requestResult by remember { mutableStateOf<String?>(null) }

    var keywordPage by remember { mutableStateOf(0) }
    var keywords by remember { mutableStateOf<List<String>>(emptyList()) }
    var onlyMovies by remember { mutableStateOf(false) }

    /** Erst die KI-Vorschläge, dann viele weitere über TMDB-Stichwörter; „Mehr“ lädt nach. */
    fun ask(more: Boolean = false) {
        if (wish.isBlank() || seerr == null) return
        busy = true; error = null; requestResult = null
        scope.launch {
            try {
                status = "Lese deine Sammlung …"
                val owned = CatalogCache.get(client)
                val before = if (more) results else emptyList()
                status = if (more) "KI sucht weitere Titel …" else "KI sucht passende Titel, die dir fehlen …"
                val ideas = AiClient.from(settings).wishlist(wish, owned, 40, before.map { "${it.first.title} (${it.first.year ?: "?"})" })
                if (!more) { keywords = ideas.keywords; onlyMovies = ideas.onlyMovies; keywordPage = 0 }
                status = "Gleiche mit Seerr ab …"
                val fromAi = coroutineScope {
                    ideas.titles.map { (ty, type, reason) ->
                        async { runCatching { seerr.find(ty.first, ty.second, type) }.getOrNull()?.let { it to reason } }
                    }.awaitAll().filterNotNull()
                }
                // Thema per Stichwort: liefert viel mehr Treffer (z. B. alle Weihnachtsfilme bei TMDB)
                val fromKeywords = if (keywords.isNotEmpty()) {
                    status = "Suche weitere Titel zum Thema „${keywords.joinToString()}“ …"
                    val pages = 3
                    val start = keywordPage * pages
                    keywords.flatMap { kw ->
                        runCatching { seerr.byKeyword(kw, pages = start + pages, includeTv = !onlyMovies) }.getOrDefault(emptyList())
                    }.map { it to "passt zum Thema „${keywords.first()}“" }.also { keywordPage++ }
                } else emptyList()
                val ownedNames = owned.map { it.name.lowercase() }.toSet()
                val found = (before + fromAi + fromKeywords)
                    .filter { !it.first.available && it.first.title.lowercase() !in ownedNames }
                    .distinctBy { it.first.type + it.first.tmdbId }
                results = found
                found.forEach { if (!it.first.requested && checked[it.first.tmdbId] == null) checked[it.first.tmdbId] = it in fromAi }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                error = e.message
            } finally { busy = false }
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(title = "🤖 KI-Wunschliste", onBack = onBack)
        if (seerr == null) { Text("Seerr ist nicht eingerichtet.", Modifier.padding(16.dp)); return@Column }
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text("Beschreib, was dir fehlt – die KI sucht passende Titel, die noch nicht in deiner Sammlung sind.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                SunflixTextField(value = wish, onValueChange = { wish = it }, singleLine = true,
                    placeholder = { Text("z. B. die besten Horrorfilme der 80er") }, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Button(onClick = { ask() }, enabled = !busy, modifier = Modifier.tvFocus(RoundedCornerShape(20.dp))) { Text("Los") }
            }
            if (busy) Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(22.dp), color = SunYellow, strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp)); Text(status)
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        if (results.isNotEmpty() && !busy) {
            val toRequest = results.filter { checked[it.first.tmdbId] == true }
            Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${results.size} Vorschläge", modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                androidx.compose.material3.TextButton(
                    onClick = {
                        val all = results.filter { !it.first.requested }.all { checked[it.first.tmdbId] == true }
                        results.forEach { if (!it.first.requested) checked[it.first.tmdbId] = !all }
                    },
                    modifier = Modifier.tvFocus(RoundedCornerShape(10.dp))
                ) { Text("Alle/Keine") }
                androidx.compose.material3.TextButton(
                    onClick = { ask(more = true) },
                    modifier = Modifier.tvFocus(RoundedCornerShape(10.dp))
                ) { Text("＋ Mehr") }
                Button(
                    enabled = toRequest.isNotEmpty() && requestResult == null,
                    onClick = {
                        scope.launch {
                            var ok = 0
                            toRequest.forEach { (m, _) -> if (runCatching { seerr.request(m) }.isSuccess) ok++ }
                            requestResult = "✓ $ok von ${toRequest.size} angefragt"
                        }
                    },
                    modifier = Modifier.tvFocus(RoundedCornerShape(20.dp))
                ) { Text("${toRequest.size} anfragen") }
            }
            requestResult?.let { Text(it, color = SunYellow, modifier = Modifier.padding(horizontal = 16.dp)) }
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                items(results, key = { it.first.type + it.first.tmdbId }) { (m, reason) ->
                    Row(
                        Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .tvFocus(RoundedCornerShape(10.dp))
                            .clickable(enabled = !m.requested) {
                                checked[m.tmdbId] = checked[m.tmdbId] != true
                            }
                            .padding(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = checked[m.tmdbId] == true, enabled = !m.requested, onCheckedChange = null)
                        AsyncImage(model = m.posterUrl, contentDescription = null, contentScale = ContentScale.Crop,
                            modifier = Modifier.width(40.dp).height(60.dp).clip(RoundedCornerShape(4.dp)).background(NightSurfaceHigh))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("${m.title}${m.year?.let { " ($it)" } ?: ""}", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (m.requested) "schon angefragt" else reason, style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                        }
                    }
                }
            }
        }
    }
}
