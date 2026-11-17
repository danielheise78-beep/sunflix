package com.example.sunflix.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.SessionStore
import kotlinx.coroutines.launch

@Composable
fun LoginScreen(store: SessionStore, onCancel: (() -> Unit)? = null, onLoggedIn: (EmbyClient) -> Unit) {
    var server by remember { mutableStateOf(store.lastServer) }
    var user by remember { mutableStateOf(store.lastUser) }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun submit() {
        if (busy || server.isBlank() || user.isBlank()) return
        busy = true
        error = null
        scope.launch {
            try {
                val tmp = EmbyClient(server, store.deviceId)
                val result = tmp.login(user.trim(), password)
                store.save(tmp.baseUrl, result)
                store.client()?.let(onLoggedIn)
            } catch (e: Exception) {
                error = e.message ?: "Verbindung fehlgeschlagen"
            } finally {
                busy = false
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Spacer(Modifier.height(48.dp))
        SunflixWordmark()
        Spacer(Modifier.height(8.dp))
        Text("Mit deinem Emby- oder Jellyfin-Server verbinden", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(28.dp))

        val fieldMod = Modifier.fillMaxWidth().widthIn(max = 480.dp)
        OutlinedTextField(
            value = server, onValueChange = { server = it },
            label = { Text("Server-Adresse") },
            placeholder = { Text("http://192.168.1.10:8096") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = fieldMod
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = user, onValueChange = { user = it },
            label = { Text("Benutzer") }, singleLine = true, modifier = fieldMod
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = password, onValueChange = { password = it },
            label = { Text("Passwort") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = fieldMod
        )
        error?.let {
            Spacer(Modifier.height(12.dp))
            Text(it, color = MaterialTheme.colorScheme.error)
        }
        Spacer(Modifier.height(20.dp))
        Button(onClick = ::submit, enabled = !busy, modifier = fieldMod.height(52.dp)) {
            if (busy) CircularProgressIndicator(Modifier.height(24.dp), strokeWidth = 2.dp)
            else Text("Anmelden")
        }
        if (onCancel != null) {
            androidx.compose.material3.TextButton(onClick = onCancel) { Text("Zurück zur Profilauswahl") }
        }
    }
}
