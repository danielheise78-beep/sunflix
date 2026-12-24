package com.example.sunflix.player

import android.content.Context

/** Windows: Trailer im Browser – eine eingebaute Webansicht gibt es dort nicht. */
object TrailerPlayer {
    fun play(context: Context, videoId: String, title: String) = com.example.sunflix.data.YouTube.open(context, videoId)
}
