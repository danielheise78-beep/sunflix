package com.example.sunflix.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.sunflix.data.DataRefresh
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.ui.theme.SunYellow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** ✓ Filme, Folgen, Staffeln und Serien als gesehen oder ungesehen markieren. */
object Watched {
    // Läuft weiter, auch wenn man die Seite gleich verlässt
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Nur was sich dadurch wirklich ändert – angefangene Folgen gehören beim Zurücksetzen dazu. */
    fun affected(items: List<EmbyItem>, played: Boolean) = items.filter { if (played) !it.played else it.played || it.resumeMs > 0 }

    fun set(client: EmbyClient, items: List<EmbyItem>, played: Boolean, toast: (String) -> Unit, onDone: () -> Unit = {}) {
        scope.launch {
            var done = 0
            var error: String? = null
            for (i in items) {
                try { client.setPlayed(i.id, played); done++ } catch (e: Exception) { error = e.message ?: "unbekannt"; break }
            }
            if (done > 0) DataRefresh.bump()
            val state = if (played) "gesehen" else "ungesehen"
            toast(
                when {
                    error != null && items.size > 1 -> "$done von ${items.size} markiert, dann Fehler: $error"
                    error != null -> "Fehler: $error"
                    items.size == 1 -> "Als $state markiert"
                    else -> "$done Folgen als $state markiert"
                }
            )
            onDone()
        }
    }
}

/** Knopf für einen Film oder eine Folge ([episodes] leer) oder für alle Folgen einer Staffel oder Serie – dort mit Rückfrage. */
@Composable
fun WatchedButton(client: EmbyClient, item: EmbyItem, episodes: List<EmbyItem>? = null, what: String = "Serie") {
    val context = LocalContext.current
    var busy by remember(item.id, what) { mutableStateOf(false) }
    var ask by remember(item.id, what) { mutableStateOf(false) }
    val items = episodes ?: listOf(item)
    if (items.isEmpty()) return
    val played = items.all { it.played }
    val target = Watched.affected(items, !played)

    fun run() {
        busy = true
        Watched.set(client, target, !played, { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }) { busy = false }
    }
    PillButton(
        when {
            busy -> "Markiere …"
            episodes == null -> if (played) "✓ Gesehen" else "○ Als gesehen markieren"
            else -> if (played) "✓ $what gesehen" else if (what == "Serie") "○ Serie als gesehen markieren" else "○ $what gesehen"
        },
        { if (!busy) { if (episodes == null) run() else ask = true } }
    )
    if (ask) AlertDialog(
        onDismissRequest = { ask = false },
        title = { Text(if (played) "$what als ungesehen markieren?" else "$what als gesehen markieren?") },
        text = {
            val n = if (target.size == 1) "1 Folge" else "${target.size} Folgen"
            Text("${item.name}: $n ${if (target.size == 1) "wird" else "werden"} geändert. " +
                "Angefangene Folgen verlieren dabei ihre Stelle unter „Weiterschauen“. Das gilt nur für dein Profil.")
        },
        confirmButton = { TextButton(onClick = { ask = false; run() }) { Text("Markieren") } },
        dismissButton = { TextButton(onClick = { ask = false }) { Text("Abbrechen") } },
    )
}

/** Runder Haken in der Folgenliste (Handy, Tablet, Windows). */
@Composable
fun WatchedCheck(client: EmbyClient, ep: EmbyItem) {
    val context = LocalContext.current
    var busy by remember(ep.id) { mutableStateOf(false) }
    Box(
        Modifier.size(44.dp).clip(CircleShape)
            .semantics { contentDescription = if (ep.played) "Als ungesehen markieren" else "Als gesehen markieren" }
            .clickable(enabled = !busy) {
                busy = true
                Watched.set(client, listOf(ep), !ep.played, { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }) { busy = false }
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.size(26.dp).clip(CircleShape)
                .background(if (ep.played) SunYellow else Color.Transparent)
                .border(1.5.dp, if (ep.played) SunYellow else Color.White.copy(alpha = 0.45f), CircleShape),
            contentAlignment = Alignment.Center
        ) { Text("✓", color = if (ep.played) Color.Black else Color.White.copy(alpha = if (busy) 0.9f else 0.35f), fontWeight = FontWeight.Bold) }
    }
}

/** Fernbedienung: OK gedrückt halten oder die Menü-Taste (≡). */
@Composable
fun Modifier.onLongOk(action: () -> Unit): Modifier {
    var downAt by remember { mutableLongStateOf(0L) }
    var long by remember { mutableStateOf(false) }
    return onPreviewKeyEvent { e ->
        val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
        when {
            e.key == Key.Menu && e.type == KeyEventType.KeyUp -> { action(); true }
            ok && e.type == KeyEventType.KeyDown -> {
                val now = System.currentTimeMillis()
                if (downAt == 0L) { downAt = now; false }
                else { if (!long && now - downAt > 450) { long = true; action() }; true }
            }
            ok && e.type == KeyEventType.KeyUp -> { downAt = 0L; if (long) { long = false; true } else false }
            else -> false
        }
    }
}
