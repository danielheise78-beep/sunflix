package com.example.sunflix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.example.sunflix.data.AiClient
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.Person
import com.example.sunflix.data.SessionStore
import com.example.sunflix.data.Settings
import com.example.sunflix.data.XRay
import com.example.sunflix.data.XRayResult
import com.example.sunflix.ui.theme.Night
import com.example.sunflix.ui.theme.NightSurfaceHigh
import com.example.sunflix.ui.theme.SunYellow
import kotlin.coroutines.cancellation.CancellationException

/**
 * X-Ray-Panel beim Pausieren: wer ist vermutlich gerade zu sehen + ganze Besetzung.
 * Wird von beiden Playern über dem Video eingeblendet.
 */
@Composable
fun XRayPanel(itemId: String, positionMs: Long, onClose: () -> Unit, onSeek: ((Long) -> Unit)? = null) {
    val context = LocalContext.current
    val client: EmbyClient? = androidx.compose.runtime.remember { SessionStore(context).client() }
    if (client == null) return

    val state by produceState<Load<XRayResult>>(Load.Loading, itemId, positionMs) {
        value = try {
            val settings = Settings(context)
            Load.Ok(XRay(client, AiClient(settings.openRouterKey, settings.aiModel)).at(itemId, positionMs))
                .also { com.example.sunflix.data.Stats.inc(context, com.example.sunflix.data.Stats.XRAY) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Load.Err(e.message ?: "Fehler")
        }
    }

    Column(
        Modifier
            .width(320.dp)
            .fillMaxHeight()
            .background(Night.copy(alpha = 0.92f))
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("X-Ray", color = SunYellow, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onClose) { Text("✕", color = Color.White, fontSize = 18.sp) }
        }
        Column(Modifier.verticalScroll(rememberScrollState())) {
            // Kapitel und Song-Erkennung
            val itemState by rememberLoad(itemId) { client.item(itemId) }
            itemState.valueOrNull?.let { item ->
                SongButton(client, itemId, positionMs)
                if (onSeek != null) {
                    var chaptersOpen by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
                    androidx.compose.material3.TextButton(onClick = { chaptersOpen = !chaptersOpen }) {
                        Text(if (chaptersOpen) "📑 Kapitel ▲" else "📑 Kapitel ▼", color = SunYellow)
                    }
                    if (chaptersOpen) ChapterList(client, item, positionMs, onSeek)
                }
                Spacer(Modifier.height(10.dp))
            }
            when (val s = state) {
                is Load.Loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = SunYellow, strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Wer ist gerade zu sehen? …", color = Color.White)
                }
                is Load.Err -> Text(s.message, color = MaterialTheme.colorScheme.error)
                is Load.Ok -> {
                    val r = s.value
                    if (r.inScene.isNotEmpty()) {
                        Text("In dieser Szene", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        r.inScene.forEach { (person, reason) -> PersonRow(client, person, reason, highlight = true, itemId) }
                        Spacer(Modifier.height(14.dp))
                    }
                    r.note?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(10.dp))
                    }
                    val rest = r.cast.filter { p -> r.inScene.none { it.first.id == p.id } }
                    if (rest.isNotEmpty()) {
                        Text("Besetzung", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        rest.take(30).forEach { PersonRow(client, it, null, highlight = false, itemId) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonRow(client: EmbyClient, person: Person, reason: String?, highlight: Boolean, itemId: String) {
    var open by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(if (highlight) 56.dp else 44.dp).clip(CircleShape).background(NightSurfaceHigh),
            contentAlignment = Alignment.Center
        ) {
            Text(person.name.take(1), color = Color.White)
            if (person.imageTag != null) {
                AsyncImage(
                    model = client.imageUrl(person.id, person.imageTag, maxHeight = 200),
                    contentDescription = person.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(
                person.name,
                color = if (highlight) SunYellow else Color.White,
                fontWeight = if (highlight) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            person.role?.let {
                Text("als $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!reason.isNullOrBlank()) {
                Text(reason, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    if (open) KnownFromList(client, person.id, itemId)
}
