package com.photomanager.client.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * The things that lie on and around the light table, drawn flat from plain
 * shapes on a 100 by 100 board: no pictures shipped, sharp at any size, and
 * the same object by day and by night in the page's own colours.
 */

// ======================================================================= film

/** Holes along a strip of film, punched through to whatever is under it. */
private fun DrawScope.sprockets(top: Float, through: Color, w: Float, h: Float, step: Float) {
    var x = step / 2
    while (x < size.width - w / 2) {
        drawRoundRect(through, Offset(x - w / 2, top), Size(w, h), CornerRadius(h / 4))
        x += step
    }
}

/** A month, a folder: its name printed along the edge of the film, the way film names itself. */
@Composable
fun Rebate(words: String, count: String, modifier: Modifier = Modifier) {
    val t = LocalTable.current
    val through = MaterialTheme.colorScheme.background
    Box(modifier.fillMaxWidth().height(38.dp).background(t.film).semantics { heading() }) {
        Canvas(Modifier.matchParentSize()) {
            sprockets(size.height - 9.dp.toPx(), through, 7.dp.toPx(), 5.dp.toPx(), 14.dp.toPx())
        }
        Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 5.dp), verticalAlignment = Alignment.Top) {
            Text(words, style = MaterialTheme.typography.titleSmall, color = t.edgePrint, maxLines = 1,
                 overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(count, style = MaterialTheme.typography.titleSmall, color = t.edgePrint)
        }
    }
}

/** How far along, as frames of film exposed one after another. */
private fun DrawScope.frames(t: Table, lit: Color, holes: Color?, from: Float, to: Float) {
    drawRoundRect(t.film, cornerRadius = CornerRadius(2.dp.toPx()))
    val rim = if (holes != null) 9.dp.toPx() else 3.dp.toPx()
    if (holes != null) {
        sprockets(2.5.dp.toPx(), holes, 5.dp.toPx(), 3.5.dp.toPx(), 10.dp.toPx())
        sprockets(size.height - 6.dp.toPx(), holes, 5.dp.toPx(), 3.5.dp.toPx(), 10.dp.toPx())
    }
    val gap = 3.dp.toPx()
    val high = size.height - 2 * rim
    val n = ((size.width - gap) / (high * 1.5f + gap)).toInt().coerceAtLeast(1)
    val wide = (size.width - gap) / n - gap
    for (i in 0 until n) {
        val x = gap + i * (wide + gap)
        drawRect(t.blank, Offset(x, rim), Size(wide, high))
        val a = (from * n - i).coerceIn(0f, 1f); val b = (to * n - i).coerceIn(0f, 1f)
        if (b > a) drawRect(lit, Offset(x + a * wide, rim), Size((b - a) * wide, high))
    }
}

/** Working, with no end in sight: a few lit frames run along the strip. */
@Composable
fun FilmProgress(modifier: Modifier = Modifier) {
    val t = LocalTable.current
    val run = rememberInfiniteTransition(label = "film")
    val at by run.animateFloat(-0.25f, 1f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "film")
    Canvas(modifier.height(14.dp).semantics { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate }) {
        frames(t, t.edgePrint, null, at.coerceAtLeast(0f), (at + 0.25f).coerceIn(0f, 1f))
    }
}

@Composable
fun FilmProgress(progress: () -> Float, modifier: Modifier = Modifier) {
    val t = LocalTable.current
    Canvas(modifier.height(14.dp).semantics {
        progressBarRangeInfo = ProgressBarRangeInfo(progress().coerceIn(0f, 1f), 0f..1f) }) {
        frames(t, t.edgePrint, null, 0f, progress().coerceIn(0f, 1f))
    }
}

// ======================================================================= iris

