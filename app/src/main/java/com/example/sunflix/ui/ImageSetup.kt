package com.example.sunflix.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import coil3.ImageLoader
import coil3.Uri
import coil3.compose.setSingletonImageLoaderFactory
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okio.Buffer
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger

/** Für die Diagnose: letzter Fehler beim Laden eines Bildes */
object ImageDiag {
    private val loadedCount = AtomicInteger(0)
    var lastError by androidx.compose.runtime.mutableStateOf<String?>(null)
    var loaded by androidx.compose.runtime.mutableIntStateOf(0)

    internal fun recordSuccess() {
        val count = loadedCount.incrementAndGet()
        DiagScope.launch { loaded = count }
    }

    internal fun recordError(err: String) {
        DiagScope.launch { lastError = err }
    }

    private val DiagScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
}

/**
 * Lädt Cover über dieselbe Netzwerk-Technik wie die übrigen Server-Anfragen (HttpURLConnection).
 * Hintergrund: Auf manchen Fernseh-Geräten (Nvidia Shield, Fire TV) klappten die Server-Anfragen,
 * die Bilder über die Standard-Bibliothek aber nicht. Mit eigenem Zwischenspeicher auf dem Gerät.
 */
class UrlConnectionFetcher(private val url: String, private val cacheDir: File?) : Fetcher {
    override suspend fun fetch(): FetchResult = withContext(Dispatchers.IO) {
        val file = cacheDir?.let { File(it, key(url)) }
        if (file != null && file.exists() && file.length() > 0) {
            return@withContext SourceFetchResult(ImageSource(file.toOkioPath(), FileSystem.SYSTEM), null, DataSource.DISK)
        }
        var error: Exception? = null
        for (attempt in 0 until 2) {
            try {
                val c = URL(url).openConnection() as HttpURLConnection
                c.connectTimeout = 15_000
                c.readTimeout = 30_000
                c.instanceFollowRedirects = true
                c.setRequestProperty("Accept", "image/webp,image/*,*/*")
                try {
                    val code = c.responseCode
                    if (code !in 200..299) throw IOException("HTTP $code")
                    val mime = c.contentType
                    ImageDiag.recordSuccess()
                    if (file != null) {
                        val tmp = File(file.parentFile, "${file.name}.${java.util.UUID.randomUUID()}.tmp")
                        try {
                            c.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it) } }
                            if (!tmp.renameTo(file)) {
                                if (!file.exists() || file.length() == 0L) {
                                    file.delete()
                                    if (!tmp.renameTo(file)) throw IOException("Cache-Datei konnte nicht gespeichert werden")
                                }
                            }
                        } finally {
                            if (tmp.exists()) tmp.delete()
                        }
                        return@withContext SourceFetchResult(ImageSource(file.toOkioPath(), FileSystem.SYSTEM), mime, DataSource.NETWORK)
                    }
                    val bytes = c.inputStream.use { it.readBytes() }
                    return@withContext SourceFetchResult(ImageSource(Buffer().write(bytes), FileSystem.SYSTEM), mime, DataSource.NETWORK)
                } finally {
                    c.disconnect()
                }
            } catch (e: Exception) {
                error = e
            }
        }
        ImageDiag.recordError("${error?.javaClass?.simpleName}: ${error?.message}\n$url")
        throw error ?: IOException("Bild konnte nicht geladen werden")
    }

    private fun key(u: String): String =
        java.security.MessageDigest.getInstance("SHA-1").digest(u.toByteArray()).joinToString("") { "%02x".format(it) }

    class Factory(private val cacheDir: File?) : Fetcher.Factory<Uri> {
        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? =
            if (data.scheme.equals("http", true) || data.scheme.equals("https", true)) UrlConnectionFetcher(data.toString(), cacheDir) else null
    }
}

/** Einmal beim Start: Bildlader einrichten (inkl. Aufräumen des Bild-Speichers über 400 MB). */
@Composable
fun SetupImageLoader() {
    val context = LocalContext.current
    setSingletonImageLoaderFactory { platformContext ->
        val dir = File(context.cacheDir, "img").apply { mkdirs() }
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                val files = dir.listFiles().orEmpty()
                if (files.sumOf { it.length() } > 400L * 1024 * 1024) {
                    files.sortedBy { it.lastModified() }.take(files.size / 2).forEach { it.delete() }
                }
            }
        }
        ImageLoader.Builder(platformContext)
            // Eigene Komponenten haben Vorrang vor der automatisch eingebundenen Netzwerkbibliothek
            .components { add(UrlConnectionFetcher.Factory(dir)) }
            .build()
    }
}
