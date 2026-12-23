package com.example.sunflix.data

/**
 * 🌙 Nachtmodus der VLC-Engine: Bässe (Explosionen) runter, Sprachbereich rauf.
 * Der Kompressor von VLC lässt sich über libVLC 3 nicht einschalten, der Equalizer schon.
 */
object NightEq {
    /** 12 = unverändert; etwas Reserve, damit die angehobene Sprache nicht übersteuert */
    const val PREAMP = 7f
    /** VLC-Bänder: 60, 170, 310, 600, 1k, 3k, 6k, 12k, 14k, 16k Hz (dB) */
    val AMPS = floatArrayOf(-14f, -9f, -3f, 2f, 4f, 5f, 2f, 0f, -1f, -2f)
}
