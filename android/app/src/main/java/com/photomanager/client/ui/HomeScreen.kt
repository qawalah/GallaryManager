package com.photomanager.client.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.photomanager.client.AppViewModel
import com.photomanager.client.Home
import com.photomanager.client.Where
import com.photomanager.client.data.Bucket
import com.photomanager.client.data.Chart
import com.photomanager.client.data.Fold
import com.photomanager.client.data.HomePart
import com.photomanager.client.data.Meter
import com.photomanager.client.data.Pic
import com.photomanager.client.data.Tile
import com.photomanager.client.data.Words

/**
 * Your newest photos on the light table, then the same figures, meters and
 * charts as the web app's Home, in the same order, each folded under its header.
 * Every bar and column is a question: tap it and the Photos grid asks it.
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
                HomePart.FIGURES -> board?.tiles?.takeIf { it.isNotEmpty() }?.let { all ->
                    item(key = "figures") {
                        Folding(model, "figures", "Library figures", all[0].let { "${it.value} ${it.label.lowercase()}" }, Thing.ARCHIVE,
                                all.size, first = 4) { n -> Figures(all.take(n)) }
                    }
                }
                HomePart.METERS -> board?.meters?.takeIf { it.isNotEmpty() }?.let { all ->
                    item(key = "meters") {
                        Folding(model, "meters", "How far along", all.take(2).joinToString(", ") { "${it.label} ${share(it)}%" },
                                Thing.CONTACTS, all.size) { n -> all.take(n).forEach { Meter(it) } }
                    }
                }
                HomePart.CHARTS -> items(board?.charts.orEmpty().filter { it.rows.isNotEmpty() }, key = { "chart:" + it.dim }) { c ->
                    Folding(model, c.dim, c.title, gist(c), thingOf(c.dim), c.rows.size, first = if (c.dim == "year") 6 else 3) { n ->
                        if (c.note.isNotBlank()) Line(c.note, Modifier.padding(bottom = 6.dp))
                        Drawn(c, n) { b -> model.askPhotos(b.ask) }
                        if (n >= c.rows.size && c.more > 0) Line("and ${c.more} more", Modifier.padding(top = 4.dp))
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

/**
 * A section of Home: shut it is a drawing, its name and the one thing worth
 * knowing from it. Pressed, it shows the first few, and from there all of
 * them. The drawing is on the header and nowhere inside, so what is opened is
 * read and not looked at. How each was left is kept.
 */
