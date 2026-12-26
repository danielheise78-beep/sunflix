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

    private var speaking: Process? = null

    /** Text mit der Windows-Stimme vorlesen (wenn installiert, mit einer deutschen). */
    @Synchronized
    fun speak(context: android.content.Context, text: String) {
        stopSpeaking()
        // Der Text geht als Base64 über die Eingabe – so kann nichts daraus als Befehl gelesen werden
        val script = "Add-Type -AssemblyName System.Speech; \$s = New-Object System.Speech.Synthesis.SpeechSynthesizer; " +
            "try { \$s.SelectVoiceByHints('NotSet', 'NotSet', 0, [Globalization.CultureInfo]'de-DE') } catch {}; " +
            "\$s.Speak([Text.Encoding]::UTF8.GetString([Convert]::FromBase64String([Console]::In.ReadLine())))"
        runCatching {
            val p = ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-Command", script)
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
            speaking = p
            p.outputStream.bufferedWriter().use { it.write(java.util.Base64.getEncoder().encodeToString(text.toByteArray())); it.newLine() }
        }
    }

    @Synchronized
    fun stopSpeaking() { speaking?.destroy(); speaking = null }

    /** Hörprobe der Kinostimme: Den Kino-Vorfilm gibt es unter Windows nicht. */
    fun playClip(file: java.io.File) {}

    /** Titelmusik: unter Windows (noch) nicht. */
    fun playTheme(context: android.content.Context, url: String?) {}
}
