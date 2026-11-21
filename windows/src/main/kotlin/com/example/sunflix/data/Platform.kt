package com.example.sunflix.data

/** Windows-Version. */
object Platform {
    const val isDesktop = true
    const val name = "Windows"
    fun isMetered(context: android.content.Context): Boolean = false

    fun exitApp(context: android.content.Context) {}
    const val backExits = false

    /** Titelmusik: unter Windows (noch) nicht. */
    fun playTheme(context: android.content.Context, url: String?) {}
}
