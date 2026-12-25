package com.example.sunflix.player

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.example.sunflix.data.Trailers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Trailer in der App abspielen. Lässt sich einer nicht einbetten, kommt der nächste dran. */
object TrailerPlayer {
    fun play(context: Context, videoIds: List<String>, title: String) {
        context.startActivity(Intent(context, TrailerActivity::class.java).putExtra("ids", videoIds.toTypedArray()).putExtra("title", title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/**
 * YouTube-Trailer im offiziellen eingebetteten Player. Fernbedienung: OK = Pause, ◀ ▶ = 10 Sekunden, Zurück = schließen.
 * Läuft immer in der App: Weder Webseite noch YouTube-App werden geöffnet, auch nicht über Links im Player.
 */
class TrailerActivity : ComponentActivity() {
    private var web: WebView? = null
    private var ready = false
    private var left = false
    private val ids by lazy { intent.getStringArrayExtra("ids").orEmpty().filter { Regex("[\\w-]{11}").matches(it) } }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enterFullscreen()
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (ids.isEmpty()) { finish(); return }
        val view = try { WebView(this) } catch (e: Exception) { stop("Dieses Gerät kann keine Trailer anzeigen (Android System WebView fehlt)"); return }
        web = view
        view.setBackgroundColor(Color.BLACK)
        view.settings.javaScriptEnabled = true
        view.settings.domStorageEnabled = true
        view.settings.mediaPlaybackRequiresUserGesture = false
        view.webViewClient = object : WebViewClient() {
            // Links im Player (Kanal, „Auf YouTube ansehen“) nirgends öffnen – der Trailer bleibt in der App
            override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean = request.isForMainFrame
            override fun onRenderProcessGone(v: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean { web = null; finish(); return true }
        }
        view.addJavascriptInterface(Events(), "Sunflix")
        setContentView(view)
        // YouTube verlangt als Absender eine https-Adresse aus der App-Kennung, sonst Fehler 153
        view.loadDataWithBaseURL("https://$packageName", page(ids), "text/html", "UTF-8", null)
        lifecycleScope.launch { delay(15_000); if (!ready) stop("Der Trailer lädt nicht – Internet prüfen") }
    }

    inner class Events {
        @JavascriptInterface fun ready() = runOnUiThread { ready = true }
        @JavascriptInterface fun ended() = runOnUiThread { finish() }
        @JavascriptInterface fun blocked(id: String) = runOnUiThread { if (id in ids) Trailers.block(this@TrailerActivity, id) }
        @JavascriptInterface fun none() = runOnUiThread { stop("Dieser Trailer lässt sich nicht einbetten") }
    }

    private fun stop(message: String) {
        if (left || isFinishing) return
        left = true
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        finish()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val script = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> "toggle()"
            KeyEvent.KEYCODE_MEDIA_PLAY -> "player.playVideo()"
            KeyEvent.KEYCODE_MEDIA_PAUSE -> "player.pauseVideo()"
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> "jump(-10)"
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> "jump(10)"
            KeyEvent.KEYCODE_MEDIA_STOP -> { finish(); return true }
            else -> return super.dispatchKeyEvent(event)
        }
        val hold = script.startsWith("jump")
        if (ready && event.action == KeyEvent.ACTION_DOWN && (hold || event.repeatCount == 0)) web?.evaluateJavascript(script, null)
        return true
    }

    override fun onPause() { super.onPause(); if (ready) web?.evaluateJavascript("player.pauseVideo()", null); web?.onPause() }
    override fun onResume() { super.onResume(); web?.onResume() }
    override fun onDestroy() {
        web?.let { (it.parent as? android.view.ViewGroup)?.removeView(it); it.destroy() }
        web = null
        super.onDestroy()
    }

    private fun page(ids: List<String>) = """
        <!DOCTYPE html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
        <meta name="referrer" content="strict-origin-when-cross-origin">
        <style>html,body{margin:0;height:100%;background:#000;overflow:hidden}#p{position:fixed;inset:0;width:100%;height:100%}</style></head>
        <body><div id="p"></div><script>
        var ids=[${ids.joinToString(",") { "'$it'" }}],n=0,player;
        function onYouTubeIframeAPIReady(){player=new YT.Player('p',{width:'100%',height:'100%',videoId:ids[0],
          playerVars:{autoplay:1,playsinline:1,fs:0,rel:0,hl:'de',iv_load_policy:3},
          events:{onReady:function(e){Sunflix.ready();e.target.playVideo()},onError:function(){Sunflix.blocked(ids[n]);if(++n<ids.length)player.loadVideoById(ids[n]);else Sunflix.none()},
            onStateChange:function(e){if(e.data===0)Sunflix.ended()}}})}
        function toggle(){player.getPlayerState()===1?player.pauseVideo():player.playVideo()}
        function jump(s){player.seekTo(Math.max(0,player.getCurrentTime()+s),true)}
        </script><script src="https://www.youtube.com/iframe_api"></script></body></html>
    """.trimIndent()
}
