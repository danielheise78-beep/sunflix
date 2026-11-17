package sunflix

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.awt.Desktop
import java.net.URI

// ---------------- Anmeldung ----------------

@Composable
fun LoginScreen(onLoggedIn: (Client) -> Unit) {
    var server by remember { mutableStateOf(Store.server ?: "") }
    var user by remember { mutableStateOf(Store.userName ?: "") }
    var pw by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun login() {
        if (server.isBlank() || user.isBlank() || busy) return
        busy = true; error = null
        scope.launch {
            runCatching {
                val tmp = Client(server, Store.deviceId)
                val l = tmp.login(user.trim(), pw)
                Store.server = tmp.baseUrl; Store.userId = l.userId; Store.token = l.token; Store.userName = l.userName
                Store.client()!!
            }.onSuccess(onLoggedIn).onFailure { error = it.message ?: "Fehler" }
            busy = false
        }
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.width(420.dp).background(NightSurface, RoundedCornerShape(18.dp)).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("☀ SUNFLIX", fontSize = 34.sp, fontWeight = FontWeight.Black, color = Sun, letterSpacing = 3.sp)
            Text("Mit deinem Emby- oder Jellyfin-Server verbinden", color = Muted, fontSize = 13.sp)
            Spacer(Modifier.height(22.dp))
            OutlinedTextField(server, { server = it }, label = { Text("Server-Adresse (z. B. 192.168.1.10:8096)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(user, { user = it }, label = { Text("Benutzer") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                pw, { pw = it }, label = { Text("Passwort") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { login() }),
                modifier = Modifier.fillMaxWidth()
            )
            error?.let { Text(it, Modifier.padding(top = 10.dp), color = Color(0xFFFF7A7A)) }
            Spacer(Modifier.height(18.dp))
            Button(onClick = { login() }, enabled = !busy, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                Text(if (busy) "Verbinde …" else "Anmelden", fontWeight = FontWeight.Bold)
            }
        }
    }
}

// ---------------- Start ----------------

@Composable
fun HomeScreen(client: Client, libs: List<Item>, nav: Nav) {
    val resume by rememberLoad(client) { client.resume() }
    val nextUp by rememberLoad(client) { client.nextUp() }
    val latest by rememberLoad(client, libs) {
        libs.filter { it.collectionType in setOf("movies", "tvshows", null, "homevideos", "mixed") }
            .map { it to runCatching { client.latest(it.id) }.getOrDefault(emptyList()) }
            .filter { it.second.isNotEmpty() }
    }
    val heroes = (latest as? Load.Ok)?.value?.flatMap { it.second }?.filter { it.backdropTag != null }?.shuffled()?.take(6).orEmpty()

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
        if (heroes.isNotEmpty()) Hero(client, heroes, nav) else Spacer(Modifier.height(60.dp))
        (resume as? Load.Ok)?.value?.takeIf { it.isNotEmpty() }?.let { SectionTitle("▶ Weiterschauen"); PosterRow(client, it, nav, wide = true) }
        (nextUp as? Load.Ok)?.value?.takeIf { it.isNotEmpty() }?.let { SectionTitle("📺 Nächste Folgen"); PosterRow(client, it, nav, wide = true) }
        LoadView(latest) { groups ->
            groups.forEach { (lib, list) -> SectionTitle("Neu in ${lib.name}"); PosterRow(client, list, nav, wide = false) }
        }
    }
}

/** Wechselnder großer Kopfbereich wie bei Netflix. */
@Composable
private fun Hero(client: Client, items: List<Item>, nav: Nav) {
    var index by remember { mutableStateOf(0) }
    LaunchedEffect(items) { while (true) { delay(9000); index = (index + 1) % items.size } }
    val item = items[index % items.size]
    Box(Modifier.fillMaxWidth().height(520.dp)) {
        Backdrop(client.backdrop(item), 520.dp)
        Column(Modifier.align(Alignment.BottomStart).padding(start = 40.dp, bottom = 30.dp).widthIn(max = 640.dp)) {
            Text(item.name, fontSize = 44.sp, fontWeight = FontWeight.Black, maxLines = 2)
            Text(listOfNotNull(item.year?.toString(), item.officialRating, item.genres.take(3).joinToString(", ").ifEmpty { null }).joinToString(" · "), color = Muted)
            item.overview?.let { Text(it, Modifier.padding(top = 10.dp), maxLines = 3, overflow = TextOverflow.Ellipsis, color = Color(0xFFDDDDDD)) }
            Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PlayButton(client, item)
                OutlinedButton(onClick = { nav.open(item) }) { Text("ℹ Mehr Infos") }
            }
            Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items.indices.forEach { i ->
                    Box(Modifier.size(if (i == index % items.size) 22.dp else 8.dp, 4.dp).clip(RoundedCornerShape(2.dp))
                        .background(if (i == index % items.size) Sun else Muted.copy(alpha = 0.5f)).clickable { index = i })
                }
            }
        }
    }
}

