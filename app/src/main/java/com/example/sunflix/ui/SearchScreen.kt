package com.example.sunflix.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun SearchScreen(client: EmbyClient, onOpen: (EmbyItem) -> Unit, onBack: (() -> Unit)? = null) {
    var query by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<Load<List<EmbyItem>>?>(null) }
    val focus = remember { FocusRequester() }

    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(query) {
        if (query.isBlank()) { result = null; return@LaunchedEffect }
        delay(400) // erst suchen, wenn kurz nicht getippt wird
        result = Load.Loading
        result = try {
            Load.Ok(client.search(query.trim()))
        } catch (e: Exception) {
            Load.Err(e.message ?: "Suche fehlgeschlagen")
        }
    }

    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var voiceStatus by remember { mutableStateOf<String?>(null) }
    val listen = rememberVoiceInput { spoken ->
        query = spoken
        voiceStatus = "🎙 „$spoken“ – KI überlegt …"
        scope.launch {
            voiceStatus = try {
                when (val r = runVoiceCommand(context, client, spoken)) {
                    is VoiceResult.Played -> "▶ Spiele ${r.title}"
                    is VoiceResult.Open -> { onOpen(r.item); null }
                    is VoiceResult.Search -> { query = r.query; null }
                }
            } catch (e: Exception) { "Sprachbefehl: ${e.message}" }
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(title = "Suche", onBack = onBack) {
            androidx.compose.material3.TextButton(onClick = listen) { Text("🎙 Sprechen") }
        }
        voiceStatus?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = com.example.sunflix.ui.theme.SunYellow) }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Film, Serie oder Folge …") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).focusRequester(focus)
        )
        result?.let { state ->
            LoadView(state) { list ->
                if (list.isEmpty()) {
                    Text(
                        "Nicht in deiner Sammlung.",
                        Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    // Gibt es den Titel bei Seerr? Dann direkt anfragen
                    SeerrSuggestions(query.trim(), onOpenLibraryItem = { id -> onOpen(client.stub(id)) })
                } else ItemGrid(list, client, onOpen)
            }
        }
    }
}

/** Treffer aus Seerr, wenn die eigene Sammlung nichts hat – mit „Anfragen“. */
@Composable
private fun SeerrSuggestions(query: String, onOpenLibraryItem: (String) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val seerr = remember { com.example.sunflix.data.SeerrClient.fromSettings(com.example.sunflix.data.Settings(context)) } ?: return
    val hits by rememberLoad(query) { seerr.search(query).take(12) }
    var selected by remember { mutableStateOf<com.example.sunflix.data.SeerrMedia?>(null) }
    val list = hits.valueOrNull.orEmpty()
    if (list.isNotEmpty()) SeerrRow("Bei Seerr anfragen", list) { selected = it }
    selected?.let { m -> SeerrDetailDialog(seerr, m, onOpenLibraryItem) { selected = null } }
}
