package com.example.sunflix.data

import android.content.Context

/** Windows: Gesichtserkennung folgt später – X-Ray nutzt hier die Dialog-Erkennung. */
object FaceId {
    @Volatile var grabber: (suspend () -> Any?)? = null
    data class Match(val person: Person, val score: Float)
    fun available(context: Context): Boolean = false
    suspend fun recognize(context: Context, client: EmbyClient, cast: List<Person>): List<Match> = emptyList()
}
