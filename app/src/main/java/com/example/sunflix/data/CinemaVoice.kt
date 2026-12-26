package com.example.sunflix.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/** 🎙 Ansage für den Kino-Vorfilm: Text und die Aufnahme mit der tiefen Kinostimme vom Sunflix-Server. */
object CinemaVoice {
    /** Zahl in Klammern und Sonderzeichen stören beim Sprechen. */
    internal fun spokenTitle(title: String) = title.replace(Regex("""\s*\((19|20)\d\d\)\s*$"""), "").replace(Regex("""\s*[–:|/]\s+"""), ", ")
        .replace("&", "und").replace(Regex("""[\[\]<>{}|]"""), " ").replace(Regex("""\s+"""), " ").trim().take(120)

    fun text(title: String, hour: Int = java.time.LocalTime.now().hour): String {
        val name = spokenTitle(title)
        val end = if (name.lastOrNull() in listOf('.', '!', '?', '…')) "" else "."
        return "Handys aus. Popcorn raus. ${if (hour >= 17 || hour < 4) "Heute Abend" else "Jetzt im Kino"}: $name$end Anschnallen, es geht los."
    }

    /** Fertige Aufnahme (WAV) oder null, wenn der Server keine Kinostimme hat – dann spricht die Systemstimme. */
    suspend fun file(context: Context, text: String): File? = withContext(Dispatchers.IO) {
        if (ServerPlugin.info?.voice != true) return@withContext null
        val dir = File(context.cacheDir, "voice").apply { mkdirs() }
        val name = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }.take(32)
        val file = File(dir, "$name.wav")
        // Immer zuerst den Server fragen (er merkt sich fertige Ansagen): So gilt eine neu gewählte Stimme sofort
        runCatching {
            val audio = ServerPlugin.voiceBlocking(text)
            val tmp = File(dir, "$name.tmp").apply { writeBytes(audio) }
            file.delete()
            if (!tmp.renameTo(file)) return@runCatching null
            dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(20)?.forEach { it.delete() }
            file
        }.getOrNull() ?: file.takeIf { it.length() > 1000 }
    }
}
