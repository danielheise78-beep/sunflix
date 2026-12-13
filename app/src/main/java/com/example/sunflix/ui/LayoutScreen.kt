package com.example.sunflix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.sunflix.Tab
import com.example.sunflix.data.AppLayout
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.LayoutEntry
import com.example.sunflix.ui.theme.NightSurface
import com.example.sunflix.ui.theme.NightSurfaceHigh

/** Einstellungen → Layout & Skalierung. Alle Änderungen wirken sofort. */
@Composable
fun LayoutScreen(client: EmbyClient, onBack: () -> Unit) {
    val context = LocalContext.current
    val libraries by rememberLoad(client) { client.libraries() }

    Column(Modifier.fillMaxSize()) {
        TopBar(title = "Layout & Skalierung", onBack = onBack)
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.fillMaxWidth().widthIn(max = 840.dp).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {

            // ---------- Skalierung ----------
            Section("🔍 Skalierung") {
                Text(
                    "Macht Schrift, Cover und Knöpfe größer oder kleiner. „Automatisch“ wählt am Handy 92 %, am PC 90 %, " +
                        "am Tablet 95 % und am Fernseher 88 %.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                AppLayout.SCALES.forEach { (value, label) ->
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .tvFocus(RoundedCornerShape(10.dp))
                            .selectable(selected = AppLayout.scale == value, role = androidx.compose.ui.semantics.Role.RadioButton) {
                                AppLayout.saveScale(context, value)
                            }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = AppLayout.scale == value, onClick = null)
                        Spacer(Modifier.width(8.dp))
                        Text(label)
                    }
                }
            }

            // ---------- Startseite ----------
            Section("🏠 Startseite") {
                Text(
                    "Reihenfolge mit ▲ ▼, ausblenden mit dem Schalter. „Meine Medien“ zeigt die Bibliotheken in derselben Reihenfolge.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                LoadView(libraries) { libs ->
                    val entries = AppLayout.merge(AppLayout.home, AppLayout.homeIds(libs))
                    fun label(id: String) = when {
                        id == AppLayout.HERO -> "🎬 Großes Banner oben"
                        id == AppLayout.RESUME -> "▶ Weiterschauen"
                        id == AppLayout.ANNIVERSARY -> "🎂 Heute vor … Jahren"
                        id == AppLayout.BIRTH_YEAR -> "🍼 Dein Jahrgang im Kino"
                        id == AppLayout.FAVORITES -> "⭐ Meine Liste"
                        id == AppLayout.CHRISTMAS -> "🎄 Weihnachtsfilme (Nov.–6. Jan.)"
                        id == AppLayout.LIBRARIES -> "📚 Meine Medien"
                        id.startsWith(AppLayout.LATEST_PREFIX) ->
                            "🆕 Neu in " + (libs.firstOrNull { it.id == id.removePrefix(AppLayout.LATEST_PREFIX) }?.name ?: "?")
                        else -> id
                    }
                    ReorderList(entries, ::label, locked = emptySet()) { AppLayout.saveHome(context, it) }
                }
            }

            // ---------- Reiter unter dem Banner ----------
            Section("🗂 Reiter unter dem Banner") {
                Text(
                    "Welche Bibliotheken als Reiter unter dem Banner stehen (Filme, Serien, DEFA …) – Reihenfolge mit ▲ ▼, ausblenden mit dem Schalter.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                LoadView(libraries) { libs ->
                    val entries = AppLayout.merge(AppLayout.libTabs, libs.map { it.id })
                    ReorderList(entries, { id -> libs.firstOrNull { it.id == id }?.name ?: id }, locked = emptySet()) {
                        AppLayout.saveLibTabs(context, it)
                    }
                }
            }

            // ---------- Reiter ----------
            Section("📑 Reiter unten") {
                val entries = AppLayout.merge(AppLayout.tabs, Tab.entries.map { it.name })
                ReorderList(
                    entries,
                    label = { id -> Tab.entries.firstOrNull { it.name == id }?.let { "${it.icon} ${it.label}" } ?: id },
                    locked = setOf(Tab.Settings.name),
                ) { AppLayout.saveTabs(context, it) }
                Text(
                    "„Einstellungen“ bleibt immer sichtbar, damit du hierher zurückfindest.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = { AppLayout.reset(context) }, modifier = Modifier.tvFocus(RoundedCornerShape(20.dp))) {
                Text("Alles zurücksetzen")
            }
            Spacer(Modifier.height(36.dp))
        }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(
        Modifier
            .padding(top = 12.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(NightSurface)
            .padding(14.dp)
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        content()
    }
}

/** Liste mit ▲ ▼ zum Verschieben und Schalter zum Ein-/Ausblenden (funktioniert auch mit Fernbedienung). */
@Composable
private fun ReorderList(
    entries: List<LayoutEntry>,
    label: (String) -> String,
    locked: Set<String>,
    onChange: (List<LayoutEntry>) -> Unit,
) {
    entries.forEachIndexed { index, e ->
        Row(
            Modifier
                .padding(vertical = 3.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(NightSurfaceHigh.copy(alpha = if (e.visible) 1f else 0.4f))
                .padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                label(e.id),
                modifier = Modifier.weight(1f),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (e.visible) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(
                onClick = { onChange(entries.toMutableList().apply { add(index - 1, removeAt(index)) }) },
                enabled = index > 0,
                modifier = Modifier.tvFocus(RoundedCornerShape(8.dp))
            ) { Text("▲") }
            TextButton(
                onClick = { onChange(entries.toMutableList().apply { add(index + 1, removeAt(index)) }) },
                enabled = index < entries.lastIndex,
                modifier = Modifier.tvFocus(RoundedCornerShape(8.dp))
            ) { Text("▼") }
            Spacer(Modifier.width(4.dp))
            Switch(
                checked = e.visible || e.id in locked,
                enabled = e.id !in locked,
                onCheckedChange = { on -> onChange(entries.map { if (it.id == e.id) it.copy(visible = on) else it }) },
                modifier = Modifier.tvFocus(RoundedCornerShape(16.dp))
            )
        }
    }
}
