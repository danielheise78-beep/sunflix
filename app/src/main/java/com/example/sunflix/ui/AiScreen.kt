package com.example.sunflix.ui

import androidx.compose.foundation.background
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.example.sunflix.data.AiClient
import com.example.sunflix.data.AiResult
import com.example.sunflix.data.CatalogCache
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.data.SceneFinder
import com.example.sunflix.data.SceneResult
import com.example.sunflix.data.Settings
import com.example.sunflix.ui.theme.NightSurface
import com.example.sunflix.ui.theme.SunYellow
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private val SCENE_EXAMPLES = listOf(
    "Der Hai greift das Boot an",
    "„Ich bin dein Vater“",
    "Die Treppenszene mit dem Kinderwagen",
    "Wo jemand sagt „Ich komme wieder“",
)

private val EXAMPLES = listOf(
    "Weihnachtsfolge",
    "Halloweenfolge",
    "Was Gruseliges unter 90 Minuten",
    "Lustiger Film für einen gemütlichen Sonntag",
    "Spannende Serie zum Durchschauen",
    "Klassiker aus den 80ern",
    "Etwas für einen Filmabend mit Kindern",
)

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

    var query by rememberSaveable { mutableStateOf(initialQuery ?: "") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<AiResult?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var sceneMode by rememberSaveable { mutableStateOf(false) }
    var sceneResults by remember { mutableStateOf<List<SceneResult>?>(null) }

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
                if (sceneMode) {
                    sceneResults = null
                    sceneResults = SceneFinder(client, ai).everywhere(q) { status = it }
                    com.example.sunflix.data.Stats.inc(context, com.example.sunflix.data.Stats.SCENE_FOUND)
                } else {
                    val theme = AiClient.detectEpisodeTheme(q)
                    if (theme != null) {
                        status = "Durchsuche alle Serien nach ${theme.pluralLabel} …"
                        val allEps = com.example.sunflix.data.EpisodeCache.get(client)
                        val candidates = AiClient.filterThemeEpisodes(allEps, theme)
                        status = if (candidates.isEmpty()) "Keine passenden Folgen gefunden"
                        else "Prüfe ${candidates.size} Folgen aus allen Serien …"
                        result = ai.recommendEpisodes(q, theme, candidates)
                    } else {
                        status = "Lese deine Mediathek …"
                        val catalog = CatalogCache.get(client)
                        status = "KI sucht passende Titel aus ${catalog.size} Filmen und Serien …"
                        result = ai.recommend(q, catalog)
                    }
                    com.example.sunflix.data.Stats.inc(context, com.example.sunflix.data.Stats.AI_ASK)
                }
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

    Column(Modifier.fillMaxSize()) {
        val listen = rememberVoiceInput { spoken -> query = spoken; ask(spoken) }
        TopBar(title = "✨ KI-Suche", onBack = onBack) {
            androidx.compose.material3.TextButton(onClick = listen, modifier = Modifier.tvFocus(RoundedCornerShape(10.dp))) { Text("🎙") }
        }

        if (initialQuery == null) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                FilterChip(
                    selected = !sceneMode,
                    onClick = { sceneMode = false; error = null },
                    label = { Text("Empfehlungen") },
                    modifier = Modifier.tvFocus(RoundedCornerShape(8.dp))
                )
                Spacer(Modifier.width(8.dp))
                FilterChip(
                    selected = sceneMode,
                    onClick = { sceneMode = true; error = null },
                    label = { Text("🎬 Szene finden") },
                    modifier = Modifier.tvFocus(RoundedCornerShape(8.dp))
                )
            }
        }

        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            SunflixTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(if (sceneMode) "Welche Szene suchst du?" else "Worauf hast du Lust?") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { ask() }),
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = { ask() }, enabled = !busy && query.isNotBlank(), modifier = Modifier.tvFocus(RoundedCornerShape(20.dp))) { Text("Fragen") }
        }

        val showIntro = !busy && if (sceneMode) sceneResults == null else result == null
        if (showIntro) {
            Text(
                if (sceneMode)
                    "Beschreib eine Szene oder ein Zitat. Die KI findet heraus, in welchem deiner Filme oder " +
                        "welcher Serienfolge sie vorkommt, und springt an die Stelle (braucht Text-Untertitel)."
                else
                    "Beschreib einfach, was du sehen möchtest – Stimmung, Genre, Länge oder „wie Film X“. " +
                        "Die KI wählt nur aus deiner eigenen Mediathek.",
                Modifier.padding(16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(if (sceneMode) SCENE_EXAMPLES else EXAMPLES, key = { it }) { example ->
                    OutlinedButton(onClick = { ask(example) }, modifier = Modifier.tvFocus(RoundedCornerShape(20.dp))) { Text(example) }
                }
            }
        }

        if (busy) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.height(24.dp).width(24.dp), color = SunYellow, strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
                Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        error?.let {
            Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
        }

        if (sceneMode) {
            sceneResults?.takeIf { !busy }?.let { list ->
                androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize()) {
                    items(list) { r -> SceneResultBlock(client, r, onOpen) }
                }
            }
        } else result?.takeIf { !busy }?.let { r ->
            Text(
                r.answer,
                Modifier
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(NightSurface)
                    .padding(12.dp),
                color = SunYellow
            )
            if (r.items.isNotEmpty()) ItemGrid(r.items, client, onOpen)
        }
    }
}
