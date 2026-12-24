package com.example.sunflix.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.sunflix.data.AdminState
import com.example.sunflix.data.DataRefresh
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.data.KidsMode
import com.example.sunflix.data.MediaAdmin
import kotlinx.coroutines.launch

/** 🗑 Titel samt Datei vom Server löschen – immer mit Rückfrage, bei ganzen Serien mit zweiter Bestätigung. */
object DeletePrompt {
    internal class Request(val client: EmbyClient, val item: EmbyItem, val episodes: Int?, val onDeleted: () -> Unit)
    internal var request by mutableStateOf<Request?>(null)

    fun ask(client: EmbyClient, item: EmbyItem, episodes: Int? = null, onDeleted: () -> Unit = {}) {
        request = Request(client, item, episodes, onDeleted)
    }

    fun possible(item: EmbyItem) = !KidsMode.active && item.type in setOf("Movie", "Episode", "Series", "Video")
}

/** Knopf „Löschen“ – nur sichtbar, wenn der Server dem Benutzer das Löschen dieses Titels erlaubt. */
@Composable
fun DeleteButton(client: EmbyClient, item: EmbyItem, episodes: Int? = null, onDeleted: () -> Unit) {
    if (!DeletePrompt.possible(item)) return
    val allowed by rememberLoad(item.id) { client.canDelete(item.id) }
    if (allowed.valueOrNull != true) return
    PillButton("🗑 Löschen", { DeletePrompt.ask(client, item, episodes, onDeleted) })
}

/** Einmal ganz oben in der App einbauen. */
@Composable
fun DeletePromptHost() {
    val r = DeletePrompt.request ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var second by remember(r) { mutableStateOf(false) }
    var busy by remember(r) { mutableStateOf(false) }
    var error by remember(r) { mutableStateOf<String?>(null) }
    val cancelFocus = remember(r) { FocusRequester() }
    val series = r.item.type == "Series"
    val what = when {
        series -> "die ganze Serie „${r.item.name}“" + (r.episodes?.takeIf { it > 0 }?.let { " mit allen $it Folgen" } ?: " mit allen Folgen")
        r.item.type == "Episode" -> "die Folge „${listOfNotNull(r.item.seriesName, r.item.name).joinToString(" – ")}“"
        else -> "„${r.item.name}“" + (r.item.year?.let { " ($it)" } ?: "")
    }
    TvInitialFocus(cancelFocus, r to second)
    AlertDialog(
        onDismissRequest = { if (!busy) DeletePrompt.request = null },
        title = { Text(if (second) "Ganz sicher?" else "Wirklich löschen?") },
        text = {
            Column {
                Text("Es wird $what samt Dateien vom Server gelöscht. Das lässt sich nicht rückgängig machen.")
                if (AdminState.isAdmin) Text(
                    if (series || r.item.type == "Episode") "Überwacht Sonarr die Serie noch, kann es sein, dass sie erneut geladen wird."
                    else "Überwacht Radarr den Film noch, kann es sein, dass er erneut geladen wird.",
                    Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                error?.let { Text(it, Modifier.padding(top = 10.dp), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, modifier = Modifier.tvFocus(), onClick = {
                if (series && !second) { second = true; return@TextButton }
                busy = true; error = null
                scope.launch {
                    runCatching { MediaAdmin(r.client).delete(r.item.id) }
                        .onSuccess {
                            android.widget.Toast.makeText(context, "✓ „${r.item.name}“ gelöscht", android.widget.Toast.LENGTH_SHORT).show()
                            DeletePrompt.request = null
                            DataRefresh.bump()
                            r.onDeleted()
                        }
                        .onFailure { busy = false; error = "Nicht gelöscht: ${it.message ?: "Fehler"}" }
                }
            }) {
                Text(if (busy) "Lösche …" else if (series && !second) "Weiter" else if (series) "Ja, ganze Serie löschen" else "Löschen",
                    color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, modifier = Modifier.focusRequester(cancelFocus).tvFocus(), onClick = { DeletePrompt.request = null }) { Text("Abbrechen") }
        }
    )
}
