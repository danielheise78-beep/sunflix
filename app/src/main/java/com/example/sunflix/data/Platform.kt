package com.example.sunflix.data

import androidx.compose.ui.graphics.asImageBitmap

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

    /** JPEG/PNG dekodieren – auf Wunsch nur einen Ausschnitt (spart bei Kachelbildern viel Speicher). */
    fun decodeImage(bytes: ByteArray, x: Int = 0, y: Int = 0, w: Int = 0, h: Int = 0): androidx.compose.ui.graphics.ImageBitmap? = runCatching {
        val bmp = if (w <= 0 || h <= 0) android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        else @Suppress("DEPRECATION") android.graphics.BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false).let { d ->
            try { d?.decodeRegion(android.graphics.Rect(x, y, x + w, y + h), null) } finally { d?.recycle() }
        }
        bmp?.let { it.asImageBitmap() }
    }.getOrNull()

    private var voice: android.speech.tts.TextToSpeech? = null
    private var toSay: String? = null

    /** Text mit deutscher Stimme vorlesen. */
    fun speak(context: android.content.Context, text: String) {
        val ready = voice
        if (ready != null && toSay == null) { ready.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "sunflix"); return }
        toSay = text
        if (ready != null) return                           // startet noch, sagt dann den neuesten Text
        voice = android.speech.tts.TextToSpeech(context.applicationContext) { status ->
            val v = voice
            val say = toSay
            toSay = null
            if (status != android.speech.tts.TextToSpeech.SUCCESS || v == null) { voice = null; return@TextToSpeech }
            v.language = java.util.Locale.GERMANY
            runCatching {
                v.voices?.filter { it.locale.language == "de" && !it.features.contains("notInstalled") }?.maxByOrNull { it.quality }?.let { v.voice = it }
            }
            v.setSpeechRate(0.95f)
            if (!say.isNullOrEmpty()) v.speak(say, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "sunflix")
        }
    }

    private var clip: android.media.MediaPlayer? = null

    /** Tonaufnahme einmal abspielen (z. B. Hörprobe der Kinostimme). */
    fun playClip(file: java.io.File) {
        runCatching { clip?.release() }
        clip = runCatching {
            android.media.MediaPlayer().apply {
                setDataSource(file.path)
                setOnCompletionListener { it.release(); if (clip === it) clip = null }
                prepare(); start()
            }
        }.getOrNull()
    }

    fun stopSpeaking() {
        if (toSay != null) toSay = ""                       // Stimme startet noch → dann nichts mehr sagen
        else runCatching { voice?.stop() }
    }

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
