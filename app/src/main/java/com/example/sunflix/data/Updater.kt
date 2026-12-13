package com.example.sunflix.data

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.core.content.edit
import com.example.sunflix.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Eine neue Version auf GitHub. */
data class UpdateInfo(
    val version: String,      // z. B. "1.25"
    val title: String,        // z. B. "Sunflix 1.25"
    val notes: String,        // Änderungen (Commit-Nachricht)
    val assetUrl: String,     // API-Adresse der APK
    val sizeBytes: Long,
    val patchUrl: String? = null, // kleiner Patch von der installierten Version (falls vorhanden)
    val patchBytes: Long = 0,
) {
    /** Was tatsächlich geladen wird */
    val downloadBytes: Long get() = if (patchUrl != null) patchBytes else sizeBytes
}

/**
 * Selbst-Update über GitHub-Releases des privaten Repositorys.
 * Der Lese-Schlüssel (nur „Contents: read“) kommt beim Bauen aus dem GitHub-Secret UPDATE_TOKEN.
 */
object Updater {
    private const val API = "https://api.github.com/repos/${BuildConfig.GITHUB_REPO}"
    private const val PREFS = "sunflix_update"

    val available: Boolean get() = BuildConfig.UPDATE_TOKEN.isNotBlank()

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun autoCheck(c: Context) = prefs(c).getBoolean("auto", true)
    fun setAutoCheck(c: Context, v: Boolean) = prefs(c).edit { putBoolean("auto", v) }

    /** Höchstens einmal pro Tag automatisch prüfen. */
    fun dueForCheck(c: Context): Boolean =
        available && autoCheck(c) && System.currentTimeMillis() - prefs(c).getLong("lastCheck", 0) > 20 * 3600_000L

    /** Version „1.25“ → (Major, Minor) für sauberen Vergleich (z. B. 2.0 > 1.90). */
    private fun versionPair(v: String): Pair<Int, Int> {
        val clean = v.removePrefix("v").substringBefore('-')
        val major = clean.substringBefore('.', "").toIntOrNull()
        val minor = clean.substringAfter('.', "").toIntOrNull()
        return if (major != null && minor != null) major to minor
        else 1 to (clean.substringAfter('.').toIntOrNull() ?: 0)
    }

    private fun isNewer(remoteTag: String, localVersion: String): Boolean {
        val (rMaj, rMin) = versionPair(remoteTag)
        val (lMaj, lMin) = versionPair(localVersion)
        return rMaj > lMaj || (rMaj == lMaj && rMin > lMin)
    }

    /** Neueste Version auf GitHub – oder null, wenn die installierte aktuell ist. */
    suspend fun check(context: Context): UpdateInfo? = withContext(Dispatchers.IO) {
        if (!available) throw EmbyException("Selbst-Update ist in diesem Build nicht eingerichtet (UPDATE_TOKEN fehlt)")
        val conn = (URL("$API/releases/latest").openConnection() as HttpURLConnection).apply {
            setRequestProperty("Authorization", "Bearer ${BuildConfig.UPDATE_TOKEN}")
            setRequestProperty("Accept", "application/vnd.github+json")
            connectTimeout = 10_000
            readTimeout = 20_000
        }
        try {
            if (conn.responseCode == 404) return@withContext null
            if (conn.responseCode !in 200..299) throw EmbyException("GitHub antwortet mit ${conn.responseCode}")
            val o = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            prefs(context).edit { putLong("lastCheck", System.currentTimeMillis()) }
            val tag = o.optString("tag_name")
            if (!isNewer(tag, BuildConfig.VERSION_NAME)) return@withContext null
            val assets = o.optJSONArray("assets")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.orEmpty()
            val asset = assets.firstOrNull { it.optString("name").endsWith(".apk") } ?: return@withContext null
            // Patch genau von der installierten Version auf die neue
            val patch = assets.firstOrNull { it.optString("name") == "Sunflix-${BuildConfig.VERSION_NAME}-to-${tag.removePrefix("v")}.sfxp" }
            UpdateInfo(
                version = tag.removePrefix("v"),
                title = o.optString("name", "Sunflix ${tag.removePrefix("v")}"),
                notes = o.optString("body").trim(),
                assetUrl = asset.getString("url"),
                sizeBytes = asset.optLong("size"),
                patchUrl = patch?.optString("url"),
                patchBytes = patch?.optLong("size") ?: 0,
            )
        } finally {
            conn.disconnect()
        }
    }

