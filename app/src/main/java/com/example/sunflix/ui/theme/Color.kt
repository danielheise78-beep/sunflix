package com.example.sunflix.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color

/*
 * Die App-Farben kommen aus dem aktiven Skin (Standard, Weihnachten …).
 * Die Namen bleiben gleich, damit alle Bildschirme automatisch mitwechseln.
 */

/** Hervorhebung (Text, Ladekreise, aktive Elemente) */
val SunYellow: Color
    @Composable @ReadOnlyComposable get() = LocalSkin.current.highlight

/** Zweite Akzentfarbe (Logo-Symbol) */
val SunOrange: Color
    @Composable @ReadOnlyComposable get() = LocalSkin.current.secondary

/** Hintergrund */
val Night: Color
    @Composable @ReadOnlyComposable get() = LocalSkin.current.background

/** Karten, Leisten */
val NightSurface: Color
    @Composable @ReadOnlyComposable get() = LocalSkin.current.surface

/** Hervorgehobene Flächen */
val NightSurfaceHigh: Color
    @Composable @ReadOnlyComposable get() = LocalSkin.current.surfaceHigh

val TextMuted: Color
    @Composable @ReadOnlyComposable get() = LocalSkin.current.muted