// ---------------- Abspielen ----------------

@Composable
fun PlayButton(client: Client, item: Item, fromStart: Boolean = false, label: String? = null) {
    var error by remember { mutableStateOf<String?>(null) }
    val resume = !fromStart && item.resumeMs > 60_000 && !item.isDisc
    Button(onClick = { error = Player.play(client, item, if (resume) item.resumeMs else 0L) }) {
        Text(label ?: if (resume) "▶ Fortsetzen (${fmtMin(item.resumeMs)})" else if (item.isDisc) "▶ Disc mit Menü abspielen" else "▶ Abspielen", fontWeight = FontWeight.Bold)
    }
    error?.let { msg ->
        AlertDialog(
            onDismissRequest = { error = null },
            title = { Text("Abspielen nicht möglich") },
            text = { Text(msg) },
            confirmButton = {
                TextButton(onClick = { error = null; runCatching { Desktop.getDesktop().browse(URI("https://www.videolan.org/vlc/")) } }) { Text("VLC herunterladen") }
            },
            dismissButton = { TextButton(onClick = { error = null }) { Text("Schließen") } }
        )
    }
}

// ---------------- Bibliothek / Ordner ----------------

@Composable
fun FolderScreen(client: Client, folder: Item, nav: Nav) {
    var sort by remember { mutableStateOf(Sort.Name) }
    var desc by remember { mutableStateOf(false) }
    var unwatched by remember { mutableStateOf(false) }
    var wide by remember { mutableStateOf(false) }
    val list by rememberLoad(folder.id, sort, desc, unwatched) { client.browse(folder, sort, desc, unwatched) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 70.dp, end = 40.dp, top = 18.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(folder.name, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            (list as? Load.Ok)?.let { Text("  ${it.value.size} Titel", color = Muted) }
            Spacer(Modifier.weight(1f))
            Chip(if (wide) "▭ Groß" else "▦ Raster", false) { wide = !wide }
        }
        Row(Modifier.padding(horizontal = 40.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Sort.entries.forEach { s -> Chip(s.label, sort == s) { if (sort == s) desc = !desc else { sort = s; desc = s.desc } } }
            Chip(if (desc) "↓" else "↑", false) { desc = !desc }
            Spacer(Modifier.width(12.dp))
            Chip("Nur Ungesehene", unwatched) { unwatched = !unwatched }
        }
        LoadView(list) { items ->
            if (items.isEmpty()) Text("Hier ist nichts.", Modifier.padding(40.dp), color = Muted)
            else LazyVerticalGrid(
                columns = GridCells.Adaptive(if (wide) 300.dp else 160.dp),
                contentPadding = PaddingValues(40.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(items, key = { it.id }) { PosterCard(client, it, if (wide) 300.dp else 160.dp, wide) { nav.open(it) } }
            }
        }
    }
}

@Composable
fun FavoritesScreen(client: Client, nav: Nav) {
    val list by rememberLoad(client) { client.favorites() }
    Column(Modifier.fillMaxSize()) {
        Text("⭐ Meine Liste", Modifier.padding(start = 40.dp, top = 22.dp), fontSize = 28.sp, fontWeight = FontWeight.Bold)
        LoadView(list) { items ->
            if (items.isEmpty()) Text("Noch leer – auf einer Detailseite „☆ Meine Liste“ anklicken.", Modifier.padding(40.dp), color = Muted)
            else LazyVerticalGrid(
                columns = GridCells.Adaptive(160.dp), contentPadding = PaddingValues(40.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(22.dp)
            ) { items(items, key = { it.id }) { PosterCard(client, it, 160.dp, false) { nav.open(it) } } }
        }
    }
}

// ---------------- Suche ----------------

@Composable
fun SearchScreen(client: Client, nav: Nav) {
    var q by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<Load<List<Item>>?>(null) }
    LaunchedEffect(q) {
        if (q.trim().length < 2) { results = null; return@LaunchedEffect }
        delay(350)
        results = Load.Loading
        results = runCatching { Load.Ok(client.search(q.trim())) }.getOrElse { Load.Err(it.message ?: "Fehler") }
    }
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            q, { q = it }, placeholder = { Text("Filme, Serien, Folgen suchen …") }, singleLine = true,
            modifier = Modifier.padding(start = 70.dp, end = 40.dp, top = 18.dp).fillMaxWidth()
        )
        results?.let { r ->
            LoadView(r) { items ->
                if (items.isEmpty()) Text("Nichts gefunden.", Modifier.padding(40.dp), color = Muted)
                else LazyVerticalGrid(
                    columns = GridCells.Adaptive(160.dp), contentPadding = PaddingValues(40.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(22.dp)
                ) { items(items, key = { it.id }) { PosterCard(client, it, 160.dp, false) { nav.open(it) } } }
            }
        }
    }
}

// ---------------- Detailseite ----------------

@Composable
fun DetailScreen(client: Client, id: String, nav: Nav) {
    var reload by remember { mutableStateOf(0) }
    val state by rememberLoad(id, reload) { client.item(id) }
    LoadView(state) { item -> DetailContent(client, item, nav) { reload++ } }
}

@Composable
private fun DetailContent(client: Client, item: Item, nav: Nav, onChanged: () -> Unit) {
    val scope = rememberCoroutineScope()
    var played by remember(item) { mutableStateOf(item.played) }
    var fav by remember(item) { mutableStateOf(item.favorite) }
    val similar by rememberLoad(item.id) { client.similar(item.id) }

    Box(Modifier.fillMaxSize()) {
        Backdrop(client.backdrop(item), 560.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
            Spacer(Modifier.height(200.dp))
            Row(Modifier.padding(horizontal = 40.dp)) {
                Box(Modifier.width(240.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp)).background(NightHigh)) {
                    AsyncImage(client.poster(item), item.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
                Spacer(Modifier.width(32.dp))
                Column(Modifier.weight(1f).padding(top = 40.dp)) {
                    if (item.type == "Episode") Text(
                        "${item.seriesName ?: ""}  ·  Staffel ${item.parentIndex ?: "?"}, Folge ${item.index ?: "?"}",
                        color = Sun, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { item.seriesId?.let { nav.go(Page.Detail(it)) } }
                    )
                    Text(item.name, fontSize = 40.sp, fontWeight = FontWeight.Black)
                    Text(
                        listOfNotNull(
                            item.year?.toString(), item.runtimeMin?.let { fmtMin(it * 60_000L) }, item.officialRating,
                            item.rating?.let { "★ %.1f".format(it) }, if (item.isDisc) "💿 ${item.videoType ?: "Disc"}" else null
                        ).joinToString("   ·   "),
                        color = Muted, modifier = Modifier.padding(top = 4.dp)
                    )
                    if (item.genres.isNotEmpty()) Text(item.genres.joinToString(" · "), color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                    Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (item.isPlayable) {
                            PlayButton(client, item)
                            if (item.resumeMs > 60_000 && !item.isDisc) PlayButton(client, item, fromStart = true, label = "↺ Von vorne")
                        }
                        OutlinedButton(onClick = {
                            scope.launch { runCatching { client.setFavorite(item.id, !fav) }.onSuccess { fav = !fav } }
                        }) { Text(if (fav) "★ Auf meiner Liste" else "☆ Meine Liste") }
                        OutlinedButton(onClick = {
                            scope.launch { runCatching { client.setPlayed(item.id, !played) }.onSuccess { played = !played } }
                        }) { Text(if (played) "✓ Gesehen" else "○ Als gesehen markieren") }
                    }
                    item.overview?.let { Text(it, Modifier.padding(top = 18.dp).widthIn(max = 900.dp), lineHeight = 22.sp, color = Color(0xFFDDDDDD)) }
                    if (Player.localPath(item) != null) Text("📂 Wird direkt von der Freigabe abgespielt", Modifier.padding(top = 10.dp), color = Muted, fontSize = 12.sp)
                }
            }
            if (item.type == "Series") SeriesEpisodes(client, item, nav)
            if (item.type == "BoxSet") {
                val children by rememberLoad(item.id) { client.browse(item, Sort.Year, false, false) }
                (children as? Load.Ok)?.value?.takeIf { it.isNotEmpty() }?.let { SectionTitle("In dieser Sammlung"); PosterRow(client, it, nav, wide = false) }
            }
            (similar as? Load.Ok)?.value?.takeIf { it.isNotEmpty() }?.let { SectionTitle("Ähnliche Titel"); PosterRow(client, it, nav, wide = false) }
        }
    }
}

@Composable
private fun SeriesEpisodes(client: Client, series: Item, nav: Nav) {
    val seasons by rememberLoad(series.id) { client.seasons(series.id) }
    val list = (seasons as? Load.Ok)?.value ?: return
    if (list.isEmpty()) return
    var selected by remember(list) { mutableStateOf(list.firstOrNull { !it.played } ?: list.first()) }
    val episodes by rememberLoad(selected.id) { client.episodes(series.id, selected.id) }

    Row(Modifier.padding(start = 40.dp, top = 30.dp, end = 40.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        list.forEach { s -> Chip(s.name, s.id == selected.id) { selected = s } }
    }
    LoadView(episodes) { eps ->
        Column(Modifier.padding(horizontal = 40.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            eps.forEach { ep -> EpisodeRow(client, ep) { nav.go(Page.Detail(ep.id)) } }
        }
    }
}

@Composable
private fun EpisodeRow(client: Client, ep: Item, onOpen: () -> Unit) {
    var error by remember { mutableStateOf<String?>(null) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(NightSurface).clickable(onClick = onOpen).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(220.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(NightHigh)) {
            AsyncImage(client.wide(ep), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(
                Modifier.align(Alignment.Center).size(46.dp).background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(23.dp))
                    .clickable { error = Player.play(client, ep, if (ep.resumeMs > 60_000) ep.resumeMs else 0L) },
                contentAlignment = Alignment.Center
            ) { Text("▶", color = Sun, fontSize = 20.sp) }
            val pct = ep.playedPercent
            if (!ep.played && pct != null && pct > 0) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth((pct / 100).toFloat()).height(4.dp).background(Sun))
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text("${ep.index ?: ""}. ${ep.name}", fontWeight = FontWeight.Bold)
            Text(listOfNotNull(ep.runtimeMin?.let { "$it Min." }, if (ep.played) "✓ gesehen" else null).joinToString(" · "), color = Muted, fontSize = 12.sp)
            ep.overview?.let { Text(it, maxLines = 3, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, color = Color(0xFFCCCCCC)) }
        }
    }
    error?.let { msg ->
        AlertDialog(onDismissRequest = { error = null }, title = { Text("Abspielen nicht möglich") }, text = { Text(msg) },
            confirmButton = { TextButton(onClick = { error = null }) { Text("OK") } })
    }
}

// ---------------- Einstellungen ----------------

@Composable
fun SettingsScreen(client: Client, onLogout: () -> Unit, onChanged: () -> Unit) {
    var vlc by remember { mutableStateOf(Store.vlcPath ?: "") }
    var from by remember { mutableStateOf(Store.pathFrom ?: "") }
    var to by remember { mutableStateOf(Store.pathTo ?: "") }
    var full by remember { mutableStateOf(Store.fullscreen) }
    var saved by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 40.dp, end = 40.dp, top = 22.dp, bottom = 40.dp).widthIn(max = 760.dp)) {
        Text("⚙ Einstellungen", fontSize = 28.sp, fontWeight = FontWeight.Bold)

        SettingsCard("🎬 Player (VLC)") {
            Text("Gefunden: " + (Player.findVlc() ?: "– nicht gefunden –"), color = Muted, fontSize = 13.sp)
            OutlinedTextField(vlc, { vlc = it }, label = { Text("Eigener Pfad zu vlc.exe (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(full, { full = it })
                Text("Im Vollbild starten")
            }
        }

        SettingsCard("📂 Direkt von der Freigabe abspielen (Pfad-Ersetzung)") {
            Text(
                "Liegen deine Filme auf einer Netzwerkfreigabe, spielt VLC die Dateien direkt ab – ohne Umweg über den Server " +
                    "und mit echten DVD-/Blu-ray-Menüs (auch bei Ordnern mit VIDEO_TS/BDMV).",
                color = Muted, fontSize = 13.sp
            )
            OutlinedTextField(from, { from = it }, label = { Text("Pfad auf dem Server, z. B. /mnt/media") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(to, { to = it }, label = { Text("Pfad unter Windows, z. B. \\\\NAS\\media oder Z:\\") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }

        Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = {
                Store.vlcPath = vlc.trim().ifEmpty { null }
                Store.pathFrom = from.trim().ifEmpty { null }
                Store.pathTo = to.trim().ifEmpty { null }
                Store.fullscreen = full
                saved = true
            }) { Text("Speichern", fontWeight = FontWeight.Bold) }
            if (saved) Text("✓ Gespeichert", color = Sun)
        }

        SettingsCard("👤 Konto") {
            Text("${Store.userName} auf ${client.baseUrl} (${if (client.isJellyfin) "Jellyfin" else "Emby"})", color = Muted, fontSize = 13.sp)
            OutlinedButton(onClick = onLogout) { Text("Abmelden") }
        }

        SettingsCard("ℹ Über") {
            Text("Sunflix für Windows · Version $APP_VERSION", color = Muted, fontSize = 13.sp)
            Text("Tasten: Esc = zurück · F11 = Vollbild", color = Muted, fontSize = 13.sp)
        }
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.padding(top = 16.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(NightSurface).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        content()
    }
}
