package sunflix

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID

/**
 * Spielt über den installierten VLC-Player ab (kann alle Formate, DVD-/Blu-ray-Menüs, Untertitel).
 * Über VLCs Fernsteuerung (RC) wird die Position ausgelesen und an den Server gemeldet.
 */
object Player {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun findVlc(): String? {
        val candidates = listOfNotNull(
            Store.vlcPath,
            System.getenv("ProgramFiles")?.let { "$it\\VideoLAN\\VLC\\vlc.exe" },
            System.getenv("ProgramFiles(x86)")?.let { "$it\\VideoLAN\\VLC\\vlc.exe" },
            "C:\\Program Files\\VideoLAN\\VLC\\vlc.exe",
            "/usr/bin/vlc",
            "/Applications/VLC.app/Contents/MacOS/VLC",
        )
        return candidates.firstOrNull { File(it).exists() }
    }

    /** Lokaler Pfad über die Pfad-Ersetzung, falls die Datei so erreichbar ist. */
    fun localPath(item: Item): String? {
        val from = Store.pathFrom ?: return null
        val to = Store.pathTo ?: return null
        val p = item.path ?: return null
        if (!p.startsWith(from, ignoreCase = true)) return null
        var local = to.trimEnd('\\', '/') + p.substring(from.trimEnd('\\', '/').length)
        if (File.separatorChar == '\\') local = local.replace('/', '\\')
        return local.takeIf { File(it).exists() }
    }

    /** Startet die Wiedergabe. Liefert eine Fehlermeldung oder null. */
    fun play(client: Client, item: Item, startMs: Long, onFinished: () -> Unit = {}): String? {
        val vlc = findVlc() ?: return "VLC wurde nicht gefunden. Bitte VLC installieren (videolan.org) oder den Pfad in den Einstellungen eintragen."
        val session = UUID.randomUUID().toString()
        val local = localPath(item)
        val target = when {
            local == null -> client.streamUrl(item, session)
            item.isDisc && local.lowercase().endsWith(".iso") -> local
            item.isDisc && item.videoType == "BluRay" -> "bluray:///$local"
            item.isDisc && item.videoType == "Dvd" -> "dvd:///$local"
            else -> local
        }
        val port = ServerSocket(0).use { it.localPort }
        val title = if (item.type == "Episode") "${item.seriesName} – ${item.name}" else item.name
        val args = buildList {
            add(vlc); add(target)
            add("--meta-title=$title")
            add("--play-and-exit")
            add("--no-video-title-show")
            if (Store.fullscreen) add("--fullscreen")
            // Bei Disc-Menüs nicht springen
            if (startMs > 0 && !item.isDisc) add("--start-time=${startMs / 1000}")
            add("--extraintf=rc"); add("--rc-host=127.0.0.1:$port"); add("--rc-quiet")
        }
        val process = runCatching { ProcessBuilder(args).redirectErrorStream(true).start() }
            .getOrElse { return "VLC konnte nicht gestartet werden: ${it.message}" }
        // Ausgabe wegwerfen, damit VLC nicht blockiert
        scope.launch { runCatching { process.inputStream.copyTo(java.io.OutputStream.nullOutputStream()) } }

        scope.launch {
            var lastMs = startMs
            client.reportStart(item.id, session, startMs)
            delay(3000)
            var sock: Socket? = null
            var ticks = 0
            while (process.isAlive) {
                runCatching {
                    if (sock == null || sock!!.isClosed) sock = Socket().apply { connect(InetSocketAddress("127.0.0.1", port), 1500); soTimeout = 1500 }
                    val s = sock!!
                    s.getOutputStream().write("get_time\n".toByteArray()); s.getOutputStream().flush()
                    Thread.sleep(250)
                    val buf = ByteArray(512)
                    val n = s.getInputStream().read(buf)
                    val sec = Regex("""(\d+)""").findAll(String(buf, 0, maxOf(n, 0))).lastOrNull()?.value?.toLongOrNull()
                    if (sec != null && sec > 0) lastMs = sec * 1000
                }.onFailure { runCatching { sock?.close() }; sock = null }
                if (++ticks % 5 == 0) client.reportProgress(item.id, session, lastMs, false)
                delay(2000)
            }
            runCatching { sock?.close() }
            client.reportStop(item.id, session, lastMs)
            onFinished()
        }
        return null
    }
}
