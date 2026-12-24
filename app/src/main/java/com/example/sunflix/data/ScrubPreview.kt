package com.example.sunflix.data

import android.content.Context
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Vorschaubilder für die Zeitleiste. [index] sagt, welches Bild zu einer Stelle gehört, [image] lädt es. */
interface ScrubPreview {
    fun index(ms: Long): Int
    suspend fun image(index: Int): ImageBitmap?

    companion object {
        /**
         * Sucht, was der Server hat: Emby-Vorschaubilder (BIF), Jellyfin-Trickplay, sonst die Bilder der Kapitel.
         * null = nichts vorhanden (dann zeigt die Zeitleiste nur die Uhrzeit).
         */
        suspend fun load(context: Context, client: EmbyClient, itemId: String, source: MediaSourceInfo?): ScrubPreview? {
            val item = runCatching { JSONObject(client.rawGet("/Users/${client.userId}/Items/$itemId?Fields=Chapters,Trickplay")) }.getOrNull()
                ?: return null
            val found = if (client.isJellyfin) TileFrames.from(client, itemId, item, source?.id) else BifFrames.load(context, client, itemId, source)
            return found ?: ChapterFrames.from(client, itemId, item)
        }
    }
}

/** Letzter Eintrag, dessen Startzeit nicht nach [ms] liegt. */
internal fun lastBefore(starts: LongArray, ms: Long): Int {
    val i = java.util.Arrays.binarySearch(starts, ms)
    return (if (i >= 0) i else -i - 2).coerceIn(0, (starts.size - 1).coerceAtLeast(0))
}

/** BIF-Datei: Kopf (64 Byte), Verzeichnis aus Zeit + Position je Bild, danach die JPEGs. */
internal class BifFrames private constructor(private val file: File, val starts: LongArray, private val offsets: LongArray) : ScrubPreview {
    override fun index(ms: Long) = lastBefore(starts, ms)

    fun bytes(index: Int): ByteArray? = runCatching {
        val size = (offsets[index + 1] - offsets[index]).toInt()
        require(size in 1..5_000_000)
        RandomAccessFile(file, "r").use { f -> f.seek(offsets[index]); ByteArray(size).also { f.readFully(it) } }
    }.getOrNull()

    override suspend fun image(index: Int) = withContext(Dispatchers.IO) { bytes(index)?.let { Platform.decodeImage(it) } }

    companion object {
        private val MAGIC = byteArrayOf(0x89.toByte(), 0x42, 0x49, 0x46, 0x0d, 0x0a, 0x1a, 0x0a)
        private const val WIDTH = 320
        private const val KEEP = 6

        fun open(file: File): BifFrames? = runCatching {
            RandomAccessFile(file, "r").use { f ->
                val head = ByteArray(64).also { f.readFully(it) }
                if (!head.copyOf(8).contentEquals(MAGIC)) return null
                val h = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
                val count = h.getInt(12)
                val unit = (h.getInt(16).toLong() and 0xffffffffL).let { if (it == 0L) 1000L else it }
                if (count !in 1..100_000) return null
                val table = ByteBuffer.wrap(ByteArray((count + 1) * 8).also { f.readFully(it) }).order(ByteOrder.LITTLE_ENDIAN)
                val starts = LongArray(count) { (table.getInt(it * 8).toLong() and 0xffffffffL) * unit }
                val offsets = LongArray(count + 1) { table.getInt(it * 8 + 4).toLong() and 0xffffffffL }
                if (offsets.last() > file.length()) return null     // unvollständig geladen
                BifFrames(file, starts, offsets)
            }
        }.getOrNull()

        suspend fun load(context: Context, client: EmbyClient, itemId: String, source: MediaSourceInfo?): BifFrames? {
            val id = source?.takeIf { it.alternate }?.itemId ?: itemId
            val dir = File(context.cacheDir, "preview").apply { mkdirs() }
            val file = File(dir, "$id.bif".replace(Regex("[^a-zA-Z0-9._-]"), "_"))
            if (file.exists()) { open(file)?.let { file.setLastModified(System.currentTimeMillis()); return it }; file.delete() }
            // Erst fragen, ob es Bilder gibt – sonst fordert man den großen Abruf umsonst an
            val none = runCatching {
                JSONObject(client.rawGet("/Items/$id/ThumbnailSet?Width=$WIDTH")).let { (it.optJSONArray("Thumbnails")?.length() ?: 0) == 0 }
            }.getOrDefault(false)
            if (none || !client.fetchTo("/Videos/$id/index.bif?Width=$WIDTH", file)) return null
            dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(KEEP)?.forEach { it.delete() }
            return open(file) ?: run { file.delete(); null }
        }
    }
}

