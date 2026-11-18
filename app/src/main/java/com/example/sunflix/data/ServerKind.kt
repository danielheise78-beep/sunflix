package com.example.sunflix.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Merkt sich pro Server, ob es Emby oder Jellyfin ist.
 * Jellyfin: kein /emby-Präfix, Anmeldung über den „Authorization“-Header und „ApiKey“ in Links.
 */
object ServerKind {
    private var prefs: SharedPreferences? = null
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences("sunflix_serverkind", Context.MODE_PRIVATE)
        prefs?.all?.forEach { (k, v) -> if (v is Boolean) cache[k] = v }
    }

    fun isJellyfin(base: String): Boolean? = cache[base]

    /** Fragt den Server einmalig (ohne Anmeldung) nach seinem Produktnamen. Blockierend – nur im Hintergrund aufrufen. */
    fun detect(base: String, probe: String = base): Boolean {
        cache[base]?.let { return it }
        val jellyfin = listOf("$probe/System/Info/Public", "$probe/emby/System/Info/Public").firstNotNullOfOrNull { url ->
            runCatching {
                val c = URL(url).openConnection() as HttpURLConnection
                c.connectTimeout = 8_000; c.readTimeout = 8_000
                try {
                    if (c.responseCode !in 200..299) null
                    else {
                        val o = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                        o.optString("ProductName").contains("Jellyfin", true)
                    }
                } finally { c.disconnect() }
            }.getOrNull()
        } ?: return false // nicht erreichbar: nichts merken, später erneut prüfen
        cache[base] = jellyfin
        prefs?.edit()?.putBoolean(base, jellyfin)?.apply()
        return jellyfin
    }

    fun label(base: String) = if (isJellyfin(base) == true) "Jellyfin" else "Emby"
}
