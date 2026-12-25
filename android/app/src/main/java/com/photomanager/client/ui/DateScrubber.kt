package com.photomanager.client.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.photomanager.client.data.DateBar
import com.photomanager.client.data.ZoomBy
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.roundToInt

private const val TOP = 6f
private const val TALL = 56f
private const val ABOVE = 58f
private const val BESIDE = 40f          // from the fingertip to the bubble
private const val BUBBLE = 168f

/**
 * The date bar of CrossedPaths: how it moves is [DateBar], this draws it. Bars
 * show how much is known of each day, the bubble stays beside the finger and
 * never under it, and the line between Years, Months and Days fills as the
 * next step comes near.
 */
@Composable
internal fun DateScrubber(days: List<LocalDate>, counts: List<Int>, selected: LocalDate?, by: ZoomBy, hold: Int,
                          modifier: Modifier = Modifier, help: () -> Unit, pick: (LocalDate) -> Unit) {
    if (days.isEmpty()) return
    var bar by remember { mutableStateOf(DateBar(days, counts, selected)) }
    var seen by remember { mutableStateOf(days to counts) }
    var held by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    var picture by remember { mutableIntStateOf(0) }
    val zoom by rememberUpdatedState(by); val wait by rememberUpdatedState(hold); val open by rememberUpdatedState(pick)
    val hand = LocalHapticFeedback.current
    fun tick() = hand.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    fun go(d: Int?) { if (d != null) { tick(); open(DateBar.date(d)) }; moving = true }

    // The phone's photos are read in parts and the days grow while it does. Not under a finger.
    LaunchedEffect(days, counts, held) {
        if (!held && seen != days to counts) { bar = DateBar(days, counts, DateBar.date(bar.committed), bar.level); seen = days to counts; moving = true }
    }
    // A day picked elsewhere on the screen.
    LaunchedEffect(selected, bar) {
        val d = selected?.toEpochDay()?.toInt() ?: return@LaunchedEffect
        if (!held && d != bar.committed && d in bar.minD..bar.maxD) { bar.pick(d); moving = true }
    }
    // Waited for rather than started anew: a touch right after the last picture would find nobody listening.
    LaunchedEffect(bar) {
        while (true) { snapshotFlow { moving }.first { it }; while (moving) withFrameMillis { if (bar.frame(it, zoom, wait)) tick(); picture++; if (!bar.moving) moving = false } }
    }

    val c = MaterialTheme.colorScheme; val pencil = LocalTable.current.pencil
    val words = rememberTextMeasurer(); val small = MaterialTheme.typography.labelSmall
    picture                                     // every picture of the movement is drawn anew
    val committed = bar.committed
    Column(modifier) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SignKey(Ico.Forward, "Previous day with points", Modifier.graphicsLayer { scaleX = -1f }, enabled = bar.step(committed, -1) != committed) { go(bar.stepDay(-1)) }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(DateBar.day(committed), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Line(DateBar.points(bar.countAt(committed).toLong()))
            }
            SignKey(Ico.Forward, "Next day with points", enabled = bar.step(committed, 1) != committed) { go(bar.stepDay(1)) }
        }
        BoxWithConstraints(Modifier.padding(top = ABOVE.dp).padding(horizontal = 12.dp).fillMaxWidth().height((TOP + TALL + 24).dp).zIndex(2f)
            .semantics {
                contentDescription = "Day"; stateDescription = DateBar.day(committed)
                progressBarRangeInfo = ProgressBarRangeInfo(days.indexOf(DateBar.date(committed)).coerceAtLeast(0).toFloat(), 0f..(days.lastIndex.coerceAtLeast(1)).toFloat(), 0)
                setProgress { days.getOrNull(it.roundToInt())?.let { d -> go(bar.pick(d.toEpochDay().toInt())) }; true }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    bar.down(down.position.x / density, down.position.y / density); held = true; moving = true
                    try {
                        while (true) {
                            val e = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            e.consume()
                            if (e.changedToUpIgnoreConsumed()) break
                            if (bar.move(e.position.x / density, e.position.y / density, zoom)) tick()
                            moving = true
                        }
                    } finally { go(bar.up()); held = false }
                }
            }) {
            bar.size(maxWidth.value)
            val near = bar.near(by, hold)
            Canvas(Modifier.fillMaxSize()) {
                picture
                val foot = (TOP + TALL).dp.toPx(); val top = TOP.dp.toPx()
                for (t in bar.ticks()) {
                    val x = t.x.dp.toPx()
                    drawRect(if (t.major) c.outlineVariant else c.surfaceVariant, Offset(x, top), Size(1.dp.toPx(), (TALL + if (t.major) 6 else 2).dp.toPx()))
                }
                // With large letters not every one fits: a year or month goes before a day, and none over another.
                val taken = ArrayList<ClosedFloatingPointRange<Float>>()
                for (t in bar.ticks().filter { it.label.isNotEmpty() }.sortedBy { !it.strong }) {
                    val said = words.measure(t.label, small); val x = (t.x + 3).dp.toPx()
                    if (x < 0 || x + said.size.width > size.width || taken.any { x < it.endInclusive + 4.dp.toPx() && x + said.size.width + 4.dp.toPx() > it.start }) continue
                    taken += x..x + said.size.width
                    drawText(said, if (t.strong) c.onSurface else c.onSurfaceVariant, Offset(x, foot + 6.dp.toPx()))
                }
                for (b in bar.bars()) {
                    val h = if (b.tall == 0f) 2.dp.toPx() else maxOf(3f, b.tall * TALL).dp.toPx()
                    drawRoundRect(if (b.tall == 0f) c.outlineVariant else if (b.on) pencil else c.onSurface.copy(alpha = if (bar.drag != null) 0.38f else 0.55f),
                        Offset(b.x.dp.toPx(), foot - h), Size(b.width.dp.toPx(), h), CornerRadius(minOf(1.5f, b.width / 2).dp.toPx()))
                }
                val sx = bar.xOf(bar.sel).dp.toPx(); val knob = Offset(sx, foot + 2.dp.toPx())
                drawRect(pencil, Offset(sx - 1.dp.toPx(), top - 4.dp.toPx()), Size(2.dp.toPx(), (TALL + 8).dp.toPx()))
                drawCircle(pencil, (if (bar.drag != null) 8 else 6).dp.toPx(), knob)
                drawCircle(c.surface, (if (bar.drag != null) 3f else 2.5f).dp.toPx(), knob)
                // The day that opens, when there is nothing under the finger.
                val land = bar.land
                if (land != null && land != bar.selDay) {
                    val lx = bar.xOf(land + 0.5).coerceIn(6f, bar.wide - 6).dp.toPx()
                    drawLine(pencil, Offset(lx, top), Offset(lx, foot), 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())))
                    drawCircle(c.surface, 6.dp.toPx(), Offset(lx, knob.y)); drawCircle(pencil, 6.dp.toPx(), Offset(lx, knob.y), style = Stroke(2.dp.toPx()))
                    if (abs(lx - sx) > 14.dp.toPx()) {
                        val ay = top + 10.dp.toPx(); val u = 1.dp.toPx(); val way = if (lx > sx) u else -u
                        drawPath(Path().apply { moveTo(sx + way * 4, ay); quadraticTo((sx + lx) / 2, ay - 8 * u, lx - way * 5, ay) }, pencil, style = Stroke(2 * u))
                        drawPath(Path().apply { moveTo(lx - way * 5, ay); lineTo(lx - way * 11, ay - 5 * u); lineTo(lx - way * 10, ay + 3 * u); close() }, pencil)
                    }
                }
                if (near > 0.02f) drawArc(pencil, -90f, near * 360, false, knob - Offset(13.dp.toPx(), 13.dp.toPx()), Size(26.dp.toPx(), 26.dp.toPx()),
                                          style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
                if (bar.edge != 0) {
                    val u = 1.dp.toPx(); val my = top + TALL / 2 * u; val x = if (bar.edge < 0) 8 * u else size.width - 8 * u; val back = -bar.edge * 8 * u
                    drawPath(Path().apply { moveTo(x, my); lineTo(x + back, my - 8 * u); lineTo(x + back, my + 8 * u); close() }, pencil)
                }
            }
            bar.bubble()?.let { Beside(it, bar) }
        }
        val at = if (bar.drag != null) bar.selDay else committed
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            for (l in 0..2) {
                Box(Modifier.clickable(role = Role.Button, onClickLabel = DateBar.LEVELS[l]) { bar.zoomTo(l); moving = true }.heightIn(min = 44.dp), contentAlignment = Alignment.Center) {
                    Text(DateBar.unit(l, at), style = MaterialTheme.typography.labelLarge, maxLines = 1,
                         color = if (l <= bar.level) c.onSurface else c.onSurfaceVariant.copy(alpha = 0.6f))
                }
                if (l < 2) Box(Modifier.weight(1f).padding(horizontal = 8.dp).height(2.dp).background(c.outlineVariant)) {
                    val full = if (l < bar.level) 1f else if (l == bar.level) bar.near(by, hold) else 0f
                    Box(Modifier.fillMaxWidth(full).height(2.dp).background(if (l < bar.level) c.onSurface else pencil))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Line(DateBar.hint(bar.level, bar.drag != null, by), Modifier.weight(1f))
            SignKey(Ico.Info, "How the date bar works", tint = c.onSurfaceVariant, onClick = help)
        }
    }
}

