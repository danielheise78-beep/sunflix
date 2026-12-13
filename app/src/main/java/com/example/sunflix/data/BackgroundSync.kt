package com.example.sunflix.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.sunflix.R
import com.example.sunflix.widget.ContinueWidget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/**
 * Hintergrund-Job (alle 3 Stunden, nur mit Netz):
 * meldet neue Filme/Serien per Benachrichtigung und aktualisiert das Widget.
 */
class SunflixWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        KidsMode.load(Settings(ctx))
        val client = SessionStore(ctx).client()
        runCatching { ContinueWidget.refresh(ctx, client) }
        if (client != null && Settings(ctx).notifyNew) runCatching { BackgroundSync.checkNewItems(ctx, client) }
        if (Settings(ctx).notifyNew) runCatching { BackgroundSync.checkRequests(ctx) }
        if (Updater.dueForCheck(ctx)) runCatching { Updater.check(ctx)?.let { BackgroundSync.notifyUpdate(ctx, it) } }
        return Result.success()
    }
}

object BackgroundSync {
    private const val CHANNEL = "new_media"
    private const val PERIODIC = "sunflix_periodic"
    private const val ONCE = "sunflix_once"

    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<SunflixWorker>(3, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun runOnce(context: Context) {
        val request = OneTimeWorkRequestBuilder<SunflixWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(ONCE, ExistingWorkPolicy.REPLACE, request)
    }

    private fun readOrderedIds(prefs: android.content.SharedPreferences, orderedKey: String, legacyKey: String): List<String>? {
        val raw = prefs.getString(orderedKey, null)
        if (raw != null) return raw.split('\n').filter { it.isNotEmpty() }
        return prefs.getStringSet(legacyKey, null)?.toList()
    }

    private fun writeOrderedIds(prefs: android.content.SharedPreferences, orderedKey: String, ids: List<String>, max: Int) {
        val deduped = LinkedHashSet<String>(ids.size)
        for (id in ids) {
            deduped.remove(id)
            deduped.add(id)
        }
        val trimmed = if (deduped.size > max) deduped.toList().takeLast(max) else deduped.toList()
        prefs.edit { putString(orderedKey, trimmed.joinToString("\n")) }
    }

    /** Vergleicht „Zuletzt hinzugefügt“ mit dem letzten Stand und meldet Neues. */
    suspend fun checkNewItems(context: Context, client: EmbyClient) {
        val prefs = context.getSharedPreferences("sunflix_notify", Context.MODE_PRIVATE)
        val legacyKey = "seen_" + client.userId
        val key = "seen_ord_" + client.userId
        val latest = client.latest()
        val seenList = readOrderedIds(prefs, key, legacyKey)
        val ids = latest.map { it.id }
        if (seenList == null) {
            // Erster Lauf: nur merken, nichts melden
            writeOrderedIds(prefs, key, ids, 400)
            return
        }
        val seen = seenList.toSet()
        val fresh = latest.filter { it.id !in seen }
        writeOrderedIds(prefs, key, seenList + ids, 400)
        if (fresh.isEmpty() || !canNotify(context)) return
        ensureChannel(context)

        val nm = NotificationManagerCompat.from(context)
        if (fresh.size > 3) {
            // Viele neue Titel: eine Sammelmeldung
            val n = NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_sunflix)
                .setContentTitle("${fresh.size} neue Titel in Sunflix")
                .setContentText(fresh.take(5).joinToString(", ") { it.name })
                .setStyle(NotificationCompat.BigTextStyle().bigText(fresh.take(10).joinToString("\n") { "• ${it.name}" }))
                .setContentIntent(ContinueWidget.openIntent(context, null, 50))
                .setAutoCancel(true)
                .build()
            nm.notify(4711, n)
        } else {
            fresh.forEachIndexed { i, item ->
                val poster = item.coverImage?.let { (id, tag) -> loadBitmap(client.imageUrl(id, tag, maxHeight = 300)) }
                val title = if (item.type == "Episode") "Neue Folge: ${item.seriesName ?: item.name}" else "Neu: ${item.name}"
                val n = NotificationCompat.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.ic_stat_sunflix)
                    .setContentTitle(title)
                    .setContentText(listOfNotNull(item.subtitle, item.genres.take(2).joinToString(", ").ifBlank { null }).joinToString(" · "))
                    .setLargeIcon(poster)
                    .setContentIntent(ContinueWidget.openIntent(context, item.id, 60 + i))
                    .setAutoCancel(true)
                    .build()
                nm.notify(item.id.hashCode(), n)
            }
        }
    }

    /** „Sunflix 1.25 ist da“ – Tippen öffnet die App, dort erscheint der Update-Dialog. */
    fun notifyUpdate(context: Context, info: UpdateInfo) {
        if (!canNotify(context)) return
        ensureChannel(context)
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_sunflix)
            .setContentTitle("☀ ${info.title} ist da")
            .setContentText(info.notes.lines().firstOrNull()?.ifBlank { null } ?: "Tippen zum Aktualisieren")
            .setContentIntent(ContinueWidget.openIntent(context, null, 90))
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(9001, n)
    }

    /** Meldet, wenn eine Seerr-Anfrage verfügbar geworden ist. */
    suspend fun checkRequests(context: Context) {
        val seerr = SeerrClient.fromSettings(Settings(context)) ?: return
        val prefs = context.getSharedPreferences("sunflix_notify", Context.MODE_PRIVATE)
        val doneList = readOrderedIds(prefs, "requests_available_ord", "requests_available")
        val requests = seerr.requests(30)
        val availableNow = requests.filter { it.mediaStatus == 5 }.map { it.id.toString() }
        writeOrderedIds(prefs, "requests_available_ord", doneList.orEmpty() + availableNow, 300)
        if (doneList == null || !canNotify(context)) return   // erster Lauf: nur merken
        val done = doneList.toSet()
        val fresh = seerr.withDetails(requests.filter { it.id.toString() in availableNow && it.id.toString() !in done })
        if (fresh.isEmpty()) return
        ensureChannel(context)
        fresh.take(5).forEach { r ->
            val title = r.details?.title ?: "Deine Anfrage"
            val n = NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_sunflix)
                .setContentTitle("✓ $title ist jetzt verfügbar")
                .setContentText("Angefragt von ${r.requestedBy} – tippen zum Ansehen")
                .setContentIntent(ContinueWidget.openIntent(context, r.serverItemId, 200 + r.id % 100))
                .setAutoCancel(true)
                .build()
            NotificationManagerCompat.from(context).notify(70000 + r.id, n)
        }
    }

    private fun canNotify(context: Context) =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Neu in Sunflix", NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { description = "Meldet neue Filme und Folgen auf deinem Server" }
            )
        }
    }

    /** Kleines Bild laden (für Widget und Benachrichtigung), skaliert gegen zu große RemoteViews-Bitmaps. */
    suspend fun loadBitmap(url: String, maxSizePx: Int = 480): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 8_000
            conn.readTimeout = 15_000
            try {
                if (conn.responseCode != 200) return@runCatching null
                val bytes = conn.inputStream.use { it.readBytes() }
                if (bytes.isEmpty()) return@runCatching null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                while (bounds.outWidth / sample > maxSizePx || bounds.outHeight / sample > maxSizePx) sample *= 2
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }
}

/** Ziel, das beim Öffnen aus Widget/Benachrichtigung angezeigt werden soll. */
object DeepLink {
    var itemId by androidx.compose.runtime.mutableStateOf<String?>(null)
    /** Reiter aus einem App-Kurzbefehl (Search, Ai, Discover, Downloads) */
    var tab by androidx.compose.runtime.mutableStateOf<String?>(null)
    /** Suche öffnen und sofort zuhören (Kurzbefehl „Sprachsuche“) */
    @Volatile var voice: Boolean = false
}
