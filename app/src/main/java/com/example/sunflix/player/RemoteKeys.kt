package com.example.sunflix.player

import android.view.KeyEvent
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import com.example.sunflix.ui.OsdKey
import com.example.sunflix.ui.OsdState
import com.example.sunflix.ui.PlayerMenu
import com.example.sunflix.ui.PlayerOk
import com.example.sunflix.ui.PlayerSheet

/** Merkt sich, ob die Fernbedienung gerade im X-Ray-Panel unterwegs ist. */
internal class XRayFocus {
    var focused by mutableStateOf(false)
        private set
    private val requester = FocusRequester()

    fun enter() { runCatching { requester.requestFocus() } }

    @Composable
    fun Host(content: @Composable () -> Unit) {
        DisposableEffect(Unit) { onDispose { focused = false } }
        Box(Modifier.focusRequester(requester).onFocusChanged { focused = it.hasFocus }.focusGroup()) { content() }
    }
}

internal fun osdKey(code: Int): OsdKey? = when (code) {
    KeyEvent.KEYCODE_DPAD_LEFT -> OsdKey.Left
    KeyEvent.KEYCODE_DPAD_RIGHT -> OsdKey.Right
    KeyEvent.KEYCODE_DPAD_UP -> OsdKey.Up
    KeyEvent.KEYCODE_DPAD_DOWN -> OsdKey.Down
    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> OsdKey.Ok
    else -> null
}

/** Tasten für alles, was über der Steuerung liegt: Schnellmenü, „Schaust du noch?“, Kinderfragen, Schauplätze. */
internal class OverlayKeys {
    private var pressed = 0

    /** true = verarbeitet */
    fun handle(event: KeyEvent): Boolean {
        val prompt = com.example.sunflix.data.SleepTimer.prompt
        val code = event.keyCode
        // Loslassen einer hier verarbeiteten Taste nicht weitergeben
        if (event.action == KeyEvent.ACTION_UP && code == pressed) { pressed = 0; return true }
        if (event.action != KeyEvent.ACTION_DOWN || (!prompt && !PlayerMenu.open && PlayerSheet.open == null)) return false
        val key = osdKey(code)
        val back = code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE
        if (key == null && !back) return false
        val sheet = !prompt && !PlayerMenu.open
        if (sheet && !back && PlayerSheet.typing) return false     // Tasten gehören dem Textfeld
        pressed = code
        val first = event.repeatCount == 0
        when {
            prompt -> if (first && key == OsdKey.Ok) PlayerMenu.keepWatching() else if (first && back) PlayerMenu.stopWatching()
            sheet -> if (back) { if (first) PlayerSheet.back() } else if (first || key != OsdKey.Ok) PlayerSheet.key(key!!)
            key == OsdKey.Up -> PlayerMenu.move(-1)
            key == OsdKey.Down -> PlayerMenu.move(1)
            first && key == OsdKey.Ok -> PlayerMenu.select()
            first && back -> PlayerMenu.hide()
        }
        return true
    }
}

/** Medientasten der Fernbedienung – gelten immer, egal was eingeblendet ist. */
private fun OsdState.mediaKey(code: Int, repeat: Int): Boolean {
    when (code) {
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_HEADSETHOOK -> if (repeat == 0) { player.togglePause(); show() }
        KeyEvent.KEYCODE_MEDIA_PLAY -> if (repeat == 0 && !player.playing) player.togglePause()
        KeyEvent.KEYCODE_MEDIA_PAUSE -> if (repeat == 0 && player.playing) { player.togglePause(); show() }
        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> scrub(true, repeat)
        KeyEvent.KEYCODE_MEDIA_REWIND -> scrub(false, repeat)
        KeyEvent.KEYCODE_MEDIA_NEXT -> if (repeat == 0) press(com.example.sunflix.ui.OsdButton.Next)
        KeyEvent.KEYCODE_MEDIA_PREVIOUS -> if (repeat == 0) press(com.example.sunflix.ui.OsdButton.Previous)
        else -> return false
    }
    return true
}

/**
 * Fernbedienung für beide Player. Ohne sichtbare Steuerung: ◀ ▶ spulen, OK = Pause bzw. eingeblendeter Knopf,
 * ▼ öffnet die Steuerung, ▲/Menü das Schnellmenü (Nachtmodus, Einschlaf-Timer). true = verarbeitet.
 */
internal fun OsdState.remoteKey(event: KeyEvent, xrayOpen: Boolean, xray: XRayFocus): Boolean {
    val down = event.action == KeyEvent.ACTION_DOWN
    if (down && mediaKey(event.keyCode, event.repeatCount)) return true
    if (xrayOpen && xray.focused) return false              // Tasten bedienen das X-Ray-Panel
    val key = osdKey(event.keyCode)
    if (key == null) {
        if (event.keyCode != KeyEvent.KEYCODE_MENU) return false
        if (down && event.repeatCount == 0) { hide(); PlayerMenu.show() }
        return true
    }
    if (!down) return true
    val first = event.repeatCount == 0
    if (visible) { key(key, event.repeatCount); return true }
    when (key) {
        OsdKey.Left -> scrub(false, event.repeatCount)
        OsdKey.Right -> if (xrayOpen) { if (first) xray.enter() } else scrub(true, event.repeatCount)
        OsdKey.Up -> if (first) PlayerMenu.show()
        OsdKey.Down -> if (first) show()
        OsdKey.Ok -> if (first) {
            val action = PlayerOk.action
            if (action != null) action()
            else { val wasPlaying = player.playing; player.togglePause(); if (wasPlaying) show() }
        }
    }
    return true
}
