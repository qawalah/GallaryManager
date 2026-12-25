package com.photomanager.client.data

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/** How the finger goes from years to months to days while it drags along the date bar. */
enum class ZoomBy(val words: String, val how: String) {
    PULL("Slide up or down", "slide up"), HOLD("Hold still", "hold still"), BOTH("Both", "hold still or slide up")
}

/**
 * The date bar of the owner's CrossedPaths (`mobile/src/components/DateScrubber.js`),
 * line by line and with its numbers, without the drawing: a seek bar for a day.
 *
 * Dragging along it moves through the years. Pulling the finger up goes into
 * months and then days, down goes back out, and near an edge it keeps going by
 * itself. Letting go opens the nearest day there is something for.
 *
 * Lengths are in dp and days are whole numbers (`LocalDate.toEpochDay`). Time
 * is that of the last [frame]: a finger that lands after a quiet hour must not
 * count as one that held still for an hour.
 */
class DateBar(days: List<LocalDate>, counts: List<Int>, selected: LocalDate?, startLevel: Int = 0) {
    val minD = days.first().toEpochDay().toInt()
    val maxD = days.last().toEpochDay().toInt()
    private val many = IntArray(maxD - minD + 1).also { a ->
        days.forEachIndexed { i, d -> a[d.toEpochDay().toInt() - minD] = (counts.getOrNull(i) ?: 1).coerceAtLeast(1) } }
    private val prefix = LongArray(many.size + 1).also { p -> many.forEachIndexed { i, n -> p[i + 1] = p[i] + n } }
    val most = many.max()
    private val full = (maxD - minD + 1 + PAD * 2).toDouble()
    private val widths = doubleArrayOf(full, min(366.0, full), min(31.0, full))

    var level = startLevel; private set
    var committed = (selected?.toEpochDay()?.toInt() ?: maxD).coerceIn(minD, maxD); private set
    var sel = committed + 0.5; private set
    private var goal: Double? = null
    private var logW = ln(widths[level])
    var w0 = 0.0; private set
    private var frac = 0.5
    var drag: Drag? = null; private set
    var now = 0L; private set
    private var last: Long? = null
    private var pop: Pop? = null
    var wide = 0f; private set

    class Drag(var x: Float, var y: Float, val startY: Float, val base: Int) {
        var bumps = 0; var still: Long? = null; var sx = x; var sy = y
    }
    private class Pop(val up: Boolean) { var from: Long? = null }

    val shown get() = exp(logW)
    val perDay get() = wide / shown
    val selDay get() = floor(sel).toInt()
    fun xOf(d: Double) = ((d - w0) / shown * wide).toFloat()

    fun countAt(d: Int) = if (d in minD..maxD) many[d - minD] else 0
    fun sum(a: Double, b: Double): Long {
        val from = max(minD, floor(a).toInt()); val to = min(maxD + 1, ceil(b).toInt())
        return if (to > from) prefix[to - minD] - prefix[from - minD] else 0
    }
    fun nearest(at: Double): Int {
        val i = floor(at).toInt().coerceIn(minD, maxD)
        for (k in many.indices) { if (countAt(i - k) > 0) return i - k; if (countAt(i + k) > 0) return i + k }
        return i
    }
    /** The next day there is something for, or the same one. */
    fun step(d: Int, by: Int): Int {
        var j = d + by
        while (j in minD..maxD) { if (countAt(j) > 0) return j; j += by }
        return d
    }

    /** The days on show follow the one picked and stay inside what there is. */
    private fun layout() {
        frac = frac.coerceIn(0.06, 0.94)
        val lo = (minD - PAD).toDouble(); val hi = maxD + 1 + PAD - shown
        val at = sel - frac * shown
        w0 = if (hi < lo) (lo + hi) / 2 else at.coerceIn(lo, hi)
        frac = (sel - w0) / shown
    }
    private fun kept(v: Double) = v.coerceIn(minD.toDouble(), maxD + 0.999)

    fun size(width: Float) { if (width != wide) { wide = width; layout() } }

    private fun levelOf(d: Drag, by: ZoomBy): Int {
        val steps = if (by == ZoomBy.HOLD) 0 else (d.startY - d.y).let { if (it >= 0) floor(it / PULL).toInt() else -floor(-it / PULL).toInt() }
        return (d.base + d.bumps + steps).coerceIn(0, 2)
    }
    /** True when it changed, which the hand is told with a tick. */
    private fun setLevel(to: Int): Boolean {
        if (to == level) return false
        pop = Pop(to > level); level = to
        return true
    }

    /** [x] and [y] are counted from the corner of the bar. */
    fun down(x: Float, y: Float) {
        sel = kept(w0 + x / wide.coerceAtLeast(1f) * shown); goal = null
        frac = (x / wide.coerceAtLeast(1f)).toDouble()
        drag = Drag(x, y, y, level)
        layout()
    }

