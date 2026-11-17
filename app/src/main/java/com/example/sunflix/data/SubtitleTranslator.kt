package com.example.sunflix.data

import android.content.Context
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File

/**
 * Übersetzt fremdsprachige Text-Untertitel per KI ins Deutsche und speichert sie als .srt.
 * Läuft im Hintergrund weiter, auch wenn man die Detailseite verlässt.
 */
object SubtitleTranslator {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private const val BATCH = 80
    private const val PARALLEL = 4

    /** Fortschritt 0..1 pro Titel, solange übersetzt wird. */
    val progress = mutableStateMapOf<String, Float>()
    val errors = mutableStateMapOf<String, String>()
    /** Zähler, damit die Oberfläche merkt, dass eine Datei fertig ist. */
    val finished = mutableStateMapOf<String, Boolean>()

    fun file(context: Context, itemId: String) = File(File(context.filesDir, "subs"), "$itemId.de.srt")

    fun exists(context: Context, itemId: String) = file(context, itemId).let { it.exists() && it.length() > 0 }

    fun start(context: Context, client: EmbyClient, item: EmbyItem) {
        if (progress.containsKey(item.id)) return
        val settings = Settings(context)
        val ai = AiClient(settings.openRouterKey, settings.aiModel)
        val target = file(context.applicationContext, item.id)
        errors.remove(item.id)
        progress[item.id] = 0f

        scope.launch {
            try {
                val track = Subtitles.pickForTranslation(client.subtitleTracks(item.id))
                    ?: throw EmbyException("Keine fremdsprachigen Text-Untertitel gefunden")
                val cues = Subtitles.parseSrt(client.subtitleSrt(item.id, track))
                if (cues.isEmpty()) throw EmbyException("Untertitel leer oder nicht lesbar")

                val title = SceneFinder.titleOf(item)
                val batches = cues.chunked(BATCH)
                var done = 0
                val gate = Semaphore(PARALLEL)
                val translated = kotlinx.coroutines.coroutineScope {
                    batches.map { batch ->
                        async {
                            gate.withPermit {
                                val lines = runCatching { ai.translateLines(title, batch.map { it.text }) }
                                    .recoverCatching { ai.translateLines(title, batch.map { it.text }) } // 1× wiederholen
                                    .getOrThrow()
                                synchronized(this@SubtitleTranslator) { done += batch.size }
                                progress[item.id] = done.toFloat() / cues.size
                                batch.zip(lines) { cue, text -> cue.copy(text = text) }
                            }
                        }
                    }.awaitAll().flatten()
                }
                target.parentFile?.mkdirs()
                target.writeText(Subtitles.toSrt(translated))
                finished[item.id] = true
                Stats.inc(context, Stats.TRANSLATE)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                errors[item.id] = e.message ?: "Übersetzung fehlgeschlagen"
            } finally {
                progress.remove(item.id)
            }
        }
    }
}
