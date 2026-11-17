package sunflix

import java.io.File
import java.util.Properties
import java.util.UUID

/** Einstellungen unter %USERPROFILE%\.sunflix\sunflix.properties */
object Store {
    private val dir = File(System.getProperty("user.home"), ".sunflix").apply { mkdirs() }
    private val file = File(dir, "sunflix.properties")
    private val p = Properties().apply { if (file.exists()) file.inputStream().use { load(it) } }

    private fun save() = file.outputStream().use { p.store(it, "Sunflix") }
    private fun get(k: String) = p.getProperty(k)?.takeIf { it.isNotEmpty() }
    private fun set(k: String, v: String?) { if (v == null) p.remove(k) else p.setProperty(k, v); save() }

    val deviceId: String get() = get("deviceId") ?: UUID.randomUUID().toString().also { set("deviceId", it) }

    var server: String?
        get() = get("server")
        set(v) = set("server", v)
    var userId: String?
        get() = get("userId")
        set(v) = set("userId", v)
    var token: String?
        get() = get("token")
        set(v) = set("token", v)
    var userName: String?
        get() = get("userName")
        set(v) = set("userName", v)

    /** Eigener Pfad zu vlc.exe (leer = automatisch suchen) */
    var vlcPath: String?
        get() = get("vlcPath")
        set(v) = set("vlcPath", v)

    /** Pfad-Ersetzung: Server-Pfad → Windows-Pfad (z. B. /mnt/filme → \\NAS\filme). Dann spielt VLC direkt die Datei – mit DVD/Blu-ray-Menü. */
    var pathFrom: String?
        get() = get("pathFrom")
        set(v) = set("pathFrom", v)
    var pathTo: String?
        get() = get("pathTo")
        set(v) = set("pathTo", v)

    var fullscreen: Boolean
        get() = get("fullscreen") != "false"
        set(v) = set("fullscreen", v.toString())

    fun client(): Client? {
        val s = server ?: return null
        val u = userId ?: return null
        val t = token ?: return null
        return Client(s, deviceId, u, t)
    }

    fun logout() { userId = null; token = null }
}