/** The blades of a lens, open by [open] (0 shut, 1 all the way). */
fun DrawScope.iris(c: Offset, r: Float, open: Float, blade: Color, edge: Color, hole: Color, blades: Int = 7) {
    drawCircle(blade, r, c)
    val ri = r * open.coerceIn(0.05f, 0.94f)
    val turn = -PI / 2 + open * 0.9
    val p = List(blades) { i ->
        val a = turn + i * 2 * PI / blades
        Offset(c.x + ri * cos(a).toFloat(), c.y + ri * sin(a).toFloat())
    }
    drawPath(Path().apply { moveTo(p[0].x, p[0].y); p.drop(1).forEach { lineTo(it.x, it.y) }; close() }, hole)
    val line = (r * 0.045f).coerceAtLeast(1f)
    p.forEachIndexed { i, at ->
        // Each blade's edge runs on past the opening until it meets the barrel.
        val before = p[(i + blades - 1) % blades]
        val d = (at - before).let { it / it.getDistance() }
        val from = at - c
        val b = from.x * d.x + from.y * d.y
        val far = -b + sqrt((b * b - (from.getDistanceSquared() - r * r)).coerceAtLeast(0f))
        drawLine(edge, before, at + d * far, line, StrokeCap.Round)
    }
    drawCircle(edge, r, c, style = Stroke(line))
}

/** How wide an f-number is, as an eye would draw it: f/1.8 nearly all the way, f/11 a third. */
fun openAt(f: Float): Float = (1.6f / f.coerceAtLeast(1f)).pow(0.6f).coerceIn(0.1f, 0.92f)

@Composable
fun Iris(open: Float, modifier: Modifier = Modifier) {
    val t = LocalTable.current
    val light = if (MaterialTheme.colorScheme.surface.red > 0.5f) Color.White else Color(0xFFEDECE7)
    Canvas(modifier) { iris(center, size.minDimension / 2 - 1.dp.toPx(), open, t.film, Color(0xFF7D8077), light) }
}

// ==================================================================== objects

enum class Thing { FOLDERS, STAMP, LOUPE, ENLARGER, ARCHIVE, REEL, DIAL, CAMERA, CARD, PHONE, CANISTER, NAS, PC, MARKED, CONTACTS,
             LENS, GLASS, APERTURE, CALENDAR, CLOCK, MAP, SWATCHES }

/** The object a page or a box of tools is known by, in the colours it is standing on. */
data class Paint(val ink: Color, val paper: Color, val tone: Color, val mark: Color)

/** Every group of tools has the object of its job on the lid. Unknown groups get the archive box. */
fun thingFor(group: String): Thing = when (group.lowercase()) {
    "organize" -> Thing.FOLDERS
    // Metadata and Review are what servers before 4.5.0 called them.
    "time & place", "metadata" -> Thing.STAMP
    "stars & tags" -> Thing.MARKED
    "cull", "review" -> Thing.LOUPE
    "overview" -> Thing.CONTACTS
    "develop" -> Thing.ENLARGER
    "automation" -> Thing.REEL
    "settings" -> Thing.DIAL
    else -> Thing.ARCHIVE
}

@Composable
fun Art(thing: Thing, modifier: Modifier = Modifier, paint: Paint = tablePaint(), open: Float = 0.5f) =
    Canvas(modifier) { thing(thing, paint, open) }

@Composable
fun tablePaint() = MaterialTheme.colorScheme.let { c ->
    Paint(ink = LocalTable.current.film.takeIf { c.surface.red > 0.5f } ?: Color(0xFF4A4C46),
          paper = c.surfaceContainerLowest.takeIf { c.surface.red > 0.5f } ?: Color(0xFFD9D8D2),
          tone = c.outline, mark = LocalTable.current.pencil)
}

