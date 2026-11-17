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
)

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

    /** Version „1.25“ → vergleichbare Zahl. */
    private fun number(v: String): Int = v.removePrefix("v").substringAfter('.').substringBefore('-').toIntOrNull() ?: 0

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
            if (number(tag) <= number(BuildConfig.VERSION_NAME)) return@withContext null
            val asset = o.optJSONArray("assets")?.let { a ->
                (0 until a.length()).map { a.getJSONObject(it) }.firstOrNull { it.optString("name").endsWith(".apk") }
            } ?: return@withContext null
            UpdateInfo(
                version = tag.removePrefix("v"),
                title = o.optString("name", "Sunflix ${tag.removePrefix("v")}"),
                notes = o.optString("body").trim(),
                assetUrl = asset.getString("url"),
                sizeBytes = asset.optLong("size"),
            )
        } finally {
            conn.disconnect()
        }
    }

    /** Diese Version nicht mehr automatisch anbieten. */
    fun skip(context: Context, version: String) = prefs(context).edit { putString("skipped", version) }
    fun isSkipped(context: Context, version: String) = prefs(context).getString("skipped", null) == version

    /**
     * Lädt die APK. GitHub leitet auf einen Speicher-Link um, der KEINEN Schlüssel
     * mehr haben darf – deshalb wird die Weiterleitung von Hand verfolgt.
     */
    suspend fun download(context: Context, info: UpdateInfo, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val first = (URL(info.assetUrl).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            setRequestProperty("Authorization", "Bearer ${BuildConfig.UPDATE_TOKEN}")
            setRequestProperty("Accept", "application/octet-stream")
            connectTimeout = 15_000
        }
        val target = File(File(context.cacheDir, "updates").apply { mkdirs() }, "Sunflix-${info.version}.apk")
        try {
            val conn = if (first.responseCode in 300..399) {
                val location = first.getHeaderField("Location") ?: throw EmbyException("Download-Link fehlt")
                first.disconnect()
                (URL(location).openConnection() as HttpURLConnection).apply { connectTimeout = 15_000; readTimeout = 60_000 }
            } else first
            if (conn.responseCode !in 200..299) throw EmbyException("Download fehlgeschlagen (${conn.responseCode})")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: info.sizeBytes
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
            conn.disconnect()
            target
        } catch (e: Exception) {
            target.delete()
            throw e
        }
    }

    /** Öffnet den Android-Installer (beim ersten Mal fragt Android nach der Erlaubnis). */
    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
