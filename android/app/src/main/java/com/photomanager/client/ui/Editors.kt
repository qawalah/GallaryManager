package com.photomanager.client.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.photomanager.client.AppViewModel
import com.photomanager.client.ToolRun
import com.photomanager.client.Where
import com.photomanager.client.data.Api
import com.photomanager.client.data.Band
import com.photomanager.client.data.BandSet
import com.photomanager.client.data.CameraName
import com.photomanager.client.data.Editors
import com.photomanager.client.data.FlowBook
import com.photomanager.client.data.FlowRow
import com.photomanager.client.data.NameRow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The tools that are an editor and not a form. They were the web page inside the app, which looked like somebody else's. */
@Composable
internal fun Editor(model: AppViewModel, r: ToolRun, modifier: Modifier) = when (r.tool.editor) {
    "bands" -> BandsEditor(model, r, modifier)
    "cameras" -> CamerasEditor(model, r, modifier)
    "rename" -> RenameEditor(model, r, modifier)
    else -> FlowsEditor(model, r, modifier)
}

/** What an editor needs of the library: asked for, waited for, and its refusal said on the page. */
private class Desk(val busy: Boolean, val trouble: String, val ask: (suspend (Api) -> Unit) -> Unit)

@Composable
private fun rememberDesk(model: AppViewModel): Desk {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var trouble by remember { mutableStateOf("") }
    return Desk(busy, trouble) { what ->
        scope.launch {
            val api = model.api() ?: return@launch
            busy = true; trouble = ""
            try { what(api) } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { trouble = e.message ?: "That did not work." }
            finally { busy = false }
        }
    }
}

@Composable
private fun Page(model: AppViewModel, r: ToolRun, d: Desk, modifier: Modifier, content: LazyListScope.() -> Unit) =
    LazyColumn(modifier, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 28.dp),
               verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            if (r.tool.summary.isNotBlank()) Text(r.tool.summary, style = MaterialTheme.typography.bodyMedium)
            WordKey(onClick = { model.fullPage(r.tool.name) }) { Text(fullPageOf(r)) }
            if (d.busy) FilmProgress(Modifier.fillMaxWidth())
            if (d.trouble.isNotBlank()) Trouble(d.trouble)
        }
        content()
    }

internal fun fullPageOf(r: ToolRun) = if (r.local) "Open the full page on this phone" else "Open the full page of ${r.on}"

// ================================================================== chart bands

@Composable
private fun BandsEditor(model: AppViewModel, r: ToolRun, modifier: Modifier) {
    val d = rememberDesk(model)
    var sets by remember { mutableStateOf<List<BandSet>>(emptyList()) }
    var at by remember { mutableStateOf("") }
    val rows = remember { mutableStateListOf<Band>() }
    fun show(name: String) { at = name; rows.clear(); sets.firstOrNull { it.set == name }?.let { rows.addAll(it.rows) } }
    fun load() = d.ask { sets = Editors.bands(it); show(at.ifEmpty { sets.firstOrNull()?.set.orEmpty() }) }
    LaunchedEffect(Unit) { load() }
    val now = sets.firstOrNull { it.set == at }
    Page(model, r, d, modifier) {
        if (now == null) return@Page
        item {
            Pick("Chart", now.title, sets.map { it.title to it.set }) { show(it) }
            Line("${now.about} Each band goes up to its ${now.unit}. The last one takes the rest.", Modifier.padding(top = 8.dp))
        }
        itemsIndexed(rows) { i, b ->
            val last = i == rows.lastIndex
            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Line(rows.getOrNull(i - 1)?.edge?.takeIf { it.isNotBlank() }?.let { "From $it" } ?: "From the start", Modifier.weight(1f))
                        SignKey(Ico.Close, "Remove ${b.name}", enabled = rows.size > 2) {
                            rows.removeAt(i)
                            // The new last band takes the rest, as the old one did.
                            if (last) rows[rows.lastIndex] = rows.last().copy(edge = "")
                        }
                    }
                    Row(Modifier.padding(end = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextBox(b.name, { rows[i] = b.copy(name = it) }, Modifier.weight(1.5f), label = { Text("Name") }, singleLine = true)
                        if (last) Line("and everything over it", Modifier.weight(1f).align(Alignment.CenterVertically))
                        else TextBox(b.edge, { rows[i] = b.copy(edge = it) }, Modifier.weight(1f), label = { Text("Up to") }, singleLine = true,
                            // A shutter speed needs a slash, which no number pad has.
                            keyboardOptions = KeyboardOptions(keyboardType = if (at == "shutter") KeyboardType.Text else KeyboardType.Decimal))
                    }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SideKey(onClick = { rows.add(rows.lastIndex.coerceAtLeast(0), Band("", "")) }) { Text("Add a band") }
                if (now.mine) SideKey(onClick = { d.ask { Editors.resetBands(it, at); sets = Editors.bands(it); show(at) } }) { Text("Put the usual back") }
            }
            val empty = rows.dropLast(1).any { Editors.number(it.edge) == null }
            if (empty) Line("Every band but the last needs a number to go up to.", Modifier.padding(top = 8.dp))
            MainKey(enabled = !d.busy && !empty && rows.toList() != now.rows, modifier = Modifier.fillMaxWidth().padding(top = 12.dp), onClick = {
                d.ask { Editors.keepBands(it, at, rows.toList()); sets = Editors.bands(it); show(at); model.say("Saved. The charts use these bands now."); model.loadHome() }
            }) { Text("Save") }
        }
    }
}

