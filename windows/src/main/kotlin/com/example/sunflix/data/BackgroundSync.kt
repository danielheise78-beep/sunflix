package com.example.sunflix.data

import android.content.Context
import androidx.core.content.edit
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.awt.SystemTray
import java.awt.TrayIcon

/** Windows: prüft alle 3 Stunden auf Neues und meldet sich unten rechts. */
object BackgroundSync {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loop: Job? = null

    private val tray: TrayIcon? by lazy {
        runCatching {
            if (!SystemTray.isSupported()) return@runCatching null
            val img = javax.imageio.ImageIO.read(Thread.currentThread().contextClassLoader.getResourceAsStream("icon.png"))
            TrayIcon(img, "Sunflix").apply {
                isImageAutoSize = true
                addActionListener { DeepLink.bringToFront?.invoke() }
                SystemTray.getSystemTray().add(this)
            }
        }.getOrNull()
    }

    fun notify(title: String, text: String) {
        runCatching { tray?.displayMessage(title, text, TrayIcon.MessageType.INFO) }
    }

    fun schedule(context: Context) {
        if (loop != null) return
        loop = scope.launch {
            delay(60_000)
            while (true) {
                runOnceNow(context)
                delay(3 * 3600_000L)
            }
        }
    }

    fun runOnce(context: Context) { scope.launch { runOnceNow(context) } }

    private suspend fun runOnceNow(context: Context) {
        val settings = Settings(context)
        val client = SessionStore(context).client()
        if (client != null && settings.notifyNew) runCatching { checkNewItems(context, client) }
        if (settings.notifyNew) runCatching { checkRequests(context) }
        if (Updater.dueForCheck(context)) runCatching { Updater.check(context)?.let { notifyUpdate(context, it) } }
    }

    suspend fun checkNewItems(context: Context, client: EmbyClient) {
        val prefs = context.getSharedPreferences("sunflix_notify", Context.MODE_PRIVATE)
        val key = "seen_" + client.userId
        val latest = client.latest()
        val seen = prefs.getStringSet(key, null)
        val ids = latest.map { it.id }.toSet()
        if (seen == null) { prefs.edit { putStringSet(key, ids) }; return }
        val fresh = latest.filter { it.id !in seen }
        prefs.edit { putStringSet(key, (seen + ids).toList().takeLast(400).toSet()) }
        if (fresh.isEmpty()) return
        if (fresh.size > 3) notify("${fresh.size} neue Titel in Sunflix", fresh.take(5).joinToString(", ") { it.name })
        else fresh.forEach { item ->
            notify(
                if (item.type == "Episode") "Neue Folge: ${item.seriesName ?: item.name}" else "Neu: ${item.name}",
                listOfNotNull(item.subtitle, item.genres.take(2).joinToString(", ").ifBlank { null }).joinToString(" · ")
            )
        }
    }

    fun notifyUpdate(context: Context, info: UpdateInfo) {
        notify("☀ ${info.title} ist da", "Sunflix öffnen zum Aktualisieren")
    }

    suspend fun checkRequests(context: Context) {
        val seerr = SeerrClient.fromSettings(Settings(context)) ?: return
        val prefs = context.getSharedPreferences("sunflix_notify", Context.MODE_PRIVATE)
        val done = prefs.getStringSet("requests_available", null)
        val requests = seerr.requests(30)
        val availableNow = requests.filter { it.mediaStatus == 5 }.map { it.id.toString() }.toSet()
        prefs.edit { putStringSet("requests_available", (done.orEmpty() + availableNow).toList().takeLast(300).toSet()) }
        if (done == null) return
        val fresh = seerr.withDetails(requests.filter { it.id.toString() in availableNow && it.id.toString() !in done })
        fresh.take(5).forEach { r -> notify("✓ ${r.details?.title ?: "Deine Anfrage"} ist jetzt verfügbar", "Angefragt von ${r.requestedBy}") }
    }
}

/** Ziel, das beim Öffnen angezeigt werden soll. */
object DeepLink {
    var itemId by androidx.compose.runtime.mutableStateOf<String?>(null)
    var tab by androidx.compose.runtime.mutableStateOf<String?>(null)
    /** Suche öffnen und sofort zuhören (Kurzbefehl „Sprachsuche“) */
    @Volatile var voice: Boolean = false
    /** Fenster nach vorne holen (Klick auf Windows-Meldung) */
    var bringToFront: (() -> Unit)? = null
}
