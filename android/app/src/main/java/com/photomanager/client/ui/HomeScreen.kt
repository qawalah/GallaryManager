package com.photomanager.client.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.photomanager.client.AppViewModel
import com.photomanager.client.Home
import com.photomanager.client.Where
import com.photomanager.client.data.Bucket
import com.photomanager.client.data.Chart
import com.photomanager.client.data.HomePart
import com.photomanager.client.data.Pic
import com.photomanager.client.data.Tile
import com.photomanager.client.data.Words

/**
 * Your newest photos on the light table, then the same figures, meters and
 * charts as the web app's Home, in the same order. Every bar, column and lens
 * opening is a question: tap it and the Photos grid asks it.
 */
@Composable
fun HomeScreen(model: AppViewModel, modifier: Modifier = Modifier) {
    val home by model.home.collectAsStateWithLifecycle()
    val board = home.board

    val kept by model.prefs.now.collectAsStateWithLifecycle()
    val shown = kept.homeOrder - kept.homeOff
    // The library's name and its recount stand over whichever of its figures comes first.
    val heads = shown.firstOrNull { it in OF_THE_LIBRARY }

    LazyColumn(modifier.fillMaxSize().testTag("home"), contentPadding = PaddingValues(bottom = 28.dp)) {
        if (home.error.isNotBlank()) item { Trouble(home.error, Modifier.padding(16.dp)) }
        shown.forEach { part ->
            if (part == heads) item { TheLibrary(model, home) }
            when (part) {
                HomePart.LATEST -> item { LightTable(model, home) }
                HomePart.WAITING -> if (home.waiting > 0) item { Waiting(home.waiting) { model.sortInbox() } }
                HomePart.FIGURES -> items(board?.tiles.orEmpty().chunked(2)) { pair ->
                    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        pair.forEach { Figure(it, Modifier.weight(1f)) }
                        if (pair.size == 1) Box(Modifier.weight(1f))
                    }
                }
                HomePart.METERS -> items(board?.meters.orEmpty()) { m ->
                    Column(Modifier.padding(horizontal = 16.dp).padding(top = 22.dp)) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(m.label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            Line("${m.have} of ${m.of}")
                        }
                        FilmMeter(if (m.of == 0) 0f else m.have / m.of.toFloat(), MaterialTheme.colorScheme.background,
                                  Modifier.fillMaxWidth().padding(top = 6.dp))
                    }
                }
                HomePart.CHARTS -> items(board?.charts.orEmpty().filter { it.rows.isNotEmpty() }) { c ->
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 34.dp)) {
                        Title(c.title)
                        if (c.note.isNotBlank()) Line(c.note, Modifier.padding(top = 3.dp))
                        Box(Modifier.padding(top = 8.dp)) { Drawn(c) { b -> model.askPhotos(b.ask) } }
                        if (c.more > 0) Line("and ${c.more} more", Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
        item {
            TextButton(onClick = { model.go(Where.SETTINGS) }, Modifier.padding(start = 4.dp, top = 20.dp)) { Text("Edit Home") }
        }
    }
}

private val OF_THE_LIBRARY = setOf(HomePart.FIGURES, HomePart.METERS, HomePart.CHARTS)

@Composable
private fun TheLibrary(model: AppViewModel, home: Home) {
    val board = home.board
    Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Title("The library")
            if (board != null && board.measured.isNotBlank()) Line("Counted ${board.measured}")
        }
        SignKey(Ico.Again, "Count again") { model.loadHome() }
    }
    if (home.loading) FilmProgress(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
    if (board != null && !board.ready)
        Line("The index is still being built; these numbers will grow.", Modifier.padding(horizontal = 16.dp))
}

@Composable
internal fun Title(words: String, modifier: Modifier = Modifier) =
    Text(words, style = MaterialTheme.typography.titleLarge, modifier = modifier.semantics { heading() })

/** What people call a photo by, when it has no name but a number: the folder it is in. */
private fun inFolder(p: Pic) = Words.leafOf(Words.folderOf(p.path))

/** The newest photos: one large slide, then the rest in pairs, and the way to all of them. */
@Composable
private fun LightTable(model: AppViewModel, home: Home) {
    val pics = home.latest
    if (pics != null && pics.isEmpty()) {
        Empty(Thing.FOLDERS, "No photos here yet", "Choose the library folder in Setup. Its photos then lie here.") {
            MainKey(onClick = { model.openSetting("setup") }, Modifier.padding(top = 8.dp)) { Text("Open Setup") }
        }
        return
    }
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
            .horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 16.dp).height(258.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (pics == null) { BlankSlide(Modifier.width(300.dp)); BlankSlide(Modifier.width(146.dp)); return@Row }
        Slide(model, pics[0], inFolder(pics[0]), Words.day(pics[0].taken).ifBlank { pics[0].name },
              Modifier.width(300.dp).fillMaxHeight(), large = true) { model.openLatest(0) }
        pics.drop(1).chunked(2).forEachIndexed { n, pair ->
            Column(Modifier.fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
                pair.forEachIndexed { k, p ->
                    Slide(model, p, inFolder(p), "", Modifier.width(144.dp)) { model.openLatest(1 + n * 2 + k) }
                }
            }
        }
        Column(Modifier.fillMaxHeight().width(116.dp).clickable(role = Role.Button) { model.go(Where.PHOTOS) }.padding(12.dp),
               verticalArrangement = Arrangement.Center) {
            Text("All photos", style = MaterialTheme.typography.titleMedium)
            Icon(Ico.Forward, null, Modifier.padding(top = 6.dp))
        }
    }
}

