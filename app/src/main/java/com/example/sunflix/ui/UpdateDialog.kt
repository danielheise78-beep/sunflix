package com.example.sunflix.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.sunflix.data.Downloads
import com.example.sunflix.data.UpdateInfo
import com.example.sunflix.data.Updater
import com.example.sunflix.ui.theme.SunYellow
import kotlinx.coroutines.launch

/** Prüft beim Start (höchstens 1× am Tag) auf eine neue Version und zeigt dann den Dialog. */
@Composable
fun AutoUpdateCheck() {
    val context = LocalContext.current
    var info by remember { mutableStateOf<UpdateInfo?>(null) }
    LaunchedEffect(Unit) {
        if (Updater.dueForCheck(context)) {
            info = runCatching { Updater.check(context) }.getOrNull()?.takeIf { !Updater.isSkipped(context, it.version) }
        }
    }
    info?.let { UpdateDialog(it, onDismiss = { info = null }) }
}

/** „Sunflix 1.25 ist da“ – Änderungen, Download mit Fortschritt, Installation. */
@Composable
fun UpdateDialog(info: UpdateInfo, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf<Float?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (progress == null) onDismiss() },
        title = { Text("☀ ${info.title} ist da") },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                if (info.downloadBytes > 0) Text(
                    if (info.patchUrl != null) "Download: nur ${Downloads.formatSize(info.downloadBytes)} (Patch statt ${Downloads.formatSize(info.sizeBytes)})"
                    else "Größe: ${Downloads.formatSize(info.sizeBytes)}",
                    style = MaterialTheme.typography.labelMedium
                )
                if (info.notes.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text("Neu:", color = SunYellow)
                    Text(info.notes, style = MaterialTheme.typography.bodySmall)
                }
                progress?.let {
                    Spacer(Modifier.height(12.dp))
                    Text("Lade herunter … ${(it * 100).toInt()} %")
                    LinearProgressIndicator(progress = { it }, color = SunYellow, modifier = Modifier.fillMaxWidth())
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = progress == null, onClick = {
                progress = 0f
                error = null
                scope.launch {
                    try {
                        val apk = Updater.download(context, info) { progress = it }
                        progress = 1f
                        Updater.install(context, apk)
                        onDismiss()
                    } catch (e: Exception) {
                        error = "Fehler: ${e.message}"
                        progress = null
                    }
                }
            }) { Text("Jetzt aktualisieren") }
        },
        dismissButton = {
            if (progress == null) TextButton(onClick = { Updater.skip(context, info.version); onDismiss() }) { Text("Später") }
        }
    )
}
