package com.example.sunflix

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.sunflix.ui.tvFocus
import com.example.sunflix.ui.crystalGlass
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.data.SessionStore
import com.example.sunflix.ui.AiScreen
import com.example.sunflix.ui.DetailScreen
import com.example.sunflix.ui.FolderScreen
import com.example.sunflix.ui.HomeScreen
import com.example.sunflix.ui.LoginScreen
import com.example.sunflix.ui.ProfilePickerScreen
import com.example.sunflix.ui.SceneSearchScreen
import com.example.sunflix.ui.SearchScreen
import com.example.sunflix.ui.SettingsScreen
import com.example.sunflix.ui.theme.Night
import com.example.sunflix.ui.theme.NightSurface
import com.example.sunflix.ui.theme.SunYellow
import com.example.sunflix.ui.theme.SkinState

// Gemeinsamer App-Aufbau (Android und Windows)

/** Bildschirme innerhalb eines Reiters. */
sealed interface Screen {
    data object Favorites : Screen
    data object League : Screen
    data object Quality : Screen
    data class Bingo(val id: String) : Screen
    data object Root : Screen
    data class Folder(val id: String, val title: String, val type: String?, val collectionType: String?) : Screen
    data class Detail(val id: String) : Screen
    data class Series(val id: String, val season: Int? = null) : Screen
    data class Ai(val query: String) : Screen
    data class Scene(val id: String) : Screen
    data object ServerStatus : Screen
    data class PersonPage(val id: String, val name: String) : Screen
    data object GapFinder : Screen
    data object Doctor : Screen
    data object Layout : Screen
    data class Quiz(val id: String) : Screen
    data object Achievements : Screen
    data object Users : Screen
    data class Images(val id: String, val type: String) : Screen
    data object Collections : Screen
    data object Cleanup : Screen
    data object ServerTools : Screen
    data class DiscoverPage(val target: com.example.sunflix.ui.DiscoverTarget) : Screen
}

enum class Tab(val label: String, val icon: String) {
    Home("Start", "🏠"),
    Search("Suche", "🔍"),
    Discover("Entdecken", "🧭"),
    Ai("KI", "✨"),
    Tv("TV", "📺"),
    YouTube("YouTube", "▶️"),
    Downloads("Downloads", "⬇️"),
    Settings("Einstellungen", "⚙️"),
}

@Composable
fun SunflixApp(store: SessionStore) {
    com.example.sunflix.ui.SetupImageLoader()
    // „Wer schaut?“ beim Start, wenn mehrere Profile gespeichert sind
    var picking by remember { mutableStateOf(store.pickerOnStart && store.profiles().size > 1) }
    var addingUser by remember { mutableStateOf(false) }
    var client by remember { mutableStateOf(if (picking) null else store.client()) }
    val current = client

    when {
        addingUser || (current == null && !picking && store.profiles().isEmpty()) -> LoginScreen(
            store,
            onCancel = if (store.profiles().isNotEmpty()) ({ addingUser = false; picking = true }) else null,
        ) {
            client = it
            addingUser = false
            picking = false
        }
        picking || current == null -> ProfilePickerScreen(
            store,
            onPicked = { client = it; picking = false },
            onOtherUser = { addingUser = true },
        )
        else -> {
            // Beim Ein-/Ausschalten des Kinder-Modus bzw. Profilwechsel alles neu laden
            androidx.compose.runtime.key(current.userId, com.example.sunflix.data.KidsMode.active, com.example.sunflix.data.KidsMode.maxAge) {
                LoggedInApp(
                    client = current,
                    store = store,
                    onLogout = {
                        store.logout()
                        client = null
                        picking = store.profiles().isNotEmpty()
                    },
                    onSwitchProfile = {
                        client = null
                        picking = true
                    }
                )
            }
        }
    }
}

