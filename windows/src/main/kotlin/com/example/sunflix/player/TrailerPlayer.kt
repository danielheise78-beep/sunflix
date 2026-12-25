package com.example.sunflix.player

import android.content.Context
import android.widget.Toast
import com.example.sunflix.data.Trailers
import com.sun.net.httpserver.HttpServer
import org.eclipse.swt.SWT
import org.eclipse.swt.browser.Browser
import org.eclipse.swt.browser.OpenWindowListener
import org.eclipse.swt.layout.FillLayout
import org.eclipse.swt.widgets.Display
import org.eclipse.swt.widgets.Shell
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Windows: YouTube-Trailer im offiziellen eingebetteten Player, in einem eigenen Vollbild-Fenster der App.
 * Die Darstellung übernimmt Microsoft Edge WebView2 (in Windows 10/11 enthalten) über SWT.
 */
object TrailerPlayer {
    private val open = AtomicBoolean(false)

    fun play(context: Context, videoIds: List<String>, title: String) {
        val ids = videoIds.filter { Regex("[\\w-]{11}").matches(it) }
        if (ids.isEmpty() || !open.compareAndSet(false, true)) return
        Thread({
            try {
                val problem = show(ids, title) { Trailers.block(context, it) }
                if (problem != null) javax.swing.SwingUtilities.invokeLater { Toast.makeText(context, problem, Toast.LENGTH_LONG).show() }
            } finally { open.set(false) }
        }, "Trailer").apply { isDaemon = true }.start()
    }

    /** Liefert null, wenn alles lief, sonst eine Meldung. Blockiert, bis das Fenster zu ist. */
    internal fun show(ids: List<String>, title: String, onBlocked: (String) -> Unit): String? {
        var problem: String? = null
        var page: TrailerPage? = null
        var display: Display? = null
        try {
            System.setProperty("org.eclipse.swt.browser.EdgeArgs", "--autoplay-policy=no-user-gesture-required")
            System.setProperty("org.eclipse.swt.browser.EdgeDataDir",
                java.io.File(System.getenv("LOCALAPPDATA") ?: System.getProperty("java.io.tmpdir"), "Sunflix/WebView").path)
            val d = Display().also { display = it }
            val shell = Shell(d, SWT.NO_TRIM or SWT.ON_TOP)
            shell.text = title
            shell.layout = FillLayout()
            shell.background = d.getSystemColor(SWT.COLOR_BLACK)
            // Auf dem Bildschirm, auf dem gerade gearbeitet wird
            val cursor = d.cursorLocation
            shell.bounds = (d.monitors.firstOrNull { it.bounds.contains(cursor) } ?: d.primaryMonitor).bounds
            val browser = Browser(shell, SWT.EDGE)
            fun close() { if (!d.isDisposed) d.asyncExec { if (!shell.isDisposed) shell.close() } }
            var ready = false
            page = TrailerPage(ids, title) { event, id ->
                when (event) {
                    "ready" -> ready = true
                    "blocked" -> onBlocked(id)
                    "none" -> { problem = "Dieser Trailer lässt sich nicht einbetten"; close() }
                    "close" -> close()
                }
            }
            // Links im Player öffnen kein weiteres Fenster und keine Webseite
            browser.addOpenWindowListener(OpenWindowListener { e -> e.required = true })
            listOf(browser, shell).forEach { it.addListener(SWT.KeyDown) { e -> if (e.keyCode == SWT.ESC.code) close() } }
            shell.addListener(SWT.Traverse) { e -> if (e.detail == SWT.TRAVERSE_ESCAPE) close() }
            browser.url = page.url
            shell.open()
            browser.setFocus()
            d.timerExec(15_000) { if (!ready && !shell.isDisposed) { problem = "Der Trailer lädt nicht – Internet prüfen"; shell.close() } }
            while (!shell.isDisposed) if (!d.readAndDispatch()) d.sleep()
        } catch (e: Throwable) {
            // SWTError: WebView2 fehlt; UnsatisfiedLinkError: kein Windows
            problem = "Trailer brauchen „Microsoft Edge WebView2“ – bitte über Windows Update installieren"
        } finally {
            page?.close()
            runCatching { display?.dispose() }
        }
        return problem
    }
}

/**
 * Kleine Seite mit dem YouTube-Player, nur für diesen PC (127.0.0.1). YouTube verlangt eine echte Absender-Adresse,
 * darum reicht eine lose HTML-Datei nicht. Lässt sich ein Trailer nicht einbetten, kommt der nächste dran.
 */
internal class TrailerPage(ids: List<String>, title: String, private val onEvent: (String, String) -> Unit) {
    private val key = java.util.UUID.randomUUID().toString()
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0)
    val url get() = "http://localhost:${server.address.port}/$key/"

    init {
        val html = html(ids, title).toByteArray()
        server.createContext("/$key/") { x ->
            val event = x.requestURI.path.removePrefix("/$key/")
            val body = if (event.isEmpty()) html else ByteArray(0)
            if (event.isNotEmpty()) onEvent(event, x.requestURI.query.orEmpty())
            x.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
            x.responseHeaders.add("Referrer-Policy", "strict-origin-when-cross-origin")
            x.sendResponseHeaders(200, if (body.isEmpty()) -1L else body.size.toLong())
            if (body.isNotEmpty()) x.responseBody.write(body)
            x.close()
        }
        server.start()
    }

    fun close() = server.stop(0)

    private fun html(ids: List<String>, title: String): String {
        val safe = title.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        return """
            <!DOCTYPE html><html lang="de"><head><meta charset="utf-8"><title>$safe</title><style>
            html,body{margin:0;height:100%;background:#000;color:#fff;font:600 15px "Segoe UI",sans-serif;overflow:hidden}
            #bar{height:44px;display:flex;align-items:center;justify-content:space-between;padding:0 8px 0 18px}
            #bar button{all:unset;cursor:pointer;padding:8px 14px;border-radius:18px;background:#262a33}#bar button:hover{background:#3a404d}
            #box{position:absolute;top:44px;left:0;right:0;bottom:0}#p{width:100%;height:100%;border:0}
            </style></head><body><div id="bar"><span>$safe</span><button onclick="send('close')">Schließen (Esc)</button></div><div id="box"><div id="p"></div></div><script>
            var ids=[${ids.joinToString(",") { "'$it'" }}],n=0,player;
            function send(e,q){fetch(e+(q?'?'+q:''))}
            function onYouTubeIframeAPIReady(){player=new YT.Player('p',{width:'100%',height:'100%',videoId:ids[0],
              playerVars:{autoplay:1,fs:0,rel:0,hl:'de',iv_load_policy:3,origin:location.origin},
              events:{onReady:function(e){send('ready');e.target.playVideo()},
                onStateChange:function(e){if(e.data===0)send('close')},
                onError:function(){send('blocked',ids[n]);if(++n<ids.length)player.loadVideoById(ids[n]);else send('none')}}})}
            addEventListener('keydown',function(e){if(e.key==='Escape')send('close');if(!player||!player.getPlayerState)return;
              if(e.key===' '){e.preventDefault();player.getPlayerState()===1?player.pauseVideo():player.playVideo()}
              if(e.key==='ArrowLeft'||e.key==='ArrowRight')player.seekTo(Math.max(0,player.getCurrentTime()+(e.key==='ArrowLeft'?-10:10)),true)});
            </script><script src="https://www.youtube.com/iframe_api"></script></body></html>
        """.trimIndent()
    }
}
