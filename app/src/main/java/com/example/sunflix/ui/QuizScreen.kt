package com.example.sunflix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sunflix.data.AiClient
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.data.QuizQuestion
import com.example.sunflix.data.SceneFinder
import com.example.sunflix.data.Settings
import com.example.sunflix.ui.theme.NightSurface
import com.example.sunflix.ui.theme.NightSurfaceHigh
import com.example.sunflix.ui.theme.SunYellow
import kotlinx.coroutines.launch

private val RIGHT = Color(0xFF2E7D32)
private val WRONG = Color(0xFFC62828)

/** Film-Quiz: 5 Fragen, die die KI aus den Untertiteln erstellt. */
@Composable
fun QuizScreen(client: EmbyClient, itemId: String, onBack: () -> Unit) {
    val itemState by rememberLoad(itemId) { client.item(itemId) }
    Column(Modifier.fillMaxSize()) {
        TopBar(title = "❓ Film-Quiz", onBack = onBack)
        LoadView(itemState) { item -> QuizContent(client, item) }
    }
}

@Composable
private fun QuizContent(client: EmbyClient, item: EmbyItem) {
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    val scope = rememberCoroutineScope()

    var questions by remember { mutableStateOf<List<QuizQuestion>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var index by remember { mutableIntStateOf(0) }
    var chosen by remember { mutableStateOf<Int?>(null) }
    var score by remember { mutableIntStateOf(0) }

    fun start(difficulty: String) {
        busy = true
        error = null
        scope.launch {
            try {
                val ai = AiClient.from(settings)
                status = "Lese Untertitel …"
                // Ohne Text-Untertitel: Quiz aus dem Wissen der KI über den Titel
                val transcript = runCatching { SceneFinder(client, ai).transcript(item) }.getOrNull()
                    ?: buildString {
                        append("(Keine Untertitel vorhanden – nutze dein Wissen über den Titel.)\n")
                        item.overview?.let { append("INHALT: ").append(it).append("\n") }
                        val full = runCatching { client.itemWithPeople(item.id) }.getOrNull()
                        full?.people?.filter { it.type == "Actor" }?.take(12)?.let { cast ->
                            if (cast.isNotEmpty()) append("BESETZUNG: ").append(cast.joinToString { p -> "${p.name}${p.role?.let { r -> " als $r" } ?: ""}" })
                        }
                    }
                status = "KI denkt sich Fragen aus …"
                questions = ai.quiz(SceneFinder.titleOf(item), transcript, difficulty)
                index = 0; chosen = null; score = 0
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Fehler"
            } finally {
                busy = false
            }
        }
    }

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(16.dp).widthIn(max = 700.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(SceneFinder.titleOf(item), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))

        val qs = questions
        when {
            busy -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(24.dp), color = SunYellow, strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
                Text(status)
            }

            qs == null || qs.isEmpty() -> {
                if (qs != null && qs.isEmpty()) {
                    Text("Die KI hat leider keine Fragen erzeugt – bitte nochmal versuchen.",
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                } else if (!item.played) {
                    Text(
                        "⚠️ Achtung Spoiler – das Quiz verrät Teile der Handlung.",
                        color = SunYellow, style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(8.dp))
                }
                Text("Wie schwer soll es werden?")
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { start("leicht, für Gelegenheitszuschauer und Kinder") }) { Text("😊 Leicht") }
                    Button(onClick = { start("mittel") }) { Text("🤔 Mittel") }
                    OutlinedButton(onClick = { start("schwer, für echte Fans – kleine Details") }) { Text("🧠 Schwer") }
                }
            }

            index >= qs.size -> {
                // Ergebnis
                val emoji = when {
                    score == qs.size -> "🏆"
                    score >= qs.size * 0.6 -> "🎉"
                    score > 0 -> "🙂"
                    else -> "🙈"
                }
                Text(emoji, fontSize = 64.sp)
                Text("$score von ${qs.size} richtig", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                // 🏆 Familien-Liga: 5 Punkte je richtige Antwort (pro Film einmal im Monat)
                var leaguePoints by remember { mutableStateOf<Int?>(null) }
                androidx.compose.runtime.LaunchedEffect(qs) {
                    leaguePoints = com.example.sunflix.data.League.report("quiz", "quiz:${item.id}", score)
                }
                leaguePoints?.takeIf { it > 0 }?.let {
                    Text("🏆 +$it Liga-Punkte", color = com.example.sunflix.ui.theme.SunYellow, fontWeight = FontWeight.Bold)
                }
                Text(
                    when {
                        score == qs.size -> "Perfekt – echter Filmprofi!"
                        score >= qs.size * 0.6 -> "Stark, da hat jemand aufgepasst."
                        score > 0 -> "Nicht schlecht – vielleicht nochmal schauen?"
                        else -> "Warst du beim Film eingeschlafen? 😄"
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = { questions = null }) { Text("Neues Quiz") }
            }

            else -> {
                val q = qs[index]
                LinearProgressIndicator(
                    progress = { (index + 1f) / qs.size }, color = SunYellow, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Text("Frage ${index + 1} von ${qs.size} · $score Punkte", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(14.dp))
                Text(q.question, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))

                q.answers.forEachIndexed { i, answer ->
                    val c = chosen
                    val bg = when {
                        c == null -> NightSurface
                        i == q.correct -> RIGHT
                        i == c -> WRONG
                        else -> NightSurface
                    }
                    Text(
                        "${"ABCD".getOrElse(i) { '?' }}   $answer",
                        Modifier
                            .padding(vertical = 5.dp)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(bg)
                            .border(1.dp, NightSurfaceHigh, RoundedCornerShape(12.dp))
                            .tvFocus(RoundedCornerShape(12.dp))
                            .clickable(enabled = c == null) {
                                chosen = i
                                if (i == q.correct) score++
                            }
                            .padding(14.dp),
                        color = Color.White
                    )
                }

                chosen?.let { c ->
                    Spacer(Modifier.height(10.dp))
                    Text(
                        if (c == q.correct) "✓ Richtig!" else "✗ Leider falsch",
                        color = if (c == q.correct) Color(0xFF81C784) else Color(0xFFFF8A80),
                        fontWeight = FontWeight.Bold
                    )
                    if (q.explanation.isNotBlank()) Text(q.explanation, style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = {
                        if (index + 1 >= qs.size) {
                            com.example.sunflix.data.Stats.inc(context, com.example.sunflix.data.Stats.QUIZ_DONE)
                            if (score == qs.size) com.example.sunflix.data.Stats.inc(context, com.example.sunflix.data.Stats.QUIZ_PERFECT)
                        }
                        index++; chosen = null
                    }) {
                        Text(if (index + 1 < qs.size) "Nächste Frage →" else "Ergebnis anzeigen")
                    }
                }
            }
        }
        error?.let {
            Spacer(Modifier.height(12.dp))
            Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
        }
    }
}
