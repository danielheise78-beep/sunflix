package android.widget

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Kurze Hinweise unten im Fenster (statt Android-Toast). */
class Toast private constructor(private val text: CharSequence, private val long: Boolean) {
    companion object {
        const val LENGTH_SHORT = 0
        const val LENGTH_LONG = 1
        @JvmStatic fun makeText(context: Context?, text: CharSequence, duration: Int) = Toast(text, duration == LENGTH_LONG)
    }
    fun show() { ToastHost.show(text.toString(), long) }
}

object ToastHost {
    var message by mutableStateOf<String?>(null)
    var serial by mutableStateOf(0)
    var long = false
    fun show(text: String, long: Boolean = false) { this.long = long; message = text; serial++ }
}
