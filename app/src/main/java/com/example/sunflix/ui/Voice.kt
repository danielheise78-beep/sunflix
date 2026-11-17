package com.example.sunflix.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.example.sunflix.data.AiClient
import com.example.sunflix.data.CatalogCache
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.data.Settings
import com.example.sunflix.player.Playback

/** Startet die Android-Spracherkennung (Deutsch) und liefert den erkannten Text. */
@Composable
fun rememberVoiceInput(prompt: String = "Was möchtest du sehen?", onText: (String) -> Unit): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let(onText)
    }
    return {
        try {
            launcher.launch(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "de-DE")
                    .putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
            )
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, "Auf diesem Gerät ist keine Spracherkennung verfügbar", Toast.LENGTH_LONG).show()
        }
    }
}

/** Ergebnis eines Sprachbefehls. */
sealed interface VoiceResult {
    data class Played(val title: String) : VoiceResult
    data class Open(val item: EmbyItem) : VoiceResult
    data class Search(val query: String) : VoiceResult
}

/** Sprachbefehl ausführen: „Spiel den Film mit dem Hai“ → spielt direkt; Serien → nächste Folge. */
suspend fun runVoiceCommand(context: android.content.Context, client: EmbyClient, spoken: String): VoiceResult {
    val settings = Settings(context)
    if (settings.openRouterKey.isBlank()) return VoiceResult.Search(spoken)
    val catalog = CatalogCache.get(client)
    val (action, nr, query) = AiClient(settings.openRouterKey, settings.aiModel).voiceCommand(spoken, catalog)
    val item = catalog.getOrNull(nr) ?: return VoiceResult.Search(query.ifBlank { spoken })
    return when (action) {
        "abspielen" -> {
            val target = if (item.type == "Series") client.nextUp(item.id) ?: client.episodes(item.id).firstOrNull() else client.item(item.id)
            if (target == null) VoiceResult.Open(item)
            else {
                Playback.play(context, client, target, if (target.resumeMs > 60_000) target.resumeMs else 0L)
                VoiceResult.Played(if (target.type == "Episode") "${item.name} – ${target.subtitle ?: target.name}" else target.name)
            }
        }
        else -> VoiceResult.Open(item)
    }
}
