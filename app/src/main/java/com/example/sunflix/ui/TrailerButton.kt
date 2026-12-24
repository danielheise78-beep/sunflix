package com.example.sunflix.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.data.KidsMode
import com.example.sunflix.data.Trailer
import com.example.sunflix.data.TrailerResult
import com.example.sunflix.data.Trailers
import com.example.sunflix.data.YouTube
import com.example.sunflix.player.Playback
import com.example.sunflix.player.TrailerPlayer
import com.example.sunflix.ui.theme.SunYellow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** „Trailer“ wie bei Emby: ein Druck spielt ab, bevorzugt deutsch. Lief nur der Originaltrailer, erscheint daneben die Suche nach dem deutschen. */
@Composable
fun TrailerButton(client: EmbyClient, item: EmbyItem) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember(item.id) { mutableStateOf(false) }
    var original by remember(item.id) { mutableStateOf<TrailerResult?>(null) }
    var choice by remember(item.id) { mutableStateOf<TrailerResult?>(null) }

    fun play(t: Trailer) {
        val file = t.local
        if (file != null) Playback.play(context, client, file) else t.videoId?.let { TrailerPlayer.play(context, it, "${item.name} – Trailer") }
    }
    PillButton(if (busy) "▶ Suche Trailer …" else "▶ Trailer", {
        if (!busy) scope.launch {
            busy = true
            try {
                val r = Trailers(context, client).find(item)
                when {
                    r.best != null -> {
                        if (!r.best.german) {
                            original = r
                            Toast.makeText(context, "Kein deutscher Trailer hinterlegt – spiele den vorhandenen", Toast.LENGTH_SHORT).show()
                        }
                        play(r.best)
                    }
                    r.others.isNotEmpty() -> choice = r
                    // Im Kindermodus nicht ins offene YouTube schicken
                    KidsMode.active -> Toast.makeText(context, "Kein Trailer gefunden", Toast.LENGTH_SHORT).show()
                    else -> {
                        Toast.makeText(context, "Suche den deutschen Trailer auf YouTube", Toast.LENGTH_SHORT).show()
                        YouTube.openSearch(context, r.search)
                    }
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                Toast.makeText(context, "Trailer: ${e.message ?: "Fehler"}", Toast.LENGTH_LONG).show()
            } finally { busy = false }
        }
    })
    original?.takeIf { !KidsMode.active }?.let { r -> PillButton("Deutschen Trailer suchen", { YouTube.openSearch(context, r.search) }) }
    choice?.let { r -> TrailerDialog(r, onPlay = { choice = null; play(it) }, onSearch = { choice = null; YouTube.openSearch(context, r.search) }, onDismiss = { choice = null }) }
}

@Composable
internal fun TrailerDialog(result: TrailerResult, onPlay: (Trailer) -> Unit, onSearch: () -> Unit, onDismiss: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Welcher Trailer?") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                Text(
                    if (result.others.any { it.german }) "Beim deutschen Trailer bin ich nicht ganz sicher:" else "Kein deutscher Trailer gefunden, aber diese:",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                result.others.forEach { t ->
                    Row(
                        Modifier.fillMaxWidth().clip(shape).tvFocus(shape, grow = 1f).clickable { onPlay(t) }.padding(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.width(128.dp).height(72.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black), Alignment.Center) {
                            Text("▶", color = Color.White)
                            t.videoId?.let { AsyncImage("https://i.ytimg.com/vi/$it/mqdefault.jpg", null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(t.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(listOfNotNull(if (t.local != null) "Vom Server" else t.channel, t.duration).joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                            if (t.german) Text("Deutsch", style = MaterialTheme.typography.labelSmall, color = SunYellow, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        },
        confirmButton = { if (!KidsMode.active) TextButton(onClick = onSearch) { Text("Auf YouTube suchen") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Schließen") } }
    )
}
