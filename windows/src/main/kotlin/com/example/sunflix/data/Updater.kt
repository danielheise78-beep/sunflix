package com.example.sunflix.data

import android.content.Context
import androidx.core.content.edit
import com.example.sunflix.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(
    val version: String,
    val title: String,
    val notes: String,
    val assetUrl: String,
    val sizeBytes: Long,
    val patchUrl: String? = null,
    val patchBytes: Long = 0,
) {
    val downloadBytes: Long get() = if (patchUrl != null) patchBytes else sizeBytes
}

/** Windows: neue Version „Sunflix Windows 1.N“ (.msi) von GitHub holen und installieren. */
object Updater {
    private const val API = "https://api.github.com/repos/${BuildConfig.GITHUB_REPO}"
    private const val PREFS = "sunflix_update"

    val available: Boolean get() = BuildConfig.UPDATE_TOKEN.isNotBlank()

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun autoCheck(c: Context) = prefs(c).getBoolean("auto", true)
    fun setAutoCheck(c: Context, v: Boolean) = prefs(c).edit { putBoolean("auto", v) }
    fun dueForCheck(c: Context): Boolean =
        available && autoCheck(c) && System.currentTimeMillis() - prefs(c).getLong("lastCheck", 0) > 20 * 3600_000L

    private fun number(v: String): Int = v.substringAfterLast('v').substringAfter('.').substringBefore('-').toIntOrNull() ?: 0

    suspend fun check(context: Context): UpdateInfo? = withContext(Dispatchers.IO) {
        if (!available) throw EmbyException("Selbst-Update ist in diesem Build nicht eingerichtet (UPDATE_TOKEN fehlt)")
        val conn = (URL("$API/releases?per_page=30").openConnection() as HttpURLConnection).apply {
            setRequestProperty("Authorization", "Bearer ${BuildConfig.UPDATE_TOKEN}")
            setRequestProperty("Accept", "application/vnd.github+json")
            connectTimeout = 15_000; readTimeout = 20_000
        }
        try {
            if (conn.responseCode !in 200..299) throw EmbyException("GitHub antwortet mit ${conn.responseCode}")
            prefs(context).edit { putLong("lastCheck", System.currentTimeMillis()) }
            val arr = JSONArray(conn.inputStream.bufferedReader().readText())
            val rel = (0 until arr.length()).map { arr.getJSONObject(it) }
                .filter { it.optString("tag_name").startsWith("win-v") && !it.optBoolean("draft") }
                .maxByOrNull { number(it.optString("tag_name")) } ?: return@withContext null
            val version = rel.optString("tag_name").removePrefix("win-v")
            if (number(version) <= number(BuildConfig.VERSION_NAME)) return@withContext null
            val assets = rel.optJSONArray("assets") ?: return@withContext null
            val list = (0 until assets.length()).map { assets.getJSONObject(it) }
            val msi = list.firstOrNull { it.optString("name").endsWith(".msi") } ?: return@withContext null
            // Patch nur mit den geänderten Dateien – passend zur installierten Version
            val patch = list.firstOrNull { it.optString("name") == "Sunflix-Windows-${BuildConfig.VERSION_NAME}-to-$version.zip" }
                ?.takeIf { installDir() != null }
            UpdateInfo(
                version, rel.optString("name", "Sunflix Windows $version"), rel.optString("body"), msi.optString("url"), msi.optLong("size"),
                patchUrl = patch?.optString("url"), patchBytes = patch?.optLong("size") ?: 0,
            )
        } finally { conn.disconnect() }
    }

    fun skip(context: Context, version: String) = prefs(context).edit { putString("skipped", version) }
    fun isSkipped(context: Context, version: String) = prefs(context).getString("skipped", null) == version

    /** Programmordner (dort liegt Sunflix.exe) – nur wenn beschreibbar */
    fun installDir(): File? = runCatching {
        val exe = File(ProcessHandle.current().info().command().orElse(""))
        exe.parentFile?.takeIf { exe.name.equals("Sunflix.exe", true) && File(it, "app").isDirectory && it.canWrite() }
    }.getOrNull()

    suspend fun download(context: Context, info: UpdateInfo, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        if (info.patchUrl != null) {
            val zip = File(File(context.cacheDir, "updates").apply { mkdirs() }, "Sunflix-Windows-${info.version}-patch.zip")
            val ok = runCatching { fetch(info.patchUrl, zip, info.patchBytes, onProgress) }.isSuccess
            if (ok) return@withContext zip
        }
        val target = File(File(context.cacheDir, "updates").apply { mkdirs() }, "Sunflix-Windows-${info.version}.msi")
        fetch(info.assetUrl, target, info.sizeBytes, onProgress)
        target
    }

    private suspend fun fetch(url: String, target: File, size: Long, onProgress: (Float) -> Unit) {
        val first = (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            setRequestProperty("Authorization", "Bearer ${BuildConfig.UPDATE_TOKEN}")
            setRequestProperty("Accept", "application/octet-stream")
            connectTimeout = 15_000
        }
        try {
            val conn = if (first.responseCode in 300..399) {
                val location = first.getHeaderField("Location") ?: throw EmbyException("Download-Link fehlt")
                first.disconnect()
                (URL(location).openConnection() as HttpURLConnection).apply { connectTimeout = 15_000; readTimeout = 60_000 }
            } else first
            if (conn.responseCode !in 200..299) throw EmbyException("Download fehlgeschlagen (${conn.responseCode})")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: size
            conn.inputStream.use { input ->
                target.outputStream().use { out ->
                    val buf = ByteArray(256 * 1024)
                    var done = 0L; var last = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0 && done - last > 1_000_000) {
                            last = done
                            withContext(Dispatchers.Main) { onProgress(done.toFloat() / total) }
                        }
                    }
                }
            }
            conn.disconnect()
        } catch (e: Exception) { target.delete(); throw e }
    }

    /** Startet den Windows-Installer und beendet Sunflix (die neue Version startet danach). */
    fun install(context: Context, file: File) {
        val dir = installDir()
        if (file.name.endsWith(".zip") && dir != null) {
            // Nach dem Beenden: geänderte Dateien entpacken, alte löschen, Sunflix neu starten
            val pid = ProcessHandle.current().pid()
            val script = File(file.parentFile, "sunflix-update.cmd")
            script.writeText(
                """
                @echo off
                chcp 65001 >nul
                :wait
                tasklist /FI "PID eq $pid" 2>nul | find "$pid" >nul && (timeout /t 1 /nobreak >nul & goto wait)
                powershell -NoProfile -ExecutionPolicy Bypass -Command "Expand-Archive -Force -LiteralPath '${file.absolutePath}' -DestinationPath '${dir.absolutePath}'"
                if exist "${dir.absolutePath}\_delete.txt" (
                  for /f "usebackq delims=" %%f in ("${dir.absolutePath}\_delete.txt") do del /f /q "${dir.absolutePath}\%%f" 2>nul
                  del /f /q "${dir.absolutePath}\_delete.txt"
                )
                start "" "${dir.absolutePath}\Sunflix.exe"
                """.trimIndent().replace("\n", "\r\n")
            )
            ProcessBuilder("cmd", "/c", "start", "\"\"", "/min", script.absolutePath).start()
        } else {
            ProcessBuilder("msiexec", "/i", file.absolutePath, "/passive").start()
        }
        kotlin.system.exitProcess(0)
    }
}
