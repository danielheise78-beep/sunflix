package com.example.sunflix.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import com.sun.jna.NativeLibrary
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.embedded.EmbeddedMediaPlayer
import uk.co.caprica.vlcj.player.embedded.videosurface.CallbackVideoSurface
import uk.co.caprica.vlcj.player.embedded.videosurface.VideoSurfaceAdapters
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormat
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormatCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.RenderCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.format.RV32BufferFormat
import java.io.File
import java.nio.ByteBuffer
import javax.swing.SwingUtilities

/**
 * Eingebaute VLC-Engine (libVLC liegt im Programmordner, sonst wird ein installiertes VLC genutzt).
 * Kann alle Formate, DVD-/Blu-ray-Menüs, Ton- und Untertitelspuren.
 */
object VlcEngine {
    var error: String? = null
        private set

    /** Mit Ton-Durchleitung (Receiver) lässt sich der Ton nicht bearbeiten – der Nachtmodus nutzt dann eine Engine ohne. */
    private val direct by lazy { create(passthrough = true) }
    private val decoded by lazy { create(passthrough = false) }
    val factory: MediaPlayerFactory?
        get() = com.example.sunflix.data.Settings(android.content.AppContext).let { if (it.audioPassthrough && !it.nightMode) direct else decoded }

    fun applyNight(player: EmbeddedMediaPlayer, on: Boolean) {
        runCatching {
            player.audio().setEqualizer(if (!on) null else factory?.equalizer()?.newEqualizer()?.apply {
                setPreamp(com.example.sunflix.data.NightEq.PREAMP)
                com.example.sunflix.data.NightEq.AMPS.forEachIndexed { i, a -> setAmp(i, a) }
            })
        }
    }

    private fun create(passthrough: Boolean): MediaPlayerFactory? =
        runCatching {
            bundledDir()?.let { dir ->
                NativeLibrary.addSearchPath("libvlc", dir.absolutePath)
                NativeLibrary.addSearchPath("libvlccore", dir.absolutePath)
            }
            val args = mutableListOf("--no-video-title-show", "--network-caching=3000", "--audio-time-stretch", "--quiet", "--no-snapshot-preview")
            // Ton unverändert an den AV-Receiver (Dolby/DTS)
            if (passthrough) args += "--spdif"
            MediaPlayerFactory(*args.toTypedArray())
        }.onFailure { error = it.message ?: it.toString() }.getOrNull()

    /** VLC im Programmordner (resources/vlc) */
    fun bundledDir(): File? {
        val candidates = listOfNotNull(
            System.getProperty("compose.application.resources.dir")?.let { File(it, "vlc") },
            File(System.getProperty("user.dir"), "resources/windows/vlc"),
        )
        return candidates.firstOrNull { File(it, "libvlc.dll").exists() || File(it, "libvlc.so").exists() }
    }

    fun newPlayer(): EmbeddedMediaPlayer? = factory?.mediaPlayers()?.newEmbeddedMediaPlayer()
}

/** Überträgt die Bilder von VLC in ein Compose-Bild. */
class VideoFrames {
    var frame by mutableStateOf<ImageBitmap?>(null)
        private set
    var width by mutableStateOf(0)
        private set
    var height by mutableStateOf(0)
        private set

    private val lock = Any()
    private val bitmap = Bitmap()
    private var info: ImageInfo? = null
    private var bytes = ByteArray(0)
    private var pending = false

    val surface: CallbackVideoSurface = CallbackVideoSurface(
        object : BufferFormatCallback {
            override fun getBufferFormat(sourceWidth: Int, sourceHeight: Int): BufferFormat {
                synchronized(lock) {
                    info = ImageInfo(sourceWidth, sourceHeight, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
                }
                SwingUtilities.invokeLater { width = sourceWidth; height = sourceHeight }
                return RV32BufferFormat(sourceWidth, sourceHeight)
            }

            override fun allocatedBuffers(buffers: Array<ByteBuffer>) {
                synchronized(lock) { bytes = ByteArray(buffers[0].capacity()) }
            }
        },
        object : RenderCallback {
            override fun display(mediaPlayer: MediaPlayer, nativeBuffers: Array<ByteBuffer>, bufferFormat: BufferFormat) {
                synchronized(lock) {
                    val buf = nativeBuffers[0]
                    buf.rewind()
                    val n = minOf(bytes.size, buf.remaining())
                    buf.get(bytes, 0, n)
                    if (pending) return
                    pending = true
                }
                SwingUtilities.invokeLater {
                    synchronized(lock) {
                        pending = false
                        val i = info ?: return@invokeLater
                        bitmap.installPixels(i, bytes, i.width * 4)
                    }
                    frame = bitmap.asComposeImageBitmap()
                }
            }
        },
        true,
        VideoSurfaceAdapters.getVideoSurfaceAdapter()
    )
}
