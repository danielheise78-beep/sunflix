package com.example.sunflix.data

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Ein heruntergeladener (oder gerade ladender) Titel. */
data class DownloadEntry(
    val itemId: String,
    val name: String,
    val subtitle: String?,
    val type: String,
    val rating: String?,
    val runtimeMs: Long,
    val iso: Boolean,
    val compact: Boolean,
    val downloadId: Long,
    val filePath: String,
    val posterPath: String?,
)

/** Zustand eines Downloads laut Android-DownloadManager. */
data class DownloadState(val done: Boolean, val failed: Boolean, val progress: Float, val bytes: Long, val total: Long)

/**
 * Offline-Downloads über den Android-DownloadManager:
 * läuft im Hintergrund weiter, zeigt eine Benachrichtigung und setzt nach Abbrüchen fort.
 * Dateien liegen im App-Ordner (keine Speicher-Berechtigung nötig).
 */
object Downloads {
    private const val PREFS = "sunflix_downloads"

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun dm(c: Context) = c.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager

    @Synchronized
    fun list(context: Context): List<DownloadEntry> = runCatching {
        val arr = JSONArray(prefs(context).getString("list", "[]"))
        List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            DownloadEntry(
                itemId = o.getString("itemId"),
                name = o.getString("name"),
                subtitle = o.optString("subtitle").ifBlank { null },
                type = o.optString("type"),
                rating = o.optString("rating").ifBlank { null },
                runtimeMs = o.optLong("runtimeMs"),
                iso = o.optBoolean("iso"),
                compact = o.optBoolean("compact"),
                downloadId = o.getLong("downloadId"),
                filePath = o.getString("filePath"),
                posterPath = o.optString("posterPath").ifBlank { null },
            )
        }
    }.getOrDefault(emptyList())

    @Synchronized
    private fun save(context: Context, list: List<DownloadEntry>) {
        val arr = JSONArray()
        list.forEach { e ->
            arr.put(
                JSONObject().put("itemId", e.itemId).put("name", e.name).put("subtitle", e.subtitle ?: "")
                    .put("type", e.type).put("rating", e.rating ?: "").put("runtimeMs", e.runtimeMs)
                    .put("iso", e.iso).put("compact", e.compact).put("downloadId", e.downloadId)
                    .put("filePath", e.filePath).put("posterPath", e.posterPath ?: "")
            )
        }
        prefs(context).edit { putString("list", arr.toString()) }
    }

    @Synchronized
    private fun upsert(context: Context, entry: DownloadEntry) {
        save(context, list(context).filter { it.itemId != entry.itemId } + entry)
    }

    fun find(context: Context, itemId: String) = list(context).firstOrNull { it.itemId == itemId }

    /** Fertig heruntergeladene Datei – oder null. */
    fun completedFile(context: Context, itemId: String): File? {
        val e = find(context, itemId) ?: return null
        val f = File(e.filePath)
        return if (state(context, e).done && f.exists()) f else null
    }

    private fun dir(context: Context): File =
        File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "sunflix").apply { mkdirs() }

    /** Startet den Download. compact = vom Server auf ca. 2 Mbit/s 720p umgewandelt (kleiner, dauert länger). */
    suspend fun start(context: Context, client: EmbyClient, item: EmbyItem, compact: Boolean) {
        val source = client.mediaSource(item.id)
        val rawExt = when {
            compact -> "mp4"
            item.withVersion(source).isIso -> "iso"
            else -> source?.container ?: item.path?.substringAfterLast('.', "mkv")?.lowercase() ?: "mkv"
        }
        val ext = rawExt.replace(Regex("[^a-zA-Z0-9]"), "").ifBlank { "mkv" }
        val safeId = item.id.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val target = File(dir(context), "$safeId.$ext")
        if (target.exists()) target.delete()

        // Cover für die Offline-Liste sichern (vor dem Einreihen, damit Abbruch keinen verwaisten Download hinterlässt)
        val poster = item.coverImage?.let { (imgId, tag) ->
            runCatching {
                val f = File(dir(context), "$safeId.jpg")
                withContext(Dispatchers.IO) {
                    (URL(client.imageUrl(imgId, tag, maxHeight = 450)).openConnection() as HttpURLConnection).run {
                        connectTimeout = 8_000; readTimeout = 15_000
                        try { inputStream.use { input -> f.outputStream().use { input.copyTo(it) } } } finally { disconnect() }
                    }
                }
                f.absolutePath
            }.getOrNull()
        }

        val url = if (compact) client.compactDownloadUrl(
            item, source,
            Settings(context).let { s -> source?.resolveTrack(s.audioPrefFor(item.id, item.seriesId), s.audioLanguage)?.streamIndex }
        ) else client.discUrl(item, source)
        val request = DownloadManager.Request(Uri.parse(url))
            .setTitle(item.name)
            .setDescription("Sunflix – " + if (compact) "kompakt" else "Original")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationUri(Uri.fromFile(target))
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(false)
        val id = dm(context).enqueue(request)

        val entry = DownloadEntry(
            itemId = item.id,
            name = if (item.type == "Episode") "${item.seriesName ?: ""} – ${item.name}" else item.name,
            subtitle = item.subtitle,
            type = item.type,
            rating = item.officialRating,
            runtimeMs = item.runTimeTicks?.div(10_000) ?: 0L,
            iso = item.withVersion(source).isIso && !compact,
            compact = compact,
            downloadId = id,
            filePath = target.absolutePath,
            posterPath = poster,
        )
        upsert(context, entry)
        Stats.inc(context, Stats.DOWNLOAD)
    }

    fun state(context: Context, e: DownloadEntry): DownloadState {
        val cursor = dm(context).query(DownloadManager.Query().setFilterById(e.downloadId))
        if (cursor == null) {
            val f = File(e.filePath)
            return DownloadState(f.exists() && f.length() > 0, !f.exists(), if (f.exists()) 1f else 0f, f.length(), f.length())
        }
        cursor.use { c ->
            if (!c.moveToFirst()) {
                // Eintrag beim DownloadManager weg (z. B. nach Neustart aufgeräumt) – Datei entscheidet
                val f = File(e.filePath)
                return DownloadState(f.exists() && f.length() > 0, !f.exists(), if (f.exists()) 1f else 0f, f.length(), f.length())
            }
            val status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val bytes = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
            return DownloadState(
                done = status == DownloadManager.STATUS_SUCCESSFUL,
                failed = status == DownloadManager.STATUS_FAILED,
                progress = if (total > 0) bytes.toFloat() / total else 0f,
                bytes = bytes,
                total = total,
            )
        }
    }

    @Synchronized
    fun delete(context: Context, itemId: String) {
        val e = find(context, itemId) ?: return
        runCatching { dm(context).remove(e.downloadId) }
        File(e.filePath).delete()
        e.posterPath?.let { File(it).delete() }
        save(context, list(context).filter { it.itemId != itemId })
    }

    fun formatSize(bytes: Long): String =
        if (bytes >= 1_000_000_000) "%.1f GB".format(java.util.Locale.GERMANY, bytes / 1e9)
        else "%d MB".format(bytes / 1_000_000)
}
