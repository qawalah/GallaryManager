package com.photomanager.client.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.photomanager.client.Step
import com.photomanager.client.ToolRun
import com.photomanager.client.data.Backup
import com.photomanager.client.data.Glance
import com.photomanager.client.data.PlanGroup
import com.photomanager.client.data.PlanPlace
import com.photomanager.client.data.PlanRow
import com.photomanager.client.data.PlanView
import com.photomanager.client.data.RowAct
import com.photomanager.client.data.ToolResult
import com.photomanager.client.data.Words
import kotlinx.coroutines.delay

/*
 * What a tool will do, while it looks, and what came of it: three pages that serve every tool, drawn from what the
 * server sends. `data/Glance.kt` decides what is said first; here it is only laid out. Read from the top: what will
 * happen and to how many, whether it can be had back, from where to where, then the folders it fills, then the rest.
 */

/** Rows drawn at a time, folders before "Show all", and rows of a long list before the first "Show more". */
private const val PAGE = 200
private const val FOLDERS = 8
private const val ROWS = 12

private fun many(n: Int) = "%,d".format(n)

/** How the server says a list was cut: it sends two thousand of what it left alone, and no more. */
private fun upTo(n: Int) = if (n >= 2000) "${many(n)} or more" else many(n)

// ============================================================================ pieces

/** A thing that opens: a name, what it comes to in a line, and which way the arrow points. */
@Composable
private fun Opens(title: String, says: String, open: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier,
                  drawing: (@Composable () -> Unit)? = null) =
    Row(modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surface)
            .clickable(role = Role.Button, onClickLabel = if (open) "Close" else "Open", onClick = onClick)
            .semantics(mergeDescendants = true) { stateDescription = if (open) "Open" else "Closed" }
            .heightIn(min = 60.dp).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (drawing != null) { drawing(); Gap(14.dp) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (says.isNotBlank()) Line(says, Modifier.padding(top = 1.dp))
        }
        Gap()
        Icon(if (open) Ico.Fold else Ico.Down, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }

@Composable
private fun Head(words: String, modifier: Modifier = Modifier) =
    Text(words, style = MaterialTheme.typography.titleLarge, modifier = modifier.padding(top = 18.dp, bottom = 8.dp).semantics { heading() })

/** Words that may be long and are not hidden for it: the first lines, and all of them when pressed. */
@Composable
private fun Heed(words: String) {
    var all by rememberSaveable(words) { mutableStateOf(false) }
    var cut by remember(words) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().then(if (cut || all) Modifier.clickable(onClickLabel = if (all) "Show less" else "Show all of it") { all = !all } else Modifier)
            .padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
        Icon(Ico.Info, null, Modifier.size(20.dp))
        Gap(10.dp)
        Text(words, style = MaterialTheme.typography.bodyMedium, maxLines = if (all) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis,
             onTextLayout = { if (!all) cut = it.hasVisualOverflow }, modifier = Modifier.weight(1f))
        if (cut || all) Icon(if (all) Ico.Fold else Ico.Down, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** What was counted and how many: the name grey, the figure in ink. One the server set in belongs to the one above it. */
@Composable
private fun Figure(what: String, says: String) {
    val name = MaterialTheme.typography.bodyMedium
    val value = MaterialTheme.typography.titleMedium
    val grey = MaterialTheme.colorScheme.onSurfaceVariant
    val inset = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(start = if (what.startsWith("  ")) 14.dp else 0.dp, top = 5.dp, bottom = 5.dp)
    val words = what.trim()
    when {
        Glance.isPath(says) -> Column(inset) { Text(words, style = name, color = grey); Text(Words.leafOf(says), style = value); WayThere(says) }
        says.length > 14 -> Column(inset) { Text(words, style = name, color = grey); Text(says, style = value) }
        else -> Row(inset, verticalAlignment = Alignment.CenterVertically) {
            Text(words, style = name, color = grey, modifier = Modifier.weight(1f)); Gap(16.dp); Text(says, style = value)
        }
    }
}

/** A folder by its own name, with what it is to this run said before it. Pressed, the whole way to it. */
@Composable
private fun PlaceLine(p: PlanPlace) {
    var whole by rememberSaveable(p.path) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClickLabel = if (whole) "Shorten the path" else "Show the whole path") { whole = !whole }
            .heightIn(min = 56.dp).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        FolderDrawing(Modifier.size(30.dp, 24.dp))
        Column(Modifier.padding(start = 14.dp)) {
            Text(buildAnnotatedString {
                if (p.names.isNotEmpty()) withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)) { append(Glance.said(p.names) + "  ") }
                withStyle(MaterialTheme.typography.titleMedium.toSpanStyle()) { append(Words.leafOf(p.path).let {
                    // A name of a date and a time is one word. Only one longer than a line may break inside.
                    if (it.length <= 24) it.replace(' ', '\u00A0') else it }) }
            }, style = MaterialTheme.typography.bodyMedium)
            if (whole) Line(p.path) else WayThere(p.path)
        }
    }
}

