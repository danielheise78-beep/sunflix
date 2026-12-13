package com.example.sunflix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.unit.sp
import com.example.sunflix.data.AiClient
import com.example.sunflix.data.Channel
import com.example.sunflix.data.ChannelBuilder
import com.example.sunflix.data.ChannelStore
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.Settings
import com.example.sunflix.data.TvSchedule
import com.example.sunflix.player.Playback
import com.example.sunflix.ui.theme.NightSurface
import com.example.sunflix.ui.theme.SunYellow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val CLOCK = SimpleDateFormat("HH:mm", Locale.GERMANY)

/** Eigene TV-Sender mit Live-Programm. */
@Composable
fun TvScreen(client: EmbyClient) {
    val context = LocalContext.current
    val store = remember { ChannelStore(context) }
    val settings = remember { Settings(context) }
    val scope = rememberCoroutineScope()

    var channels by remember { mutableStateOf(store.load()) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }

    // Programmanzeige jede halbe Minute aktualisieren
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
        }
    }

    fun rebuild() {
        busy = true
        error = null
        scope.launch {
            try {
                val ai = settings.aiKey.takeIf { it.isNotBlank() }?.let { AiClient.from(settings) }
                val built = ChannelBuilder(client, ai).build { status = it }
                store.save(built)
                channels = built
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Sender konnten nicht erstellt werden"
            } finally {
                busy = false
                now = System.currentTimeMillis()
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(title = "📺 Sunflix TV", onBack = null) {
            if (channels.isNotEmpty() && !busy && !com.example.sunflix.data.KidsMode.active) {
                TextButton(onClick = ::rebuild, modifier = Modifier.tvFocus(RoundedCornerShape(10.dp))) { Text("Neu erstellen") }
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

        if (channels.isEmpty() && !busy) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    "Die KI stellt aus deiner Sammlung eigene Themensender zusammen – zum Beispiel " +
                        "„Horror-Nacht“ oder „80er-Kanal“. Die laufen rund um die Uhr wie echtes Fernsehen: " +
                        "einschalten, und es läuft gerade etwas.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = ::rebuild, modifier = Modifier.tvFocus(RoundedCornerShape(20.dp))) { Text("📺 Sender erstellen") }
            }
        }

        LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
            items(channels, key = { it.id }) { channel -> ChannelRow(channel, now) {
                com.example.sunflix.data.Stats.inc(context, com.example.sunflix.data.Stats.TV_WATCH)
                Playback.playChannel(context, channel.id)
            } }
        }
    }
}

@Composable
private fun ChannelRow(channel: Channel, now: Long, onWatch: () -> Unit) {
    val programs = remember(channel, now) { TvSchedule.programs(channel, now, 3) }
    val current = programs.firstOrNull() ?: return   // im Kinder-Modus evtl. nichts Passendes
    Column(
        Modifier
            .padding(vertical = 6.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(NightSurface)
            .tvFocus(RoundedCornerShape(14.dp))
            .clickable(onClick = onWatch)
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(channel.emoji, fontSize = 26.sp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(channel.name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                if (channel.description.isNotBlank()) Text(
                    channel.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            Text("● LIVE", color = MaterialTheme.colorScheme.error, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Jetzt", color = SunYellow, fontWeight = FontWeight.Bold, modifier = Modifier.width(52.dp))
            Text(current.entry.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(
                "noch ${((current.endMs - now) / 60_000).coerceAtLeast(1)} Min.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        LinearProgressIndicator(
            progress = { current.progressAt(now) },
            color = SunYellow,
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
        )
        programs.drop(1).forEach { p ->
            Row {
                Text(CLOCK.format(Date(p.startMs)), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(52.dp))
                Text(p.entry.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
