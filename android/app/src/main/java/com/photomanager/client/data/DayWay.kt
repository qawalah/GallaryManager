package com.photomanager.client.data

import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.cos
import kotlin.math.atan
import kotlin.math.sinh
import kotlin.math.tan

/** Where the phone was at one moment of a day, [at] seconds after midnight. */
data class Spot(val at: Int, val lat: Double, val lon: Double)

/**
 * One day's way, to go through with the scrubber (`pm_phone.day_track`).
 *
 * The rules come from the owner's CrossedPaths (`mobile/src/geo.js`): the way
 * is in stretches, and what lies between two of them was not recorded.
 */
data class DayWay(val day: LocalDate, val parts: List<List<Spot>>, val photos: Int = 0) {
    val spots: List<Spot> = parts.flatten()
    val from get() = spots.firstOrNull()?.at ?: 0
    val to get() = spots.lastOrNull()?.at ?: 0

    fun at(t: Int): Spot? = position(spots, t)

    /** The way until [t]. */
    fun until(t: Int): List<List<Spot>> {
        val out = ArrayList<List<Spot>>()
        for (p in parts) {
            if (p.isEmpty() || p.first().at > t) break
            out += if (p.last().at <= t) p else p.filter { it.at <= t } + listOfNotNull(position(p, t))
        }
        return out
    }

    companion object {
        const val GAP = 1800

        /**
         * Never a place in the middle of a gap: with more than half an hour
         * between two positions, it is at the one nearer in time.
         */
        fun position(spots: List<Spot>, t: Int): Spot? {
            if (spots.isEmpty()) return null
            if (t <= spots.first().at) return spots.first().copy(at = t)
            if (t >= spots.last().at) return spots.last().copy(at = t)
            val next = spots.binarySearchBy(t) { it.at }.let { if (it >= 0) it else -it - 1 }
            val b = spots[next]; val a = spots[(next - 1).coerceAtLeast(0)]
            if (b.at == t || b.at == a.at) return b.copy(at = t)
            if (b.at - a.at > GAP) return (if (t - a.at < b.at - t) a else b).copy(at = t)
            val f = (t - a.at).toDouble() / (b.at - a.at)
            return Spot(t, a.lat + f * (b.lat - a.lat), a.lon + f * (b.lon - a.lon))
        }

        fun read(o: kotlinx.serialization.json.JsonObject): DayWay? {
            fun num(e: Any?) = (e as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull()
            val day = try { LocalDate.parse(o.str("day")) } catch (e: Exception) { return null }
            return DayWay(day, (o["parts"] as? kotlinx.serialization.json.JsonArray).orEmpty().map { p ->
                (p as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { s ->
                    val one = s as? kotlinx.serialization.json.JsonArray ?: return@mapNotNull null
                    Spot(num(one.getOrNull(0))?.toInt() ?: return@mapNotNull null,
                         num(one.getOrNull(1)) ?: return@mapNotNull null, num(one.getOrNull(2)) ?: return@mapNotNull null)
                }
            }.filter { it.isNotEmpty() }, o.int("photos"))
        }

        fun clock(t: Int) = "%02d:%02d".format(java.util.Locale.US, t / 3600, t / 60 % 60)
    }
}

/**
 * The part of the world on show, as street maps cut it (Web Mercator): the
 * world is one square from 0 to 1, [x] and [y] are what is in the middle, and
 * [scale] is how many pixels wide the whole of it would be.
 */
data class MapView(val x: Double, val y: Double, val scale: Double) {
    fun left(lon: Double, wide: Float) = ((east(lon) - x) * scale + wide / 2).toFloat()
    fun top(lat: Double, tall: Float) = ((south(lat) - y) * scale + tall / 2).toFloat()

    /** Moved by the fingers, and closer by [by] around where they are, counted from the middle. */
    fun moved(dx: Float, dy: Float, by: Float, atX: Float, atY: Float): MapView {
        val s = (scale * by).coerceIn(LEAST, MOST)
        val px = x + atX / scale; val py = y + atY / scale        // what is under the fingers
        return MapView((px - (atX + dx) / s).coerceIn(0.0, 1.0), (py - (atY + dy) / s).coerceIn(0.0, 1.0), s)
    }

    /** Metres in one pixel, in the middle. */
    val metres get() = AROUND * cos(Math.toRadians(north(y))) / scale

    companion object {
        private const val AROUND = 40_075_016.7
        private const val LEAST = 512.0
        private val MOST = 256.0 * (1 shl 21)

        fun east(lon: Double) = (lon + 180) / 360
        fun south(lat: Double) = Math.toRadians(lat.coerceIn(-85.0, 85.0)).let { (1 - asinh(tan(it)) / PI) / 2 }
        fun north(y: Double) = Math.toDegrees(atan(sinh(PI * (1 - 2 * y))))

        /** All of [spots], with room around them. One place alone is shown with its surroundings. */
        fun around(spots: List<Spot>, wide: Float, tall: Float, room: Float): MapView? {
            if (spots.isEmpty() || wide <= 0 || tall <= 0) return null
            val xs = spots.map { east(it.lon) }; val ys = spots.map { south(it.lat) }
            val least = 0.006 / 360                               // some six hundred metres
            val scale = minOf((wide - 2 * room).coerceAtLeast(1f) / (xs.max() - xs.min()).coerceAtLeast(least),
                              (tall - 2 * room).coerceAtLeast(1f) / (ys.max() - ys.min()).coerceAtLeast(least))
            return MapView((xs.max() + xs.min()) / 2, (ys.max() + ys.min()) / 2, scale.coerceIn(LEAST, MOST))
        }
    }
}
