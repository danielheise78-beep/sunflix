package androidx.activity.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember

/** Zurück-Taste unter Windows: Esc, Rücktaste der Maus oder Alt+←. */
object BackDispatcher {
    class Entry(var enabled: Boolean, var onBack: () -> Unit)
    private val stack = mutableListOf<Entry>()
    fun add(e: Entry) = synchronized(stack) { stack.add(e) }
    fun remove(e: Entry) = synchronized(stack) { stack.remove(e) }
    /** true, wenn jemand die Zurück-Aktion übernommen hat. */
    fun back(): Boolean {
        val e = synchronized(stack) { stack.lastOrNull { it.enabled } } ?: return false
        e.onBack()
        return true
    }
}

@Composable
fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    val entry = remember { BackDispatcher.Entry(enabled, onBack) }
    SideEffect { entry.enabled = enabled; entry.onBack = onBack }
    DisposableEffect(entry) {
        BackDispatcher.add(entry)
        onDispose { BackDispatcher.remove(entry) }
    }
}
