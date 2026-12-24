package com.example.sunflix

import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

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
        if (intent.getStringExtra("voice") == "true") com.example.sunflix.data.DeepLink.voice = true
    }

    /** Netzwechsel (WLAN ↔ Mobilfunk): passende Server-Adresse neu wählen */
    private fun watchNetwork() {
        val cm = getSystemService(android.net.ConnectivityManager::class.java) ?: return
        runCatching {
            cm.registerDefaultNetworkCallback(object : android.net.ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) {
                    val client = com.example.sunflix.data.SessionStore(applicationContext).client() ?: return
                    lifecycleScope.launch {
                        if (runCatching { com.example.sunflix.data.ServerAddress.check(applicationContext, client.baseUrl) }.getOrDefault(false))
                            com.example.sunflix.data.DataRefresh.bump()
                    }
                }
            })
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.example.sunflix.data.CrashReporter.install(applicationContext, "Android ${android.os.Build.VERSION.RELEASE}, ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
        com.example.sunflix.data.HttpCache.init(applicationContext)
        watchNetwork()
        intent?.getStringExtra(EXTRA_OPEN_ITEM)?.let { com.example.sunflix.data.DeepLink.itemId = it }
        intent?.getStringExtra("tab")?.let { com.example.sunflix.data.DeepLink.tab = it }
        if (intent?.getStringExtra("voice") == "true") com.example.sunflix.data.DeepLink.voice = true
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
        com.example.sunflix.data.VersionChoice.init(this)
        com.example.sunflix.data.Christmas.init(this)
        val store = SessionStore(this)
        SkinState.setting = com.example.sunflix.data.Settings(this).skin
        com.example.sunflix.data.KidsMode.load(com.example.sunflix.data.Settings(this))
        com.example.sunflix.data.AppLayout.load(this)
        com.example.sunflix.ui.CoverArt.load(this)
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

    override fun onStop() {
        // Titelmusik stoppen, wenn die App in den Hintergrund geht
        com.example.sunflix.data.Platform.playTheme(this, null)
        super.onStop()
    }
}