@Composable
private fun LoggedInApp(client: EmbyClient, store: SessionStore, onLogout: () -> Unit, onSwitchProfile: () -> Unit) {
    // Admin-Rechte prüfen; Admins holen ihre Schlüssel (Seerr, Sonarr …) vom Server
    val appContext = androidx.compose.ui.platform.LocalContext.current
    remember(client) { com.example.sunflix.data.AdminState.init(appContext, client); com.example.sunflix.data.HttpCache.init(appContext); true }
    com.example.sunflix.ui.CrashDialog()
    com.example.sunflix.ui.DeletePromptHost()
    androidx.compose.runtime.LaunchedEffect(client) {
        com.example.sunflix.data.HttpCache.init(appContext)
        // Lokale oder externe Adresse? Ggf. Server wecken
        runCatching { if (com.example.sunflix.data.ServerAddress.check(appContext, client.baseUrl)) com.example.sunflix.data.DataRefresh.bump() }
        runCatching {
            com.example.sunflix.data.AdminState.refresh(appContext, client)
            com.example.sunflix.data.ConfigSync.pull(appContext, client)
        }
        // Sunflix-Plugin auf dem Server? Dann laufen KI & Dienste darüber
        runCatching { com.example.sunflix.data.ServerPlugin.detect(client, com.example.sunflix.data.Settings(appContext).sunflixServer) }
        // 🎄 In der Weihnachtszeit fehlende Weihnachtsfilme nachladen und einsortieren
        runCatching { com.example.sunflix.data.Christmas.autoRun(appContext, client) }
    }

    // Reiter in eigener Reihenfolge; „Einstellungen“ bleibt immer sichtbar
    val visibleTabs = com.example.sunflix.data.AppLayout
        .merge(com.example.sunflix.data.AppLayout.tabs, Tab.entries.map { it.name })
        .filter { it.visible || it.id == Tab.Settings.name }
        .mapNotNull { e -> Tab.entries.firstOrNull { it.name == e.id } }
    var tab by remember(client) { mutableStateOf(visibleTabs.firstOrNull() ?: Tab.Home) }
    androidx.compose.runtime.LaunchedEffect(visibleTabs) {
        if (visibleTabs.isNotEmpty() && tab !in visibleTabs) tab = visibleTabs.first()
    }
    val activeTab = if (tab in visibleTabs) tab else visibleTabs.firstOrNull() ?: Tab.Home
    // Jeder Reiter hat seinen eigenen Rückwärts-Stapel
    val stacks = remember(client) { Tab.entries.associateWith { mutableStateListOf<Screen>(Screen.Root) } }
    val stack = stacks.getValue(activeTab)

    val push: (Screen) -> Unit = { stack.add(it) }
    val pop: () -> Unit = { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    val open: (EmbyItem) -> Unit = { item ->
        push(
            when {
                // Serien und Staffeln: Staffel-Übersicht wie in Emby
                item.type == "Series" -> Screen.Series(item.id)
                item.type == "Season" && item.seriesId != null -> Screen.Series(item.seriesId, item.indexNumber)
                item.isFolder -> Screen.Folder(item.id, item.name, item.type, item.collectionType)
                else -> Screen.Detail(item.id)
            }
        )
    }

    // Neue Version auf GitHub? (höchstens 1× am Tag)
    com.example.sunflix.ui.AutoUpdateCheck()

    // Aus Widget/Benachrichtigung: Titel direkt öffnen
    val deepLink = com.example.sunflix.data.DeepLink.itemId
    androidx.compose.runtime.LaunchedEffect(deepLink) {
        if (deepLink != null) {
            tab = Tab.Home
            stacks.getValue(Tab.Home).add(Screen.Detail(deepLink))
            com.example.sunflix.data.DeepLink.itemId = null
        }
    }

    // App-Kurzbefehl: passenden Reiter öffnen
    val shortcutTab = com.example.sunflix.data.DeepLink.tab
    androidx.compose.runtime.LaunchedEffect(shortcutTab) {
        if (shortcutTab != null) {
            Tab.entries.firstOrNull { it.name == shortcutTab }?.takeIf { it in visibleTabs }?.let { tab = it }
            com.example.sunflix.data.DeepLink.tab = null
        }
    }

    BackHandler(enabled = stack.size > 1 || activeTab != visibleTabs.first()) {
        if (stack.size > 1) pop() else tab = visibleTabs.first()
    }

    // Ganz vorn: App nur beenden, wenn 5× schnell hintereinander Zurück gedrückt wird
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var backTimes by remember { mutableStateOf(listOf<Long>()) }
    BackHandler(enabled = com.example.sunflix.data.Platform.backExits && !(stack.size > 1 || activeTab != visibleTabs.first())) {
        val now = System.currentTimeMillis()
        backTimes = (backTimes + now).filter { now - it < 2500 }
        val left = 5 - backTimes.size
        if (left <= 0) {
            backTimes = emptyList()
            com.example.sunflix.data.Platform.exitApp(ctx)
        } else android.widget.Toast.makeText(ctx, "Noch ${left}× Zurück zum Beenden", android.widget.Toast.LENGTH_SHORT).show()
    }

    // Tablet / Fernseher: Reiter als Seitenleiste links
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val isTv = (config.uiMode and android.content.res.Configuration.UI_MODE_TYPE_MASK) ==
        android.content.res.Configuration.UI_MODE_TYPE_TELEVISION
    val sideRail = isTv || config.screenWidthDp >= 840

    // Jede Seite im Rückwärts-Stapel behält Scroll-Position und Inhalt, bis sie mit „Zurück“ verlassen wird
    val savedStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val memories = remember(client) { HashMap<String, com.example.sunflix.ui.ScreenMemory>() }
    androidx.compose.runtime.LaunchedEffect(client) {
        var before = emptySet<String>()
        androidx.compose.runtime.snapshotFlow {
            stacks.flatMap { (t, s) -> s.mapIndexed { i, screen -> screenKey(t, i + 1, screen) } }.toSet()
        }.collect { now ->
            (before - now).forEach { savedStates.removeState(it); memories.remove(it) }
            before = now
        }
    }

    val screens: @Composable (Modifier) -> Unit = { mod -> Box(mod) {
        // Fließende Übergänge zwischen den Bildschirmen
        androidx.compose.animation.AnimatedContent(
            targetState = Triple(activeTab, stack.size, stack.last()),
            transitionSpec = { screenTransition(initialState.first == targetState.first, targetState.second >= initialState.second) },
            label = "screen",
        ) { (tabNow, depth, screen) ->
            val pageKey = screenKey(tabNow, depth, screen)
            val memory = remember { memories.getOrPut(pageKey) { com.example.sunflix.ui.ScreenMemory() }.enter() }
            savedStates.SaveableStateProvider(pageKey) { androidx.compose.runtime.CompositionLocalProvider(com.example.sunflix.ui.LocalScreenMemory provides memory) {
            when (screen) {
                Screen.Root -> when (tabNow) {
                    Tab.Home -> HomeScreen(
                        client, open, onSwitchProfile = onSwitchProfile, profileName = store.userName,
                        onAchievements = { push(Screen.Achievements) },
                        onFavorites = { push(Screen.Favorites) },
                        onLeague = { push(Screen.League) },
                        onVoice = { com.example.sunflix.data.DeepLink.voice = true; com.example.sunflix.data.DeepLink.tab = Tab.Search.name }
                    )
                    Tab.Search -> SearchScreen(client, open, onBack = null)
                    Tab.Ai -> AiScreen(client, open)
                    Tab.Discover -> com.example.sunflix.ui.DiscoverScreen(
                        onOpenLibraryItem = { push(Screen.Detail(it)) },
                        onNavigate = { push(Screen.DiscoverPage(it)) }
                    )
                    Tab.Tv -> com.example.sunflix.ui.TvScreen(client)
                    Tab.YouTube -> com.example.sunflix.ui.YouTubeScreen()
                    Tab.Downloads -> com.example.sunflix.ui.DownloadsScreen()
                    Tab.Settings -> SettingsScreen(client, store, onLogout, onSwitchProfile = onSwitchProfile, onServerStatus = { push(Screen.ServerStatus) },
                        onGapFinder = { push(Screen.GapFinder) }, onDoctor = { push(Screen.Doctor) },
                        onLayout = { push(Screen.Layout) }, onAchievements = { push(Screen.Achievements) },
                        onUsers = { push(Screen.Users) },
                        onAdminTool = { tool ->
                            push(
                                when (tool) {
                                    "collections" -> Screen.Collections
                                    "cleanup" -> Screen.Cleanup
                                    "quality" -> Screen.Quality
                                    else -> Screen.ServerTools
                                }
                            )
                        })
                }
                is Screen.Folder -> FolderScreen(client, screen, open, onBack = pop)
                is Screen.Series -> com.example.sunflix.ui.SeriesScreen(
                    client, screen.id, screen.season, onBack = pop,
                    onEpisode = { push(Screen.Detail(it.id)) },
                    onPerson = { p -> push(Screen.PersonPage(p.id, p.name)) }
                )
                is Screen.Detail -> DetailScreen(
                    client, screen.id, onBack = pop,
                    onSimilar = { item ->
                        val title = if (item.type == "Episode") item.seriesName ?: item.name else item.name
                        push(Screen.Ai("Etwas Ähnliches wie „$title“${item.year?.let { " ($it)" } ?: ""}"))
                    },
                    onSceneSearch = { item -> push(Screen.Scene(item.id)) },
                    onPerson = { p -> push(Screen.PersonPage(p.id, p.name)) },
                    onQuiz = { item -> push(Screen.Quiz(item.id)) },
                    onBingo = { item -> push(Screen.Bingo(item.id)) },
                    onImages = { item, type -> push(Screen.Images(item.id, type)) }
                )
                is Screen.Ai -> AiScreen(client, open, initialQuery = screen.query, onBack = pop)
                is Screen.Scene -> SceneSearchScreen(client, screen.id, onBack = pop)
                is Screen.PersonPage -> com.example.sunflix.ui.PersonScreen(client, screen.id, screen.name, open, onBack = pop)
                Screen.ServerStatus -> com.example.sunflix.ui.ServerStatusScreen(client, onBack = pop)
                Screen.GapFinder -> com.example.sunflix.ui.GapFinderScreen(client, onBack = pop)
                Screen.Doctor -> com.example.sunflix.ui.DoctorScreen(client, open, onBack = pop)
                Screen.Layout -> com.example.sunflix.ui.LayoutScreen(client, onBack = pop)
                is Screen.Quiz -> com.example.sunflix.ui.QuizScreen(client, screen.id, onBack = pop)
                is Screen.Bingo -> com.example.sunflix.ui.BingoScreen(client, screen.id, onBack = pop)
                Screen.League -> com.example.sunflix.ui.LeagueScreen(onBack = pop)
                Screen.Quality -> com.example.sunflix.ui.QualityScreen(onBack = pop)
                Screen.Achievements -> com.example.sunflix.ui.AchievementsScreen(client, onBack = pop)
                Screen.Favorites -> com.example.sunflix.ui.FavoritesScreen(client, onOpen = open, onPerson = { p -> push(Screen.PersonPage(p.id, p.name)) }, onBack = pop)
                Screen.Users -> com.example.sunflix.ui.UserAdminScreen(client, onBack = pop)
                is Screen.Images -> com.example.sunflix.ui.ImagePickerScreen(client, screen.id, screen.type, onBack = pop)
                Screen.Collections -> com.example.sunflix.ui.CollectionsScreen(client, onBack = pop)
                Screen.Cleanup -> com.example.sunflix.ui.CleanupScreen(client, onBack = pop)
                Screen.ServerTools -> com.example.sunflix.ui.ServerToolsScreen(client, onBack = pop)
                is Screen.DiscoverPage -> when (screen.target) {
                    com.example.sunflix.ui.DiscoverTarget.Requests ->
                        com.example.sunflix.ui.RequestsScreen(onOpenLibraryItem = { push(Screen.Detail(it)) }, onBack = pop)
                    com.example.sunflix.ui.DiscoverTarget.Downloads -> com.example.sunflix.ui.SabScreen(onBack = pop)
                    com.example.sunflix.ui.DiscoverTarget.Calendar -> com.example.sunflix.ui.CalendarScreen(onBack = pop)
                    com.example.sunflix.ui.DiscoverTarget.Storage -> com.example.sunflix.ui.StorageScreen(onBack = pop)
                    com.example.sunflix.ui.DiscoverTarget.Wishlist -> com.example.sunflix.ui.WishlistScreen(client, onBack = pop)
                }
            }
            } }
        }
    } }

    val tabClick: (Tab) -> Unit = { t ->
        // Erneutes Tippen auf den aktiven Reiter springt an dessen Anfang
        if (tab == t) stacks.getValue(t).let { s -> while (s.size > 1) s.removeAt(s.lastIndex) }
        tab = t
    }

    // Android-TV: Seitenleiste eingeklappt, öffnet sich erst mit „ganz nach links“ auf der Fernbedienung
    // Bibliotheken (Filme, Serien, Dokus …) direkt in der Seitenleiste
    val libraries by com.example.sunflix.ui.rememberCachedLoad(client, cached = { client.offline().libraries() }) { client.libraries() }
    val libs: List<EmbyItem> = when (val l = libraries) { is com.example.sunflix.ui.Load.Ok -> l.value; else -> emptyList() }
    val openLibrary: (EmbyItem) -> Unit = { lib ->
        stacks.getValue(Tab.Home).let { s ->
            while (s.size > 1) s.removeAt(s.lastIndex)
            s.add(Screen.Folder(lib.id, lib.name, lib.type, lib.collectionType))
        }
        tab = Tab.Home
    }
    val currentLibrary = (stacks.getValue(Tab.Home).lastOrNull() as? Screen.Folder)?.id?.takeIf { tab == Tab.Home }

    val crystal = com.example.sunflix.ui.isCrystal
    if (sideRail && isTv) {
        val contentFocus = remember { FocusRequester() }
        val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
        var moveToContentTick by remember { androidx.compose.runtime.mutableIntStateOf(0) }
        androidx.compose.runtime.LaunchedEffect(moveToContentTick) {
            if (moveToContentTick > 0) {
                kotlinx.coroutines.delay(90)
                if (!runCatching { contentFocus.requestFocus() }.getOrDefault(false)) {
                    focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Right)
                }
            }
        }
        Box(Modifier.fillMaxSize()) {
            screens(Modifier.fillMaxSize().padding(start = 20.dp).focusRequester(contentFocus).focusGroup())
            TvRail(
                visibleTabs, activeTab, tabClick, libs, currentLibrary, openLibrary,
                onExitRail = { moveToContentTick++ },
                contentFocus = contentFocus,
                modifier = Modifier.align(Alignment.CenterStart)
            )
        }
    } else if (sideRail) Row(Modifier.fillMaxSize()) {
        SideRail(visibleTabs, activeTab, tabClick, libs, currentLibrary, openLibrary)
        if (!crystal) Box(Modifier.fillMaxHeight().width(1.dp).background(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.08f)))
        screens(Modifier.weight(1f).fillMaxHeight())
    } else if (crystal) Column(Modifier.fillMaxSize()) {
        // Schwebende Glas-Leiste: der Inhalt läuft darüber weich ins Schwarze aus
        Box(Modifier.weight(1f).fillMaxWidth()) {
            screens(Modifier.fillMaxSize())
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(26.dp).background(
                androidx.compose.ui.graphics.Brush.verticalGradient(listOf(androidx.compose.ui.graphics.Color.Transparent, MaterialTheme.colorScheme.background))
            ))
        }
        com.example.sunflix.ui.CrystalTabBar(
            visibleTabs.map { t -> com.example.sunflix.ui.CrystalTab(com.example.sunflix.ui.glyphForTab(t.name), t.label, activeTab == t) { tabClick(t) } },
            Modifier.navigationBarsPadding()
        )
    } else Column(Modifier.fillMaxSize()) {
        screens(Modifier.weight(1f).fillMaxWidth())
        Box(Modifier.fillMaxWidth().height(1.dp).background(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.08f)))
        // Schmale, edle Reiterleiste unten
        Row(
            Modifier
                .fillMaxWidth()
                .background(NightSurface)
                .navigationBarsPadding()
                .height(56.dp)
                .padding(horizontal = 4.dp)
        ) {
            visibleTabs.forEach { t ->
                val selected = activeTab == t
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(vertical = 4.dp, horizontal = 2.dp)
                        .background(
                            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else androidx.compose.ui.graphics.Color.Transparent,
                            androidx.compose.foundation.shape.RoundedCornerShape(10.dp)
                        )
                        .tvFocus(androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
                        .clickable { tabClick(t) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(t.icon, fontSize = if (selected) 19.sp else 17.sp)
                    Text(
                        t.label,
                        fontSize = 10.sp,
                        maxLines = 1,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                    )
                }
            }
        }
    }
}

