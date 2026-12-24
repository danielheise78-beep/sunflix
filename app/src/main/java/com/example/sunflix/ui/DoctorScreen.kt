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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sunflix.data.Diagnosis
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.data.LibraryDoctor
import com.example.sunflix.ui.theme.NightSurface
import com.example.sunflix.ui.theme.SunYellow
import kotlinx.coroutines.launch

private object DoctorCache {
    var result: List<Diagnosis>? = null
}

/** Mediathek-Doktor: findet Duplikate, fehlende Cover, kaputte Dateien usw. */
@Composable
fun DoctorScreen(client: EmbyClient, onOpen: (EmbyItem) -> Unit, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf(DoctorCache.result) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val expanded = remember { mutableStateMapOf<String, Boolean>() }
    val refreshed = remember { mutableStateMapOf<String, String>() }

    fun examine() {
        busy = true
        error = null
        scope.launch {
            try {
                val r = LibraryDoctor(client).examine { status = it }
                DoctorCache.result = r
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

    fun refresh(itemId: String) {
        refreshed[itemId] = "…"
        scope.launch {
            refreshed[itemId] = try {
                client.refreshMetadata(itemId); "✓ wird neu eingelesen"
            } catch (e: Exception) {
                "Fehler: ${e.message}"
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(title = "🩺 Mediathek-Doktor", onBack = onBack) {
            if (result != null && !busy) TextButton(onClick = ::examine, modifier = Modifier.tvFocus(RoundedCornerShape(10.dp))) { Text("Neu prüfen") }
        }

        if (result == null && !busy) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                AutoInfoCard(client, onOpen)
                Spacer(Modifier.height(16.dp))
                Text(
                    "Der Doktor untersucht alle Filme und Folgen: doppelte Filme, nicht erkannte Titel, fehlende Cover " +
                        "und Beschreibungen, verdächtig kleine Dateien, Filme ohne Untertitel und SD-Qualität.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = ::examine, modifier = Modifier.tvFocus(RoundedCornerShape(20.dp))) { Text("Untersuchung starten") }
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
            val problems = list.sumOf { it.findings.size }
            LazyColumn(Modifier.fillMaxSize()) {
                item { Column(Modifier.padding(horizontal = 16.dp, vertical = 5.dp)) { AutoInfoCard(client, onOpen) } }
                item {
                    Text(
                        if (problems == 0) "Alles gesund! 🎉" else "$problems Auffälligkeiten gefunden",
                        Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        fontWeight = FontWeight.SemiBold
                    )
                }
                items(list, key = { it.id }) { d ->
                    val open = expanded[d.id] == true
                    Column(
                        Modifier
                            .padding(horizontal = 16.dp, vertical = 5.dp)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(NightSurface)
                            .tvFocus(RoundedCornerShape(14.dp))
                            .clickable(enabled = d.findings.isNotEmpty()) { expanded[d.id] = !open }
                            .padding(14.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(d.emoji, fontSize = 22.sp)
                            Spacer(Modifier.width(10.dp))
                            Text(d.title, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Text(
                                if (d.findings.isEmpty()) "✓" else "${d.findings.size}",
                                color = if (d.findings.isEmpty()) SunYellow else MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (open) {
                            Text(
                                d.explanation,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 6.dp)
                            )
                            d.findings.take(200).forEach { f ->
                                Row(
                                    Modifier.fillMaxWidth().clickable { onOpen(f.item) }.padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            if (f.item.type == "Episode") "${f.item.seriesName ?: ""} – ${f.item.name}" else f.item.name,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis
                                        )
                                        if (f.detail.isNotBlank()) Text(
                                            f.detail,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (d.canRefresh) {
                                        val st = refreshed[f.item.id]
                                        if (st == null) TextButton(onClick = { refresh(f.item.id) }) { Text("Neu einlesen") }
                                        else Text(st, style = MaterialTheme.typography.labelSmall, color = SunYellow)
                                    }
                                }
                            }
                            if (d.findings.size > 200) Text("… und ${d.findings.size - 200} weitere", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}
