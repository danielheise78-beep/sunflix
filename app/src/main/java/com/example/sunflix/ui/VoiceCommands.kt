package com.example.sunflix.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.sunflix.data.AiClient
import com.example.sunflix.data.CatalogCache
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.data.SceneFinder
import com.example.sunflix.data.SceneResult
import com.example.sunflix.data.Settings
import com.example.sunflix.player.Playback

/** Zustand der Spracheingabe (für die Anzeige: hört zu, Zwischentext, Lautstärke). */
object VoiceState {
    var listening by mutableStateOf(false)
    var partial by mutableStateOf("")
    var level by mutableFloatStateOf(0f)
}

/** Ergebnis eines Sprachbefehls. */
sealed interface VoiceResult {
    data class Played(val title: String) : VoiceResult
    data class Open(val item: EmbyItem) : VoiceResult
    data class Search(val query: String) : VoiceResult
    data class Results(val heading: String, val items: List<EmbyItem>) : VoiceResult
    data class Scenes(val heading: String, val results: List<SceneResult>) : VoiceResult
    data class Request(val title: String) : VoiceResult
}

/**
 * Sprachsuche: „Spiel Breaking Bad weiter“, „Komödien aus den 90ern“, „Filme mit Tom Hanks“,
 * „die Szene wo der Hai auftaucht“, „ich will Dune 3 sehen“ …
 */
suspend fun runVoiceCommand(
    context: android.content.Context,
    client: EmbyClient,
    spoken: String,
    onStatus: (String) -> Unit = {},
): VoiceResult {
    val settings = Settings(context)
    val ai = AiClient.from(settings)
    AiClient.detectEpisodeTheme(spoken)?.let { theme ->
        onStatus("Durchsuche alle Serien nach ${theme.pluralLabel} …")
        val eps = com.example.sunflix.data.EpisodeCache.get(client)
        val candidates = AiClient.filterThemeEpisodes(eps, theme)
        val res = ai.recommendEpisodes(spoken, theme, candidates)
        return if (res.items.isNotEmpty()) VoiceResult.Results(theme.pluralLabel, res.items)
        else VoiceResult.Search(spoken)
    }
    if (settings.aiKey.isBlank()) return VoiceResult.Search(spoken)
    val catalog = CatalogCache.get(client)
    val intent = ai.voiceQuery(spoken, catalog, client.genres())
    val item = intent.index?.let { catalog.getOrNull(it) }
    return when (intent.action) {
        "abspielen" -> {
            item ?: return VoiceResult.Search(intent.query)
            val target = if (item.type == "Series") client.nextUp(item.id) ?: client.episodes(item.id).firstOrNull() else client.item(item.id)
            if (target == null) VoiceResult.Open(item)
            else {
                Playback.play(context, client, target, if (target.resumeMs > 60_000) target.resumeMs else 0L)
                VoiceResult.Played(if (target.type == "Episode") "${item.name} – ${target.subtitle ?: target.name}" else target.name)
            }
        }
        "zeigen" -> item?.let { VoiceResult.Open(it) } ?: VoiceResult.Search(intent.query)
        "filtern" -> {
            onStatus("Suche: ${intent.heading} …")
            val list = client.query(intent)
            if (list.isEmpty()) VoiceResult.Search(intent.query) else VoiceResult.Results(intent.heading, list)
        }
        "szene" -> {
            val desc = intent.scene ?: spoken
            val results = SceneFinder(client, ai).everywhere(desc) { onStatus(it) }
            VoiceResult.Scenes(desc, results)
        }
        "anfragen" -> VoiceResult.Request(intent.externalTitle ?: intent.query)
        else -> VoiceResult.Search(intent.query)
    }
}
