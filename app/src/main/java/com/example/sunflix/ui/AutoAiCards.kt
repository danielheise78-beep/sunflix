package com.example.sunflix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.sunflix.data.AdminState
import com.example.sunflix.data.AutoAi
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.ui.theme.NightSurface
import com.example.sunflix.ui.theme.SunYellow

/** 🤖 Karte im Mediathek-Doktor: fehlende Filminfos ergänzt die App selbst. */
@Composable
fun AutoInfoCard(client: EmbyClient, onOpen: (EmbyItem) -> Unit) {
    if (!AdminState.isAdmin) return
    Column(Modifier.fillMaxWidth()) {
        InfoCard(client, onOpen)
        SubtitleCard(client)
    }
}

/** 💬 Fehlende deutsche Untertitel lädt die App über Emby nach. */
@Composable
private fun SubtitleCard(client: EmbyClient) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(14.dp)).background(NightSurface).padding(14.dp)) {
        Text("💬 Deutsche Untertitel automatisch laden", fontWeight = FontWeight.Bold)
        Text(
            "Lädt für alle Filme und Folgen ohne deutsche Untertitel die passende Datei, neue Titel zuerst. " +
                "Dafür muss in Emby ein Untertitel-Dienst eingerichtet sein, z. B. das Plugin „Open Subtitles“. Dessen Tageslimit gilt auch hier.",
            Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        var auto by remember { mutableStateOf(AutoAi.subsEnabled(context)) }
        AutoSwitch("Täglich beim App-Start", auto) { auto = it; AutoAi.setSubsEnabled(context, it) }
        AutoButton("💬 Jetzt laden", "subs") { AutoAi.runSubs(context, client) }
        AutoStatus(AutoAi.subsStatus)
    }
}

@Composable
private fun InfoCard(client: EmbyClient, onOpen: (EmbyItem) -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(client) { AutoAi.refresh(context, client) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(NightSurface).padding(14.dp)) {
        Text("🤖 Filminfos automatisch ergänzen", fontWeight = FontWeight.Bold)
        Text(
            "Die KI erkennt am Dateinamen, welcher Film oder welche Serie gemeint ist, und lässt Emby Beschreibung, Cover und Genres laden. " +
                "Unsichere Treffer werden nicht übernommen.",
            Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        var auto by remember { mutableStateOf(AutoAi.infoEnabled(context)) }
        AutoSwitch("Täglich beim App-Start", auto) { auto = it; AutoAi.setInfoEnabled(context, it) }
        AutoButton("🎬 Jetzt suchen", "info") { AutoAi.runInfo(context, client) }
        AutoStatus(AutoAi.infoStatus)
        val open = AutoAi.open
        if (open.isNotEmpty()) {
            Text("Nicht sicher erkannt: ${open.size}", Modifier.padding(top = 10.dp, bottom = 2.dp), fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.bodyMedium)
            open.take(30).forEach { t ->
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).tvFocus(RoundedCornerShape(8.dp), grow = 1f)
                        .clickable { onOpen(client.stub(t.id).copy(type = t.type, isFolder = t.type == "Series")) }.padding(vertical = 5.dp, horizontal = 4.dp)
                ) {
                    Text(t.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    Text(t.why, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** 🎄 In den Einstellungen: KI sucht weitere Weihnachtsfilme und die Weihnachtsfolgen der Serien. */
@Composable
fun ChristmasAiStatus(client: EmbyClient) {
    val context = LocalContext.current
    LaunchedEffect(client) { AutoAi.refresh(context, client) }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        var auto by remember { mutableStateOf(AutoAi.xmasEnabled(context)) }
        AutoSwitch("🤖 KI sucht weitere Weihnachtsfilme und Weihnachtsfolgen", auto) { auto = it; AutoAi.setXmasEnabled(context, it) }
        AutoButton("🤖 Jetzt mit KI suchen", "xmas") { AutoAi.runXmas(context, client) }
        AutoStatus(AutoAi.xmasStatus)
    }
}

@Composable
private fun AutoSwitch(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier.fillMaxWidth().padding(top = 4.dp).clip(shape).tvFocus(shape, grow = 1f).clickable { onChange(!on) }.padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = on, onCheckedChange = null, modifier = Modifier.padding(vertical = 6.dp))
    }
}

@Composable
private fun AutoButton(label: String, job: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick, enabled = AutoAi.running == null, modifier = Modifier.padding(top = 4.dp).tvFocus(RoundedCornerShape(20.dp))
    ) { Text(if (AutoAi.running == job) "Läuft …" else label) }
}

@Composable
private fun AutoStatus(text: String) {
    if (text.isNotBlank()) Text(text, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = SunYellow)
}
