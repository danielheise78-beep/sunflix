package sunflix

import android.content.AppContext
import android.content.res.Configuration
import android.widget.ToastHost
import androidx.activity.compose.BackDispatcher
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.example.sunflix.SunflixApp
import com.example.sunflix.data.AppLayout
import com.example.sunflix.data.BackgroundSync
import com.example.sunflix.data.DeepLink
import com.example.sunflix.data.KidsMode
import com.example.sunflix.data.ServerKind
import com.example.sunflix.data.SessionStore
import com.example.sunflix.data.Settings
import com.example.sunflix.player.Playback
import com.example.sunflix.player.PlayerOverlay
import com.example.sunflix.player.WindowControl
import com.example.sunflix.ui.theme.SkinState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.imageio.ImageIO

fun main() {
    // Gemeinsamer Sunflix-Code: Einstellungen und Zustand laden
    val context = AppContext
    com.example.sunflix.data.CrashReporter.install(context, "Windows ${System.getProperty("os.version")}, Java ${System.getProperty("java.version")}")
    com.example.sunflix.data.HttpCache.init(context)
    ServerKind.init(context)
    com.example.sunflix.data.VersionChoice.init(context)
    com.example.sunflix.data.Christmas.init(context)
    // Alle 2 Minuten prüfen, ob die lokale oder externe Server-Adresse passt
    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
        while (true) {
            kotlinx.coroutines.delay(120_000)
            val client = SessionStore(context).client() ?: continue
            if (runCatching { com.example.sunflix.data.ServerAddress.check(context, client.baseUrl) }.getOrDefault(false))
                com.example.sunflix.data.DataRefresh.bump()
        }
    }
    SkinState.setting = Settings(context).skin
    KidsMode.load(Settings(context))
    AppLayout.load(context)
    com.example.sunflix.ui.CoverArt.load(context)
    BackgroundSync.schedule(context)

    val intro = Settings(context).startAnimation
    val introSound = com.example.sunflix.ui.IntroSound(context)
    if (intro) introSound.prepare()

    application {
        val store = remember { SessionStore(context) }
        val icon = remember {
            runCatching { BitmapPainter(ImageIO.read(Thread.currentThread().contextClassLoader.getResourceAsStream("icon.png")).toComposeImageBitmap()) }.getOrNull()
        }
        val state = rememberWindowState(placement = WindowPlacement.Maximized, size = DpSize(1400.dp, 900.dp))
        var lastPlacement by remember { mutableStateOf(WindowPlacement.Maximized) }
        WindowControl.isFullscreen = { state.placement == WindowPlacement.Fullscreen }
        WindowControl.setFullscreen = { full ->
            if (full && state.placement != WindowPlacement.Fullscreen) { lastPlacement = state.placement; state.placement = WindowPlacement.Fullscreen }
            if (!full && state.placement == WindowPlacement.Fullscreen) state.placement = lastPlacement
        }
        WindowControl.toggleFullscreen = { WindowControl.setFullscreen(state.placement != WindowPlacement.Fullscreen) }

        Window(
            onCloseRequest = ::exitApplication,
            title = "Sunflix",
            state = state,
            icon = icon,
            onPreviewKeyEvent = { e ->
                if (e.type != KeyEventType.KeyDown) false
                else when {
                    e.key == Key.F11 -> { WindowControl.toggleFullscreen(); true }
                    Playback.current != null -> false // der Player hat eigene Tasten
                    e.key == Key.Escape || (e.isAltPressed && e.key == Key.DirectionLeft) -> BackDispatcher.back()
                    else -> false
                }
            }
        ) {
            DeepLink.bringToFront = { window.isVisible = true; window.toFront() }
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val config = remember(maxWidth, maxHeight) {
                    Configuration().apply { screenWidthDp = maxWidth.value.toInt(); screenHeightDp = maxHeight.value.toInt() }
                }
                CompositionLocalProvider(LocalContext provides context, LocalConfiguration provides config) {
                    com.example.sunflix.ui.theme.SunflixTheme(
                        if (KidsMode.active) com.example.sunflix.ui.theme.Skins.Kids
                        else com.example.sunflix.ui.rememberAnimatedSkin(SkinState.current)
                    ) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            Box(Modifier.fillMaxSize()) {
                                com.example.sunflix.ui.WithIntro(intro, onSound = introSound::play) { SunflixApp(store) }
                                if (!KidsMode.active) com.example.sunflix.ui.SkinEffect(SkinState.current)
                                // Eingebauter Player über allem
                                Playback.current?.let { req ->
                                    androidx.compose.runtime.key(req) { PlayerOverlay(req) { Playback.close() } }
                                }
                                ToastView(Modifier.align(Alignment.BottomCenter))
                            }
                        }
                    }
                }
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun ToastView(modifier: Modifier) {
    var visible by remember { mutableStateOf(false) }
    val serial = ToastHost.serial
    LaunchedEffect(serial) {
        if (ToastHost.message == null) return@LaunchedEffect
        visible = true
        delay(if (ToastHost.long) 4500 else 2500)
        visible = false
    }
    AnimatedVisibility(visible, modifier.padding(bottom = 80.dp), enter = fadeIn(), exit = fadeOut()) {
        Text(
            ToastHost.message ?: "",
            Modifier.background(Color(0xEE202228), RoundedCornerShape(20.dp)).padding(horizontal = 20.dp, vertical = 12.dp),
            color = Color.White
        )
    }
}
