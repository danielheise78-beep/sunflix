package com.example.sunflix.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.example.sunflix.data.AiClient
import com.example.sunflix.data.AiResult
import com.example.sunflix.data.CatalogCache
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.data.EpisodeCache
import com.example.sunflix.data.PlaybackQueue
import com.example.sunflix.data.SearchPlaylistStore
import com.example.sunflix.data.Settings
import com.example.sunflix.ui.theme.SunYellow
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private val EXAMPLES = listOf(
    "Weihnachtsfolge",
    "Halloweenfolge",
    "Was Gruseliges unter 90 Minuten",
    "Lustiger Film für einen gemütlichen Sonntag",
    "Spannende Serie zum Durchschauen",
    "Klassiker aus den 80ern",
    "Etwas für einen Filmabend mit Kindern",
)

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun AiScreen(
    client: EmbyClient,
    onOpen: (EmbyItem) -> Unit,
    initialQuery: String? = null,
    onBack: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current

    val saved = remember(client.baseUrl, client.userId, initialQuery) {
        if (initialQuery == null) SearchPlaylistStore.load(context, client, "ai") else null
    }
    var query by rememberSaveable { mutableStateOf(initialQuery ?: saved?.query ?: "") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var result by remember {
        mutableStateOf(saved?.takeIf { it.items.isNotEmpty() }?.let { AiResult("", it.items) })
    }
    var job by remember { mutableStateOf<Job?>(null) }

    fun ask(text: String = query) {
        val q = text.trim()
        if (q.isEmpty()) return
        query = q
        keyboard?.hide()
        job?.cancel()
        error = null
        busy = true
        job = scope.launch {
            try {
                val ai = AiClient.from(settings)
                val theme = AiClient.detectEpisodeTheme(q)
                val res = if (theme != null) {
                    val candidates = AiClient.filterThemeEpisodes(EpisodeCache.get(client), theme)
                    ai.recommendEpisodes(q, theme, candidates)
                } else {
                    ai.recommend(q, CatalogCache.get(client))
                }
                result = res
                if (res.items.isNotEmpty()) {
                    SearchPlaylistStore.save(context, client, "ai", q, res.items)
                    PlaybackQueue.set(res.items)
                } else {
                    SearchPlaylistStore.clear(context, client, "ai")
                }
                com.example.sunflix.data.Stats.inc(context, com.example.sunflix.data.Stats.AI_ASK)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Unbekannter Fehler"
            } finally {
                busy = false
            }
        }
    }

    // Aufruf von „Ähnliches finden“: direkt losfragen
    LaunchedEffect(initialQuery) { if (initialQuery != null && result == null) ask(initialQuery) }

    val tv = isTvDevice()
    val hPad = if (tv || isWideLayout()) 24.dp else 16.dp

    Column(Modifier.fillMaxSize()) {
        val listen = rememberVoiceInput { spoken -> query = spoken; ask(spoken) }
        TopBar(title = "✨ KI-Suche", onBack = onBack) {
            TextButton(onClick = listen, modifier = Modifier.tvFocus(RoundedCornerShape(10.dp))) { Text("🎙") }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = hPad, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SunflixTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Worauf hast du Lust?") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { ask() }),
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(10.dp))
            Button(
                onClick = { ask() },
                enabled = !busy && query.isNotBlank(),
                modifier = Modifier.tvFocus(RoundedCornerShape(20.dp))
            ) { Text("Fragen") }
        }

        if (!busy && result == null) {
            Text(
                "Beschreib einfach, was du sehen möchtest – Stimmung, Genre, Länge oder „wie Film X“. " +
                    "Die KI wählt nur aus deiner eigenen Mediathek.",
                Modifier.padding(horizontal = hPad, vertical = 6.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            LazyRow(
                modifier = if (tv) Modifier.focusRestorer() else Modifier,
                contentPadding = PaddingValues(horizontal = hPad, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(EXAMPLES, key = { it }) { example ->
                    OutlinedButton(onClick = { ask(example) }, modifier = Modifier.tvFocus(RoundedCornerShape(20.dp))) { Text(example) }
                }
            }
        }

        if (busy) {
            Row(Modifier.padding(horizontal = hPad, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.height(24.dp).width(24.dp), color = SunYellow, strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
                Text("Suche …", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        error?.let {
            Text(it, Modifier.padding(horizontal = hPad, vertical = 12.dp), color = MaterialTheme.colorScheme.error)
        }

        result?.takeIf { !busy }?.let { r ->
            if (r.items.isNotEmpty()) {
                SearchPlaylistRow(
                    items = r.items,
                    client = client,
                    onClear = {
                        SearchPlaylistStore.clear(context, client, "ai")
                        PlaybackQueue.clear()
                        result = null
                        query = ""
                    }
                )
                ItemGrid(r.items, client) { item ->
                    PlaybackQueue.set(r.items, item.id)
                    onOpen(item)
                }
            } else {
                Text("Keine Treffer.", Modifier.padding(horizontal = hPad, vertical = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
