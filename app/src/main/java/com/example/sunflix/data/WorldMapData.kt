package com.example.sunflix.data

import java.io.DataInputStream
import kotlin.math.PI
import kotlin.math.ln
import kotlin.math.tan

/** Ein Land: Umrisse als x/y-Paare in Kartenkoordinaten (x = Längengrad, y = Mercator, nach unten positiv). */
class CountryShape(val rings: List<FloatArray>) {
    val left = rings.minOf { r -> (r.indices step 2).minOf { r[it] } }
    val right = rings.maxOf { r -> (r.indices step 2).maxOf { r[it] } }
    val top = rings.minOf { r -> (1 until r.size step 2).minOf { r[it] } }
    val bottom = rings.maxOf { r -> (1 until r.size step 2).maxOf { r[it] } }
}

/** Kartenausschnitt: Mitte und Breite in Kartenkoordinaten. */
data class MapView(val x: Float, val y: Float, val width: Float)

/**
 * Weltkarte ohne Internet: Ländergrenzen von Natural Earth (gemeinfrei, 1:50 Mio.), vereinfacht und kompakt
 * in `resources/worldmap.bin`. Aufbau: „SFM1“, Linien (Punkte als 1/180 Grad), Länder mit Verweisen auf die Linien.
 */
object WorldMapData {
    const val TOP = -165f
    const val BOTTOM = 72f

    /** Breitengrad → y (Mercator, in Grad, nach unten positiv) */
    fun y(lat: Double): Float = (-ln(tan(PI / 4 + lat.coerceIn(-60.0, 84.0) * PI / 360)) * 180 / PI).toFloat()

    val countries: List<CountryShape> by lazy {
        runCatching { WorldMapData::class.java.getResourceAsStream("/worldmap.bin")!!.buffered().use { parse(DataInputStream(it)) } }
            .getOrDefault(emptyList())
    }

    private fun parse(d: DataInputStream): List<CountryShape> {
        require(d.readInt() == 0x53464D31) { "Kartendaten unlesbar" }
        val lines = List(d.readUnsignedShort()) {
            FloatArray(d.readUnsignedShort() * 2).also { p ->
                for (i in p.indices step 2) { p[i] = d.readShort() / 180f; p[i + 1] = y(d.readShort() / 180.0) }
            }
        }
        return List(d.readUnsignedShort()) {
            CountryShape(List(d.readUnsignedShort()) {
                val points = ArrayList<Float>()
                repeat(d.readUnsignedShort()) {
                    val n = d.readShort().toInt()
                    val line = lines[if (n >= 0) n else n.inv()]
                    val count = line.size / 2
                    // Der erste Punkt ist gleich dem letzten der vorigen Linie
                    for (k in (if (points.isEmpty()) 0 else 1) until count) {
                        val i = if (n >= 0) k else count - 1 - k
                        points += line[i * 2]; points += line[i * 2 + 1]
                    }
                }
                points.toFloatArray()
            })
        }
    }

    /** Ausschnitt, der alle Orte zeigt. [aspect] = Breite / Höhe der Anzeige. */
    fun fit(places: List<Pair<Double, Double>>, aspect: Float, minWidth: Float = 24f): MapView {
        if (places.isEmpty()) return clamp(MapView(10f, -20f, minOf(360f, (BOTTOM - TOP) * aspect)), aspect)
        val xs = places.map { it.second.toFloat() }
        val ys = places.map { y(it.first) }
        val width = maxOf((xs.max() - xs.min()) * 1.45f, (ys.max() - ys.min()) * 1.7f * aspect, minWidth).coerceAtMost(360f)
        return clamp(MapView((xs.min() + xs.max()) / 2, (ys.min() + ys.max()) / 2, width), aspect)
    }

    /** Nicht über den Kartenrand hinaus. */
    private fun clamp(v: MapView, aspect: Float): MapView {
        val w = v.width / 2
        val h = w / aspect
        return v.copy(
            x = if (w >= 180f) 0f else v.x.coerceIn(-180f + w, 180f - w),
            y = if (h * 2 >= BOTTOM - TOP) (TOP + BOTTOM) / 2 else v.y.coerceIn(TOP + h, BOTTOM - h),
        )
    }
}
