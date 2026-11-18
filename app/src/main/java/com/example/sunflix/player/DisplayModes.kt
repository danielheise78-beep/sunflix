package com.example.sunflix.player

import android.app.Activity
import android.os.Build
import kotlin.math.abs
import kotlin.math.round

/** Stellt den Bildschirm auf eine zum Film passende Bildwiederholrate (z. B. 24p statt 60 Hz → kein Ruckeln). */
object DisplayModes {
    fun match(activity: Activity, fps: Float) {
        if (fps < 10f || !com.example.sunflix.data.Settings(activity).matchFrameRate) return
        runCatching {
            @Suppress("DEPRECATION")
            val display = (if (Build.VERSION.SDK_INT >= 30) activity.display else activity.windowManager.defaultDisplay) ?: return
            val cur = display.mode
            fun score(rate: Float): Float {
                val ratio = rate / fps
                val r = round(ratio)
                return if (r < 1f) 99f else abs(ratio - r)
            }
            val best = display.supportedModes
                .filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
                .sortedWith(compareBy({ score(it.refreshRate) }, { it.refreshRate }))
                .firstOrNull() ?: return
            if (score(best.refreshRate) > 0.01f || best.modeId == cur.modeId || score(cur.refreshRate) <= 0.01f) return
            activity.window.attributes = activity.window.attributes.also { it.preferredDisplayModeId = best.modeId }
        }
    }

    fun refreshRate(activity: Activity): Float = runCatching {
        @Suppress("DEPRECATION")
        (if (Build.VERSION.SDK_INT >= 30) activity.display else activity.windowManager.defaultDisplay)?.mode?.refreshRate ?: 0f
    }.getOrDefault(0f)
}
