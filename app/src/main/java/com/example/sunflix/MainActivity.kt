package com.example.sunflix

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.sunflix.player.enterFullscreen
import com.example.sunflix.ui.tvFocus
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

class MainActivity : ComponentActivity() {

    companion object {
        /** Item, das beim Start direkt geöffnet werden soll (aus Widget oder Benachrichtigung). */
        const val EXTRA_OPEN_ITEM = "openItemId"
    }

    private val notificationPermission =
        registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_OPEN_ITEM)?.let { com.example.sunflix.data.DeepLink.itemId = it }
        intent.getStringExtra("tab")?.let { com.example.sunflix.data.DeepLink.tab = it }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent?.getStringExtra(EXTRA_OPEN_ITEM)?.let { com.example.sunflix.data.DeepLink.itemId = it }
        intent?.getStringExtra("tab")?.let { com.example.sunflix.data.DeepLink.tab = it }
        val showSplash = savedInstanceState == null && com.example.sunflix.data.Settings(this).startAnimation
        // Hintergrund-Job für neue Filme + Widget
        com.example.sunflix.data.BackgroundSync.schedule(this)
        if (android.os.Build.VERSION.SDK_INT >= 33 && com.example.sunflix.data.Settings(this).notifyNew &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
        enableEdgeToEdge()
        enterFullscreen()
        com.example.sunflix.data.ServerKind.init(this)
        val store = SessionStore(this)
        SkinState.setting = com.example.sunflix.data.Settings(this).skin
        com.example.sunflix.data.KidsMode.load(com.example.sunflix.data.Settings(this))
        com.example.sunflix.data.AppLayout.load(this)
        setContent {
            com.example.sunflix.ui.theme.SunflixTheme(
                if (com.example.sunflix.data.KidsMode.active) com.example.sunflix.ui.theme.Skins.Kids
                else com.example.sunflix.ui.rememberAnimatedSkin(SkinState.current)
            ) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Box(Modifier.fillMaxSize()) {
                        SunflixApp(store)
                        // Start-Animation mit Klang
                        var splash by remember { mutableStateOf(showSplash) }
                        if (splash) com.example.sunflix.ui.SplashOverlay { splash = false }
                        // Effekt des Skins: Schnee, Feuerwerk oder Kino-Vorhang (lassen Berührungen durch)
                        if (!com.example.sunflix.data.KidsMode.active) com.example.sunflix.ui.SkinEffect(SkinState.current)
                    }
                }
            }
        }
    }

    /** Immer Vollbild – auch nach Tastatur, Dialogen oder App-Wechsel. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enterFullscreen()
    }
}

/** Bildschirme innerhalb eines Reiters. */
sealed interface Screen {
    data object Root : Screen
    data class Folder(val id: String, val title: String, val type: String?, val collectionType: String?) : Screen
    data class Detail(val id: String) : Screen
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
    Downloads("Downloads", "⬇️"),
    Settings("Einstellungen", "⚙️"),
}

