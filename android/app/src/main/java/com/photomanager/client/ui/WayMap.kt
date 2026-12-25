package com.photomanager.client.ui

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.AsyncImage
import com.photomanager.client.BuildConfig
import com.photomanager.client.data.DayWay
import com.photomanager.client.data.MapView
import com.photomanager.client.data.Spot
import okhttp3.OkHttpClient
import java.util.Locale
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.roundToInt

/**
 * The street pictures, from OpenStreetMap like the ones on the web page's
 * Places. A client of its own: the one for photos carries the library's
 * password. OpenStreetMap asks an app to say which one it is.
 */
private object Streets {
    private var made: ImageLoader? = null
    @Synchronized fun loader(context: Context): ImageLoader = made ?: ImageLoader.Builder(context.applicationContext)
        .okHttpClient(OkHttpClient.Builder().addInterceptor { c ->
            c.proceed(c.request().newBuilder().header("User-Agent", "GalleryManager-Android/${BuildConfig.VERSION_NAME}").build())
        }.build()).crossfade(true).build().also { made = it }
}

/** Light streets turned dark, with the colours left where they were. */
private val DARK = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
    .574f, -1.43f, -.144f, 0f, 255f, -.426f, -.43f, -.144f, 0f, 255f, -.426f, -1.43f, .856f, 0f, 255f, 0f, 0f, 0f, 1f, 0f)))

/**
 * A day's way: all of it faint, what has been gone by [now] in ink, and the
 * pencil where the phone was. Dashes where nothing was recorded. One finger
 * moves it and two bring it closer.
 */
@Composable
internal fun WayMap(way: DayWay, now: Int, streets: Boolean, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val pencil = LocalTable.current.pencil
    val night = c.surface.luminance() < 0.5f
    BoxWithConstraints(modifier.clipToBounds().background(c.surfaceVariant).semantics {
        contentDescription = "The way of that day, at ${DayWay.clock(now)}" }) {
        val density = LocalDensity.current
        val wide = constraints.maxWidth.toFloat(); val tall = constraints.maxHeight.toFloat()
        val whole = remember(way, wide, tall) { MapView.around(way.spots, wide, tall, with(density) { 32.dp.toPx() }) }
        // Where the fingers have taken it. Another day is shown whole again; more of the same day is not.
        var moved by remember(way.day, wide, tall) { mutableStateOf<MapView?>(null) }
        val view = moved ?: whole ?: return@BoxWithConstraints
        val start by rememberUpdatedState(whole)
        if (streets) Tiles(view, wide, tall, night)
        Canvas(Modifier.fillMaxSize().pointerInput(way.day, wide, tall) {
            detectTransformGestures { at, pan, zoom, _ ->
                moved = (moved ?: start)?.moved(pan.x, pan.y, zoom, at.x - wide / 2, at.y - tall / 2)
            }
        }) {
            fun Spot.here() = Offset(view.left(lon, size.width), view.top(lat, size.height))
            way.parts.zipWithNext { a, b ->
                drawLine(c.onSurface.copy(alpha = 0.4f), a.last().here(), b.first().here(), 1.5.dp.toPx(),
                         pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 5.dp.toPx())))
            }
            if (streets) way.parts.forEach { stretch(it.map { s -> s.here() }, c.surface.copy(alpha = 0.85f), 7.dp.toPx()) }
            way.parts.forEach { stretch(it.map { s -> s.here() }, c.onSurface.copy(alpha = 0.35f), 3.dp.toPx()) }
            way.until(now).forEach { stretch(it.map { s -> s.here() }, c.onSurface, 4.dp.toPx()) }
            way.at(now)?.here()?.let {
                drawCircle(c.surface, 10.dp.toPx(), it); drawCircle(pencil, 7.dp.toPx(), it)
            }
        }
        MapEdges(view, streets, Modifier.fillMaxSize())
        if (moved != null) SideKey(onClick = { moved = null }, Modifier.align(Alignment.TopEnd).padding(8.dp)
            .background(c.surface.copy(alpha = 0.85f), MaterialTheme.shapes.extraSmall)) { Text("Whole day") }
    }
}

/** One stretch, or a dot for a place where the phone lay still. */
private fun DrawScope.stretch(at: List<Offset>, ink: Color, width: Float) {
    if (at.size == 1) { drawCircle(ink, width * 1.4f, at[0]); return }
    val line = Path().apply { at.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) } }
    drawPath(line, ink, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** How large it is, and who drew the streets. */
@Composable
internal fun MapEdges(view: MapView, streets: Boolean, modifier: Modifier) = Box(modifier) {
    val c = MaterialTheme.colorScheme
    Measure(view, Modifier.align(Alignment.BottomStart).padding(10.dp))
    if (streets) Text("© OpenStreetMap contributors", style = MaterialTheme.typography.labelSmall, color = c.onSurface,
                      modifier = Modifier.align(Alignment.BottomEnd).background(c.surface.copy(alpha = 0.85f)).padding(horizontal = 6.dp, vertical = 2.dp))
}

@Composable
internal fun Tiles(view: MapView, wide: Float, tall: Float, night: Boolean) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val zoom = log2(view.scale / with(density) { 256.dp.toPx() }).roundToInt().coerceIn(0, 19)
    val many = 1 shl zoom
    val side = view.scale / many
    val left = wide / 2 - view.x * view.scale; val top = tall / 2 - view.y * view.scale
    for (ty in floor(-top / side).toInt().coerceAtLeast(0)..floor((tall - top) / side).toInt().coerceAtMost(many - 1))
        for (tx in floor(-left / side).toInt().coerceAtLeast(0)..floor((wide - left) / side).toInt().coerceAtMost(many - 1))
            key(zoom, tx, ty) {
                // To whole pixels at both edges, or hair lines show between them.
                val x0 = floor(left + tx * side).toInt(); val x1 = floor(left + (tx + 1) * side).toInt()
                val y0 = floor(top + ty * side).toInt(); val y1 = floor(top + (ty + 1) * side).toInt()
                AsyncImage("https://tile.openstreetmap.org/$zoom/$tx/$ty.png", null, Streets.loader(context),
                    Modifier.layout { it, _ ->
                        // Its own size, counted from the corner: a tile may be larger than what shows of it.
                        val tile = it.measure(Constraints.fixed(x1 - x0, y1 - y0))
                        layout(0, 0) { tile.place(x0, y0) }
                    },
                    contentScale = ContentScale.FillBounds, colorFilter = if (night) DARK else null)
            }
}

/** How far a length on it is, in a round number: without streets nothing else says how large the day was. */
@Composable
private fun Measure(view: MapView, modifier: Modifier) {
    val density = LocalDensity.current
    val room = with(density) { 88.dp.toPx() } * view.metres
    val ten = Math.pow(10.0, floor(kotlin.math.log10(room)))
    val far = listOf(5, 2, 1).map { it * ten }.first { it <= room }
    Column(modifier.background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)).padding(horizontal = 6.dp, vertical = 3.dp)) {
        Text(if (far >= 1000) "%,.0f km".format(Locale.US, far / 1000) else "%.0f m".format(Locale.US, far),
             style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
        Box(Modifier.width(with(density) { (far / view.metres).toFloat().toDp() }).height(2.dp).background(MaterialTheme.colorScheme.onSurface))
    }
}