@Composable
private fun Places(all: List<PlanPlace>, modifier: Modifier = Modifier) =
    Column(modifier.clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.outlineVariant), verticalArrangement = Arrangement.spacedBy(1.dp)) {
        all.forEach { PlaceLine(it) } }

/** One photo, file, run or folder of the list. Pressed, it says all the server sent about it, under the server's headings. */
@Composable
private fun RowLine(row: PlanRow, columns: List<String>, photo: @Composable (String, Modifier) -> Unit, onAct: (RowAct) -> Unit) {
    var open by rememberSaveable(row.name, row.source) { mutableStateOf(false) }
    val more = remember(row) {
        row.cells.mapIndexedNotNull { i, says -> columns.getOrNull(i + 1)?.takeIf { it.isNotBlank() && says.isNotBlank() }?.let { it to says } } +
            listOf("Where it is" to row.source, "Where it goes" to row.target.takeIf { it != row.source }.orEmpty()).filter { it.second.isNotBlank() }
    }
    Column(Modifier.fillMaxWidth().testTag("row:${row.name}")) {
        Row(Modifier.fillMaxWidth().then(if (more.isEmpty()) Modifier else Modifier.clickable(onClickLabel = if (open) "Close" else "Show more about it") { open = !open })
                .heightIn(min = 56.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            // Which photo it is, seen: DSC_4711 says nothing on a phone.
            if (Backup.isShot(Words.leafOf(row.source))) {
                photo(row.source, Modifier.size(48.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.outlineVariant)); Gap(12.dp)
            }
            Column(Modifier.weight(1f)) {
                Text(row.name, style = MaterialTheme.typography.titleSmall)
                if (row.detail.isNotBlank()) Text(row.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                  maxLines = if (open || more.isEmpty()) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (open) Column(Modifier.padding(bottom = 10.dp)) {
            more.forEach { (what, says) -> Line(what, Modifier.padding(top = 4.dp)); Text(says, style = MaterialTheme.typography.bodySmall) }
        }
        row.act?.let { a -> WordKey(onClick = { onAct(a) }) { Text(a.label) } }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

/** What the page is waiting to do, along its bottom edge, as on every step. */
@Composable
private fun Bar(content: @Composable () -> Unit) =
    Surface(Modifier.topRule(MaterialTheme.colorScheme.outlineVariant), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }

// ==================================================================== while it looks or works

@Composable
internal fun Working(r: ToolRun, modifier: Modifier, onStop: () -> Unit) {
    val looking = r.step == Step.LOOKING
    val began by rememberSaveable(r.step) { mutableLongStateOf(System.currentTimeMillis()) }
    var seconds by remember { mutableIntStateOf(0) }
    LaunchedEffect(r.step) { while (true) { seconds = ((System.currentTimeMillis() - began) / 1000).toInt(); delay(1000) } }
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
        item {
            Text(if (looking) "Making the list" else r.plan?.headline.orEmpty(), style = MaterialTheme.typography.headlineMedium,
                 modifier = Modifier.semantics { heading() })
            Text(if (looking) "Nothing is changed yet." else r.plan?.undo.orEmpty(), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(20.dp))
            if (r.total > 0) {
                // The figure alone is large: a number of five digits and "of 12,000" do not fit one line in large type.
                Text(many(r.done), style = MaterialTheme.typography.displayLarge)
                Line("of ${many(r.total)}", Modifier.padding(bottom = 10.dp))
                FilmProgress(progress = { r.done / r.total.toFloat() }, modifier = Modifier.fillMaxWidth())
            } else FilmProgress(Modifier.fillMaxWidth())
            // One line, always there: a page that jumps with the length of each name cannot be read.
            Row(Modifier.padding(top = 10.dp)) {
                Text(r.now.ifBlank { if (looking) "Looking through the folders" else "" }, style = MaterialTheme.typography.bodySmall,
                     color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (seconds >= 10) { Gap(12.dp); Line(lasted(seconds)) }
            }
            val from = if (looking) r.tool.worksOn?.let { r.values[it.name] }.orEmpty().lines().filter { it.isNotBlank() } else emptyList()
            if (from.isNotEmpty()) Column(Modifier.padding(top = 20.dp).clip(MaterialTheme.shapes.small), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                from.take(3).forEach { PlaceLine(PlanPlace(listOf("From"), it)) }
                if (from.size > 3) Line("and ${many(from.size - 3)} more", Modifier.padding(12.dp))
            }
        }
    }
    Bar { SideKey(onClick = onStop, Modifier.fillMaxWidth()) { Text("Stop") } }
}

internal fun lasted(seconds: Int) = if (seconds < 60) "$seconds s" else "${seconds / 60} min ${seconds % 60} s"

// ============================================================================ check the list

@Composable
internal fun CheckList(r: ToolRun, p: PlanView, modifier: Modifier, photo: @Composable (String, Modifier) -> Unit, onApply: () -> Unit,
                       onFullPage: () -> Unit, onAct: (RowAct) -> Unit, instead: (@Composable () -> Unit)? = null) {
    val g = remember(p) { Glance.of(p) }
    val nothing = p.rows.isEmpty()
    // One folder, or a dozen photos in a few, is read faster open.
    var open by rememberSaveable(r.id) { mutableStateOf<List<String>>(
        ArrayList(if (g.groups.size == 1 || p.rows.size <= ROWS) g.groups.map { it.key } else emptyList())) }
    fun turn(key: String) { open = ArrayList(if (key in open) open - key else open + key) }
    var everyFolder by rememberSaveable(r.id) { mutableStateOf(false) }
    var far by remember(r.id) { mutableStateOf(mapOf<String, Int>()) }

    /** The first rows of a list, and a key for more of them. */
    fun LazyListScope.rows(key: String, all: List<PlanRow>, first: Int, inset: Dp) {
        val to = far[key] ?: if (all.size <= first + 4) all.size else first
        items(all.take(to)) { row -> Box(Modifier.padding(start = inset)) { RowLine(row, p.columns, photo, onAct) } }
        if (all.size > to) item(key = "more:$key") {
            WordKey(onClick = { far = far + (key to to + PAGE) }, Modifier.padding(start = inset)) { Text("Show more of the ${many(all.size)}") }
        }
    }

    // The folders are what somebody came to see. Where it all starts from is known already, and stands under them.
    val folders = g.groups.isNotEmpty() && g.groups.all { it.isFolder }
    fun LazyListScope.rest() {
        if (folders && g.places.isNotEmpty()) item(key = "places") { Places(g.places, Modifier.padding(top = 14.dp)) }
        if (g.left.isNotEmpty()) left(g, p.skipped.size, open, ::turn)
        if (g.hasMore && !(nothing && !p.writes)) item(key = "details") { More(g, p, "details" in open) { turn("details") } }
    }

    LazyColumn(modifier.testTag("check"), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 28.dp)) {
        item(key = "top") { Top(r, p, g, nothing, folders, onFullPage, instead) }
        // A list that will be applied shows what it does, then the rest. A report is read from its figures down.
        if (!p.writes) rest()
        if (g.groups.isNotEmpty()) {
            if (folders) item(key = "folders") {
                Column(Modifier.padding(top = 16.dp, bottom = 8.dp).semantics(mergeDescendants = true) { heading() }) {
                    Text(intoFolders(g.groups), style = MaterialTheme.typography.titleLarge)
                    if (g.base.isNotBlank()) WayThere(g.base)
                }
            } else item(key = "folders") { Spacer(Modifier.height(14.dp)) }
            val allNew = g.groups.all { it.isNew }
            val shown = if (everyFolder || g.groups.size <= FOLDERS + 2) g.groups else g.groups.take(FOLDERS)
            shown.forEachIndexed { i, one ->
                item(key = "group:$i") {
                    Opens(one.label, listOf(one.says, if (one.isNew && !allNew) "new folder" else "").filter { it.isNotBlank() }.joinToString("  ·  "),
                          one.key in open, { turn(one.key) }, Modifier.padding(bottom = 2.dp),
                          drawing = if (!one.isFolder) null else {{ FolderAround(Modifier.size(50.dp, 40.dp)) { if (one.cover.isNotBlank()) photo(one.cover, Modifier.fillMaxSize()) } }})
                }
                if (one.key in open) {
                    if (one.note.isNotBlank()) item { Line(one.note, Modifier.padding(start = 12.dp, top = 6.dp, bottom = 6.dp)) }
                    rows(one.key, one.rows, 50, 12.dp)
                    item { Spacer(Modifier.height(10.dp)) }
                }
            }
            if (shown.size < g.groups.size) item(key = "every") {
                WordKey(onClick = { everyFolder = true }) { Text("Show all ${many(g.groups.size)}" + if (folders) " folders" else "") } }
        }
        if (g.loose.isNotEmpty()) { item(key = "gap") { Spacer(Modifier.height(10.dp)) }; rows("", g.loose, if (p.writes) ROWS else PAGE, 0.dp) }
        if (p.writes) rest()
    }
    // Only what writes has something to apply. A report is already the answer.
    if (p.writes && !nothing && p.blocked.isBlank()) Bar { MainKey(onClick = onApply, modifier = Modifier.fillMaxWidth()) { Text(p.button) } }
}

/** "Into 4 new folders", "Into 5 folders, 2 of them new", "In 12 folders" when the files stay where they are. */
internal fun intoFolders(groups: List<PlanGroup>): String {
    val n = groups.size
    val new = groups.count { it.isNew }
    val goes = groups.any { g -> g.rows.any { it.target.isNotBlank() && Words.folderOf(it.target) != Words.folderOf(it.source) } }
    val word = if (n == 1) "folder" else "folders"
    return (if (goes) "Into " else "In ") + if (new == n) "${many(n)} new $word" else "${many(n)} $word" + if (new > 0) ", ${many(new)} of them new" else ""
}

/** What will happen, to how many, whether it can be had back, and from where to where. */
@Composable
private fun Top(r: ToolRun, p: PlanView, g: Glance, nothing: Boolean, folders: Boolean, onFullPage: () -> Unit, instead: (@Composable () -> Unit)?) = Column(Modifier.fillMaxWidth()) {
    if (p.blocked.isNotBlank()) Trouble(p.blocked, Modifier.padding(bottom = 10.dp))
    p.errors.forEach { Trouble(it, Modifier.padding(bottom = 10.dp)) }
    if (instead != null) Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { instead() }
    else if (p.writes && !(nothing && p.blocked.isNotBlank())) {
        Text(if (nothing) "Nothing to do." else p.headline, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
        val sum = listOf(g.madeOf, if (p.skipped.isEmpty()) "" else "${upTo(p.skipped.size)} left alone").filter { it.isNotBlank() }
        if (sum.isNotEmpty()) Text(sum.joinToString(". ", postfix = "."), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 3.dp))
        if (!nothing) Safety(p)
    }
    g.loud.forEach { Heed(it) }
    if (!folders && g.places.isNotEmpty()) Places(g.places, Modifier.padding(top = 10.dp, bottom = 4.dp))
    if (g.first.isNotEmpty()) Column(Modifier.padding(top = 6.dp, bottom = 6.dp)) { g.first.forEach { (what, n) -> Figure(what, n) } }
    if (p.moreOnPage) WordKey(onClick = onFullPage) { Text(if (r.local) "See the rest on the full page" else "See the rest on the full page of ${r.on}") }
}

/** Whether it can be had back. What the server calls a risk is said in red with it, and by what it is: "high" alone says nothing. */
@Composable
private fun Safety(p: PlanView) {
    val risk = p.risk.let { if (it.lowercase() in setOf("low", "medium", "high")) it.lowercase().replaceFirstChar(Char::uppercase) + " risk." else it }
    val words = listOf(risk, p.undo).filter { it.isNotBlank() }.joinToString(" ")
    if (words.isBlank()) return
    if (risk.isNotBlank()) Trouble(words, Modifier.padding(top = 10.dp))
    else if (words.contains("no undo", ignoreCase = true)) Column(Modifier.padding(top = 4.dp)) { Heed(words) }
    else Text(words, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp, bottom = 2.dp))
}

/** What is left where it is, gathered by the reason: two hundred photos refused for one reason are one line. */
private fun LazyListScope.left(g: Glance, count: Int, open: List<String>, turn: (String) -> Unit) {
    item(key = "left") {
        Opens("${upTo(count)} left alone", if (g.left.size == 1) g.left[0].why else "${many(g.left.size)} reasons", "left" in open, { turn("left") },
              Modifier.padding(top = 14.dp))
    }
    if ("left" !in open) return
    val inset = Modifier.padding(start = 12.dp)
    fun LazyListScope.names(what: List<String>) {
        items(what.take(PAGE)) { p ->
            Column(inset.fillMaxWidth().padding(vertical = 6.dp)) {
                Text(Words.leafOf(p), style = MaterialTheme.typography.titleSmall)
                if (Glance.isPath(p)) WayThere(Words.folderOf(p))
            }
        }
        if (what.size > PAGE) item { Line("and ${upTo(what.size - PAGE)} more", inset) }
    }
    if (g.left.size == 1) { names(g.left[0].what); return }
    g.left.take(PAGE).forEach { one ->
        if (one.what.size == 1) item {
            Column(inset.fillMaxWidth().padding(vertical = 8.dp)) { Text(Words.leafOf(one.what[0]), style = MaterialTheme.typography.titleSmall); Line(one.why)
                if (Glance.isPath(one.what[0])) WayThere(Words.folderOf(one.what[0])) }
        } else {
            val key = "why:" + one.why
            item(key = key) { Opens(many(one.what.size), one.why, key in open, { turn(key) }, Modifier.padding(start = 12.dp, top = 2.dp)) }
            if (key in open) names(one.what)
        }
    }
    if (g.left.size > PAGE) item { Line("and ${many(g.left.size - PAGE)} more reasons", inset) }
}

/** Every figure, every nought, every note and every folder the page above did not need. */
@Composable
private fun More(g: Glance, p: PlanView, open: Boolean, onClick: () -> Unit) = Column(Modifier.fillMaxWidth().padding(top = if (g.left.isEmpty()) 14.dp else 2.dp)) {
    fun n(n: Int, one: String, more: String) = if (n == 0) null else "${many(n)} ${if (n == 1) one else more}"
    Opens("Details", listOfNotNull(n(if (p.writes) g.figures.size + g.zeros.size else 0, "figure", "figures"), n(g.quiet.size, "note", "notes"),
                                   n(g.idle.size, "folder not used", "folders not used")).joinToString("  ·  "), open, onClick)
    if (open) Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
        if (p.writes) g.figures.forEach { (what, says) -> Figure(what, says) }
        if (g.zeros.isNotEmpty()) { Text("Figures at 0", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
            g.zeros.forEach { Line(it, Modifier.padding(vertical = 1.dp)) } }
        if (g.idle.isNotEmpty()) {
            Text("Not used this time", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
            Places(g.idle)
        }
        if (g.quiet.isNotEmpty()) { Text("How it works", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 14.dp))
            g.quiet.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp)) } }
    }
}

// ============================================================================ what happened

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Outcome(r: ToolRun, res: ToolResult, modifier: Modifier, onSee: () -> Unit, onPutBack: () -> Unit, onDone: () -> Unit) {
    val went = !res.cancelled && res.failed == 0
    val (none, some) = res.stats.partition { Glance.isNought(it.second) }
    // What went wrong is read without pressing anything, and so are a few lines that only close the run.
    val short = res.details.size <= 3
    val told = !went || short
    var open by rememberSaveable { mutableStateOf(false) }
    LazyColumn(modifier.testTag("outcome"), contentPadding = PaddingValues(16.dp)) {
        item {
            // A run that went well gets the pencil's tick; one that did not says so without it.
            if (went) PencilMark(Mark.TICK, Modifier.padding(bottom = 10.dp).size(56.dp), width = 6.dp, millis = 420)
            Text(when {
                res.cancelled -> "Stopped after ${many(res.done)}."
                r.tool.settings -> "Saved."
                else -> "${many(res.done)} done" + if (res.failed > 0) ", ${many(res.failed)} failed." else "."
            }, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(bottom = 6.dp).semantics { heading() })
            if (short) res.details.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 3.dp)) }
            if (res.photosIn.isNotBlank()) Column(Modifier.padding(top = 10.dp).clip(MaterialTheme.shapes.small)) { PlaceLine(PlanPlace(listOf("The photos are in"), res.photosIn)) }
            Column(Modifier.padding(vertical = 8.dp)) { some.forEach { (what, n) -> Figure(what, n) } }
        }
        if (told && !short) {
            item { Head("What happened") }
            items(res.details) { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 4.dp)) }
        }
        if (none.isNotEmpty() || !told) item {
            Opens("Details", listOfNotNull(none.size.takeIf { it > 0 }?.let { if (it == 1) "1 figure at 0" else "${many(it)} figures at 0" }, res.details.size.takeIf { !told }?.let { "${many(it)} lines" }).joinToString("  ·  "),
                  open, { open = !open })
        }
        if (open) {
            item { Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) { none.forEach { (what, n) -> Figure(what, n) } } }
            if (!told) items(res.details) { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 12.dp, vertical = 3.dp)) }
        }
    }
    Bar {
        if (res.photosIn.isNotBlank() || res.undo.isNotBlank()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (res.photosIn.isNotBlank()) SideKey(onClick = onSee) { Text("See the photos") }
            if (res.undo.isNotBlank()) SideKey(onClick = onPutBack) { Text("Put it back") }
        }
        MainKey(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text("Done") }
    }
}