    fun move(x: Float, y: Float, by: ZoomBy): Boolean {
        val d = drag ?: return false
        val dx = x - d.x
        d.x = x; d.y = y
        if (hypot(x - d.sx, y - d.sy) > 6) { d.still = null; d.sx = x; d.sy = y }
        if (level == 0 || x in EDGE..(wide - EDGE)) {
            sel = kept(sel + dx * shown / wide.coerceAtLeast(1f)); frac += dx / wide.coerceAtLeast(1f)
        }
        return setLevel(levelOf(d, by))
    }

    /** Let go: the day that opens, or null when nothing was held. */
    fun up(): Int? { if (drag == null) return null; drag = null; return pick(nearest(sel)) }

    fun pick(d: Int): Int { committed = d; goal = d + 0.5; return d }

    /** One day on or back. Across ten years a day cannot be seen to move, so it goes in to days first. */
    fun stepDay(by: Int): Int? {
        val d = step(committed, by)
        if (d == committed) return null
        if (level == 0 && abs(xOf(d + 0.5) - xOf(committed + 0.5)) < 2) setLevel(2)
        return pick(d)
    }

    fun zoomTo(l: Int) { sel = committed + 0.5; goal = null; frac = 0.5; setLevel(l) }

    /** One picture of the movement. [moving] says whether another has to follow. */
    fun frame(at: Long, by: ZoomBy, hold: Int): Boolean {
        val dt = min(50L, at - (last ?: at)) / 1000.0
        last = at; now = at
        var ticked = false
        val d = drag
        if (d != null) {
            val still = d.still ?: at.also { d.still = it }
            if (by != ZoomBy.PULL && level < 2 && at - still > hold) {
                d.bumps = min(2 - d.base, d.bumps + 1); d.still = at
                ticked = setLevel(levelOf(d, by))
            }
            if (edge != 0) { sel = kept(sel + edge * shown * 0.45 * dt); d.still = at }
        } else goal?.let { g ->
            sel += (g - sel) * min(1.0, dt * 14)
            if (abs(g - sel) < 0.01) { sel = g; goal = null }
        }
        val to = ln(widths[level])
        logW += (to - logW) * min(1.0, dt * 10)
        if (abs(to - logW) < 0.002) logW = to
        layout()
        pop?.let { p -> val from = p.from ?: at.also { p.from = it }; if (at - from > 1000) pop = null }
        // A finger that only rests on the bar asks for nothing, unless resting is what zooms or it is at an edge.
        moving = (drag != null && (edge != 0 || (by != ZoomBy.PULL && level < 2))) || goal != null || logW != to || pop != null
        if (!moving) last = null
        return ticked
    }
    var moving = false; private set

    /** -1 or 1 while the finger is at an edge and the days go on by themselves. */
    val edge get() = drag?.let { if (level == 0) 0 else if (it.x < EDGE) -1 else if (it.x > wide - EDGE) 1 else 0 } ?: 0

    /** How near the finger is to the next step in, 0 to 1. */
    fun near(by: ZoomBy, hold: Int): Float {
        val d = drag ?: return 0f
        if (level == 2) return 0f
        var p = 0f
        if (by != ZoomBy.HOLD) p = max(p, (d.startY - d.y - (level - d.base - d.bumps) * PULL) / PULL)
        if (by != ZoomBy.PULL) p = max(p, (now - (d.still ?: now) - 120f) / (hold - 120f))
        return p.coerceIn(0f, 1f)
    }

    /** The day that opens on letting go, when it is not the one under the finger. */
    val land get() = if (drag == null) null else nearest(sel)

    /** "↑ February 2023", for a second after each step, and how far that second is. */
    val said: Pair<String, Float>? get() = pop?.let { (if (it.up) "↑ " else "↓ ") + unit(level, selDay, true) to ((now - (it.from ?: now)) / 1000f).coerceIn(0f, 1f) }

    data class Tick(val x: Float, val major: Boolean, val label: String, val strong: Boolean)

