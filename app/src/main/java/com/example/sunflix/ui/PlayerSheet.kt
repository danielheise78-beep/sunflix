package com.example.sunflix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.sunflix.data.AiClient
import com.example.sunflix.data.EmbyClient
import com.example.sunflix.data.KidsAnswers
import com.example.sunflix.data.Platform
import com.example.sunflix.data.SessionStore
import com.example.sunflix.data.Settings
import com.example.sunflix.data.SleepTimer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Große Einblendungen über dem pausierten Film: 🙋 Kinderfragen und 🌍 Schauplätze. Die Auswahl per Fernbedienung wird
 * wie bei [PlayerMenu] hier verwaltet, damit sie in jedem Player gleich funktioniert.
 */
object PlayerSheet {
    enum class Kind { Ask, Places }

    var open by mutableStateOf<Kind?>(null)
        private set
    var index by mutableIntStateOf(0)
        internal set
    /** Karte: Umgebung des gewählten Ortes statt aller Orte */
    var zoomed by mutableStateOf(false)
        internal set
    /** Textfeld hat den Fokus – Tasten gehören der Eingabe */
    var typing by mutableStateOf(false)
        internal set
    internal var rows: List<() -> Unit> = emptyList()

    fun show(kind: Kind) { index = 0; zoomed = false; typing = false; rows = emptyList(); open = kind }
    fun hide() { open = null; typing = false; rows = emptyList() }

    /** Zurück: erst die Vergrößerung, dann die Einblendung schließen */
    fun back() { if (open == Kind.Places && zoomed) zoomed = false else hide() }

    fun key(key: OsdKey) {
        val n = rows.size
        when (key) {
            OsdKey.Ok -> rows.getOrNull(index)?.invoke()
            OsdKey.Up, OsdKey.Left -> if (n > 0) index = (index - 1).mod(n)
            OsdKey.Down, OsdKey.Right -> if (n > 0) index = (index + 1).mod(n)
        }
    }
}

/** Zeigt die Einblendung, hält den Film solange an und spielt danach weiter (wenn er vorher lief). */
@Composable
internal fun PlayerSheetHost(itemId: String, position: () -> Long, playing: () -> Boolean, onPause: () -> Unit, onContinue: () -> Unit) {
    val context = LocalContext.current
    val client = remember { SessionStore(context).client() } ?: return
    val kind = PlayerSheet.open
    val pause by rememberUpdatedState(onPause)
    val resume by rememberUpdatedState(onContinue)
    var at by remember { mutableLongStateOf(0L) }
    var wasPlaying by remember { mutableStateOf(false) }
    LaunchedEffect(kind) {
        if (kind != null) { at = position(); wasPlaying = playing(); if (wasPlaying) pause() }
        else if (wasPlaying) { wasPlaying = false; if (!SleepTimer.prompt) resume() }
    }
    LaunchedEffect(SleepTimer.prompt) { if (SleepTimer.prompt) PlayerSheet.hide() }
    DisposableEffect(Unit) { onDispose { PlayerSheet.hide(); Platform.stopSpeaking() } }
    if (kind == null) return

    BoxWithConstraints(Modifier.padding(12.dp).imePadding(), Alignment.Center) {
        val shape = RoundedCornerShape(22.dp)
        val box = Modifier.clip(shape).background(Color(0xF2101319)).pointerInput(Unit) { detectTapGestures { } }.padding(18.dp)
        when (kind) {
            PlayerSheet.Kind.Ask -> Column(box.widthIn(max = 640.dp).heightIn(max = maxHeight * 0.94f)) { AskContent(client, itemId, at.coerceAtLeast(0)) }
            PlayerSheet.Kind.Places -> Column(box.width(minOf(maxWidth, 1000.dp)).height(minOf(maxHeight * 0.94f, 600.dp))) {
                SheetTitle("Schauplätze")
                Spacer(Modifier.height(12.dp))
                fun toggle(i: Int) { PlayerSheet.zoomed = !(PlayerSheet.zoomed && PlayerSheet.index == i); PlayerSheet.index = i }
                FilmMapContent(client, itemId, PlayerSheet.index, PlayerSheet.zoomed, onSelect = { PlayerSheet.index = it }, onOpen = ::toggle,
                    onLoaded = { n -> PlayerSheet.rows = List(n) { i -> { toggle(i) } } }, modifier = Modifier.fillMaxWidth().weight(1f), focusable = false)
            }
        }
    }
}