// ================================================================== camera names

@Composable
private fun CamerasEditor(model: AppViewModel, r: ToolRun, modifier: Modifier) {
    val d = rememberDesk(model)
    var all by remember { mutableStateOf<List<CameraName>?>(null) }
    val typed = remember { mutableStateMapOf<String, String>() }
    LaunchedEffect(Unit) { d.ask { all = Editors.cameras(it) } }
    val changed = all.orEmpty().filter { c -> typed[c.model]?.let { it.trim() != c.name } == true }
    Page(model, r, d, modifier) {
        if (all?.isEmpty() == true) item { Empty(Thing.CAMERA, "No cameras yet", "They are listed once the library holds photos.") }
        items(all.orEmpty(), key = { it.model }) { c ->
            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextBox(typed[c.model] ?: c.name, { typed[c.model] = it }, Modifier.fillMaxWidth(), label = { Text(c.model) }, singleLine = true)
                    Line(listOf(if (c.photos == "1") "1 photo" else "${c.photos} photos",
                                c.how).joinToString("  ·  "))
                }
            }
        }
        if (all?.isNotEmpty() == true) item {
            Line("An emptied box goes back to the name the app would give. Nothing is written to a photo.")
            MainKey(enabled = !d.busy && changed.isNotEmpty(), modifier = Modifier.fillMaxWidth().padding(top = 12.dp), onClick = {
                d.ask { api ->
                    changed.forEach { Editors.nameCamera(api, it.model, typed[it.model].orEmpty()) }
                    typed.clear(); all = Editors.cameras(api); model.say("Saved."); model.loadChoices()
                }
            }) { Text(if (changed.size > 1) "Save ${changed.size} names" else "Save") }
        }
    }
}

// ================================================================== renaming

private enum class Ways(val words: String) { REPLACE("Find and replace"), PATTERN("Name by a pattern"), NUMBER("Number them in front"), TIDY("Tidy the spaces") }

@Composable
private fun RenameEditor(model: AppViewModel, r: ToolRun, modifier: Modifier) {
    val d = rememberDesk(model)
    val folder = r.values["folder"].orEmpty()
    var rows by remember { mutableStateOf<List<NameRow>?>(null) }
    var kept by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var capped by remember { mutableStateOf(false) }
    var way by remember { mutableStateOf(Ways.REPLACE) }
    var find by remember { mutableStateOf("") }
    var put by remember { mutableStateOf("") }
    var pattern by remember { mutableStateOf("") }
    var asking by remember { mutableStateOf(folder.isBlank()) }
    val list = { asking = false; d.ask { api -> Editors.names(api, folder, r.values).let { rows = it.rows; kept = it.kept; capped = it.capped } } }
    // The folder is known more often than not, so its names are there at once.
    LaunchedEffect(Unit) { if (folder.isNotBlank()) list() }
    // Said while typing, once the typing stops: a name that is taken, or cannot be one.
    val asked = rows?.map { it.path to it.name }
    LaunchedEffect(asked) {
        val now = rows ?: return@LaunchedEffect
        if (now.none { it.name != it.was }) return@LaunchedEffect
        delay(600)
        d.ask { api -> val said = Editors.check(api, now); if (rows == now) rows = said }
    }
    val new = rows.orEmpty().filter { it.name != it.was }
    Page(model, r, d, modifier) {
        item { Panel(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (asking) {
                Fields(model, r.tool.options, r.values)
                MainKey(onClick = { list() }, enabled = folder.isNotBlank() && !d.busy) { Text("List the folders") }
            } else {
                Line("The folders in")
                Text(folder, style = MaterialTheme.typography.bodyMedium)
                SideKey(onClick = { asking = true }) { Text("Choose which folders") }
            }
        } } }
        val all = rows ?: return@Page
        if (all.isEmpty()) { item { Empty(Thing.FOLDERS, "No folders inside") }; return@Page }
        item { Panel(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Pick("Change every name", way.words, Ways.entries.map { it.words to it }) { way = it }
            if (way == Ways.REPLACE) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextBox(find, { find = it }, Modifier.weight(1f), label = { Text("Find") }, singleLine = true)
                TextBox(put, { put = it }, Modifier.weight(1f), label = { Text("Put") }, singleLine = true)
            }
            if (way == Ways.PATTERN) {
                if (kept.isNotEmpty()) Pick("", "A pattern from Setup", kept) { pattern = it }
                TextBox(pattern, { pattern = it }, Modifier.fillMaxWidth(), label = { Text("Pattern, like {year}-{month}") }, singleLine = true)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SideKey(enabled = !d.busy, onClick = { when (way) {
                    Ways.REPLACE -> rows = Editors.replace(all, find, put)
                    Ways.NUMBER -> rows = Editors.numbered(all)
                    Ways.TIDY -> rows = Editors.tidied(all)
                    Ways.PATTERN -> d.ask { rows = Editors.byPattern(it, all, pattern) }
                } }) { Text("Fill in the names") }
                if (new.isNotEmpty()) SideKey(onClick = { rows = all.map { it.copy(name = it.was, problem = "") } }) { Text("Start over") }
            }
            Line("Nothing is renamed until you press Rename.")
        } } }
        items(all, key = { it.path }) { n ->
            Column(Modifier.fillMaxWidth().padding(start = (n.depth.coerceIn(0, 4) * 14).dp)) {
                TextBox(n.name, { v -> rows = rows?.map { if (it.path == n.path) it.copy(name = v, problem = "") else it } },
                        Modifier.fillMaxWidth(), label = if (n.name == n.was) null else ({ Text("Was ${n.was}") }), singleLine = true)
                if (n.problem.isNotBlank()) Trouble(n.problem.replaceFirstChar { it.uppercase() }, Modifier.padding(top = 4.dp))
            }
        }
        item {
            if (capped) Line("Only the first of them are listed. Choose a folder further in for the rest.")
            MainKey(enabled = !d.busy && new.isNotEmpty() && new.none { it.problem.isNotBlank() }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), onClick = {
                d.ask { api ->
                    val (n, moves, bad) = Editors.rename(api, new, r.values)
                    model.say("$n renamed." + if (bad.isEmpty()) "" else " ${bad.first()}", if (moves.isEmpty()) null else ({
                        d.ask { a ->
                            val left = Editors.putNamesBack(a, moves)
                            model.say(if (left.isEmpty()) "The old names are back." else "${left.size} could not be put back. ${left.first()}")
                            rows = Editors.names(a, folder, r.values).rows
                        }
                    }))
                    rows = Editors.names(api, folder, r.values).rows
                }
            }) { Text(if (new.size == 1) "Rename 1 folder" else "Rename ${new.size} folders") }
        }
    }
}

