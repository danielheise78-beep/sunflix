package com.example.sunflix.data

import androidx.compose.ui.graphics.toComposeImageBitmap

/** Windows-Version. */
object Platform {
    const val isDesktop = true
    const val name = "Windows"
    fun isMetered(context: android.content.Context): Boolean = false

    fun exitApp(context: android.content.Context) {}
    const val backExits = false

    /** JPEG/PNG dekodieren – auf Wunsch nur einen Ausschnitt. */
    fun decodeImage(bytes: ByteArray, x: Int = 0, y: Int = 0, w: Int = 0, h: Int = 0): androidx.compose.ui.graphics.ImageBitmap? = runCatching {
        val img = org.jetbrains.skia.Image.makeFromEncoded(bytes)
        if (w <= 0 || h <= 0) return@runCatching img.toComposeImageBitmap()
        val s = org.jetbrains.skia.Surface.makeRasterN32Premul(w, h)
        s.canvas.drawImage(img, -x.toFloat(), -y.toFloat())
        s.makeImageSnapshot().toComposeImageBitmap()
    }.getOrNull()

    /** Titelmusik: unter Windows (noch) nicht. */
    fun playTheme(context: android.content.Context, url: String?) {}
}