@Composable
private fun SheetTitle(text: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    Text(text, Modifier.weight(1f), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
    Text(if (isTvDevice()) "Zurück = schließen" else "✕", Modifier.clip(CircleShape).clickable { PlayerSheet.hide() }.padding(8.dp),
        color = Color.White.copy(alpha = if (isTvDevice()) 0.5f else 0.9f), fontSize = if (isTvDevice()) 13.sp else 18.sp)
}

private class SheetAction(val label: String, val glyph: Glyph? = null, val main: Boolean = false, val onClick: () -> Unit)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AskContent(client: EmbyClient, itemId: String, positionMs: Long) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var history by remember { mutableStateOf(emptyList<KidsAnswers.Turn>()) }
    var question by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var typed by remember { mutableStateOf("") }
    val busy = question != null && error == null && history.lastOrNull()?.question != question
    val answer = history.lastOrNull()?.takeIf { it.question == question }?.answer

    fun ask(text: String) {
        val q = text.trim()
        if (q.isEmpty()) return
        job?.cancel()
        Platform.stopSpeaking()
        // Dieselbe Frage noch einmal: neu beantworten statt die alte Antwort zu zeigen
        history = history.filter { it.question != q }
        question = q; error = null; typed = ""; PlayerSheet.index = 0
        job = scope.launch {
            try {
                val a = KidsAnswers(client, AiClient.from(Settings(context))).ask(itemId, positionMs, q, history)
                history = history + KidsAnswers.Turn(q, a)
                Platform.speak(context, a)
            } catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.message ?: "Das hat nicht geklappt" }
        }
    }
    val voice = rememberVoiceInput("Was möchtest du wissen?") { ask(it) }
    val actions = buildList {
        // Windows hat keine Spracherkennung in der App – dort wird getippt
        if (!Platform.isDesktop) add(SheetAction(if (VoiceState.listening) "Ich höre zu …" else if (question == null) "Frage sprechen" else "Noch eine Frage", Glyph.Mic, main = true) {
            Platform.stopSpeaking(); voice()
        })
        if (answer != null) {
            add(SheetAction("Nochmal vorlesen", Glyph.Audio) { Platform.speak(context, answer) })
            add(SheetAction("Weiterschauen", Glyph.PlaySmall) { PlayerSheet.hide() })
        }
        KidsAnswers.SUGGESTIONS.filter { it != question }.forEach { s -> add(SheetAction(s) { ask(s) }) }
    }
    SideEffect {
        PlayerSheet.rows = actions.map { it.onClick }
        if (PlayerSheet.index > actions.lastIndex) PlayerSheet.index = 0
    }
    DisposableEffect(Unit) { onDispose { Platform.stopSpeaking() } }

    SheetTitle("Was möchtest du wissen?")
    Column(Modifier.verticalScroll(rememberScrollState())) {
        val heard = VoiceState.partial.takeIf { VoiceState.listening }
        if (heard != null) Text(heard.ifBlank { "Sprich jetzt" }, Modifier.padding(top = 10.dp), color = Color.White.copy(alpha = 0.7f), fontSize = 18.sp)
        else question?.let { Text("„$it“", Modifier.padding(top = 10.dp), color = Color.White.copy(alpha = 0.7f), fontSize = 16.sp) }
        if (busy) Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(22.dp), color = Color(0xFFFFC83D), strokeWidth = 2.dp)
            Spacer(Modifier.width(12.dp)); Text("Ich überlege …", color = Color.White, fontSize = 18.sp)
        }
        answer?.let { Text(it, Modifier.padding(top = 10.dp), color = Color.White, fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.Medium) }
        error?.let { Text(it, Modifier.padding(top = 10.dp), color = Color(0xFFFF9A8A), fontSize = 16.sp) }

        FlowRow(Modifier.fillMaxWidth().padding(top = 16.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
            actions.forEachIndexed { i, a -> ActionChip(a, selected = isTvDevice() && PlayerSheet.index == i) }
        }
        // Tippen: am Fernseher gibt es dafür das Mikrofon und die fertigen Fragen
        if (!isTvDevice()) OutlinedTextField(
            typed, { typed = it },
            Modifier.fillMaxWidth().padding(top = 12.dp).onFocusChanged { PlayerSheet.typing = it.isFocused },
            placeholder = { Text(if (Platform.isDesktop) "Frage eintippen (oder Windows-Taste + H zum Sprechen)" else "Frage eintippen") },
            singleLine = true, shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { ask(typed) }),
            trailingIcon = { if (typed.isNotBlank()) Text("Fragen", Modifier.clip(CircleShape).clickable { ask(typed) }.padding(10.dp), color = Color(0xFFFFC83D), fontWeight = FontWeight.Bold) },
        )
    }
}

@Composable
private fun ActionChip(a: SheetAction, selected: Boolean) {
    val fg = if (selected || a.main) Color.Black else Color.White
    val view = remember { BringIntoViewRequester() }
    LaunchedEffect(selected) { if (selected) view.bringIntoView() }
    Row(
        Modifier.bringIntoViewRequester(view).clip(CircleShape)
            .background(if (selected) Color.White else if (a.main) Color(0xFFFFC83D) else Color.White.copy(alpha = 0.13f))
            .clickable(onClick = a.onClick).padding(horizontal = 18.dp, vertical = if (a.main) 13.dp else 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        a.glyph?.let { GlyphIcon(it, fg, 20.dp); Spacer(Modifier.width(9.dp)) }
        Text(a.label, color = fg, fontSize = 16.sp, fontWeight = if (a.main) FontWeight.Bold else FontWeight.SemiBold)
    }
}
