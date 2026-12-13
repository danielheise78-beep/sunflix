package com.example.sunflix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import androidx.core.content.edit
import com.example.sunflix.data.AdminState
import com.example.sunflix.data.AiClient
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.EmbyItem
import com.example.sunflix.data.League
import com.example.sunflix.data.Settings
import com.example.sunflix.ui.theme.Night
import com.example.sunflix.ui.theme.SunYellow
import kotlinx.coroutines.launch
import org.json.JSONArray

/** 🎯 Film-Bingo: 5×5-Karte mit KI-Ereignissen. Jeder Benutzer bekommt eine andere Anordnung. */
@Composable
fun BingoScreen(client: EmbyClient, itemId: String, onBack: () -> Unit) {
    val itemState by rememberLoad(itemId) { client.item(itemId) }
    Column(Modifier.fillMaxSize()) {
        TopBar(title = "🎯 Film-Bingo", onBack = onBack)
        LoadView(itemState) { item -> BingoContent(item) }
    }
}

private val LINES: List<List<Int>> = buildList {
    for (r in 0 until 5) add((0 until 5).map { r * 5 + it })
    for (c in 0 until 5) add((0 until 5).map { it * 5 + c })
    add(listOf(0, 6, 12, 18, 24)); add(listOf(4, 8, 12, 16, 20))
}

@Composable
private fun BingoContent(item: EmbyItem) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("sunflix_bingo", android.content.Context.MODE_PRIVATE) }
    var fields by remember {
        mutableStateOf(runCatching {
            prefs.getString("f:${item.id}", null)?.let { j ->
                JSONArray(j).let { a -> (0 until a.length()).map { a.getString(it) } }
            }
        }.getOrNull())
    }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var bingoPoints by remember { mutableStateOf<Int?>(null) }

    fun create() {
        busy = true; error = null
        scope.launch {
            runCatching {
                val info = listOfNotNull(
                    item.year?.let { "Jahr: $it" },
                    item.genres.takeIf { it.isNotEmpty() }?.let { "Genres: ${it.joinToString()}" },
                    item.seriesName?.let { "Serie: $it" },
                    item.overview?.let { "Inhalt: $it" },
                ).joinToString("\n")
                AiClient.from(Settings(context)).bingo(item.name, info)
            }.onSuccess { list ->
                fields = list
                prefs.edit { putString("f:${item.id}", JSONArray(list).toString()); remove("m:${item.id}") }
            }.onFailure { error = it.message }
            busy = false
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(item.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        val list = fields
        if (list == null) {
            Spacer(Modifier.height(16.dp))
            Text(
                "Die KI denkt sich Ereignisse aus, die im Film passieren könnten. Wer zuerst eine Reihe, Spalte oder Diagonale voll hat, " +
                    "ruft BINGO! Jeder in der Familie öffnet Bingo auf seinem Gerät – jeder bekommt eine andere Karte.",
                style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(max = 520.dp)
            )
            Spacer(Modifier.height(16.dp))
            PillButton(if (busy) "Erstelle Karte …" else "🎯 Bingo-Karte erstellen", { if (!busy) create() }, primary = true)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 10.dp)) }
            return@Column
        }

        // Jeder Benutzer: eigene Anordnung (gleiche Ereignisse, anders gemischt)
        val card = remember(list) {
            val seed = (AdminState.userId ?: "") + item.id
            val picked = list.shuffled(kotlin.random.Random(seed.hashCode())).take(24).toMutableList()
            while (picked.size < 24) picked.add("★ Bonus")
            picked.add(12, "☀ FREI")
            picked
        }
        val marked = remember(list) {
            mutableStateListOf<Int>().apply {
                add(12)
                prefs.getString("m:${item.id}", null)?.split(",")?.mapNotNull { it.toIntOrNull() }?.let { addAll(it - 12) }
            }
        }
        val won = LINES.any { line -> line.all { it in marked } }
        LaunchedEffect(won) {
            if (won && bingoPoints == null) bingoPoints = League.report("bingo", "bingo:${item.id}")
        }

        Spacer(Modifier.height(12.dp))
        if (won) {
            Text("🎉 BINGO! 🎉", fontSize = 34.sp, fontWeight = FontWeight.Black, color = SunYellow)
            bingoPoints?.takeIf { it > 0 }?.let { Text("🏆 +$it Liga-Punkte", color = SunYellow, fontWeight = FontWeight.Bold) }
            Spacer(Modifier.height(8.dp))
        }
        val winning = LINES.filter { line -> line.all { it in marked } }.flatten().toSet()
        Column(Modifier.widthIn(max = 620.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (r in 0 until 5) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (c in 0 until 5) {
                    val i = r * 5 + c
                    val on = i in marked
                    val shape = RoundedCornerShape(8.dp)
                    Box(
                        Modifier.weight(1f).aspectRatio(1f).clip(shape)
                            .background(
                                when {
                                    i in winning -> SunYellow
                                    on -> SunYellow.copy(alpha = 0.55f)
                                    else -> MaterialTheme.colorScheme.surfaceVariant
                                }
                            )
                            .tvFocus(shape)
                            .clickable(enabled = i != 12) {
                                if (on) marked.remove(i) else marked.add(i)
                                prefs.edit { putString("m:${item.id}", marked.joinToString(",")) }
                            }
                            .padding(4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            card[i], textAlign = TextAlign.Center, fontSize = 11.sp, lineHeight = 13.sp,
                            fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                            color = if (on) Night else Color.White, maxLines = 4
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("↺ Leeren", {
                marked.clear(); marked.add(12); bingoPoints = null
                prefs.edit { remove("m:${item.id}") }
            })
            PillButton(if (busy) "…" else "🎲 Neue Karte", { if (!busy) create() })
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
        if (!League.available) Text(
            "Tipp: Mit dem Sunflix-Server zählt ein Bingo 20 Punkte in der Familien-Liga.",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 10.dp)
        )
    }
}
