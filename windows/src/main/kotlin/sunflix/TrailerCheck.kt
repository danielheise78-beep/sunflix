package sunflix

import com.sun.net.httpserver.HttpServer
import org.eclipse.swt.SWT
import org.eclipse.swt.browser.Browser
import org.eclipse.swt.layout.FillLayout
import org.eclipse.swt.widgets.Display
import org.eclipse.swt.widgets.Shell
import java.net.InetSocketAddress

/** Nur für den GitHub-Build: Startet die Webansicht unter Windows wirklich und führt sie JavaScript aus? */
object TrailerCheck {
    @JvmStatic fun main(args: Array<String>) {
        var hit = false
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { x ->
            if (x.requestURI.path == "/ok") hit = true
            val b = "<script>fetch('/ok')</script>".toByteArray()
            x.responseHeaders.add("Content-Type", "text/html"); x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.write(b); x.close()
        }
        server.start()
        System.setProperty("org.eclipse.swt.browser.EdgeDataDir", java.nio.file.Files.createTempDirectory("sfweb").toString())
        val d = Display(); val s = Shell(d, SWT.NO_TRIM or SWT.ON_TOP); s.layout = FillLayout(); s.setSize(640, 400)
        Browser(s, SWT.EDGE).url = "http://localhost:${server.address.port}/"
        s.open()
        val end = System.currentTimeMillis() + 60_000
        while (!hit && System.currentTimeMillis() < end) if (!d.readAndDispatch()) Thread.sleep(20)
        println("Webansicht: " + if (hit) "OK" else "keine Antwort")
        Runtime.getRuntime().halt(if (hit) 0 else 1)
    }
}