/** Film that has come back from the lab and has not been filed. */
@Composable
private fun Waiting(count: Int, onSort: () -> Unit) =
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Art(Thing.CANISTER, Modifier.size(56.dp))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(if (count == 1) "1 photo waits in the Inbox" else "$count photos wait in the Inbox",
                 style = MaterialTheme.typography.titleSmall)
            Line("Not in the library until they are sorted")
        }
        SideKey(onClick = onSort) { Text("Sort them") }
    }

/** A figure printed under a rule: large and light, with its name and what it means. */
@Composable
private fun Figure(t: Tile, modifier: Modifier) =
    Column(modifier.padding(top = 14.dp).topRule(MaterialTheme.colorScheme.onSurface).padding(top = 8.dp)
               .semantics(mergeDescendants = true) {}) {
        Text(t.value, style = MaterialTheme.typography.displaySmall, maxLines = 1)
        Text(t.label, style = MaterialTheme.typography.titleSmall)
        if (t.note.isNotBlank()) Line(t.note)
    }

// ===================================================================== charts

/**
 * Each question drawn as what it is about: apertures as lens openings, years
 * as columns along time, everything else as bars across, which is the one a
 * long name fits beside.
 */
@Composable
private fun Drawn(c: Chart, ask: (Bucket) -> Unit) {
    val (said, not) = c.rows.partition { when (c.dim) {
        "aperture" -> stop(it) != null
        "year" -> it.label.toIntOrNull() != null
        else -> true
    } }
    Column {
        when {
            c.dim == "aperture" && said.isNotEmpty() -> said.chunked(4).forEach { row ->
                Row(Modifier.fillMaxWidth()) {
                    row.forEach { b -> Opening(b, Modifier.weight(1f)) { ask(b) } }
                    repeat(4 - row.size) { Box(Modifier.weight(1f)) }
                }
            }
            c.dim == "year" && said.isNotEmpty() -> Years(said, ask)
            else -> { Bars(said, c.rows.maxOf { it.count }.coerceAtLeast(1), ask); return@Column }
        }
        if (not.isNotEmpty()) Bars(not, c.rows.maxOf { it.count }.coerceAtLeast(1), ask)
    }
}

private fun stop(b: Bucket): Float? = b.label.takeIf { it.startsWith("f/") }?.drop(2)?.toFloatOrNull()

@Composable
private fun Opening(b: Bucket, modifier: Modifier, onAsk: () -> Unit) =
    Column(modifier.clickable(enabled = b.ask.isNotEmpty(), role = Role.Button, onClick = onAsk).padding(vertical = 8.dp)
               .semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
        Iris(openAt(stop(b) ?: 8f), Modifier.size(58.dp))
        Text(b.label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp))
        Line("${b.count}")
    }

@Composable
private fun Years(rows: List<Bucket>, ask: (Bucket) -> Unit) {
    val top = rows.maxOf { it.count }.coerceAtLeast(1)
    // Newest at the end, and the end is what is showing.
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState(Int.MAX_VALUE)), verticalAlignment = Alignment.Bottom) {
        rows.forEach { b ->
            Column(Modifier.width(46.dp).clickable(enabled = b.ask.isNotEmpty(), role = Role.Button) { ask(b) }
                       .semantics(mergeDescendants = true) {}.padding(top = 6.dp, bottom = 6.dp, end = 6.dp)) {
                Line("${b.count}")
                Box(Modifier.fillMaxWidth().height((110 * b.count / top.toFloat()).dp.coerceAtLeast(2.dp))
                        .background(MaterialTheme.colorScheme.onSurface))
                Text(b.label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

@Composable
private fun Bars(rows: List<Bucket>, top: Int, ask: (Bucket) -> Unit) = Column {
    rows.forEach { b ->
        Column(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                   .clickable(enabled = b.ask.isNotEmpty(), role = Role.Button) { ask(b) }
                   .semantics(mergeDescendants = true) {}.padding(vertical = 7.dp), verticalArrangement = Arrangement.Center) {
            Row {
                Text(b.label, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                     style = MaterialTheme.typography.bodyMedium)
                Line("${b.count}")
            }
            Box(Modifier.padding(top = 5.dp).fillMaxWidth(b.count / top.toFloat()).height(8.dp)
                    .background(MaterialTheme.colorScheme.onSurface, RoundedCornerShape(1.dp)))
        }
    }
}
