package com.example.sunflix.data

/** Android-Version (der Windows-Client ersetzt diese Datei durch seine eigene). */
object Platform {
    const val isDesktop = false
    const val name = "Android"

    /** Mobilfunk oder getaktete Verbindung? */
    fun isMetered(context: android.content.Context): Boolean = runCatching {
        context.getSystemService(android.net.ConnectivityManager::class.java)?.isActiveNetworkMetered == true
    }.getOrDefault(false)

    /** App beenden (Android: Activity schließen). */
    fun exitApp(context: android.content.Context) { (context as? android.app.Activity)?.finish() }

    /** Soll „5× Zurück“ die App beenden? (Windows: nein, dort schließt man das Fenster) */
    const val backExits = true

    private var theme: android.media.MediaPlayer? = null
    private var fade: android.animation.ValueAnimator? = null

    /** 🎵 Titelmusik abspielen (url) bzw. sanft ausblenden (null). */
    fun playTheme(context: android.content.Context, url: String?) {
        val old = theme
        theme = null
        fade?.cancel()
        if (old != null) runCatching {
            android.animation.ValueAnimator.ofFloat(0.35f, 0f).apply {
                duration = 700
                addUpdateListener { a -> runCatching { (a.animatedValue as Float).let { old.setVolume(it, it) } } }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) { runCatching { old.stop(); old.release() } }
                })
                start()
            }
        }
        if (url == null) return
        runCatching {
            val mp = android.media.MediaPlayer()
            mp.setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build())
            mp.setDataSource(url)
            mp.isLooping = true
            mp.setVolume(0f, 0f)
            mp.setOnPreparedListener { p ->
                if (theme !== p) { runCatching { p.release() }; return@setOnPreparedListener }
                p.start()
                fade = android.animation.ValueAnimator.ofFloat(0f, 0.35f).apply {
                    duration = 1500
                    addUpdateListener { a -> runCatching { (a.animatedValue as Float).let { p.setVolume(it, it) } } }
                    start()
                }
            }
            mp.setOnErrorListener { p, _, _ -> runCatching { p.release() }; if (theme === p) theme = null; true }
            theme = mp
            mp.prepareAsync()
        }
    }
}
