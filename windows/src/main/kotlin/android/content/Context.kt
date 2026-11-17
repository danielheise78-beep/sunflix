package android.content

import android.content.res.Resources
import java.io.File

/**
 * Windows-Ersatz für Androids Context: liefert Einstellungen (als JSON-Dateien),
 * Ordner und das Öffnen von Links. So läuft der gemeinsame Sunflix-Code auch unter Windows.
 */
open class Context {
    companion object {
        const val MODE_PRIVATE = 0
        val home: File = File(System.getProperty("user.home"), ".sunflix").apply { mkdirs() }
    }

    open val applicationContext: Context get() = this
    open val packageName: String get() = "com.example.sunflix"
    open val filesDir: File get() = File(home, "files").apply { mkdirs() }
    open val cacheDir: File get() = File(home, "cache").apply { mkdirs() }
    open val resources: Resources get() = Resources.instance

    open fun getSharedPreferences(name: String, mode: Int): SharedPreferences = FilePreferences.get(name)

    /** Öffnet Links (z. B. YouTube) im Standard-Browser. */
    open fun startActivity(intent: Intent) {
        val uri = intent.data?.toString() ?: return
        runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(uri)) }
    }

    open fun getString(id: Int): String = ""
}

/** Die eine App-Instanz unter Windows. */
object AppContext : Context()

class ActivityNotFoundException(msg: String? = null) : RuntimeException(msg)

class Intent(val action: String? = null, val data: android.net.Uri? = null) {
    companion object {
        const val ACTION_VIEW = "android.intent.action.VIEW"
        const val FLAG_ACTIVITY_NEW_TASK = 0x10000000
        const val FLAG_GRANT_READ_URI_PERMISSION = 1
    }
    fun addFlags(flags: Int): Intent = this
    fun putExtra(key: String, value: String?): Intent = this
}
