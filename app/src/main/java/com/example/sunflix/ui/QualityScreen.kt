package com.example.sunflix.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.sunflix.data.ServerPlugin
import com.example.sunflix.ui.theme.SunYellow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** 🩺 Qualitäts-Wächter: schlechte Kopien finden und Radarr bessere suchen lassen (läuft auf dem Sunflix-Server). */
@Composable
fun QualityScreen(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        TopBar(title = "🩺 Qualitäts-Wächter", onBack = onBack)
        if (!ServerPlugin.isContainer) {
            Text(
                "Der Qualitäts-Wächter läuft auf dem Sunflix-Server (Docker). Bitte den Server einrichten bzw. aktualisieren " +
                    "und in den Einstellungen unter „Sunflix-Server“ verbinden.",
                Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            return@Column
        }
        val scope = rememberCoroutineScope()
        var refresh by remember { mutableIntStateOf(0) }
        var message by remember { mutableStateOf<String?>(null) }
        val state by rememberLoad(refresh) {
            withContext(Dispatchers.IO) { JSONObject(ServerPlugin.qualityBlocking()) }
        }
        fun send(body: JSONObject) {
            scope.launch {
                message = runCatching { withContext(Dispatchers.IO) { JSONObject(ServerPlugin.qualityBlocking(body)).optString("Message") } }
                    .getOrElse { it.message }
                refresh++
            }
        }
        LoadView(state) { q ->
            // Während der Prüfung alle 2 s neu laden
            if (q.optBoolean("Running")) LaunchedEffect(refresh) { delay(2000); refresh++ }
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).widthIn(max = 760.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Regeln", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(480 to "480p", 720 to "720p", 1080 to "1080p").forEach { (h, l) ->
                        PillButton("Mind. $l", { send(JSONObject().put("MinHeight", h)) }, primary = q.optInt("MinHeight") == h)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val de = q.optBoolean("NeedGerman")
                    PillButton((if (de) "✓ " else "") + "Deutscher Ton nötig", { send(JSONObject().put("NeedGerman", !de)) }, primary = de)
                    val auto = q.optBoolean("Auto")
                    PillButton((if (auto) "✓ " else "") + "Wöchentlich automatisch", { send(JSONObject().put("Auto", !auto)) }, primary = auto)
                }
                if (!q.optBoolean("HasEmbyKey")) Text(
                    "⚠ Im Sunflix-Server fehlt der Emby-API-Schlüssel (Weboberfläche → Dienste & Schlüssel).",
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton(if (q.optBoolean("Running")) "Prüfe …" else "🩺 Jetzt prüfen", {
                        if (!q.optBoolean("Running")) send(JSONObject().put("Action", "scan"))
                    }, primary = true)
                    val results = q.optJSONArray("Results")
                    if (results != null && results.length() > 0)
                        PillButton("🔎 Alle verbessern (${results.length()})", { send(JSONObject().put("Action", "upgrade")) })
                }
                q.optString("Status").takeIf { it.isNotBlank() }?.let { Text(it, color = SunYellow, style = MaterialTheme.typography.bodySmall) }
                message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                Text(
                    "Radarr ersetzt eine Datei nur, wenn sein Qualitätsprofil ein Upgrade erlaubt. Für deutschen Ton in Radarr ein " +
                        "Custom Format „German“ anlegen und im Profil bevorzugen.",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val results = q.optJSONArray("Results")
                if (results != null && results.length() > 0) {
                    Spacer(Modifier.height(6.dp))
                    Text("Gefunden: ${results.length()}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    for (i in 0 until results.length()) {
                        val r = results.getJSONObject(i)
                        val issues = r.optJSONArray("Issues")?.let { a -> (0 until a.length()).joinToString(" · ") { a.getString(it) } } ?: ""
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(r.optString("Name") + (r.optInt("Year").takeIf { it > 0 }?.let { " ($it)" } ?: ""), fontWeight = FontWeight.SemiBold)
                                Text(issues, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (r.optInt("Tmdb") > 0) PillButton("🔎", {
                                send(JSONObject().put("Action", "upgrade").put("Tmdb", org.json.JSONArray().put(r.optInt("Tmdb"))))
                            })
                        }
                    }
                }
            }
        }
    }
}
