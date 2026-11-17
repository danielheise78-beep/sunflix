package sunflix

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import javax.imageio.ImageIO

val Night = Color(0xFF0E0F13)
val NightSurface = Color(0xFF181A20)
val NightHigh = Color(0xFF23262E)
val Sun = Color(0xFFFFC93C)
val Muted = Color(0xFFA7ABB5)

/** Seiten der App */
sealed interface Page {
    data object Home : Page
    data object Search : Page
    data object Favorites : Page
    data object Settings : Page
    data class Folder(val item: Item) : Page
    data class Detail(val id: String) : Page
}

fun main() = application {
    val icon = remember {
        runCatching { BitmapPainter(ImageIO.read(Thread.currentThread().contextClassLoader.getResourceAsStream("icon.png")).toComposeImageBitmap()) }.getOrNull()
    }
    val state = rememberWindowState(placement = WindowPlacement.Maximized, size = DpSize(1400.dp, 900.dp))
    val nav = remember { Nav() }
    Window(
        onCloseRequest = ::exitApplication,
        title = "Sunflix $APP_VERSION",
        state = state,
        icon = icon,
        onPreviewKeyEvent = { e ->
            when {
                e.type == KeyEventType.KeyDown && e.key == Key.Escape && nav.canBack -> { nav.back(); true }
                e.type == KeyEventType.KeyDown && e.key == Key.F11 -> {
                    state.placement = if (state.placement == WindowPlacement.Fullscreen) WindowPlacement.Maximized else WindowPlacement.Fullscreen
                    true
                }
                else -> false
            }
        }
    ) {
        MaterialTheme(
            colorScheme = darkColorScheme(
                primary = Sun, onPrimary = Color.Black, secondary = Sun,
                background = Night, surface = NightSurface, surfaceVariant = NightHigh,
                onBackground = Color.White, onSurface = Color.White, onSurfaceVariant = Muted,
            )
        ) {
            Surface(Modifier.fillMaxSize(), color = Night) { App(nav) }
        }
    }
}

class Nav {
    val stack = mutableStateListOf<Page>(Page.Home)
    val current get() = stack.last()
    val canBack get() = stack.size > 1
    fun go(p: Page) { stack.add(p) }
    fun root(p: Page) { stack.clear(); stack.add(p) }
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    fun open(item: Item) = go(if (item.isFolder && item.type != "Series" && item.type != "BoxSet") Page.Folder(item) else Page.Detail(item.id))
}

@Composable
fun App(nav: Nav) {
    var client by remember { mutableStateOf(Store.client()) }
    val c = client
    if (c == null) {
        LoginScreen { client = it }
        return
    }
    var refresh by remember { mutableStateOf(0) }
    val libs by produceState<List<Item>>(emptyList(), c) { value = runCatching { c.libraries() }.getOrDefault(emptyList()) }

    Row(Modifier.fillMaxSize()) {
        // Seitenleiste
        Column(
            Modifier.width(220.dp).fillMaxHeight().background(NightSurface).padding(vertical = 18.dp).verticalScroll(rememberScrollState())
        ) {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("☀", fontSize = 26.sp, color = Sun)
                Spacer(Modifier.width(8.dp))
                Text("SUNFLIX", fontSize = 22.sp, fontWeight = FontWeight.Black, color = Sun, letterSpacing = 2.sp)
            }
            Spacer(Modifier.height(18.dp))
            NavEntry("🏠", "Start", nav.current == Page.Home && !nav.canBack) { nav.root(Page.Home) }
            NavEntry("🔍", "Suche", nav.current == Page.Search) { nav.root(Page.Search) }
            NavEntry("⭐", "Meine Liste", nav.current == Page.Favorites) { nav.root(Page.Favorites) }
            Spacer(Modifier.height(14.dp))
            Text("BIBLIOTHEKEN", Modifier.padding(horizontal = 22.dp, vertical = 6.dp), fontSize = 11.sp, color = Muted, letterSpacing = 1.sp)
            libs.forEach { lib ->
                val icon = when (lib.collectionType) { "movies" -> "🎬"; "tvshows" -> "📺"; "music" -> "🎵"; "boxsets" -> "📚"; else -> "📁" }
                NavEntry(icon, lib.name, (nav.current as? Page.Folder)?.item?.id == lib.id) { nav.root(Page.Folder(lib)) }
            }
            Spacer(Modifier.height(14.dp))
            NavEntry("⚙", "Einstellungen", nav.current == Page.Settings) { nav.root(Page.Settings) }
            Spacer(Modifier.height(20.dp))
            Text("${Store.userName ?: ""} · ${if (c.isJellyfin) "Jellyfin" else "Emby"}", Modifier.padding(horizontal = 22.dp), fontSize = 11.sp, color = Muted)
            Text("Version $APP_VERSION", Modifier.padding(horizontal = 22.dp), fontSize = 11.sp, color = Muted)
        }

        Box(Modifier.weight(1f).fillMaxHeight()) {
            key(nav.current, refresh) {
                when (val p = nav.current) {
                    Page.Home -> HomeScreen(c, libs, nav)
                    Page.Search -> SearchScreen(c, nav)
                    Page.Favorites -> FavoritesScreen(c, nav)
                    Page.Settings -> SettingsScreen(c, onLogout = { Store.logout(); client = null }, onChanged = { refresh++ })
                    is Page.Folder -> FolderScreen(c, p.item, nav)
                    is Page.Detail -> DetailScreen(c, p.id, nav)
                }
            }
            if (nav.canBack) {
                Box(
                    Modifier.padding(14.dp).size(42.dp).background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(21.dp))
                        .clickable { nav.back() },
                    contentAlignment = Alignment.Center
                ) { Text("←", fontSize = 20.sp, color = Color.White) }
            }
        }
    }
}

@Composable
private fun NavEntry(icon: String, label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 1.dp)
            .background(if (selected) Sun.copy(alpha = 0.14f) else Color.Transparent, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(icon, fontSize = 16.sp, modifier = Modifier.width(28.dp))
        Text(label, color = if (selected) Sun else Color.White, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
    }
}
