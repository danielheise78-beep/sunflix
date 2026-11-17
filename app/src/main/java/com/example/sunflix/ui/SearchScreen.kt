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

    Column(Modifier.fillMaxSize()) {
        TopBar(title = "Suche", onBack = onBack)
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Film, Serie oder Folge …") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).focusRequester(focus)
        )
        result?.let { state ->
            LoadView(state) { list ->
                if (list.isEmpty()) Text(
                    "Keine Treffer.",
                    Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                ) else ItemGrid(list, client, onOpen)
            }
        }
    }
}