// ================================================================== flows

private val EVERY = listOf("Every 5 minutes" to 5, "Every 15 minutes" to 15, "Every half hour" to 30, "Every hour" to 60,
                           "Every 6 hours" to 360, "Once a day" to 1440, "Once a week" to 10080)

@Composable
private fun FlowsEditor(model: AppViewModel, r: ToolRun, modifier: Modifier) {
    val d = rememberDesk(model)
    var book by remember { mutableStateOf<FlowBook?>(null) }
    LaunchedEffect(Unit) { d.ask { book = Editors.flows(it) } }
    // Refused or not, what is shown afterwards is what the library has.
    fun keep(rows: List<FlowRow>, said: String = "") { val b = book ?: return
        d.ask { api -> try { Editors.keepFlows(api, b, rows); if (said.isNotBlank()) model.say(said) } finally { book = Editors.flows(api) } } }
    Page(model, r, d, modifier) {
        if (r.local) item { Line("With the app closed, Android chooses the moment: at most every 15 minutes, and later while the phone sleeps or its battery is low.") }
        val b = book ?: return@Page
        if (b.flows.isEmpty()) item { Empty(Thing.REEL, "No flows yet", "A flow runs your tools by itself, one after the other. Start with a ready-made one below.") }
        items(b.flows, key = { it.id }) { f ->
            Panel(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(f.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    Switch(checked = f.on, enabled = !d.busy, onCheckedChange = { v -> keep(b.flows.map { if (it.id == f.id) it.copy(on = v) else it }) })
                }
                f.steps.forEachIndexed { i, s -> Text("${i + 1}. $s", style = MaterialTheme.typography.bodyMedium) }
                f.trouble.forEach { Trouble(it) }
                if (f.byApp) Pick("Runs", EVERY.firstOrNull { it.second == f.every }?.first ?: "Every ${f.every} minutes", EVERY, enabled = !d.busy) { v ->
                    keep(b.flows.map { if (it.id == f.id) it.copy(every = v) else it }) }
                else Line("Started by the NAS's own Task Scheduler.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SideKey(onClick = { model.tools.open("automation", mapOf("which" to f.id), look = true) }) { Text("Run it now") }
                    SideKey(onClick = { model.fullPage(r.tool.name) }) { Text("Edit the steps") }
                }
            } }
        }
        val more = b.recipes.filter { one -> b.flows.none { it.name == one.name } }
        if (more.isNotEmpty()) item { Text("Ready-made", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 10.dp)) }
        items(more, key = { "recipe:" + it.key }) { one ->
            Panel(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(one.name, style = MaterialTheme.typography.titleMedium)
                Line(one.line)
                if (one.missing.isEmpty()) SideKey(enabled = !d.busy, onClick = { keep(b.flows + Editors.from(one), "Added. Switch it on when you want it to run.") }) { Text("Add it") }
                else {
                    Line("Set this in Setup first: ${one.missing.joinToString(", ") { it.replaceFirstChar { c -> c.lowercase() } }}.")
                    SideKey(onClick = { model.tools.open("setup", from = Where.TOOLS) }) { Text("Open Setup") }
                }
            } }
        }
    }
}