/** Eindeutiger Schlüssel einer Seite: Reiter + Tiefe im Stapel + Inhalt */
private fun screenKey(tab: Tab, depth: Int, screen: Screen) = "${tab.name}/$depth/$screen"

/** Übergang: vorwärts gleitet die neue Seite herein und wächst leicht („fliegt“), zurück umgekehrt. */
private fun screenTransition(sameTab: Boolean, forward: Boolean): androidx.compose.animation.ContentTransform {
    val a = androidx.compose.animation.core.tween<Float>(320)
    if (!sameTab) return androidx.compose.animation.fadeIn(a) togetherWith androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(180))
    return if (forward) {
        (androidx.compose.animation.fadeIn(a) + androidx.compose.animation.scaleIn(a, initialScale = 0.92f) +
            androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.tween(320)) { it / 6 }) togetherWith
            androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(200))
    } else {
        (androidx.compose.animation.fadeIn(a) + androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.tween(320)) { -it / 6 }) togetherWith
            (androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(200)) + androidx.compose.animation.scaleOut(a, targetScale = 0.94f))
    }
}

private fun libraryIcon(lib: EmbyItem) = if (lib.type == "BoxSet" && lib.name == com.example.sunflix.data.Christmas.COLLECTION) "🎄" else when (lib.collectionType) {
    "movies" -> "🎬"; "tvshows" -> "📺"; "music" -> "🎵"; "boxsets" -> "📚"; "homevideos" -> "📹"; "livetv" -> "📡"; else -> "📁"
}

