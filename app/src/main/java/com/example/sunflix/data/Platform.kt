package com.example.sunflix.data

/** Android-Version (der Windows-Client ersetzt diese Datei durch seine eigene). */
object Platform {
    const val isDesktop = false
    const val name = "Android"

    /** Mobilfunk oder getaktete Verbindung? */
    fun isMetered(context: android.content.Context): Boolean = runCatching {
        context.getSystemService(android.net.ConnectivityManager::class.java)?.isActiveNetworkMetered == true
    }.getOrDefault(false)

    /** App beenden (Android: Activity schließen). */
    fun exitApp(context: android.content.Context) { (context as? android.app.Activity)?.finish() }

    /** Soll „5× Zurück“ die App beenden? (Windows: nein, dort schließt man das Fenster) */
    const val backExits = true
}
