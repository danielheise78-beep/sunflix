package com.example.sunflix.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import com.example.sunflix.R
import com.example.sunflix.data.Settings

/** Klang zur Start-Animation. Vorbereitet wird abseits der Oberfläche, damit die ersten Bilder nicht hängen. */
class IntroSound(private val context: Context) {
    private val lock = Any()
    private var player: MediaPlayer? = null
    private var wanted = false
    private var closed = false

    fun prepare() {
        if (!Settings(context).startSound) return
        Thread({
            val p = runCatching {
                MediaPlayer().apply {
                    setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    context.resources.openRawResourceFd(R.raw.sunflix_intro).use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }
                    setVolume(0.8f, 0.8f)
                    setOnCompletionListener { close() }
                    prepare()
                }
            }.getOrNull() ?: return@Thread
            synchronized(lock) {
                if (closed) p.release() else { player = p; if (wanted) runCatching { p.start() } }
            }
        }, "Startklang").start()
    }

    fun play() = synchronized(lock) { wanted = true; player?.let { p -> runCatching { p.start() } }; Unit }

    fun close() = synchronized(lock) { closed = true; player?.let { p -> runCatching { p.release() } }; player = null }
}
