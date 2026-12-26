package com.example.sunflix.ui

import android.content.Context
import com.example.sunflix.data.Settings
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.Clip
import javax.sound.sampled.LineEvent

/** Klang zur Start-Animation. Vorbereitet wird abseits der Oberfläche, damit die ersten Bilder nicht hängen. */
class IntroSound(private val context: Context) {
    private val lock = Any()
    private var clip: Clip? = null
    private var wanted = false

    fun prepare() {
        if (!Settings(context).startSound) return
        Thread({
            val c = runCatching {
                val stream = AudioSystem.getAudioInputStream(
                    java.io.BufferedInputStream(Thread.currentThread().contextClassLoader.getResourceAsStream("sunflix_intro.wav")!!)
                )
                AudioSystem.getClip().apply { open(stream); addLineListener { if (it.type == LineEvent.Type.STOP) close() } }
            }.getOrNull() ?: return@Thread
            synchronized(lock) { clip = c; if (wanted) c.start() }
        }, "Startklang").apply { isDaemon = true }.start()
    }

    fun play() = synchronized(lock) { wanted = true; clip?.start(); Unit }
}
