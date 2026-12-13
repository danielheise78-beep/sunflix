package com.example.sunflix.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * Wählt automatisch die passende Server-Adresse: zu Hause die lokale, unterwegs die externe.
 * Schläft der Server, wird er per Wake-on-LAN geweckt.
 */
object ServerAddress {
    private val active = ConcurrentHashMap<String, String>()
    private val recoverMutex = Mutex()

    /** Kurzer Zustand für die Einstellungen, z. B. „Unterwegs – externe Adresse“ */
    var status by mutableStateOf<String?>(null)
        private set

    @Volatile var appContext: Context? = null
    @Volatile private var lastRecover = 0L

    /** Nach einem Verbindungsfehler: Adresse neu wählen (höchstens alle 20 Sekunden). true = gewechselt */
    suspend fun recover(base: String): Boolean {
        val ctx = appContext ?: return false
        return recoverMutex.withLock {
            if (System.currentTimeMillis() - lastRecover < 20_000) return@withLock false
            lastRecover = System.currentTimeMillis()
            check(ctx, base).also { if (it) withContext(Dispatchers.Main) { DataRefresh.bump() } }
        }
    }

    /** Adresse, die tatsächlich benutzt wird */
    fun map(base: String): String = active[base] ?: base

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("sunflix_server", Context.MODE_PRIVATE)

    fun externalUrl(c: Context, base: String) = prefs(c).getString("ext_$base", "") ?: ""
    fun setExternalUrl(c: Context, base: String, v: String) = prefs(c).edit { putString("ext_$base", v.trim()) }
    fun mac(c: Context, base: String) = prefs(c).getString("mac_$base", "") ?: ""
    fun setMac(c: Context, base: String, v: String) = prefs(c).edit { putString("mac_$base", v.trim()) }
    fun broadcast(c: Context, base: String) = prefs(c).getString("bc_$base", "") ?: ""
    fun setBroadcast(c: Context, base: String, v: String) = prefs(c).edit { putString("bc_$base", v.trim()) }

    private fun normalize(url: String): String {
        var u = url.trim().trimEnd('/')
        if (u.isEmpty()) return u
        Regex("^(https?)://([^/]+)", RegexOption.IGNORE_CASE).find(u)?.let { m ->
            u = m.groupValues[1].lowercase() + "://" + m.groupValues[2].lowercase() + u.substring(m.range.last + 1)
        }
        if (!u.startsWith("http://", true) && !u.startsWith("https://", true)) u = "http://$u"
        if (u.endsWith("/emby", true)) u = u.dropLast(5)
        return u
    }

    /** Antwortet der Server unter dieser Adresse? */
    fun reachable(url: String, timeoutMs: Int): Boolean = listOf("$url/System/Info/Public", "$url/emby/System/Info/Public").any { u ->
        runCatching {
            val c = URL(u).openConnection() as HttpURLConnection
            c.connectTimeout = timeoutMs; c.readTimeout = timeoutMs
            try { c.responseCode in 200..299 } finally { c.disconnect() }
        }.getOrDefault(false)
    }

    /**
     * Prüft, welche Adresse gerade funktioniert. Liefert true, wenn sich etwas geändert hat
     * (dann sollten Listen neu geladen werden).
     */
    suspend fun check(context: Context, base: String): Boolean = withContext(Dispatchers.IO) {
        val before = map(base)
        val ext = normalize(externalUrl(context, base))
        // Nur http -> https upgraden (nie stillschweigend von https auf unverschlüsseltes http herabstufen)
        fun httpsUpgrade(u: String): String? =
            if (u.startsWith("http://", true)) "https://" + u.substring(7) else null
        val newStatus = when {
            reachable(base, 2500) -> { active.remove(base); "Zu Hause – lokale Adresse" }
            httpsUpgrade(base)?.let { up ->
                if (reachable(up, 3000)) { active[base] = up; "Adresse per https" } else null
            } != null -> "Adresse per https"
            ext.isNotEmpty() && reachable(ext, 5000) -> { active[base] = ext; "Unterwegs – externe Adresse" }
            ext.isNotEmpty() && httpsUpgrade(ext)?.let { up ->
                if (reachable(up, 5000)) { active[base] = up; "Unterwegs – externe Adresse (HTTPS)" } else null
            } != null -> "Unterwegs – externe Adresse (HTTPS)"
            mac(context, base).isNotBlank() -> {
                withContext(Dispatchers.Main) { status = "Server schläft – wird geweckt …" }
                wake(mac(context, base), broadcast(context, base), base)
                var ok = false
                for (i in 0 until 20) {
                    delay(3000)
                    if (reachable(base, 1500)) { active.remove(base); ok = true; break }
                    if (ext.isNotEmpty() && reachable(ext, 2000)) { active[base] = ext; ok = true; break }
                }
                if (ok) "Server wurde geweckt ✓" else "Server nicht erreichbar"
            }
            else -> "Server nicht erreichbar"
        }
        withContext(Dispatchers.Main) { status = newStatus }
        map(base) != before
    }

