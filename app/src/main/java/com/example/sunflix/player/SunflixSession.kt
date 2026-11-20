package com.example.sunflix.player

import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState

/**
 * System-Mediensitzung: meldet „spielt / pausiert / gestoppt“ an Android – so sehen Google Home
 * (z. B. Kino-Modus: Licht dimmen bei Wiedergabe), Google Assistant („Hey Google, Pause“)
 * und Fernbedienungs-Medientasten, was Sunflix gerade tut.
 */
class SunflixSession(
    context: Context,
    title: String,
    private val onPlay: () -> Unit,
    private val onPause: () -> Unit,
    private val onSeek: (Long) -> Unit,
    private val onStop: () -> Unit,
) {
    private val session = MediaSession(context, "Sunflix").apply {
        setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, title).build())
        setCallback(object : MediaSession.Callback() {
            override fun onPlay() = this@SunflixSession.onPlay()
            override fun onPause() = this@SunflixSession.onPause()
            override fun onSeekTo(pos: Long) = this@SunflixSession.onSeek(pos)
            override fun onStop() = this@SunflixSession.onStop()
        })
        isActive = true
    }

    fun update(playing: Boolean, positionMs: Long, ended: Boolean = false) {
        val state = when {
            ended -> PlaybackState.STATE_STOPPED
            playing -> PlaybackState.STATE_PLAYING
            else -> PlaybackState.STATE_PAUSED
        }
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_STOP
                )
                .setState(state, positionMs, if (playing) 1f else 0f)
                .build()
        )
    }

    fun release() {
        runCatching {
            update(false, 0, ended = true)
            session.isActive = false
            session.release()
        }
    }
}
