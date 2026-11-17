package com.example.sunflix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.ServerUser
import com.example.sunflix.data.UserAdmin
import com.example.sunflix.ui.theme.NightSurface
import com.example.sunflix.ui.theme.NightSurfaceHigh
import com.example.sunflix.ui.theme.SunYellow

/** Benutzerverwaltung: alle Emby-Benutzer mit Rechten, Aktivität und Statistik (nur lesen). */
@Composable
fun UserAdminScreen(client: EmbyClient, onBack: () -> Unit) {
    var reload by remember { mutableIntStateOf(0) }
    val state by rememberLoad(client, reload) { UserAdmin(client).load() }
    val open = remember { mutableStateMapOf<String, Boolean>() }

    Column(Modifier.fillMaxSize()) {
        TopBar(title = "👥 Benutzerverwaltung", onBack = onBack) {
            TextButton(onClick = { reload++ }) { Text("↻") }
        }
        LoadView(state) { users ->
            LazyColumn {
                item {
                    val active = users.count { it.nowPlaying != null }
                    Text(
                        "${users.size} Benutzer · ${users.count { it.isAdmin }} Admin · " +
                            "${users.count { it.isDisabled }} deaktiviert" + if (active > 0) " · $active schauen gerade" else "",
                        Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                items(users, key = { it.id }) { u ->
                    UserCard(client, u, expanded = open[u.id] == true) { open[u.id] = open[u.id] != true }
                }
            }
        }
    }
}

@Composable
private fun UserCard(client: EmbyClient, u: ServerUser, expanded: Boolean, onToggle: () -> Unit) {
    Column(
        Modifier
            .padding(horizontal = 16.dp, vertical = 5.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(NightSurface)
            .tvFocus(RoundedCornerShape(14.dp))
            .clickable(onClick = onToggle)
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(48.dp).clip(CircleShape).background(NightSurfaceHigh),
                contentAlignment = Alignment.Center
            ) {
                Text(u.name.take(1).uppercase(), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                if (u.imageTag != null) AsyncImage(
                    model = client.userImageUrl(u.id, u.imageTag), contentDescription = u.name,
                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
                )
                if (u.nowPlaying != null) Box(
                    Modifier.align(Alignment.BottomEnd).size(14.dp).clip(CircleShape).background(Color(0xFF43A047))
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(u.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (u.isAdmin) Tag("Admin", SunYellow, Color.Black)
                    if (u.isDisabled) Tag("Deaktiviert", MaterialTheme.colorScheme.error, Color.White)
                    if (u.isHidden) Tag("Versteckt", NightSurfaceHigh, Color.White)
                }
                Text(
                    u.nowPlaying?.let { "▶ $it" } ?: "Zuletzt aktiv: ${UserAdmin.ago(u.lastActivity)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (u.nowPlaying != null) Color(0xFF81C784) else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            Text(if (expanded) "▲" else "▼", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        if (expanded) {
            Spacer(Modifier.height(10.dp))
            Detail("Gesehen", "🎬 ${u.moviesPlayed ?: "?"} Filme · 📺 ${u.episodesPlayed ?: "?"} Folgen")
            Detail("Letzte Anmeldung", UserAdmin.ago(u.lastLogin))
            u.device?.let { Detail("Gerät", it) }
            if (!u.hasPassword) Detail("Passwort", "⚠ Kein Passwort gesetzt")
            Detail("Bibliotheken", if (u.allLibraries) "Alle" else u.libraries.joinToString(", ").ifBlank { "keine" })
            Detail("Altersgrenze", u.maxParentalRating?.let { "bis Stufe $it" } ?: "keine")
            u.remoteBitrateLimit?.let { Detail("Bitrate unterwegs", "max. %.1f Mbit/s".format(java.util.Locale.GERMANY, it / 1_000_000.0)) }
            u.streamLimit?.let { Detail("Gleichzeitige Streams", "max. $it") }

            Spacer(Modifier.height(8.dp))
            Text("Rechte", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
            u.permissions.forEach { (label, allowed) ->
                Text(
                    (if (allowed) "✓  " else "✗  ") + label,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (allowed) Color(0xFF81C784) else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun Detail(label: String, value: String) {
    Row(Modifier.padding(vertical = 2.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(130.dp))
        Text(value, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun Tag(text: String, bg: Color, fg: Color) {
    Text(
        text,
        Modifier.padding(start = 6.dp).clip(RoundedCornerShape(5.dp)).background(bg).padding(horizontal = 6.dp, vertical = 1.dp),
        color = fg, fontSize = 10.sp, fontWeight = FontWeight.Bold
    )
}