    fun ticks(): List<Tick> {
        if (wide <= 0) return emptyList()
        val out = ArrayList<Tick>()
        val d0 = floor(w0).toInt(); val d1 = ceil(w0 + shown).toInt()
        val y0 = date(d0).year; val y1 = date(d1).year
        fun tick(d: Int, major: Boolean, label: String, strong: Boolean) { val x = xOf(d.toDouble()); if (x in -40f..wide + 40) out += Tick(x, major, label, strong) }
        fun first(y: Int, m: Int) = LocalDate.of(y, m, 1).toEpochDay().toInt()
        val ppd = perDay
        if (ppd < 0.9) {
            val every = if (ppd * 365 < 34) 2 else 1
            for (y in y0..y1 + 1) tick(first(y, 1), true, if (y % every == 0) "$y" else "", true)
        } else if (ppd < 9) {
            val mw = ppd * 30; val every = if (mw < 26) 3 else 1
            for (y in y0..y1) for (m in 1..12)
                tick(first(y, m), m == 1, if (m == 1) "$y" else if ((m - 1) % every == 0 && mw >= 18) MON.format(LocalDate.of(y, m, 1)) else "", m == 1)
        } else {
            val every = if (ppd < 14) 5 else if (ppd < 22) 2 else 1
            for (d in d0..d1) {
                val on = date(d)
                if (on.dayOfMonth == 1) tick(d, true, MON.format(on) + if (on.monthValue == 1) " ${on.year}" else "", true)
                else if (on.dayOfMonth % every == 0 && ppd * every > 14) tick(d, false, "${on.dayOfMonth}", false)
            }
        }
        return out
    }

    /** [tall] is 0 for a day without anything, else up to 1. [on] is what the finger is on. */
    data class Bar(val x: Float, val width: Float, val tall: Float, val on: Boolean)

    fun bars(): List<Bar> {
        if (wide <= 0) return emptyList()
        val ppd = perDay
        val single = ppd >= 4
        val bw = if (single) ppd else 3.0
        val days = bw / ppd
        val gap = if (single) min(3.0, ppd * 0.22) else 1.0
        val (a, b) = if (drag == null) committed to committed + 1 else span(level, selDay)
        val top = ln(1.0 + most)
        val out = ArrayList<Bar>()
        var d = if (single) floor(w0) else floor(w0 / days) * days
        while (d < w0 + shown) {
            val mean = sum(d, d + days) / days
            val at = (xOf(d) + gap / 2).toFloat(); val w = max(1.0, bw - gap).toFloat()
            if (mean > 0) out += Bar(at, w, (ln(1 + mean) / top).toFloat().coerceIn(0f, 1f), d < b && d + days > a)
            else if (d + days > minD && d < maxD + 1) out += Bar(at, w, 0f, false)
            d += days
        }
        return out
    }

    /** What the bubble beside the finger says. */
    data class Bubble(val big: String, val small: String, val opens: String, val elsewhere: Boolean)

    fun bubble(): Bubble? {
        val to = land ?: return null
        val (a, b) = span(level, selDay)
        val n = sum(a.toDouble(), b.toDouble())
        return Bubble(when (level) { 0 -> "${date(selDay).year}"; 1 -> unit(1, selDay, true); else -> unit(2, selDay, true) },
            if (n > 0) points(n) else when (level) { 0 -> "No data this year"; 1 -> "No data this month"; else -> "No points this day" },
            if (to == selDay) "Opens ${day(to)}" else "No points, opens ${day(to)}", to != selDay)
    }

    companion object {
        const val PAD = 4
        const val PULL = 48f
        const val EDGE = 26f
        val LEVELS = listOf("Years", "Months", "Days")
        private val MON = DateTimeFormatter.ofPattern("MMM", Locale.US)
        private val LONG = DateTimeFormatter.ofPattern("MMMM", Locale.US)
        private val DAY = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.US)

        fun date(d: Int): LocalDate = LocalDate.ofEpochDay(d.toLong())
        fun day(d: Int): String = DAY.format(date(d))
        fun points(n: Long) = if (n == 1L) "1 point" else "%,d points".format(Locale.US, n)

        /** The year, month or day around [d], in words. */
        fun unit(level: Int, d: Int, long: Boolean = false): String = date(d).let {
            when (level) {
                0 -> "${it.year}"
                1 -> LONG.format(it) + if (long) " ${it.year}" else ""
                else -> DateTimeFormatter.ofPattern(if (long) "EEE d MMM" else "EEE d", Locale.US).format(it)
            } }

        private fun span(level: Int, d: Int): Pair<Int, Int> = date(d).let {
            when (level) {
                0 -> it.withDayOfYear(1).let { a -> a.toEpochDay().toInt() to a.plusYears(1).toEpochDay().toInt() }
                1 -> it.withDayOfMonth(1).let { a -> a.toEpochDay().toInt() to a.plusMonths(1).toEpochDay().toInt() }
                else -> d to d + 1
            } }

        fun hint(level: Int, dragging: Boolean, by: ZoomBy) = when {
            !dragging -> "Drag to pick a day, ${by.how} to zoom in"
            level == 0 -> "Moving by year, ${by.how} for months"
            level == 1 -> "Moving by month, ${by.how} for days"
            by == ZoomBy.HOLD -> "Moving by day, let go to open it"
            else -> "Moving by day, slide down to zoom out"
        }
    }
}