/** Ein Eintrag der Seitenleiste (Symbol + Name) */
@Composable
private fun RailEntry(
    icon: String,
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    glyph: com.example.sunflix.ui.Glyph = com.example.sunflix.ui.Glyph.Folder,
    onClick: () -> Unit,
) {
    if (com.example.sunflix.ui.isCrystal) {
        com.example.sunflix.ui.CrystalRailEntry(glyph, label, selected, modifier, onClick)
        return
    }
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
    val accent = MaterialTheme.colorScheme.primary
    Row(
        modifier.fillMaxWidth()
            .tvFocus(shape)
            .clickable(onClick = onClick)
            .background(if (selected) accent.copy(alpha = 0.16f) else androidx.compose.ui.graphics.Color.Transparent, shape)
            .border(1.dp, if (selected) accent.copy(alpha = 0.40f) else androidx.compose.ui.graphics.Color.Transparent, shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(icon, fontSize = 18.sp)
        Spacer(Modifier.width(12.dp))
        Text(
            label,
            fontSize = 15.sp,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            color = if (selected) accent else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.90f),
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}

/** Reiter und Bibliotheken – gemeinsamer Inhalt beider Seitenleisten */
@Composable
private fun RailContent(
    tabs: List<Tab>, current: Tab, onClick: (Tab) -> Unit,
    libraries: List<EmbyItem>, currentLibrary: String?, onLibrary: (EmbyItem) -> Unit,
    activeFocus: FocusRequester? = null,
    /** Ziel für „Rechts“ auf der Fernbedienung; die schwebende Leiste überlappt den Inhalt, die normale Suche fände nichts */
    rightTarget: FocusRequester? = null,
    afterClick: () -> Unit = {},
) {
    val exit: Modifier = if (rightTarget != null) Modifier.focusProperties { right = rightTarget } else Modifier
    val crystal = com.example.sunflix.ui.isCrystal
    if (crystal) Text("Sunflix", fontSize = 24.sp, letterSpacing = (-0.5).sp, fontWeight = FontWeight.Bold,
        color = androidx.compose.ui.graphics.Color.White, modifier = Modifier.padding(start = 12.dp, top = 4.dp, bottom = 10.dp))
    else Text("☀ SUNFLIX", fontSize = 18.sp, color = SunYellow, fontWeight = FontWeight.Black, modifier = Modifier.padding(start = 10.dp, bottom = 10.dp))
    tabs.forEach { t ->
        val selected = t == current && currentLibrary == null
        RailEntry(
            t.icon, t.label, selected,
            modifier = exit.then(if (selected && activeFocus != null) Modifier.focusRequester(activeFocus) else Modifier),
            glyph = com.example.sunflix.ui.glyphForTab(t.name)
        ) { onClick(t); afterClick() }
    }
    if (libraries.isNotEmpty()) {
        Text(if (crystal) "Mediathek" else "MEDIATHEK", fontSize = 11.sp, letterSpacing = 1.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 12.dp, top = 14.dp, bottom = 4.dp))
        libraries.forEach { lib ->
            val selected = lib.id == currentLibrary
            RailEntry(
                libraryIcon(lib), lib.name, selected,
                modifier = exit.then(if (selected && activeFocus != null) Modifier.focusRequester(activeFocus) else Modifier),
                glyph = com.example.sunflix.ui.glyphForLibrary(lib)
            ) { onLibrary(lib); afterClick() }
        }
    }
}

/** Seitenleiste für Tablet und PC: Reiter plus Bibliotheken (Filme, Serien …). */
@Composable
private fun SideRail(
    tabs: List<Tab>, current: Tab, onClick: (Tab) -> Unit,
    libraries: List<EmbyItem>, currentLibrary: String?, onLibrary: (EmbyItem) -> Unit,
) {
    Column(
        (if (com.example.sunflix.ui.isCrystal) Modifier.fillMaxHeight().padding(start = 12.dp, top = 12.dp, bottom = 12.dp).width(218.dp)
            .crystalGlass(androidx.compose.foundation.shape.RoundedCornerShape(26.dp))
        else Modifier.fillMaxHeight().width(210.dp).background(NightSurface))
            .verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(vertical = 14.dp, horizontal = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) { RailContent(tabs, current, onClick, libraries, currentLibrary, onLibrary) }
}

/** Einklappbare Seitenleiste für den Fernseher: schmaler Streifen, klappt bei Fokus auf. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TvRail(
    tabs: List<Tab>, current: Tab, onClick: (Tab) -> Unit,
    libraries: List<EmbyItem>, currentLibrary: String?, onLibrary: (EmbyItem) -> Unit,
    onExitRail: () -> Unit,
    contentFocus: FocusRequester,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    val activeFocus = remember { FocusRequester() }
    val width by androidx.compose.animation.core.animateDpAsState(if (open) (if (com.example.sunflix.ui.isCrystal) 264.dp else 244.dp) else 16.dp, label = "rail")
    BackHandler(enabled = open) { onExitRail() }
    val crystal = com.example.sunflix.ui.isCrystal
    Box(
        (if (crystal) modifier.fillMaxHeight().width(width).padding(start = if (open) 14.dp else 0.dp, top = if (open) 14.dp else 0.dp, bottom = if (open) 14.dp else 0.dp)
            .then(if (open) Modifier.crystalGlass(androidx.compose.foundation.shape.RoundedCornerShape(30.dp), strong = true) else Modifier)
        else modifier.fillMaxHeight().width(width)
            .background(
                if (open) androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(NightSurface, NightSurface.copy(alpha = 0.96f)))
                else androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(SunYellow.copy(alpha = 0.35f), androidx.compose.ui.graphics.Color.Transparent))
            ))
            .clipToBounds()
            .onFocusChanged { open = it.hasFocus }
            .focusProperties { onEnter = { activeFocus.requestFocus() } }
    ) {
        // Zugeklappt: kleiner Griff am Rand
        if (crystal && !open) Box(
            Modifier.align(Alignment.CenterStart).padding(start = 5.dp).width(4.dp).height(64.dp)
                .background(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.45f), androidx.compose.foundation.shape.CircleShape)
        )
        Column(
            Modifier.fillMaxHeight().width(if (crystal) 250.dp else 244.dp)
                // zugeklappt unsichtbar, aber weiter per Fernbedienung erreichbar
                .then(if (crystal && !open) Modifier.graphicsLayer { alpha = 0f } else Modifier)
                .verticalScroll(androidx.compose.foundation.rememberScrollState())
                .padding(vertical = 18.dp, horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Nach der Auswahl erst nach dem Rendern des neuen Reiters zurück in den Inhalt springen
            RailContent(tabs, current, onClick, libraries, currentLibrary, onLibrary, activeFocus = activeFocus, rightTarget = contentFocus.takeIf { crystal }, afterClick = onExitRail)
        }
    }
}
