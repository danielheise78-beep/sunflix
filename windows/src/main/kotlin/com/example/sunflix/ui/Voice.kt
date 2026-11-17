package com.example.sunflix.ui

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.example.sunflix.data.AiClient
import com.example.sunflix.data.CatalogCache
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.data.Settings
import com.example.sunflix.player.Playback

/** Windows: keine eingebaute Spracherkennung – Hinweis anzeigen. Tipp: Windows-Taste + H diktiert in jedes Textfeld. */
@Composable
fun rememberVoiceInput(prompt: String = "Was möchtest du sehen?", onText: (String) -> Unit): () -> Unit {
    val context = LocalContext.current
    return {
        Toast.makeText(context, "Unter Windows: ins Suchfeld klicken und Windows-Taste + H drücken (Diktieren)", Toast.LENGTH_LONG).show()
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
