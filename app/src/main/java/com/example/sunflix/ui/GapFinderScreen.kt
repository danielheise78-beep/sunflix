package com.example.sunflix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.sunflix.data.AiClient
import com.example.sunflix.data.CatalogCache
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.SeerrClient
import com.example.sunflix.data.Settings
import com.example.sunflix.ui.theme.NightSurface
import com.example.sunflix.ui.theme.SunYellow
import kotlinx.coroutines.launch

/** Ergebnis bleibt erhalten, wenn man zurück- und wieder hineinnavigiert. */
private object GapCache {
    var result: List<AiClient.Franchise>? = null
}

/** Status einer Seerr-Anfrage pro fehlendem Film. */
private sealed interface RequestState {
    data object Busy : RequestState
    data object Done : RequestState
    data class Info(val text: String) : RequestState
    data class Failed(val text: String) : RequestState
}

@Composable
fun GapFinderScreen(client: EmbyClient, onBack: () -> Unit) {
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    val seerr = remember { SeerrClient.fromSettings(settings) }
    val scope = rememberCoroutineScope()

    var result by remember { mutableStateOf(GapCache.result) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val requests = remember { mutableStateMapOf<String, RequestState>() }

    fun analyse() {
        busy = true
        error = null
        scope.launch {
            try {
                status = "Lese deine Filme …"
                val movies = CatalogCache.get(client).filter { it.type == "Movie" }
                status = "KI sucht Lücken in Filmreihen (${movies.size} Filme) …"
                val r = AiClient.from(settings).findGaps(movies)
                    .sortedByDescending { it.owned.size }
                GapCache.result = r
                result = r
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Fehler"
            } finally {
                busy = false
            }
        }
    }

    fun request(key: String, title: String, year: Int?) {
        val s = seerr ?: return
        requests[key] = RequestState.Busy
        scope.launch {
            requests[key] = try {
                val movie = s.findMovie(title, year)
                when {
                    movie == null -> RequestState.Failed("Bei Seerr nicht gefunden")
                    movie.available -> RequestState.Info("Laut Seerr schon verfügbar")
                    movie.requested -> RequestState.Info("Schon angefragt")
                    else -> { s.requestMovie(movie.tmdbId); RequestState.Done }
                }
            } catch (e: Exception) {
                RequestState.Failed(e.message ?: "Fehler")
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(title = "🧩 Lückenfinder", onBack = onBack) {
            if (result != null && !busy) TextButton(onClick = ::analyse, modifier = Modifier.tvFocus(RoundedCornerShape(10.dp))) { Text("Neu prüfen") }
        }

        if (result == null && !busy) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    "Die KI prüft, von welchen Filmreihen du einzelne Teile hast und welche dir noch fehlen – " +
                        "z. B. Harry Potter, James Bond oder Marvel.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (seerr == null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Tipp: Trag in den Einstellungen deinen Seerr-Server ein, dann kannst du Fehlendes direkt anfragen.",
                        style = MaterialTheme.typography.bodySmall,
                        color = SunYellow
                    )
                }
                Spacer(Modifier.height(16.dp))
                Button(onClick = ::analyse, modifier = Modifier.tvFocus(RoundedCornerShape(20.dp))) { Text("Sammlung prüfen") }
            }
        }
        if (busy) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(24.dp), color = SunYellow, strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
                Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        error?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }

        result?.takeIf { !busy }?.let { list ->
            if (list.isEmpty()) Text("Keine Lücken gefunden – alle Reihen sind komplett! 🎉", Modifier.padding(16.dp))
            LazyColumn(Modifier.fillMaxSize()) {
                items(list, key = { it.name }) { f ->
                    Column(
                        Modifier
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(NightSurface)
                            .tvFocus(RoundedCornerShape(14.dp))
                            .focusable()
                            .padding(14.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(f.name, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Text(
                                "${f.owned.size} von ${f.owned.size + f.missing.size}",
                                color = SunYellow,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                        Text(
                            "Vorhanden: " + f.owned.joinToString(", ") { it.name },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2, overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(8.dp))
                        f.missing.forEach { (title, year) ->
                            val key = "$title|$year"
                            Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "✗ $title${year?.let { " ($it)" } ?: ""}",
                                    modifier = Modifier.weight(1f),
                                    maxLines = 2, overflow = TextOverflow.Ellipsis
                                )
                                if (seerr != null) when (val st = requests[key]) {
                                    null -> TextButton(onClick = { request(key, title, year) }) { Text("Anfragen") }
                                    RequestState.Busy -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                    RequestState.Done -> Text("✓ Angefragt", color = SunYellow, style = MaterialTheme.typography.labelMedium)
                                    is RequestState.Info -> Text(st.text, style = MaterialTheme.typography.labelSmall)
                                    is RequestState.Failed -> Text(st.text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
