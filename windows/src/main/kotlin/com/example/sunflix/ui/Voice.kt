package com.example.sunflix.ui

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

/** Windows: keine eingebaute Spracherkennung – Hinweis auf das Windows-Diktat (Win + H). */
@Composable
fun rememberVoiceInput(prompt: String = "Was möchtest du sehen?", onText: (String) -> Unit): () -> Unit {
    val context = LocalContext.current
    return {
        Toast.makeText(context, "Unter Windows: ins Suchfeld klicken und Windows-Taste + H drücken, dann sprechen", Toast.LENGTH_LONG).show()
    }
}
