package com.photomanager.client.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.photomanager.client.phone.Storage
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.photomanager.client.AppViewModel
import com.photomanager.client.data.PhoneTimeline
import com.photomanager.client.data.PlaceDay
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.cos

private val DAY = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.US)

/** Where this phone was, a day at a time: what Geotag on this phone goes by. */
@Composable
fun TimelineScreen(model: AppViewModel, modifier: Modifier = Modifier) {
    val t = model.transfer
    val found by t.timeline.collectAsStateWithLifecycle()
    val scanning by t.scanning.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(Storage.allowed(context)) }
    val ask = rememberPhotoAccess({ model.say(it) }) { allowed = true }
    LaunchedEffect(allowed) { t.scanPlaces() }
    TimelineDays(found, scanning, modifier, back = { model.back() }, allow = if (allowed) null else ask, scan = { t.scanPlaces() }) { model.photosOf(it.day.toString()) }
}

@Composable
internal fun TimelineDays(found: PhoneTimeline?, scanning: Boolean, modifier: Modifier = Modifier, back: () -> Unit, allow: (() -> Unit)? = null, scan: () -> Unit, open: (PlaceDay) -> Unit) {
    LazyColumn(modifier, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 28.dp),
               verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Head("Timeline", back)
            Line("Made from the locations in this phone's own photos, and from the positions it wrote down. " +
                 "Add locations uses it to place photos from a camera.", Modifier.padding(top = 4.dp, bottom = 10.dp))
            if (found != null && found.total > 0) Column(Modifier.padding(bottom = 10.dp)) {
                Stat("Days", "%,d".format(Locale.US, found.total))
                Stat("From photos", "%,d".format(Locale.US, found.photos))
                Stat("Written down", "%,d".format(Locale.US, found.written))
            }
            if (allow != null) {
                Line("Gallery Manager needs to see this phone's photos first.", Modifier.padding(bottom = 8.dp))
                MainKey(onClick = allow) { Text("Allow") }
            } else if (scanning) {
                FilmProgress(Modifier.fillMaxWidth())
                Line("Looking through the photos on this phone. The first time takes a few minutes.", Modifier.padding(top = 6.dp))
            } else SideKey(onClick = scan) { Text("Scan again") }
        }
        if (!scanning && found != null && found.total == 0) item {
            Empty(Thing.PHONE, "No locations found",
                  "Switch on location in the phone's camera app, or choose under Locations when to write down where the phone is.")
        }
        items(found?.days.orEmpty(), key = { it.day.toString() }) { d ->
            Panel(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(enabled = d.photos > 0) { open(d) }) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(DAY.format(d.day), style = MaterialTheme.typography.titleMedium)
                        Line(listOfNotNull(
                            if (d.from == d.to) d.from else "${d.from} to ${d.to}",
                            if (d.km >= 0.1) "${if (d.km >= 10) "%.0f".format(Locale.US, d.km) else "%.1f".format(Locale.US, d.km)} km" else null,
                        ).joinToString("  ·  "))
                        Line(listOfNotNull(
                            d.photos.takeIf { it > 0 }?.let { if (it == 1) "1 photo" else "$it photos" },
                            d.written.takeIf { it > 0 }?.let { "$it written down" },
                        ).joinToString("  ·  "))
                    }
                    Way(d.path)
                    if (d.photos > 0) Icon(Ico.Forward, null, Modifier.padding(start = 10.dp).size(20.dp))
                }
            }
        }
        val more = (found?.total ?: 0) - (found?.days?.size ?: 0)
        if (more > 0) item { Line("$more earlier days are used as well.") }
    }
}

/** The shape of the day's way, north up. No map: that would tell somebody else's server where this phone was. */
@Composable
private fun Way(path: List<Pair<Double, Double>>) {
    val ink = MaterialTheme.colorScheme.onSurface
    Canvas(Modifier.size(72.dp, 56.dp)) {
        if (path.isEmpty()) return@Canvas
        val wide = cos(Math.toRadians(path[0].first)).coerceAtLeast(0.1)
        val xs = path.map { it.second * wide }; val ys = path.map { -it.first }
        val room = 5.dp.toPx()
        val scale = minOf((size.width - 2 * room) / (xs.max() - xs.min()).coerceAtLeast(1e-9),
                          (size.height - 2 * room) / (ys.max() - ys.min()).coerceAtLeast(1e-9))
        fun at(i: Int) = if (path.size == 1) center else Offset(
            (size.width / 2 + (xs[i] - (xs.max() + xs.min()) / 2) * scale).toFloat(),
            (size.height / 2 + (ys[i] - (ys.max() + ys.min()) / 2) * scale).toFloat())
        val line = Path().apply { at(0).let { moveTo(it.x, it.y) }; for (i in 1 until path.size) at(i).let { lineTo(it.x, it.y) } }
        drawPath(line, ink, style = Stroke(1.75.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(ink, 3.dp.toPx(), at(0))
        if (path.size > 1) drawCircle(ink, 3.5.dp.toPx(), at(path.lastIndex), style = Stroke(1.5.dp.toPx()))
    }
}
