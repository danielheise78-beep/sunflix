package com.example.sunflix.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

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

data class DownloadState(val done: Boolean, val failed: Boolean, val progress: Float, val bytes: Long, val total: Long)

/** Windows: Downloads nach „Videos\Sunflix“, mit Fortsetzen nach Abbruch. */
object Downloads {
    private const val PREFS = "sunflix_downloads"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = ConcurrentHashMap<String, DownloadState>()

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun list(context: Context): List<DownloadEntry> = runCatching {
        val arr = JSONArray(prefs(context).getString("list", "[]"))
        List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            DownloadEntry(
                o.getString("itemId"), o.getString("name"), o.optString("subtitle").ifBlank { null }, o.optString("type"),
                o.optString("rating").ifBlank { null }, o.optLong("runtimeMs"), o.optBoolean("iso"), o.optBoolean("compact"),
                o.optLong("downloadId"), o.getString("filePath"), o.optString("posterPath").ifBlank { null },
            )
        }
    }.getOrDefault(emptyList())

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

    fun find(context: Context, itemId: String) = list(context).firstOrNull { it.itemId == itemId }

    fun completedFile(context: Context, itemId: String): File? {
        val e = find(context, itemId) ?: return null
        val f = File(e.filePath)
        return if (state(context, e).done && f.exists()) f else null
    }

    fun dir(): File {
        val videos = File(System.getProperty("user.home"), "Videos")
        return File(if (videos.exists()) videos else File(System.getProperty("user.home")), "Sunflix").apply { mkdirs() }
    }

    private fun safe(name: String) = name.replace(Regex("""[\\/:*?"<>|]"""), "_").take(80)

    suspend fun start(context: Context, client: EmbyClient, item: EmbyItem, compact: Boolean) {
        val source = client.mediaSource(item.id)
        val ext = when {
            compact -> "mp4"
            item.withVersion(source).isIso -> "iso"
            else -> source?.container?.substringBefore(',') ?: item.path?.substringAfterLast('.', "mkv")?.lowercase() ?: "mkv"
        }
        val baseName = safe(if (item.type == "Episode") "${item.seriesName ?: ""} - ${item.subtitle ?: ""} - ${item.name}" else "${item.name}${item.year?.let { " ($it)" } ?: ""}")
        val target = File(dir(), "$baseName.$ext")
        val url = if (compact) client.compactDownloadUrl(
            item, source,
            Settings(context).let { s -> source?.resolveTrack(s.audioPrefFor(item.id, item.seriesId), s.audioLanguage)?.streamIndex }
        ) else client.discUrl(item, source)

        val poster = item.coverImage?.let { (imgId, tag) ->
            runCatching {
                val f = File(File(dir(), ".cover").apply { mkdirs() }, "${item.id}.jpg")
                withContext(Dispatchers.IO) {
                    (URL(client.imageUrl(imgId, tag, maxHeight = 450)).openConnection() as HttpURLConnection).run {
                        try { inputStream.use { input -> f.outputStream().use { input.copyTo(it) } } } finally { disconnect() }
                    }
                }
                f.absolutePath
            }.getOrNull()
        }
        val entry = DownloadEntry(
            itemId = item.id,
            name = if (item.type == "Episode") "${item.seriesName ?: ""} – ${item.name}" else item.name,
            subtitle = item.subtitle, type = item.type, rating = item.officialRating,
            runtimeMs = item.runTimeTicks?.div(10_000) ?: 0L, iso = item.withVersion(source).isIso && !compact, compact = compact,
            downloadId = System.currentTimeMillis(), filePath = target.absolutePath, posterPath = poster,
        )
        save(context, list(context).filter { it.itemId != item.id } + entry)
        Stats.inc(context, Stats.DOWNLOAD)
        run(context, entry, url)
    }

    private fun run(context: Context, e: DownloadEntry, url: String) {
        running[e.itemId] = DownloadState(false, false, 0f, 0, 0)
        scope.launch {
            val part = File(e.filePath + ".part")
            try {
                var attempt = 0
                while (true) {
                    try {
                        val have = if (part.exists()) part.length() else 0L
                        val c = URL(url).openConnection() as HttpURLConnection
                        c.connectTimeout = 20_000; c.readTimeout = 60_000
                        if (have > 0) c.setRequestProperty("Range", "bytes=$have-")
                        val code = c.responseCode
                        if (code !in 200..299) throw EmbyException("Download fehlgeschlagen ($code)")
                        val append = code == 206
                        val total = (if (append) have else 0L) + c.contentLengthLong.coerceAtLeast(0)
                        var done = if (append) have else 0L
                        c.inputStream.use { input ->
                            java.io.FileOutputStream(part, append).use { out ->
                                val buf = ByteArray(256 * 1024)
                                var last = 0L
                                while (true) {
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    out.write(buf, 0, n)
                                    done += n
                                    if (done - last > 2_000_000) {
                                        last = done
                                        running[e.itemId] = DownloadState(false, false, if (total > 0) done.toFloat() / total else 0f, done, total)
                                    }
                                }
                            }
                        }
                        c.disconnect()
                        break
                    } catch (ex: Exception) {
                        if (++attempt >= 5 || !running.containsKey(e.itemId)) throw ex
                        kotlinx.coroutines.delay(5000L * attempt)
                    }
                }
                val target = File(e.filePath)
                target.delete()
                part.renameTo(target)
                running.remove(e.itemId)
                android.widget.Toast.makeText(context, "⬇ Fertig: ${e.name}", android.widget.Toast.LENGTH_LONG).show()
            } catch (ex: Exception) {
                running[e.itemId] = DownloadState(false, true, 0f, 0, 0)
            }
        }
    }

    fun state(context: Context, e: DownloadEntry): DownloadState {
        running[e.itemId]?.let { return it }
        val f = File(e.filePath)
        if (f.exists() && f.length() > 0) return DownloadState(true, false, 1f, f.length(), f.length())
        val part = File(e.filePath + ".part")
        return DownloadState(false, true, 0f, part.length(), 0)
    }

    fun delete(context: Context, itemId: String) {
        val e = find(context, itemId) ?: return
        running.remove(itemId)
        File(e.filePath).delete()
        File(e.filePath + ".part").delete()
        e.posterPath?.let { File(it).delete() }
        save(context, list(context).filter { it.itemId != itemId })
    }

    fun formatSize(bytes: Long): String =
        if (bytes >= 1_000_000_000) "%.1f GB".format(java.util.Locale.GERMANY, bytes / 1e9)
        else "%d MB".format(bytes / 1_000_000)
}