/** Jellyfin „Trickplay“: viele kleine Bilder als Kacheln in einem großen. */
internal class TileFrames(
    private val client: EmbyClient, private val itemId: String, private val sourceId: String?,
    private val w: Int, private val h: Int, private val cols: Int, private val rows: Int, private val count: Int, private val interval: Long,
) : ScrubPreview {
    private val sheets = object : LinkedHashMap<Int, ByteArray>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, ByteArray>?) = size > 4
    }

    override fun index(ms: Long) = (ms / interval).toInt().coerceIn(0, count - 1)

    /** Kachelblatt und linke obere Ecke des Bildes */
    fun place(index: Int): Triple<Int, Int, Int> {
        val inSheet = index % (cols * rows)
        return Triple(index / (cols * rows), inSheet % cols * w, inSheet / cols * h)
    }

    override suspend fun image(index: Int): ImageBitmap? {
        val (sheet, x, y) = place(index)
        val bytes = synchronized(sheets) { sheets[sheet] }
            ?: client.fetch("/Videos/$itemId/Trickplay/$w/$sheet.jpg" + (sourceId?.let { "?MediaSourceId=$it" } ?: ""))
                ?.also { synchronized(sheets) { sheets[sheet] = it } } ?: return null
        return withContext(Dispatchers.IO) { Platform.decodeImage(bytes, x, y, w, h) }
    }

    companion object {
        fun from(client: EmbyClient, itemId: String, item: JSONObject, sourceId: String?): TileFrames? {
            val all = item.optJSONObject("Trickplay") ?: return null
            val key = sourceId?.takeIf { all.has(it) } ?: all.keys().asSequence().firstOrNull() ?: return null
            val sizes = all.optJSONObject(key) ?: return null
            val o = sizes.keys().asSequence().mapNotNull { sizes.optJSONObject(it) }
                .minByOrNull { kotlin.math.abs(it.optInt("Width") - 320) } ?: return null
            val n = listOf("Width", "Height", "TileWidth", "TileHeight", "ThumbnailCount", "Interval").map { o.optInt(it) }
            if (n.any { it <= 0 }) return null
            return TileFrames(client, itemId, key, n[0], n[1], n[2], n[3], n[4], n[5].toLong())
        }
    }
}

/** Notlösung ohne Vorschaubilder: ein Bild je Kapitel. */
internal class ChapterFrames(private val client: EmbyClient, private val itemId: String, private val starts: LongArray, private val tags: List<Pair<Int, String>>) : ScrubPreview {
    override fun index(ms: Long) = lastBefore(starts, ms)
    override suspend fun image(index: Int): ImageBitmap? {
        val (nr, tag) = tags.getOrNull(index) ?: return null
        val bytes = client.fetch("/Items/$itemId/Images/Chapter/$nr?maxWidth=320&quality=80&tag=$tag") ?: return null
        return withContext(Dispatchers.IO) { Platform.decodeImage(bytes) }
    }

    companion object {
        fun from(client: EmbyClient, itemId: String, item: JSONObject): ChapterFrames? {
            val arr = item.optJSONArray("Chapters") ?: return null
            val list = (0 until arr.length()).mapNotNull { i ->
                val c = arr.getJSONObject(i)
                c.str("ImageTag")?.let { Triple(c.optLong("StartPositionTicks") / 10_000, i, it) }
            }.sortedBy { it.first }
            if (list.size < 2) return null
            return ChapterFrames(client, itemId, LongArray(list.size) { list[it].first }, list.map { it.second to it.third })
        }
    }
}
