package com.example.sunflix.data

/** Android-Version (der Windows-Client ersetzt diese Datei durch seine eigene). */
object Platform {
    const val isDesktop = false
    const val name = "Android"

    /** Mobilfunk oder getaktete Verbindung? */
    fun isMetered(context: android.content.Context): Boolean = runCatching {
        context.getSystemService(android.net.ConnectivityManager::class.java)?.isActiveNetworkMetered == true
    }.getOrDefault(false)
}