    /** Diese Version nicht mehr automatisch anbieten. */
    fun skip(context: Context, version: String) = prefs(context).edit { putString("skipped", version) }
    fun isSkipped(context: Context, version: String) = prefs(context).getString("skipped", null) == version

    /**
     * Lädt die neue APK. Gibt es einen Patch von der installierten Version, wird nur dieser
     * geladen und mit der installierten APK zur neuen zusammengesetzt (geprüft per SHA-256).
     * Klappt das nicht, wird die komplette APK geladen.
     */
    suspend fun download(context: Context, info: UpdateInfo, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val safeVersion = info.version.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "latest" }
        val target = File(dir, "Sunflix-$safeVersion.apk")
        if (info.patchUrl != null) {
            val patch = File(dir, "update.sfxp")
            val ok = runCatching {
                fetch(info.patchUrl, patch, info.patchBytes) { onProgress(it * 0.8f) }
                withContext(Dispatchers.Main) { onProgress(0.85f) }
                applyPatch(File(context.applicationInfo.sourceDir), patch, target)
                withContext(Dispatchers.Main) { onProgress(1f) }
            }.isSuccess
            patch.delete()
            if (ok) return@withContext target
            target.delete()
        }
        fetch(info.assetUrl, target, info.sizeBytes, onProgress)
        target
    }

    /**
     * GitHub leitet auf einen Speicher-Link um, der KEINEN Schlüssel mehr haben darf –
     * deshalb wird die Weiterleitung von Hand verfolgt.
     */
    private suspend fun fetch(url: String, target: File, size: Long, onProgress: (Float) -> Unit) {
        val first = (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            setRequestProperty("Authorization", "Bearer ${BuildConfig.UPDATE_TOKEN}")
            setRequestProperty("Accept", "application/octet-stream")
            connectTimeout = 15_000
            readTimeout = 30_000
        }
        var conn: HttpURLConnection = first
        try {
            if (first.responseCode in 300..399) {
                val location = first.getHeaderField("Location") ?: throw EmbyException("Download-Link fehlt")
                if (!location.startsWith("https://", ignoreCase = true)) {
                    throw EmbyException("Unsicherer Download-Link abgelehnt")
                }
                first.disconnect()
                conn = (URL(location).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 60_000
                }
            }
            if (conn.responseCode !in 200..299) throw EmbyException("Download fehlgeschlagen (${conn.responseCode})")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: size
            conn.inputStream.use { input ->
                target.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var lastReport = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0 && done - lastReport > 512 * 1024) {
                            lastReport = done
                            withContext(Dispatchers.Main) { onProgress(done.toFloat() / total) }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            target.delete()
            throw e
        } finally {
            runCatching { conn.disconnect() }
            if (conn !== first) runCatching { first.disconnect() }
        }
    }

    /** Setzt aus installierter APK + Patch die neue APK zusammen (Format von tools/apkpatch.py). */
    private fun applyPatch(base: File, patch: File, target: File) {
        java.io.DataInputStream(java.io.BufferedInputStream(java.util.zip.GZIPInputStream(patch.inputStream()), 1 shl 16)).use { inp ->
            val magic = ByteArray(9).also { inp.readFully(it) }
            if (String(magic) != "SFXPATCH1") throw EmbyException("Unbekanntes Patch-Format")
            inp.readFully(ByteArray(32)) // Prüfsumme der alten APK (wird über das Ergebnis mitgeprüft)
            val want = ByteArray(32).also { inp.readFully(it) }
            inp.readLong()
            val md = java.security.MessageDigest.getInstance("SHA-256")
            java.io.RandomAccessFile(base, "r").use { old ->
                java.security.DigestOutputStream(java.io.BufferedOutputStream(target.outputStream(), 1 shl 16), md).use { out ->
                    val buf = ByteArray(1 shl 16)
                    while (true) {
                        when (inp.readByte().toInt().toChar()) {
                            'E' -> break
                            'C' -> {
                                old.seek(inp.readLong())
                                var left = inp.readLong()
                                while (left > 0) {
                                    val n = old.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                                    if (n < 0) throw EmbyException("Installierte APK zu kurz")
                                    out.write(buf, 0, n); left -= n
                                }
                            }
                            'L' -> {
                                var left = inp.readLong()
                                while (left > 0) {
                                    val n = inp.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                                    if (n < 0) throw EmbyException("Patch unvollständig")
                                    out.write(buf, 0, n); left -= n
                                }
                            }
                            else -> throw EmbyException("Patch beschädigt")
                        }
                    }
                }
            }
            if (!md.digest().contentEquals(want)) throw EmbyException("Patch passt nicht zur installierten Version")
        }
    }

    /** Öffnet den Android-Installer (beim ersten Mal fragt Android nach der Erlaubnis). */
    /**
     * Installiert über den Android-Paketinstaller. Ab Android 12 ohne Nachfrage, sobald Sunflix
     * sich einmal selbst aktualisiert hat (Sunflix ist dann „Installationsquelle“ der App).
     */
    fun install(context: Context, apk: File) {
        val pm = context.packageManager
        if (!pm.canRequestPackageInstalls()) {
            // Einmalig erlauben: „Unbekannte Apps installieren“ für Sunflix
            android.widget.Toast.makeText(context, "Bitte „Aus dieser Quelle zulassen“ einschalten und dann erneut aktualisieren", android.widget.Toast.LENGTH_LONG).show()
            context.startActivity(
                Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return
        }
        // APK in den Installer kopieren – im Hintergrund, damit die Oberfläche nicht hängt
        kotlin.concurrent.thread {
            val installer = pm.packageInstaller
            var sessionId = -1
            try {
                val params = android.content.pm.PackageInstaller.SessionParams(android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setAppPackageName(context.packageName)
                    setSize(apk.length())
                    if (android.os.Build.VERSION.SDK_INT >= 31) setRequireUserAction(android.content.pm.PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
                sessionId = installer.createSession(params)
                installer.openSession(sessionId).use { session ->
                    session.openWrite("base.apk", 0, apk.length()).use { out ->
                        apk.inputStream().use { it.copyTo(out, 256 * 1024) }
                        session.fsync(out)
                    }
                    val pending = android.app.PendingIntent.getBroadcast(
                        context, sessionId,
                        Intent(context, UpdateReceiver::class.java).setAction(UpdateReceiver.ACTION_STATUS),
                        android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_MUTABLE
                    )
                    session.commit(pending.intentSender)
                }
            } catch (e: Exception) {
                if (sessionId != -1) runCatching { installer.abandonSession(sessionId) }
                // Notlösung: klassischer Installationsdialog
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
                context.startActivity(
                    Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }
}

/** Rückmeldungen des Paketinstallers und Hinweis nach erfolgreichem Update. */
class UpdateReceiver : android.content.BroadcastReceiver() {
    companion object {
        const val ACTION_STATUS = "com.example.sunflix.UPDATE_STATUS"
        private const val CHANNEL = "sunflix_update"
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_STATUS -> when (intent.getIntExtra(android.content.pm.PackageInstaller.EXTRA_STATUS, -999)) {
                android.content.pm.PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    // Nur beim ersten Mal (bzw. vor Android 12) muss bestätigt werden
                    @Suppress("DEPRECATION")
                    val confirm = if (android.os.Build.VERSION.SDK_INT >= 33)
                        intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                    else intent.getParcelableExtra(Intent.EXTRA_INTENT)
                    confirm?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
                android.content.pm.PackageInstaller.STATUS_SUCCESS -> {}
                else -> android.widget.Toast.makeText(
                    context,
                    "Update fehlgeschlagen: ${intent.getStringExtra(android.content.pm.PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "unbekannt"}",
                    android.widget.Toast.LENGTH_LONG
                ).show()
            }
            Intent.ACTION_MY_PACKAGE_REPLACED -> notifyUpdated(context)
        }
    }

    /** Nach dem Update: Meldung zum Öffnen der neuen Version */
    private fun notifyUpdated(context: Context) {
        val nm = context.getSystemService(android.app.NotificationManager::class.java) ?: return
        nm.createNotificationChannel(android.app.NotificationChannel(CHANNEL, "App-Updates", android.app.NotificationManager.IMPORTANCE_DEFAULT))
        val open = android.app.PendingIntent.getActivity(
            context, 0,
            Intent(context, com.example.sunflix.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            android.app.PendingIntent.FLAG_IMMUTABLE
        )
        val n = android.app.Notification.Builder(context, CHANNEL)
            .setSmallIcon(com.example.sunflix.R.drawable.ic_stat_sunflix)
            .setContentTitle("☀ Sunflix ${BuildConfig.VERSION_NAME} ist installiert")
            .setContentText("Tippen zum Öffnen")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(4712, n) }
    }
}
