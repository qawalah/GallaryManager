package com.photomanager.client.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Fast to leave, slow to settle: everything that moves here moves like this. */
val Settle = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

/**
 * The grease pencil an editor marks a contact sheet with. A mark is one or two
 * strokes, drawn in the order a hand would: a loop round what is picked, a
 * cross through what goes, a tick on what stays, a line under where you are.
 */
enum class Mark(internal val strokes: List<String>) {
    LOOP(listOf("M30 7C2 10 -1 55 10 80C22 102 78 101 92 78C104 50 98 10 66 4C50 1 34 4 22 16")),
    CROSS(listOf("M12 14C40 45 60 60 88 88", "M86 10C62 42 40 60 14 90")),
    TICK(listOf("M14 55C24 62 32 74 38 86C50 55 68 30 92 12")),
    LINE(listOf("M2 58C30 30 66 78 98 38")),
}

/** The strokes of [mark] over this drawing, as far as [t] (0 to 1) of the way through. */
fun DrawScope.pencil(mark: Mark, colour: Color, width: Dp, t: Float = 1f, under: Color = Color.Transparent) {
    if (t <= 0f) return
    val w = width.toPx()
    val each = 1f / mark.strokes.size
    mark.strokes.forEachIndexed { i, d ->
        val part = ((t - i * each) / each).coerceIn(0f, 1f)
        if (part <= 0f) return@forEachIndexed
        val whole = Path().apply {
            addSvg(d) { x, y -> w + x / 100f * (size.width - 2 * w) to w + y / 100f * (size.height - 2 * w) }
        }
        val measure = PathMeasure().apply { setPath(whole, false) }
        val now = Path().also { measure.getSegment(0f, measure.length * part, it, true) }
        // Over a photo a mark needs an edge, or red on a red coat is nothing.
        if (under != Color.Transparent)
            drawPath(now, under, style = Stroke(w * 1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(now, colour, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** M and C only, which is all a pencil stroke is. */
private fun Path.addSvg(d: String, at: (Float, Float) -> Pair<Float, Float>) {
    val n = Regex("-?\\d+(\\.\\d+)?").findAll(d).map { it.value.toFloat() }.toList()
    val (x, y) = at(n[0], n[1]); moveTo(x, y)
    for (i in 2 until n.size step 6) {
        val a = at(n[i], n[i + 1]); val b = at(n[i + 2], n[i + 3]); val c = at(n[i + 4], n[i + 5])
        cubicTo(a.first, a.second, b.first, b.second, c.first, c.second)
    }
}

/** A mark that draws itself when it appears, and again whenever [key] changes. */
@Composable
fun PencilMark(mark: Mark, modifier: Modifier = Modifier, colour: Color = LocalTable.current.pencil,
               width: Dp = 3.dp, under: Color = Color.Transparent, millis: Int = 260, key: Any = Unit) {
    val t = remember(key) { Animatable(0f) }
    LaunchedEffect(key) { t.animateTo(1f, tween(millis, easing = Settle)) }
    Canvas(modifier) { pencil(mark, colour, width, t.value, under) }
}
