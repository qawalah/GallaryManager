package com.photomanager.client.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.photomanager.client.AppViewModel
import com.photomanager.client.data.MapView
import com.photomanager.client.data.Pins
import com.photomanager.client.data.Spot
import java.util.Locale
import kotlin.math.roundToInt

/** Where the library's photos were taken, as slides on a map. A press on one opens the photos from there. */
@Composable
fun MapScreen(model: AppViewModel, modifier: Modifier = Modifier) {
    val pins by model.pins.collectAsStateWithLifecycle()
    val app by model.prefs.now.collectAsStateWithLifecycle()
    val c = MaterialTheme.colorScheme
    Column(modifier.fillMaxSize()) {
        if (pins.loading) FilmProgress(Modifier.fillMaxWidth())
        if (pins.error.isNotBlank()) Trouble(pins.error, Modifier.padding(16.dp))
        if (pins.asked && !pins.loading && pins.error.isBlank() && pins.all.isEmpty())
            Empty(Thing.LOUPE, "No photos with a location", "Add locations finds them from where this phone was, or from a place you choose.")
        if (!app.streets && !app.streetsAsked) StreetsAsk(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { on ->
            model.prefs.change { it.copy(streets = on, streetsAsked = true) } }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds().background(c.surfaceVariant).testTag("map")) {
            val density = LocalDensity.current
            val wide = constraints.maxWidth.toFloat(); val tall = constraints.maxHeight.toFloat()
            val whole = androidx.compose.runtime.remember(pins.first, wide, tall) {
                MapView.around(pins.first.map { Spot(0, it.lat, it.lon) }, wide, tall, with(density) { 56.dp.toPx() }) }
            val view = model.mapAt ?: whole ?: return@BoxWithConstraints
            val start by rememberUpdatedState(whole)
            val zoom = Pins.zoomFor(view.scale, with(density) { 60.dp.toPx() })
            LaunchedEffect(zoom, pins.asked) { model.loadPins(zoom) }
            Box(Modifier.fillMaxSize().pointerInput(wide, tall) {
                detectTransformGestures { at, pan, by, _ ->
                    model.mapAt = (model.mapAt ?: start)?.moved(pan.x, pan.y, by, at.x - wide / 2, at.y - tall / 2) }
            }) {
                if (app.streets) Tiles(view, wide, tall, c.surface.luminance() < 0.5f)
                pins.all.map { Triple(it, view.left(it.lon, wide), view.top(it.lat, tall)) }
                    .filter { (_, x, y) -> x > -80 && y > -80 && x < wide + 80 && y < tall + 80 }.take(80).asReversed().forEach { (p, x, y) ->
                    // The server counts within 25 km of a pin: closer in, that is not what the pin stands for.
                    val many = p.count.takeIf { pins.zoom <= Pins.COUNTED }
                    key(p.cover) {
                        Box(Modifier.layout { it, own -> val box = it.measure(own.copy(minWidth = 0, minHeight = 0))
                                layout(0, 0) { box.place(x.roundToInt() - box.width / 2, y.roundToInt() - box.height / 2) } }
                            .clip(MaterialTheme.shapes.extraSmall)
                            .clickable(role = Role.Button, onClickLabel = "See the photos from here") { model.photosNear(p, pins.zoom) }
                            .semantics { contentDescription = if (many == null) "Photos from here" else if (many == 1) "1 photo from here" else "$many photos from here" }) {
                            val t = LocalTable.current
                            Box(Modifier.size(54.dp).background(t.mount).border(1.dp, t.mountEdge).padding(4.dp)) { Thumb(model, p.cover, "s", Modifier.fillMaxSize()) }
                            if (many != null && many > 1) Text("%,d".format(Locale.US, many), style = MaterialTheme.typography.labelSmall, color = c.onPrimary,
                                modifier = Modifier.align(Alignment.BottomEnd).background(c.primary).padding(horizontal = 5.dp, vertical = 1.dp))
                        }
                    }
                }
            }
            MapEdges(view, app.streets, Modifier.fillMaxSize())
            if (model.mapAt != null) SideKey(onClick = { model.mapAt = null }, Modifier.align(Alignment.TopEnd).padding(8.dp)
                .background(c.surface.copy(alpha = 0.85f), MaterialTheme.shapes.extraSmall)) { Text("Whole map") }
        }
        Column(Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) { StreetsSwitch(app.streets) { on -> model.prefs.change { it.copy(streets = on, streetsAsked = true) } } }
    }
}

/** Above a map that has no streets yet, until it is answered. */
@Composable
internal fun StreetsAsk(modifier: Modifier = Modifier, answer: (Boolean) -> Unit) = Panel(modifier.fillMaxWidth()) {
    Column(Modifier.padding(14.dp)) {
        Text("Show the streets?", style = MaterialTheme.typography.titleMedium)
        Line("The map pictures come from OpenStreetMap, which then learns which area you look at.", Modifier.padding(top = 2.dp, bottom = 10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MainKey(onClick = { answer(true) }) { Text("Show streets") }
            SideKey(onClick = { answer(false) }) { Text("Not now") }
        }
    }
}

@Composable
internal fun StreetsSwitch(on: Boolean, set: (Boolean) -> Unit) =
    OnOff("Street map", on, "The streets come from OpenStreetMap, which then learns which area you look at.", set)
