package android.net

import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder

/** Schlanker Ersatz für android.net.Uri. */
class Uri private constructor(private val s: String) {
    companion object {
        @JvmStatic fun parse(s: String) = Uri(s)
        @JvmStatic fun fromFile(f: File) = Uri(f.toURI().toString())
        @JvmStatic fun encode(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    }
    fun getQueryParameter(key: String): String? =
        s.substringAfter('?', "").split('&').map { it.split('=', limit = 2) }
            .firstOrNull { it[0].equals(key, ignoreCase = true) }?.getOrNull(1)?.let { URLDecoder.decode(it, "UTF-8") }
    val path: String? get() = runCatching { java.net.URI(s).path }.getOrNull()
    val scheme: String? get() = s.substringBefore(':', "").ifEmpty { null }
    override fun toString() = s
}
