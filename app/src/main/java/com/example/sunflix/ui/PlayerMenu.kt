package com.example.sunflix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sunflix.data.SleepTimer
import com.example.sunflix.ui.theme.SunYellow
import kotlinx.coroutines.delay

/**
 * Schnellmenü im Player (🌙 Nachtmodus, 😴 Einschlaf-Timer). Die Auswahl wird hier verwaltet statt über den
 * Compose-Fokus – so funktioniert sie mit jeder Fernbedienung, egal welche Ansicht gerade den Fokus hat.
 */
object PlayerMenu {
    var open by mutableStateOf(false)
        private set
    var index by mutableIntStateOf(0)
        private set
    internal var onNight: (() -> Unit)? = null
    internal var onContinue: (() -> Unit)? = null
    internal var onExit: (() -> Unit)? = null

    /** Zeile 0 = Nachtmodus, 1 = Timer aus, dann die Minuten, zuletzt „Am Ende dieses Titels“ */
    internal val rowCount = SleepTimer.MINUTES.size + 3

    fun show() { index = 0; open = true }
    fun hide() { open = false }
    fun toggle() { if (open) hide() else show() }
    fun move(delta: Int) { index = (index + delta).mod(rowCount) }

    fun select(row: Int = index) {
        open = false
        when (row) {
            0 -> onNight?.invoke()
            1 -> SleepTimer.cancel()
            rowCount - 1 -> SleepTimer.stopAtEnd()
            else -> SleepTimer.start(SleepTimer.MINUTES[row - 2])
        }
    }

    /** „Schaust du noch?“ beantworten */
    fun keepWatching() { SleepTimer.start(30); onContinue?.invoke() }
    fun stopWatching() { SleepTimer.cancel(); onExit?.invoke() }
}

/** Zeigt Menü und „Schaust du noch?“ und lässt den Einschlaf-Timer laufen. */
@Composable
fun PlayerMenuHost(
    nightOn: () -> Boolean,
    onToggleNight: () -> Unit,
    onPause: () -> Unit,
    onContinue: () -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
    /** Laufender Titel – nur damit gibt es Kinderfragen und Schauplätze */
    itemId: String? = null,
    position: () -> Long = { 0L },
    playing: () -> Boolean = { false },
) {
    val night by rememberUpdatedState(onToggleNight)
    val pause by rememberUpdatedState(onPause)
    val resume by rememberUpdatedState(onContinue)
    val exit by rememberUpdatedState(onExit)
    DisposableEffect(Unit) {
        val n: () -> Unit = { night() }
        val c: () -> Unit = { resume() }
        val e: () -> Unit = { exit() }
        PlayerMenu.hide()
        PlayerMenu.onNight = n; PlayerMenu.onContinue = c; PlayerMenu.onExit = e
        onDispose {
            if (PlayerMenu.onNight === n) PlayerMenu.onNight = null
            if (PlayerMenu.onContinue === c) PlayerMenu.onContinue = null
            if (PlayerMenu.onExit === e) PlayerMenu.onExit = null
        }
    }
    LaunchedEffect(Unit) { while (true) { if (SleepTimer.expired()) { PlayerMenu.hide(); pause() }; delay(1_000) } }
    // Keine Antwort: nach 5 Minuten Player schließen, damit der Fernseher schlafen gehen kann
    LaunchedEffect(SleepTimer.prompt) { if (SleepTimer.prompt) { delay(5 * 60_000L); PlayerMenu.stopWatching() } }

    Box(modifier, contentAlignment = Alignment.Center) {
        if (SleepTimer.prompt) Column(
            Modifier.background(Color(0xEE000000), RoundedCornerShape(16.dp)).padding(horizontal = 28.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("😴 Schaust du noch?", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { PlayerMenu.keepWatching() }) { Text("▶ Ja, noch 30 Min. (OK)") }
                TextButton(onClick = { PlayerMenu.stopWatching() }) { Text("Beenden (Zurück)", color = Color.White) }
            }
        }
        else if (PlayerMenu.open) Column(
            Modifier.width(330.dp).background(Color(0xEE000000), RoundedCornerShape(16.dp)).padding(12.dp)
        ) {
            MenuRow(0, "🌙 Nachtmodus: " + if (nightOn()) "an" else "aus")
            val left = SleepTimer.minutesLeft()
            Text(
                "😴 Einschlaf-Timer" + if (left != null) " · noch $left Min." else "",
                Modifier.padding(start = 10.dp, top = 8.dp, bottom = 4.dp), color = SunYellow, fontSize = 13.sp
            )
            MenuRow(1, (if (!SleepTimer.active) "✓ " else "") + "Aus")
            SleepTimer.MINUTES.forEachIndexed { i, m -> MenuRow(i + 2, "$m Minuten") }
            MenuRow(PlayerMenu.rowCount - 1, (if (SleepTimer.atEnd) "✓ " else "") + "Am Ende dieses Titels")
        }
        if (itemId != null) PlayerSheetHost(itemId, position, playing, onPause, onContinue)
    }
}

@Composable
private fun MenuRow(row: Int, label: String) {
    val selected = PlayerMenu.index == row
    Text(
        label,
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
            .background(if (selected) SunYellow else Color.Transparent)
            .clickable { PlayerMenu.select(row) }
            .padding(horizontal = 10.dp, vertical = 7.dp),
        color = if (selected) Color.Black else Color.White, fontSize = 15.sp
    )
}
