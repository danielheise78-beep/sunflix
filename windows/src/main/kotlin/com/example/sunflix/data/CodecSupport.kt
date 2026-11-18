package com.example.sunflix.data

import android.content.Context

/** Windows: die eingebaute VLC-Engine spielt praktisch alles direkt ab. */
object CodecSupport {
    data class Verdict(val direct: Boolean, val reason: String?, val note: String? = null)
    fun check(context: Context, src: MediaSourceInfo?): Verdict = Verdict(true, null)
}
