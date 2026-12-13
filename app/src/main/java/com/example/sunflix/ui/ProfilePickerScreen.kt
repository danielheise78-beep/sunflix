package com.example.sunflix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.Profile
import com.example.sunflix.data.PublicUser
import com.example.sunflix.data.SessionStore
import com.example.sunflix.ui.theme.NightSurfaceHigh
import com.example.sunflix.ui.theme.SunYellow
import kotlinx.coroutines.launch

private val AVATAR_COLORS = listOf(
    Color(0xFFE53935), Color(0xFF1E88E5), Color(0xFF43A047), Color(0xFFFB8C00),
    Color(0xFF8E24AA), Color(0xFF00ACC1), Color(0xFFD81B60), Color(0xFF6D4C41),
)

/** „Wer schaut?“ – Profilauswahl wie bei Netflix. */
@Composable
fun ProfilePickerScreen(
    store: SessionStore,
    onPicked: (EmbyClient) -> Unit,
    onOtherUser: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var profiles by remember { mutableStateOf(store.profiles()) }
    var editing by remember { mutableStateOf(false) }
    var loginFor by remember { mutableStateOf<PublicUser?>(null) }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    val server = profiles.firstOrNull()?.server ?: store.lastServer
    val serverClient = remember(server) { EmbyClient(server, store.deviceId) }
    val publicUsers by rememberLoad(server) { serverClient.publicUsers() }
    // Server-Benutzer, die noch kein gespeichertes Profil haben
    val others = publicUsers.valueOrNull.orEmpty().filter { u -> profiles.none { it.userId == u.id } }

    fun login(user: PublicUser, pw: String) {
        error = null
        scope.launch {
            try {
                val result = serverClient.login(user.name, pw)
                store.save(serverClient.baseUrl, result)
                loginFor = null
                store.client()?.let(onPicked)
            } catch (e: Exception) {
                error = e.message ?: "Anmeldung fehlgeschlagen"
            }
        }
    }

    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(24.dp))
        SunflixWordmark()
        Spacer(Modifier.height(20.dp))
        Text("Wer schaut?", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(20.dp))

        LazyVerticalGrid(
            columns = GridCells.Adaptive(120.dp),
            contentPadding = PaddingValues(8.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            modifier = Modifier.weight(1f)
        ) {
            items(profiles, key = { it.server + it.userId }) { p ->
                Avatar(
                    name = p.name,
                    imageUrl = p.imageTag?.let { store.clientFor(p).userImageUrl(p.userId, it) },
                    badge = if (editing) "✕" else null,
                ) {
                    if (editing) {
                        store.removeProfile(p)
                        profiles = store.profiles()
                    } else {
                        store.activate(p)
                        onPicked(store.clientFor(p))
                    }
                }
            }
            if (!editing) {
                items(others, key = { "public-" + it.id }) { u ->
                    Avatar(
                        name = u.name,
                        imageUrl = u.imageTag?.let { serverClient.userImageUrl(u.id, it) },
                        hint = "anmelden",
                        dimmed = true,
                    ) {
                        if (u.hasPassword) { loginFor = u; password = ""; error = null } else login(u, "")
                    }
                }
                item(key = "other") {
                    Avatar(name = "Anderer Benutzer", imageUrl = null, symbol = "+", dimmed = true, onClick = onOtherUser)
                }
            }
        }

        if (profiles.isNotEmpty()) {
            TextButton(onClick = { editing = !editing }, modifier = Modifier.tvFocus(RoundedCornerShape(10.dp))) {
                Text(if (editing) "Fertig" else "Profile verwalten")
            }
        }
    }

    loginFor?.let { u ->
        AlertDialog(
            onDismissRequest = { loginFor = null },
            title = { Text("Passwort für ${u.name}") },
            text = {
                Column {
                    SunflixTextField(
                        value = password,
                        onValueChange = { password = it },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    )
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = { TextButton(onClick = { login(u, password) }) { Text("Anmelden") } },
            dismissButton = { TextButton(onClick = { loginFor = null }) { Text("Abbrechen") } }
        )
    }
}

@Composable
private fun Avatar(
    name: String,
    imageUrl: String?,
    badge: String? = null,
    hint: String? = null,
    symbol: String? = null,
    dimmed: Boolean = false,
    onClick: () -> Unit,
) {
    val color = AVATAR_COLORS[(name.hashCode() and 0x7fffffff) % AVATAR_COLORS.size]
    Column(
        Modifier.tvFocus(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .size(104.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(if (symbol != null) NightSurfaceHigh else color.copy(alpha = if (dimmed) 0.6f else 1f)),
            contentAlignment = Alignment.Center
        ) {
            Text(symbol ?: name.take(1).uppercase(), fontSize = 44.sp, fontWeight = FontWeight.Bold, color = Color.White)
            if (imageUrl != null) AsyncImage(
                model = imageUrl, contentDescription = name, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            badge?.let {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(6.dp).size(28.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.error),
                    contentAlignment = Alignment.Center
                ) { Text(it, color = Color.White) }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(name, textAlign = TextAlign.Center, maxLines = 1)
        hint?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = SunYellow) }
    }
}
