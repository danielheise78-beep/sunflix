package com.example.sunflix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sunflix.data.AiClient
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.SceneFinder
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.data.SceneHit
import com.example.sunflix.data.Settings
import com.example.sunflix.data.Subtitles
import com.example.sunflix.player.Playback
import com.example.sunflix.ui.theme.NightSurface
import com.example.sunflix.ui.theme.SunYellow
import kotlinx.coroutines.launch


@Composable
fun SceneSearchScreen(client: EmbyClient, itemId: String, onBack: () -> Unit) {
    val itemState by rememberLoad(itemId) { client.item(itemId) }
    androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) {
        TopBar(title = "🎬 Szene finden", onBack = onBack)
        LoadView(itemState) { item -> SceneSearchContent(client, item) }
    }
}

@Composable
private fun SceneSearchContent(client: EmbyClient, item: EmbyItem) {
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current

    var query by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var hits by remember { mutableStateOf<List<SceneHit>>(emptyList()) }

    val title = SceneFinder.titleOf(item)

    fun search() {
        val q = query.trim()
        if (q.isEmpty() || busy) return
        keyboard?.hide()
        busy = true
        error = null
        hits = emptyList()
        scope.launch {
            try {
                val finder = SceneFinder(client, AiClient(settings.openRouterKey, settings.aiModel))
                hits = finder.inItem(item, q) { status = it }
                if (hits.isNotEmpty()) com.example.sunflix.data.Stats.inc(context, com.example.sunflix.data.Stats.SCENE_FOUND)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Unbekannter Fehler"
            } finally {
                busy = false
            }
        }
    }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(
            "Beschreib die Szene – z. B. „wo der Hai das Boot angreift“ oder „der Satz mit dem größeren Boot“.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall
        )
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Welche Szene suchst du?") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { search() }),
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = ::search, enabled = !busy && query.isNotBlank()) { Text("Finden") }
        }

        if (busy) {
            Row(Modifier.padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.height(24.dp).width(24.dp), color = SunYellow, strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
                Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        error?.let { Text(it, Modifier.padding(vertical = 16.dp), color = MaterialTheme.colorScheme.error) }

        hits.forEach { hit -> SceneHitRow(client, item, hit) }
        Spacer(Modifier.height(24.dp))
    }
}

/** Ein Treffer: Zeit + Beschreibung, Tippen startet die Wiedergabe kurz vor der Szene. */
@Composable
fun SceneHitRow(client: EmbyClient, item: EmbyItem, hit: SceneHit) {
    val context = LocalContext.current
    Spacer(Modifier.height(10.dp))
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(NightSurface)
            .clickable { Playback.play(context, client, item, (hit.positionMs - 3_000).coerceAtLeast(0)) }
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            Subtitles.formatTime(hit.positionMs),
            color = SunYellow,
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(hit.description)
            if (!hit.confident) Text(
                "ungefähre Stelle",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(8.dp))
        Text("▶", color = SunYellow, fontSize = 22.sp)
    }
}

/** Ergebnis der mediathekweiten Szenen-Suche: Cover + Titel + Fundstellen. */
@Composable
fun SceneResultBlock(client: EmbyClient, result: com.example.sunflix.data.SceneResult, onOpen: (EmbyItem) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PosterCard(result.item, client, onClick = { onOpen(result.item) }, width = if (result.item.isWide) 120.dp else 70.dp, wide = result.item.isWide)
            Spacer(Modifier.width(12.dp))
            Text(SceneFinder.titleOf(result.item), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        result.hits.forEach { SceneHitRow(client, result.item, it) }
    }
}