    /** Magisches Paket (Wake-on-LAN): 6× 0xFF, dann 16× die MAC-Adresse. */
    fun wake(mac: String, broadcastAddr: String = "", base: String = "") {
        val bytes = try {
            mac.split(':', '-', '.').filter { it.isNotBlank() }.map { it.toInt(16).toByte() }
        } catch (_: NumberFormatException) {
            throw EmbyException("MAC-Adresse ungültig (Format AA:BB:CC:DD:EE:FF)")
        }
        if (bytes.size != 6) throw EmbyException("MAC-Adresse ungültig (Format AA:BB:CC:DD:EE:FF)")
        val packet = ByteArray(6) { 0xFF.toByte() } + List(16) { bytes }.flatten().toByteArray()
        // Ziele: angegebene Broadcast-Adresse, allgemeiner Broadcast und das /24-Netz des Servers
        val targets = buildList {
            if (broadcastAddr.isNotBlank()) add(broadcastAddr)
            add("255.255.255.255")
            runCatching {
                val host = URL(base).host
                val ip = InetAddress.getByName(host).hostAddress ?: ""
                if (ip.count { it == '.' } == 3) add(ip.substringBeforeLast('.') + ".255")
            }
        }.distinct()
        DatagramSocket().use { s ->
            s.broadcast = true
            targets.forEach { t ->
                runCatching {
                    val addr = InetAddress.getByName(t)
                    listOf(9, 7).forEach { port -> s.send(DatagramPacket(packet, packet.size, addr, port)) }
                }
            }
        }
    }
}

/** Misst die Geschwindigkeit zum Server und wählt die passende Qualität. */
object NetSpeed {
    @Volatile private var lastMbps: Double = 0.0
    @Volatile private var lastAt: Long = 0
    var lastResult by mutableStateOf<String?>(null)
        private set

    /** Mbit/s zum Server (Emby/Jellyfin-Messpunkt BitrateTest). */
    suspend fun measure(client: EmbyClient): Double = withContext(Dispatchers.IO) {
        val bytes = 4_000_000
        val start = System.nanoTime()
        val got = client.bitrateTest(bytes)
        val secs = (System.nanoTime() - start) / 1e9
        val mbps = got * 8 / 1e6 / secs.coerceAtLeast(0.05)
        lastMbps = mbps; lastAt = System.currentTimeMillis()
        lastResult = "%.0f Mbit/s".format(java.util.Locale.GERMANY, mbps)
        mbps
    }

    /**
     * Bitrate für die Wiedergabe: 0 = Original (direkt), sonst Obergrenze für die Umwandlung.
     * „Automatisch“ misst (höchstens alle 10 Minuten) und drosselt im Mobilfunk.
     */
    suspend fun bitrateFor(context: Context, client: EmbyClient, source: MediaSourceInfo?): Int {
        val setting = Settings(context).maxBitrate
        if (setting >= 0) return setting
        val mbps = if (System.currentTimeMillis() - lastAt < 10 * 60_000 && lastMbps > 0) lastMbps
        else runCatching { measure(client) }.getOrDefault(0.0)
        var allowed = (mbps * 0.75 * 1_000_000).toLong()
        if (Platform.isMetered(context)) allowed = minOf(allowed, 8_000_000L)
        if (allowed <= 0) return 0
        val needed = source?.bitrate ?: 0L
        return if (needed in 1..allowed) 0 else allowed.coerceIn(1_000_000L, 60_000_000L).toInt()
    }
}

/** Antworten des Servers zwischenspeichern – damit Startseite & Bibliotheken sofort erscheinen. */
object HttpCache {
    @Volatile var dir: java.io.File? = null

    fun init(context: Context) {
        dir = java.io.File(context.cacheDir, "http").apply { mkdirs() }
        ServerAddress.appContext = context.applicationContext
    }

    private fun file(key: String): java.io.File? = dir?.let {
        val h = java.security.MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { b -> "%02x".format(b) }
        java.io.File(it, h)
    }

    fun put(key: String, body: String) {
        if (body.length > 3_000_000) return
        runCatching { file(key)?.writeText(body) }
    }

    fun get(key: String): String? = runCatching { file(key)?.takeIf { it.exists() }?.readText() }.getOrNull()
}

/** Absturzberichte: werden gespeichert und beim nächsten Start angeboten. */
object CrashReporter {
    private var dir: java.io.File? = null

    fun install(context: Context, platform: String) {
        val d = java.io.File(context.filesDir, "crashes").apply { mkdirs() }
        dir = d
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val sw = java.io.StringWriter()
                error.printStackTrace(java.io.PrintWriter(sw))
                val text = buildString {
                    appendLine("Sunflix ${com.example.sunflix.BuildConfig.VERSION_NAME} ($platform)")
                    appendLine("Zeit: ${java.util.Date()}")
                    appendLine("Thread: ${thread.name}")
                    appendLine(System.getProperty("os.name") ?: "")
                    appendLine()
                    append(sw.toString().take(20_000))
                }
                java.io.File(d, "crash-${System.currentTimeMillis()}.txt").writeText(text)
                // Nur die letzten 10 behalten
                d.listFiles()?.sortedByDescending { it.lastModified() }?.drop(10)?.forEach { it.delete() }
            }
            previous?.uncaughtException(thread, error)
        }
    }

    fun reports(): List<java.io.File> = dir?.listFiles()?.filter { it.name.startsWith("crash-") }
        ?.sortedByDescending { it.lastModified() }.orEmpty()

    /** Noch nicht angesehene Berichte */
    fun unseen(context: Context): List<java.io.File> {
        val seen = context.getSharedPreferences("sunflix_crash", Context.MODE_PRIVATE).getLong("seen", 0)
        return reports().filter { it.lastModified() > seen }
    }

    fun markSeen(context: Context) =
        context.getSharedPreferences("sunflix_crash", Context.MODE_PRIVATE).edit { putLong("seen", System.currentTimeMillis()) }

    fun clear() { reports().forEach { it.delete() } }
}