private fun DrawScope.thing(thing: Thing, p: Paint, open: Float) {
    val u = size.minDimension / 100f
    val ox = (size.width - 100 * u) / 2; val oy = (size.height - 100 * u) / 2
    fun at(x: Number, y: Number) = Offset(ox + x.toFloat() * u, oy + y.toFloat() * u)
    fun box(x: Number, y: Number, w: Number, h: Number, r: Number, c: Color) =
        drawRoundRect(c, at(x, y), Size(w.toFloat() * u, h.toFloat() * u), CornerRadius(r.toFloat() * u))
    fun dot(x: Number, y: Number, r: Number, c: Color) = drawCircle(c, r.toFloat() * u, at(x, y))
    fun ring(x: Number, y: Number, r: Number, w: Number, c: Color) =
        drawCircle(c, r.toFloat() * u, at(x, y), style = Stroke(w.toFloat() * u))
    fun poly(c: Color, vararg xy: Number) = drawPath(Path().apply {
        for (i in xy.indices step 2) at(xy[i], xy[i + 1]).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) }
        close()
    }, c)
    /** A photo of hills and a sun, the one on the app's own icon. */
    fun photo(x: Float, y: Float, w: Float, h: Float) {
        box(x, y, w, h, 1.5, p.mark)
        dot(x + w * 0.5f, y + h * 0.36f, h * 0.15f, p.paper)
        poly(p.ink, x, y + h * 0.78f, x + w * 0.32f, y + h * 0.52f, x + w * 0.54f, y + h * 0.74f, x + w * 0.74f, y + h * 0.58f,
             x + w, y + h * 0.8f, x + w, y + h, x, y + h)
    }

    when (thing) {
        Thing.FOLDERS -> {
            box(8, 34, 84, 56, 5, p.tone); box(56, 27, 32, 20, 5, p.tone)
            box(27, 8, 46, 60, 5, p.paper); photo(31f, 12f, 38f, 46f)
            box(8, 58, 84, 34, 5, p.ink); box(8, 50, 32, 20, 5, p.ink)
        }
        Thing.STAMP -> {
            // A print, and the swing tag tied to it that says when, where and what.
            box(8, 10, 62, 62, 4, p.paper); photo(14f, 16f, 50f, 38f); box(14, 60, 28, 4, 1, p.ink)
            drawLine(p.ink, at(58, 14), at(74, 40), 2.4f * u, StrokeCap.Round)
            poly(p.ink, 50, 44, 60, 34, 88, 34, 98, 44, 98, 96, 50, 96)
            dot(74, 43, 4, p.paper)
            box(57, 56, 34, 5, 1, p.paper); box(57, 67, 24, 5, 1, p.mark); box(57, 78, 30, 5, 1, p.paper)
        }
        Thing.LOUPE -> {
            box(0, 50, 100, 42, 1, p.ink)
            for (i in 0..7) { box(3.5 + i * 12.6, 53.5, 5, 4, 1, p.paper); box(3.5 + i * 12.6, 84.5, 5, 4, 1, p.paper) }
            box(2, 61, 14, 20, 1, p.tone); box(84, 61, 14, 20, 1, p.tone)
            dot(50, 45, 38, p.paper)
            // What is under the glass fills it.
            clipPath(Path().apply { addOval(Rect(at(50, 45), 32 * u)) }) { photo(14f, 18f, 72f, 56f) }
            ring(50, 45, 33, 4, p.ink)
        }
        Thing.ENLARGER -> {
            box(6, 88, 88, 7, 2, p.ink); box(20, 6, 6, 84, 1, p.tone)
            box(20, 24, 40, 7, 1, p.tone); box(16, 21, 14, 13, 2, p.ink)
            poly(p.paper.copy(alpha = 0.32f), 55, 48, 65, 48, 88, 85, 32, 85)
            box(45, 6, 30, 30, 4, p.ink); box(45, 24, 30, 4, 0, p.mark); poly(p.ink, 51, 36, 69, 36, 66, 48, 54, 48)
            box(34, 82, 52, 6, 1, p.paper)
        }
        Thing.ARCHIVE -> {
            box(12, 34, 76, 58, 3, p.ink); box(7, 22, 86, 18, 3, p.tone)
            box(32, 52, 36, 22, 2, p.paper); box(38, 58, 24, 3, 1, p.ink); box(38, 65, 15, 3, 1, p.mark)
        }
        Thing.REEL -> {
            box(48, 82, 62, 12, 0, p.ink); for (i in 0..5) box(56 + i * 9, 85, 4, 3, 0.5, p.paper)
            dot(48, 50, 44, p.ink); ring(48, 50, 41, 2, p.tone)
            for (i in 0 until 5) { val a = -PI / 2 + i * 2 * PI / 5
                dot(48 + 24 * cos(a), 50 + 24 * sin(a), 10, p.paper) }
            dot(48, 50, 7, p.mark)
        }
        Thing.DIAL -> {
            for (i in 0 until 40) { val a = i * 2 * PI / 40
                drawLine(p.ink, at(50 + 40 * cos(a), 52 + 40 * sin(a)), at(50 + 45 * cos(a), 52 + 45 * sin(a)), 3 * u) }
            dot(50, 52, 41, p.ink); dot(50, 52, 26, p.tone); ring(50, 52, 26, 1.5, p.paper)
            for (i in 0 until 10) { val a = -PI / 2 + i * 2 * PI / 10
                box(48.5 + 33.5 * cos(a), 50.5 + 33.5 * sin(a), 3, 3, 1.5, if (i == 0) p.mark else p.paper) }
            box(48, 30, 4, 18, 2, p.mark)
        }
        Thing.CAMERA -> {
            box(33, 11, 34, 22, 4, p.ink); box(39, 16, 22, 9, 2, p.tone)
            box(12, 18, 14, 9, 2, p.mark); box(73, 17, 16, 9, 2, p.tone)
            box(2, 24, 96, 64, 7, p.ink); box(2, 34, 96, 4, 0, p.tone)
            box(8, 27.5, 9, 4, 1, p.paper)
            dot(50, 59, 28, p.paper); dot(50, 59, 25.5, p.tone); dot(50, 59, 23, p.ink)
            iris(at(50, 59), 18 * u, open, Color(0xFF2B2D29), Color(0xFF8B8E85), p.paper)
        }
        Thing.CARD -> {
            // The corner cut off, the contacts along the top, and the little lock on its side.
            poly(p.ink, 18, 6, 68, 6, 86, 24, 86, 94, 18, 94); box(14, 34, 6, 13, 1, p.mark)
            for (i in 0..4) box(26 + i * 9, 12, 5.5, 15, 1, p.tone)
            box(25, 38, 54, 48, 2, p.paper); photo(30f, 43f, 44f, 30f); box(30, 77, 26, 3.5, 1, p.ink)
        }
        Thing.PHONE -> {
            box(8, 6, 44, 88, 7, p.ink); box(12, 13, 36, 72, 2, p.tone)
            for (r in 0..3) for (c in 0..1) box(14 + c * 17, 15 + r * 17.4, 15, 15.4, 1, if ((r + c) % 3 == 0) p.paper else p.ink)
            box(60, 34, 34, 34, 4, p.paper); photo(65f, 43f, 24f, 16f)
            box(66, 62, 34, 32, 4, p.paper); ring(83, 78, 0.1, 1, p.tone); photo(71f, 70f, 24f, 16f)
        }
        Thing.MARKED -> {
            // A print with its rating written on the border, and the pencil that wrote it.
            box(12, 8, 70, 78, 4, p.paper); photo(18f, 14f, 58f, 46f)
            for (i in 0..3) { val x = 25f + i * 14f
                poly(if (i < 3) p.ink else p.tone, x, 66, x + 1.8, 71, x + 7, 71.4, x + 3, 74.8, x + 4.3, 80, x, 77.2,
                     x - 4.3, 80, x - 3, 74.8, x - 7, 71.4, x - 1.8, 71) }
            poly(p.tone, 92, 34, 99, 39, 74, 80, 67, 75); poly(p.mark, 67, 75, 74, 80, 64, 88)
        }
        Thing.CONTACTS -> {
            // The whole roll on one sheet.
            box(10, 6, 80, 88, 3, p.paper)
            for (r in 0..3) { box(15, 11 + r * 20, 70, 17, 1, p.ink)
                for (c in 0..3) box(17.5 + c * 16.6, 14 + r * 20, 14, 11, 0.5, if (r == 1 && c == 2) p.mark else p.tone) }
        }
        Thing.LENS -> {
            // A long lens from the side, its focal lengths marked round the zoom ring.
            box(4, 26, 12, 48, 2, p.tone); box(14, 20, 34, 60, 3, p.ink); box(46, 14, 34, 72, 3, p.ink)
            box(50, 14, 5, 72, 0, p.mark); for (i in 0..5) box(20 + i * 4.2, 28, 1.8, 44, 0.5, p.tone)
            for (i in 0..3) box(61, 24 + i * 15, 13, 4, 1, p.paper)
            box(80, 9, 14, 82, 3, p.tone); box(94, 18, 4, 64, 2, p.paper)
        }
        Thing.GLASS -> {
            // The same thing looked into.
            dot(50, 50, 45, p.ink); ring(50, 50, 40, 2, p.tone); dot(50, 50, 31, p.tone); dot(50, 50, 27, p.ink)
            dot(50, 50, 15, p.tone); dot(50, 50, 9, p.ink); dot(39, 38, 6, p.paper); dot(60, 62, 3, p.mark)
        }
        Thing.APERTURE -> iris(at(50, 50), 45 * u, open, p.ink, Color(0xFF8B8E85), p.paper)
        Thing.CALENDAR -> {
            box(10, 16, 80, 76, 4, p.paper); box(10, 16, 80, 20, 4, p.mark); box(10, 28, 80, 8, 0, p.mark)
            box(27, 8, 6, 17, 2, p.ink); box(67, 8, 6, 17, 2, p.ink)
            for (r in 0..2) for (c in 0..4) box(17 + c * 14, 43 + r * 15.5, 10, 10, 1, if (r == 1 && c == 3) p.ink else p.tone)
        }
        Thing.CLOCK -> {
            dot(50, 50, 45, p.ink); dot(50, 50, 38, p.paper)
            for (i in 0 until 12) { val a = i * 2 * PI / 12; dot(50 + 31 * cos(a), 50 + 31 * sin(a), if (i % 3 == 0) 3 else 1.6, p.tone) }
            drawLine(p.ink, at(50, 50), at(50, 26), 5 * u, StrokeCap.Round)
            drawLine(p.mark, at(50, 50), at(67, 60), 5 * u, StrokeCap.Round); dot(50, 50, 4, p.ink)
        }
        Thing.MAP -> {
            // Folded in three, with a pin where the photo was taken.
            poly(p.paper, 6, 34, 35, 24, 35, 84, 6, 94); poly(p.tone, 35, 24, 65, 34, 65, 94, 35, 84)
            poly(p.paper, 65, 34, 94, 24, 94, 84, 65, 94)
            drawLine(p.ink, at(12, 78), at(30, 58), 2.4f * u, StrokeCap.Round); drawLine(p.ink, at(70, 74), at(88, 66), 2.4f * u, StrokeCap.Round)
            poly(p.mark, 34, 34, 66, 34, 50, 68); dot(50, 26, 18, p.mark); dot(50, 26, 7, p.paper)
        }
        Thing.SWATCHES -> {
            // Cards fanned out from one rivet, in the page's own four inks.
            for ((i, c) in listOf(p.tone, p.paper, p.ink, p.mark).withIndex()) {
                val a = -0.62 + i * 0.42
                fun turn(x: Float, y: Float) = at(50 + x * cos(a) - y * sin(a), 86 + x * sin(a) + y * cos(a))
                val q = listOf(turn(-13f, -76f), turn(13f, -76f), turn(13f, 6f), turn(-13f, 6f))
                val card = Path().apply { moveTo(q[0].x, q[0].y); q.drop(1).forEach { lineTo(it.x, it.y) }; close() }
                drawPath(card, c); drawPath(card, p.ink, style = Stroke(1.6f * u))
            }
            dot(50, 84, 4, p.paper)
        }
        Thing.CANISTER -> {
            box(66, 26, 46, 52, 1, p.tone); for (i in 0..4) { box(76 + i * 8, 29, 4, 4, 1, p.paper); box(76 + i * 8, 71, 4, 4, 1, p.paper) }
            box(38, 4, 14, 14, 2, p.tone); box(18, 12, 54, 9, 3, p.ink)
            box(22, 20, 46, 66, 2, p.mark); box(22, 34, 46, 24, 0, p.paper); box(28, 41, 24, 4, 1, p.ink); box(28, 49, 14, 3, 1, p.ink)
            box(18, 84, 54, 9, 3, p.ink)
        }
        Thing.NAS -> {
            box(14, 10, 72, 78, 5, p.ink); box(22, 88, 12, 5, 1, p.tone); box(66, 88, 12, 5, 1, p.tone)
            for (i in 0..1) { box(22 + i * 25, 20, 21, 58, 2, p.tone); box(25 + i * 25, 26, 15, 3, 1, p.ink) }
            for (i in 0..2) dot(78, 26 + i * 8, 2, if (i == 0) p.mark else p.tone)
        }
        Thing.PC -> {
            box(6, 14, 88, 58, 4, p.ink); box(11, 19, 78, 48, 1, p.tone); photo(30f, 27f, 40f, 32f)
            box(42, 72, 16, 12, 0, p.tone); box(28, 83, 44, 6, 2, p.ink)
        }
    }
}