@Composable
fun SunflixApp(store: SessionStore) {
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
    // Reiter in eigener Reihenfolge; „Einstellungen“ bleibt immer sichtbar
    val visibleTabs = com.example.sunflix.data.AppLayout
        .merge(com.example.sunflix.data.AppLayout.tabs, Tab.entries.map { it.name })
        .filter { it.visible || it.id == Tab.Settings.name }
        .mapNotNull { e -> Tab.entries.firstOrNull { it.name == e.id } }
    var tab by remember(client) { mutableStateOf(visibleTabs.firstOrNull() ?: Tab.Home) }
    if (tab !in visibleTabs) tab = visibleTabs.first()
    // Jeder Reiter hat seinen eigenen Rückwärts-Stapel
    val stacks = remember(client) { Tab.entries.associateWith { mutableStateListOf<Screen>(Screen.Root) } }
    val stack = stacks.getValue(tab)

    val push: (Screen) -> Unit = { stack.add(it) }
    val pop: () -> Unit = { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    val open: (EmbyItem) -> Unit = { item ->
        push(
            if (item.isFolder) Screen.Folder(item.id, item.name, item.type, item.collectionType)
            else Screen.Detail(item.id)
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

    BackHandler(enabled = stack.size > 1 || tab != visibleTabs.first()) {
        if (stack.size > 1) pop() else tab = visibleTabs.first()
    }

    // Tablet / Fernseher: Reiter als Seitenleiste links
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val isTv = (config.uiMode and android.content.res.Configuration.UI_MODE_TYPE_MASK) ==
        android.content.res.Configuration.UI_MODE_TYPE_TELEVISION
    val sideRail = isTv || config.screenWidthDp >= 840

    val screens: @Composable (Modifier) -> Unit = { mod -> Box(mod) {
        // Fließende Übergänge zwischen den Bildschirmen
        androidx.compose.animation.AnimatedContent(
            targetState = Triple(tab, stack.size, stack.last()),
            transitionSpec = { screenTransition(initialState.first == targetState.first, targetState.second >= initialState.second) },
            label = "screen",
        ) { (tabNow, _, screen) ->
            when (screen) {
                Screen.Root -> when (tabNow) {
                    Tab.Home -> HomeScreen(
                        client, open, onSwitchProfile = onSwitchProfile, profileName = store.userName,
                        onAchievements = { push(Screen.Achievements) }
                    )
                    Tab.Search -> SearchScreen(client, open, onBack = null)
                    Tab.Ai -> AiScreen(client, open)
                    Tab.Discover -> com.example.sunflix.ui.DiscoverScreen(
                        onOpenLibraryItem = { push(Screen.Detail(it)) },
                        onNavigate = { push(Screen.DiscoverPage(it)) }
                    )
                    Tab.Tv -> com.example.sunflix.ui.TvScreen(client)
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
                                    else -> Screen.ServerTools
                                }
                            )
                        })
                }
                is Screen.Folder -> FolderScreen(client, screen, open, onBack = pop)
                is Screen.Detail -> DetailScreen(
                    client, screen.id, onBack = pop,
                    onSimilar = { item ->
                        val title = if (item.type == "Episode") item.seriesName ?: item.name else item.name
                        push(Screen.Ai("Etwas Ähnliches wie „$title“${item.year?.let { " ($it)" } ?: ""}"))
                    },
                    onSceneSearch = { item -> push(Screen.Scene(item.id)) },
                    onPerson = { p -> push(Screen.PersonPage(p.id, p.name)) },
                    onQuiz = { item -> push(Screen.Quiz(item.id)) },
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
                Screen.Achievements -> com.example.sunflix.ui.AchievementsScreen(client, onBack = pop)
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
        }
    } }

    val tabClick: (Tab) -> Unit = { t ->
        // Erneutes Tippen auf den aktiven Reiter springt an dessen Anfang
        if (tab == t) stacks.getValue(t).let { s -> while (s.size > 1) s.removeAt(s.lastIndex) }
        tab = t
    }

    if (sideRail) Row(Modifier.fillMaxSize()) {
        SideRail(visibleTabs, tab, tabClick)
        screens(Modifier.weight(1f).fillMaxHeight())
    } else Column(Modifier.fillMaxSize()) {
        screens(Modifier.weight(1f).fillMaxWidth())
        // Schmale Reiterleiste (statt der hohen Material-Leiste)
        Row(
            Modifier
                .fillMaxWidth()
                .background(NightSurface)
                .navigationBarsPadding()
                .height(52.dp)
        ) {
            visibleTabs.forEach { t ->
                val selected = tab == t
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .tvFocus(androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                        .clickable { tabClick(t) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(t.icon, fontSize = if (selected) 19.sp else 17.sp)
                    Text(
                        t.label,
                        fontSize = 10.sp,
                        maxLines = 1,
                        color = if (selected) SunYellow else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                    )
                }
            }
        }
    }
}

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

/** Schmale Seitenleiste für Tablet und Fernseher. */
@Composable
private fun SideRail(tabs: List<Tab>, current: Tab, onClick: (Tab) -> Unit) {
    Column(
        Modifier.fillMaxHeight().width(84.dp).background(NightSurface).padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text("☀", fontSize = 26.sp, color = SunYellow)
        Spacer(Modifier.height(10.dp))
        tabs.forEach { t ->
            val selected = t == current
            Column(
                Modifier
                    .width(72.dp)
                    .tvFocus(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                    .clickable { onClick(t) }
                    .background(if (selected) SunYellow.copy(alpha = 0.15f) else androidx.compose.ui.graphics.Color.Transparent,
                        androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(t.icon, fontSize = if (selected) 22.sp else 20.sp)
                Text(t.label, fontSize = 10.sp, maxLines = 1,
                    color = if (selected) SunYellow else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}