@Composable
private fun Folding(model: AppViewModel, key: String, title: String, gist: String, thing: Thing, count: Int, first: Int = 3,
                    inside: @Composable (Int) -> Unit) {
    val kept by model.prefs.now.collectAsStateWithLifecycle()
    // With nothing left over, the first few are all of them.
    val fold = (kept.homeOpen[key] ?: Fold.SHUT).let { if (it == Fold.SOME && count <= first) Fold.ALL else it }
    fun put(to: Fold) = model.prefs.change { it.copy(homeOpen = it.homeOpen + (key to to)) }
    val open = fold != Fold.SHUT
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).animateContentSize(tween(220))) {
        Row(Modifier.fillMaxWidth().heightIn(min = 76.dp)
                .clickable(role = Role.Button) { put(if (open) Fold.SHUT else Fold.SOME) }
                .semantics(mergeDescendants = true) { stateDescription = if (open) "Open" else "Closed" },
            verticalAlignment = Alignment.CenterVertically) {
            Art(thing, Modifier.size(52.dp).clipToBounds(), open = 0.45f)
            Column(Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 10.dp)) {
                Title(title)
                if (gist.isNotBlank()) Line(gist, Modifier.padding(top = 2.dp))
            }
            Icon(if (open) Ico.Fold else Ico.Down, null)
        }
        if (open) Column(Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
            inside(if (fold == Fold.ALL) count else first)
            if (count > first) TextButton(onClick = { put(if (fold == Fold.ALL) Fold.SOME else Fold.ALL) },
                                          contentPadding = PaddingValues(0.dp)) {
                Text(if (fold == Fold.ALL) "Show fewer" else "Show all $count")
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

/** Rounded as the server rounds the same share among the figures: two answers to one question read as a mistake. */
internal fun share(m: Meter) = if (m.of == 0) 0 else Math.round(100f * m.have / m.of)

private fun many(n: Int) = "%,d".format(n)

/** What a chart comes to, in a line: its commonest answer, or the years it runs over. */
internal fun gist(c: Chart): String {
    val said = c.rows.filter { it.label != "not said" && it.count > 0 }
    if (said.isEmpty()) return ""
    val years = said.mapNotNull { it.label.toIntOrNull() }
    if (c.dim == "year" && years.isNotEmpty())
        return if (years.min() == years.max()) "${years[0]}" else "${years.min()} to ${years.max()}"
    // Yes or no is not a matter of which is commonest.
    if (c.dim == "located") said.firstOrNull { it.label == "has one" }?.let {
        return "${many(it.count)} of ${many(c.rows.sumOf { r -> r.count })} have one"
    }
    return "Most often " + said.maxBy { it.count }.label
}

/** The largest [n], still in the order they came in: apertures run from open to shut. */
internal fun largest(rows: List<Bucket>, n: Int): List<Bucket> =
    if (n >= rows.size) rows
    else rows.indices.sortedByDescending { rows[it].count }.take(n).sorted().map { rows[it] }

/** The object a question is about. One the app does not know gets the archive box. */
internal fun thingOf(dim: String): Thing = when (dim) {
    "camera" -> Thing.CAMERA
    "lens" -> Thing.GLASS
    "focal" -> Thing.LENS
    "aperture" -> Thing.APERTURE
    "iso" -> Thing.CANISTER
    "shutter" -> Thing.DIAL
    "year", "month", "weekday" -> Thing.CALENDAR
    "hour" -> Thing.CLOCK
    "stars" -> Thing.MARKED
    "colour" -> Thing.SWATCHES
    "tag" -> Thing.STAMP
    "kind" -> Thing.REEL
    "located" -> Thing.MAP
    "folder" -> Thing.FOLDERS
    else -> Thing.ARCHIVE
}

@Composable
private fun Figures(all: List<Tile>) = all.chunked(2).forEach { pair ->
    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        pair.forEach { Figure(it, Modifier.weight(1f)) }
        if (pair.size == 1) Box(Modifier.weight(1f))
    }
}

@Composable
private fun Meter(m: Meter) = Column(Modifier.padding(vertical = 7.dp).semantics(mergeDescendants = true) {}) {
    Row {
        Text(m.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Line("${many(m.have)} of ${many(m.of)}")
    }
    Bar(if (m.of == 0) 0f else m.have / m.of.toFloat(), behind = true)
}

/** Something is never drawn as nothing: seven photos beside eighteen thousand still have a mark. */
@Composable
private fun Bar(share: Float, behind: Boolean = false) {
    val ink = MaterialTheme.colorScheme.onSurface
    Box(Modifier.padding(top = 5.dp).fillMaxWidth().height(8.dp)
            .background(if (behind) MaterialTheme.colorScheme.outlineVariant else Color.Transparent, RoundedCornerShape(1.dp))) {
        if (share > 0f) Box(Modifier.fillMaxWidth(share.coerceAtMost(1f)).widthIn(min = 3.dp).height(8.dp)
                                .background(ink, RoundedCornerShape(1.dp)))
    }
}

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

/** Years stand as columns along time; everything else is bars across, which a long name fits beside. */
@Composable
private fun Drawn(c: Chart, n: Int, ask: (Bucket) -> Unit) {
    val top = c.rows.maxOf { it.count }.coerceAtLeast(1)
    val (years, not) = if (c.dim == "year") c.rows.partition { it.label.toIntOrNull() != null } else emptyList<Bucket>() to c.rows
    if (years.isEmpty()) return Bars(largest(c.rows, n), top, ask)
    Column {
        Years(years.takeLast(n), ask)
        if (n >= c.rows.size && not.isNotEmpty()) Bars(not, top, ask)
    }
}

@Composable
private fun Years(rows: List<Bucket>, ask: (Bucket) -> Unit) {
    val top = rows.maxOf { it.count }.coerceAtLeast(1)
    // Newest at the end, and the end is what is showing.
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState(Int.MAX_VALUE)), verticalAlignment = Alignment.Bottom) {
        rows.forEach { b ->
            Column(Modifier.width(46.dp).clickable(enabled = b.ask.isNotEmpty(), role = Role.Button) { ask(b) }
                       .semantics(mergeDescendants = true) {}.padding(top = 6.dp, bottom = 6.dp, end = 6.dp)) {
                Line(many(b.count))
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
                Line(many(b.count))
            }
            Bar(b.count / top.toFloat())
        }
    }
}
