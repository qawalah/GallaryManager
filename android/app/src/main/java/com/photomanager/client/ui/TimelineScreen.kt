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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.photomanager.client.phone.Storage
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.photomanager.client.AppViewModel
import com.photomanager.client.data.PhoneTimeline
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.photomanager.client.data.DayWay
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.roundToInt
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.cos

private val MONTH = DateTimeFormatter.ofPattern("MMM", Locale.US)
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
    val way by t.way.collectAsStateWithLifecycle()
    val app by model.prefs.now.collectAsStateWithLifecycle()
    TimelineDays(found, scanning, modifier, back = { model.back() }, allow = if (allowed) null else ask, scan = { t.scanPlaces() },
                 way = way, show = { t.openDay(it) }, streets = app.streets, onStreets = { on -> model.prefs.change { it.copy(streets = on) } }) {
        model.photosOf(it.toString()) }
}

@Composable
internal fun TimelineDays(found: PhoneTimeline?, scanning: Boolean, modifier: Modifier = Modifier, back: () -> Unit, allow: (() -> Unit)? = null, scan: () -> Unit,
                          way: DayWay? = null, show: (LocalDate) -> Unit = {}, streets: Boolean = false, onStreets: (Boolean) -> Unit = {},
                          open: (LocalDate) -> Unit) {
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    LazyColumn(modifier, list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 28.dp),
               verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Head("Timeline", back)
            if (way != null && found != null) Scrubber(way, found.all, show, streets, onStreets, open)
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
            Panel(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClickLabel = "Go through this day") {
                show(d.day); scope.launch { list.animateScrollToItem(0) } }) {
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
                    if (d.photos > 0) SignKey(Ico.Slide, "Photos of ${DAY.format(d.day)}") { open(d.day) }
                }
            }
        }
        val more = (found?.total ?: 0) - (found?.days?.size ?: 0)
        if (more > 0) item { Line("$more earlier days are used as well.") }
    }
}

/**
 * Going through a day, as in the owner's CrossedPaths: which day, its way, and
 * a slider that takes the pencil along it. Play goes through the whole day in
 * twelve and a half seconds.
 */
@Composable
private fun Scrubber(way: DayWay, all: List<LocalDate>, show: (LocalDate) -> Unit, streets: Boolean, onStreets: (Boolean) -> Unit, open: (LocalDate) -> Unit) {
    var at by rememberSaveable(way.day.toString()) { mutableIntStateOf(way.from) }
    var playing by remember(way.day) { mutableStateOf(false) }
    val now = at.coerceIn(way.from, way.to)
    val long = way.to - way.from
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        val from = if (now >= way.to) way.from else now
        val began = withFrameMillis { it }
        while (playing) withFrameMillis {
            at = (from + (it - began) * long / PLAY).toInt().coerceAtMost(way.to)
            if (at >= way.to) playing = false
        }
    }
    // The slider belongs on the screen together with the way it goes along.
    val tall = (LocalConfiguration.current.screenHeightDp * 0.38f).dp.coerceIn(180.dp, 360.dp)
    Column(Modifier.padding(top = 4.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        DayPicker(way.day, all, show)
        Panel(Modifier.fillMaxWidth()) { Column {
            WayMap(way, now, streets, Modifier.fillMaxWidth().height(tall))
            Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 10.dp)) {
                // As tall on a day without a slider: who steps through the days taps in one place.
                Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(DayWay.clock(now), style = MaterialTheme.typography.headlineLarge)
                        Line(DAY.format(way.day))
                    }
                    if (long > 0) SideKey(onClick = { playing = !playing }) {
                        Icon(if (playing) Ico.Pause else Ico.Play, null, Modifier.padding(end = 8.dp).size(20.dp))
                        Text(if (playing) "Pause" else "Play")
                    }
                }
                if (long > 0) Slider(now.toFloat(), { playing = false; at = it.roundToInt() }, valueRange = way.from.toFloat()..way.to.toFloat(),
                    modifier = Modifier.semantics { contentDescription = "Time of day"; stateDescription = DayWay.clock(now) },
                    colors = SliderDefaults.colors(thumbColor = LocalTable.current.pencil, activeTrackColor = MaterialTheme.colorScheme.onSurface,
                                                   inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant))
                else Box(Modifier.height(44.dp), contentAlignment = Alignment.CenterStart) { Line("One position is known that day.") }
                DaySteps(way.day, all, show)
                if (way.parts.size > 1) Line("Dashes: nothing was recorded in between.")
            }
        } }
        if (way.photos > 0) SideKey(onClick = { open(way.day) }) { Text(if (way.photos == 1) "See the photo of that day" else "See the ${way.photos} photos of that day") }
        OnOff("Street map", streets, "The streets come from OpenStreetMap, which then learns which area you look at.", onStreets)
    }
}

private const val PLAY = 12_500L

/** To the day before and after, of those there are. */
@Composable
private fun DaySteps(day: LocalDate, all: List<LocalDate>, show: (LocalDate) -> Unit) {
    val here = all.indexOf(day)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        WordKey(onClick = { all.getOrNull(here - 1)?.let(show) }, enabled = here > 0) { Text("Earlier day") }
        WordKey(onClick = { all.getOrNull(here + 1)?.let(show) }, Modifier.offset(x = 24.dp), enabled = here in 0 until all.lastIndex) { Text("Later day") }
    }
}

/** Year, month and day, of those there are. */
@Composable
private fun DayPicker(day: LocalDate, all: List<LocalDate>, show: (LocalDate) -> Unit) {
    fun <T> of(days: List<LocalDate>, words: (LocalDate) -> String, by: (LocalDate) -> T) =
        days.groupBy(by).map { (_, some) -> words(some.last()) to some.last() }.reversed()
    val year = all.filter { it.year == day.year }
    val month = year.filter { it.month == day.month }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pick("Year", "${day.year}", of(all, { "${it.year}" }) { it.year }, Modifier.weight(1f), onPick = show)
        Pick("Month", MONTH.format(day), of(year, MONTH::format) { it.month }, Modifier.weight(1f), onPick = show)
        Pick("Day", "${day.dayOfMonth}", of(month, { "${it.dayOfMonth}" }) { it }, Modifier.weight(1f), onPick = show)
    }
}

/** The shape of the day's way, north up. */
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