/** To the left of the finger when it fits, since a right thumb covers the right; it rises with the finger. */
@Composable
private fun Beside(b: DateBar.Bubble, bar: DateBar) {
    val c = MaterialTheme.colorScheme; val pencil = c.inversePrimary
    val d = bar.drag ?: return
    val left = if (d.x - BESIDE - BUBBLE >= 0) d.x - BESIDE - BUBBLE else minOf(bar.wide - BUBBLE, d.x + BESIDE)
    Column(Modifier.layout { it, _ ->
        val box = it.measure(Constraints(minWidth = BUBBLE.dp.roundToPx(), maxWidth = BUBBLE.dp.roundToPx()))
        // Never higher than the card it is in, nor over the bars.
        val y = (d.y.dp.roundToPx() - box.height / 2).coerceAtMost((TOP + 6).dp.roundToPx() - box.height).coerceAtLeast(-(ABOVE + 34).dp.roundToPx())
        layout(0, 0) { box.place(left.dp.roundToPx(), y) }
    }.background(c.inverseSurface, MaterialTheme.shapes.small).padding(horizontal = 10.dp, vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val said = bar.said
        // For a second after a step the first line says what it went to.
        Text(said?.first ?: DateBar.LEVELS[bar.level], style = MaterialTheme.typography.labelSmall, color = pencil, maxLines = 1)
        Text(b.big, style = MaterialTheme.typography.titleMedium, color = c.inverseOnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(b.small, style = MaterialTheme.typography.labelSmall, color = c.inverseOnSurface.copy(alpha = 0.75f), maxLines = 1)
        HorizontalDivider(Modifier.padding(vertical = 4.dp), color = c.inverseOnSurface.copy(alpha = 0.3f))
        Text(b.opens, style = MaterialTheme.typography.labelSmall, color = if (b.elsewhere) pencil else c.inverseOnSurface, textAlign = TextAlign.Center, maxLines = 2)
    }
}

// How far through the lesson, where the finger is along the bar, how many steps up, and whether it shows.
private val LESSON = listOf(floatArrayOf(0f, .2f, 0f, 0f), floatArrayOf(.06f, .2f, 0f, 1f), floatArrayOf(.26f, .72f, 0f, 1f), floatArrayOf(.38f, .72f, 1f, 1f),
    floatArrayOf(.52f, .34f, 1f, 1f), floatArrayOf(.64f, .34f, 2f, 1f), floatArrayOf(.8f, .6f, 2f, 1f), floatArrayOf(.86f, .6f, 2f, 0f), floatArrayOf(1f, .6f, 2f, 0f))
private val LESSONBARS = listOf(7 to 28, 31 to 24, 97 to 18).map { (seed, n) ->
    var s = seed; fun r(): Float { s = (s * 9301 + 49297) % 233280; return s / 233280f }
    List(n) { if (r() < 0.12f) 0f else 0.25f + r() * 0.75f } }

/** Shown the first time the Timeline has something in it, and from the key beside the bar: a finger plays it on a small copy. */
@Composable
internal fun ScrubberLesson(by: ZoomBy, close: () -> Unit) {
    val c = MaterialTheme.colorScheme; val pencil = LocalTable.current.pencil
    val k by rememberInfiniteTransition(label = "lesson").animateFloat(0f, 1f, infiniteRepeatable(tween(7600, easing = LinearEasing), RepeatMode.Restart), label = "at")
    val level = if (k < .33f) 0 else if (k < .59f) 1 else 2
    val phase = if (k < .26f) 0 else if (k > .82f) 2 else 1
    AlertDialog(onDismissRequest = close, confirmButton = { MainKey(onClick = close) { Text("Got it") } },
        title = { Text("Pick a day by scrubbing") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Line("The date bar under the map works like the seek bar on a long video.")
            Column(Modifier.fillMaxWidth().background(c.surfaceVariant, MaterialTheme.shapes.small).padding(14.dp)) {
                Text(DateBar.LEVELS[level] + "  ·  " + listOf("2024", "March 2024", "Thu 14 Mar")[level], style = MaterialTheme.typography.labelLarge)
                Canvas(Modifier.fillMaxWidth().padding(top = 44.dp).height(44.dp)) {
                    val i = LESSON.indexOfFirst { it[0] >= k }.coerceAtLeast(1); val a = LESSON[i - 1]; val b = LESSON[i]
                    val f = ((k - a[0]) / (b[0] - a[0])).coerceIn(0f, 1f)
                    fun mid(n: Int) = a[n] + (b[n] - a[n]) * f
                    val bars = LESSONBARS[level]; val w = size.width / bars.size; val at = (mid(1) * bars.size).toInt()
                    bars.forEachIndexed { n, h ->
                        val on = abs(n - at) <= listOf(3, 1, 0)[level]; val t = if (h == 0f) 2.dp.toPx() else (4 + h * 36).dp.toPx()
                        drawRect(if (h == 0f) c.outlineVariant else if (on) pencil else c.onSurface.copy(alpha = 0.45f), Offset(n * w, 40.dp.toPx() - t), Size(w - 2.dp.toPx(), t))
                    }
                    val finger = Offset(mid(1) * size.width, 22.dp.toPx() - if (by == ZoomBy.HOLD) 0f else mid(2) * 26.dp.toPx())
                    drawCircle(c.onSurface.copy(alpha = 0.35f * mid(3)), 15.dp.toPx(), finger)
                    if (by != ZoomBy.PULL) listOf(.26f to .33f, .52f to .59f).firstOrNull { k in it.first..it.second }?.let { (s, e) ->
                        drawArc(pencil, -90f, (k - s) / (e - s) * 360, false, finger - Offset(20.dp.toPx(), 20.dp.toPx()), Size(40.dp.toPx(), 40.dp.toPx()), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round)) }
                }
            }
            listOf("Press and drag along the bar" to "You move through the years. The bubble shows where you are.",
                when (by) { ZoomBy.PULL -> "Slide your finger up"; ZoomBy.HOLD -> "Hold still"; ZoomBy.BOTH -> "Slide up, or hold still" } to
                    if (by == ZoomBy.HOLD) "The ring fills and the bar zooms into months, then days." else "Each step up zooms in: months, then days. Slide down to zoom back out.",
                "Let go to open that day" to "Empty days are skipped. Push against an edge while zoomed in to keep going.").forEachIndexed { n, (title, line) ->
                Row(Modifier.graphicsLayer { alpha = if (n == phase) 1f else 0.6f }) {
                    Text("${n + 1}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(24.dp))
                    Column { Text(title, style = MaterialTheme.typography.titleMedium); Line(line) }
                }
            }
            Line("You can change how it zooms in Settings, under Date bar.")
        } })
}
