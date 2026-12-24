package com.example.sunflix.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Gedächtnis einer Seite im Rückwärts-Stapel. Beim Öffnen eines Titels verschwindet die Seite aus der Oberfläche;
 * beim Zurückgehen sind Inhalt, Scroll-Position und (Fernseher) das gewählte Cover sofort wieder da.
 */
class ScreenMemory {
    /** Zuletzt geladene Daten – beim Zurückkehren sofort sichtbar, im Hintergrund wird trotzdem frisch geladen */
    internal val loads = HashMap<List<Any?>, Load.Ok<*>>()

    /** Zuletzt angeklicktes Element (für den Fokus der Fernbedienung) */
    internal var clicked: String? = null

    /** Beim Zurückkehren: dieses Element bekommt den Fokus */
    internal var pending: String? = null

    /** Einmal pro Besuch der Seite aufrufen */
    fun enter(): ScreenMemory { pending = clicked; clicked = null; return this }
}

val LocalScreenMemory = compositionLocalOf<ScreenMemory?> { null }

/** Merkt sich ein anklickbares Element und gibt ihm auf dem Fernseher beim Zurückkehren den Fokus. */
class ReturnFocus internal constructor(private val memory: ScreenMemory?, private val id: String, internal val requester: FocusRequester) {
    val modifier: Modifier = Modifier.focusRequester(requester)
    fun mark() { memory?.clicked = id }
}

@Composable
fun rememberReturnFocus(area: String, id: String): ReturnFocus {
    val memory = LocalScreenMemory.current
    val key = "$area/$id"
    val anchor = remember(memory, key) { ReturnFocus(memory, key, FocusRequester()) }
    val returning = remember(anchor) { memory?.pending == key }
    if (returning && isTvDevice()) LaunchedEffect(anchor) {
        repeat(12) {
            delay(90)
            if (memory?.pending != key) return@LaunchedEffect
            if (runCatching { anchor.requester.requestFocus() }.getOrDefault(false)) {
                memory.pending = null
                return@LaunchedEffect
            }
        }
    }
    return anchor
}

/**
 * Wie [rememberScrollState], findet die alte Position aber auch dann wieder, wenn der Inhalt erst nach und nach
 * lädt (sonst würde sie auf die noch kurze Seite gekürzt). Scrollt man selbst, wird nichts mehr verschoben.
 */
@Composable
fun rememberReturnScrollState(): ScrollState {
    val state = rememberScrollState()
    val target = remember(state) { state.value }
    if (target > 0) LaunchedEffect(state) {
        val restore = launch {
            withTimeoutOrNull(5_000) { snapshotFlow { state.maxValue }.first { it in target until Int.MAX_VALUE } }
                ?.let { if (state.value < target) state.scrollTo(target) }
        }
        val byUser = launch { snapshotFlow { state.isScrollInProgress }.first { it }; restore.cancel() }
        restore.join()
        byUser.cancel()
    }
    return state
}
