package com.example.sunflix.data

/** Windows-Version. */
object Platform {
    const val isDesktop = true
    const val name = "Windows"
    fun isMetered(context: android.content.Context): Boolean = false
}
