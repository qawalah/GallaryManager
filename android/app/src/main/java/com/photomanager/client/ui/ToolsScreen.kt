package com.photomanager.client.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.photomanager.client.AppViewModel
import com.photomanager.client.Step
import com.photomanager.client.ToolRun
import com.photomanager.client.Where
import com.photomanager.client.data.Family
import com.photomanager.client.data.PlanView
import com.photomanager.client.data.Tool
import com.photomanager.client.data.ToolOption
import com.photomanager.client.data.ToolResult

/** Everything the library showing can do, under the headings its own page uses. What it keeps is under Settings. */
@Composable
fun ToolsScreen(model: AppViewModel, modifier: Modifier = Modifier) {
    val run by model.tools.run.collectAsStateWithLifecycle()
    val r = run
    if (r != null) { ToolRunScreen(model, r, modifier); return }

    val all by model.tools.list.collectAsStateWithLifecycle()
    var find by rememberSaveable { mutableStateOf("") }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp),
               verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextBox(find, { find = it }, singleLine = true, label = { Text("Find a tool") },
                    modifier = Modifier.weight(1f),
                    trailingIcon = { if (find.isNotEmpty()) IconButton({ find = "" }) { Icon(Ico.Close, "Clear") } })
                Gap()
                SideKey(onClick = { model.go(Where.RUNS) }, Modifier.padding(top = 8.dp).height(56.dp)) {
                    Icon(Ico.Runs, null, Modifier.size(20.dp)); Gap(8.dp); Text("Runs")
                }
            }
            if (all.loading) FilmProgress(Modifier.fillMaxWidth().padding(top = 8.dp))
            if (all.error.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
                Trouble(all.error, Modifier.weight(1f).padding(top = 8.dp))
                TextButton(onClick = { model.tools.load() }) { Text("Try again") }
            }
        }
        val want = find.trim()
        fun fits(t: Tool) = want.isEmpty() || t.title.contains(want, true) || t.line.contains(want, true)
        // Looked for by name, a setting is found here too: nobody should have to know which of the two it is.
        val shelf = if (want.isEmpty()) all.families else all.families + all.settings
        for (f in shelf) {
            val tools = f.tools.filter(::fits)
            if (tools.isEmpty()) continue
            item(key = "family:" + f.label) {
                // Folded, so the page is a shelf of boxes and not fifty rows.
                var open by rememberSaveable { mutableStateOf(false) }
                FilmBox(f, tools, open || want.isNotEmpty(), want.isEmpty(), { open = !open }) { model.openTool(it) }
            }
        }
        if (want.isNotEmpty() && shelf.none { it.tools.any(::fits) })
            item { Empty(Thing.LOUPE, "No tool called that") }
    }
}

/**
 * A group of tools as a box of film: its colour, the object of its job on the
 * lid, and how many are inside. Open, the tools are the leaflet under the lid.
 */
@Composable
private fun FilmBox(f: Family, tools: List<Tool>, open: Boolean, folds: Boolean, onFold: () -> Unit, onTool: (Tool) -> Unit) {
    val t = LocalTable.current
    val ink = t.onBox(f.tone)
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surface)) {
        Row(Modifier.fillMaxWidth().background(t.box(f.tone)).clickable(enabled = folds, onClick = onFold)
                .heightIn(min = 88.dp).padding(start = 16.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 12.dp)) {
                Text(f.label, style = MaterialTheme.typography.headlineSmall, color = ink)
                if (f.note.isNotBlank()) Text(f.note, style = MaterialTheme.typography.bodySmall, color = ink, modifier = Modifier.padding(top = 3.dp))
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (tools.size == 1) "1 tool" else "${tools.size} tools", style = MaterialTheme.typography.labelMedium, color = ink)
                    Icon(if (open) Ico.Fold else Ico.Down, if (open) "Fold" else "Unfold",
                         Modifier.padding(start = 4.dp).size(18.dp), tint = ink)
                }
            }
            Art(if (f.tone == "paper") Thing.DIAL else thingFor(f.label), Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp).size(72.dp), boxPaint(f.tone))
        }
        if (open) tools.forEachIndexed { n, tool ->
            if (n > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Column(Modifier.fillMaxWidth().clickable { onTool(tool) }.padding(horizontal = 16.dp, vertical = 13.dp)) {
                Text(tool.title, style = MaterialTheme.typography.titleMedium)
                if (tool.line.isNotBlank()) Line(tool.line, Modifier.padding(top = 2.dp))
            }
        }
    }
}

/** The colours an object is drawn in on the lid of a box. */
@Composable
private fun boxPaint(tone: String): Paint {
    val t = LocalTable.current
    if (tone == "paper") return tablePaint()
    val light = Color(0xFFFAFAF7)
    return Paint(ink = Color(0xFF181917), paper = light, tone = if (tone == "orange") Color(0xFF8A5A00) else light.copy(alpha = 0.6f),
                 mark = if (tone == "orange") Color(0xFFD23F0E) else t.edgePrint)
}

/** Where a run has got to, on four frames of film. The bottom key says the same in words. */
@Composable
private fun Steps(now: Step) {
    val t = LocalTable.current
    val at = when (now) { Step.SET_UP -> 0; Step.LOOKING, Step.CHECK -> 1; Step.APPLYING -> 2; Step.DONE -> 3 }
    val names = listOf("Set up", "Check", "Apply", "Done")
    Row(Modifier.fillMaxWidth().background(t.film).padding(3.dp)
            .clearAndSetSemantics { contentDescription = "Step ${at + 1} of 4" }, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        names.forEachIndexed { i, words ->
            Box(Modifier.weight(1f).background(if (i == at) t.edgePrint else t.blank).padding(horizontal = 2.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center) {
                Text(words, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                     color = if (i == at) Color(0xFF1C1D1B) else Color(0xFFD5D6CF))
            }
        }
    }
}

@Composable
private fun ToolRunScreen(model: AppViewModel, r: ToolRun, modifier: Modifier) {
    val state = model.tools
    BackHandler { model.toolBack() }
    Column(modifier.fillMaxSize()) {
        val all by state.list.collectAsStateWithLifecycle()
        val f = (all.families + all.settings).firstOrNull { f -> f.tools.any { it.name == r.tool.name } }
        val ink = LocalTable.current.onBox(f?.tone.orEmpty())
        // The end of the box this tool came out of, so you know which one you opened.
        Row(Modifier.fillMaxWidth().background(LocalTable.current.box(f?.tone.orEmpty())).padding(end = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            SignKey(Ico.Back, "Back", tint = ink) { model.toolBack() }
            Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                Text(r.tool.title, style = MaterialTheme.typography.headlineSmall, color = ink)
                Text(if (r.local) "On this phone's own photos" else "On the server ${r.on}", style = MaterialTheme.typography.bodySmall, color = ink, modifier = Modifier.padding(top = 2.dp))
            }
            Art(if (f?.tone == "paper") Thing.DIAL else thingFor(f?.label.orEmpty()), Modifier.padding(vertical = 8.dp).size(56.dp), boxPaint(f?.tone.orEmpty()))
        }
        val editor = r.tool.editor in setOf("bands", "cameras", "rename", "flows")
        if (!r.tool.settings && !(editor && r.step == Step.SET_UP)) Steps(r.step)
        if (r.error.isNotBlank()) Trouble(r.error, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        when (r.step) {
            Step.SET_UP -> if (editor) Editor(model, r, Modifier.weight(1f)) else Form(model, r, Modifier.weight(1f))
            Step.LOOKING, Step.APPLYING -> Column(Modifier.padding(16.dp),
                                                  verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (r.step == Step.LOOKING) "Making the list. Nothing is changed yet."
                     else r.plan?.headline.orEmpty(), style = MaterialTheme.typography.titleMedium)
                if (r.total > 0) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text("%,d".format(r.done), style = MaterialTheme.typography.displayLarge)
                        Line("of ${"%,d".format(r.total)}", Modifier.padding(start = 10.dp, bottom = 10.dp))
                    }
                    FilmProgress(progress = { r.done / r.total.toFloat() }, modifier = Modifier.fillMaxWidth())
                } else FilmProgress(Modifier.fillMaxWidth())
                Line(r.now)
                SideKey(onClick = { state.stop() }) { Text("Stop") }
            }
            Step.CHECK -> r.plan?.let { PlanList(model, r, it, Modifier.weight(1f)) }
            Step.DONE -> r.result?.let { Outcome(model, r, it, Modifier.weight(1f)) }
        }
    }
}

// ================================================================== set up

@Composable
private fun Form(model: AppViewModel, r: ToolRun, modifier: Modifier) {
    LazyColumn(modifier, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            if (r.tool.summary.isNotBlank()) Text(r.tool.summary, style = MaterialTheme.typography.bodyMedium)
            WordKey(onClick = { model.fullPage(r.tool.name) }) { Text(fullPageOf(r)) }
        }
        // Keyed by the tool: one form's open groups are not the next one's.
        items(r.tool.groups, key = { r.tool.name + "/" + it.name }) { g ->
            val shown = g.options.filter { it.shown(r.values) }
            if (shown.isEmpty()) return@items
            // On a sheet like the named ones, so that every label and every box of the form stands on the same two lines.
            if (g.name.isBlank()) Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
                       verticalArrangement = Arrangement.spacedBy(12.dp)) { Fields(model, shown, r.values) }
            } else Panel(Modifier.fillMaxWidth()) {
                var open by rememberSaveable { mutableStateOf(
                    (!g.advanced && !r.tool.foldGroups) || g.name in r.tool.openGroups) }
                Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(g.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Icon(if (open) Ico.Fold else Ico.Down,
                         if (open) "Fold" else "Unfold")
                }
                if (open) Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                                 verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Fields(model, shown, r.values)
                }
            }
        }
    }
    MainKey(onClick = { model.tools.look() }, modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        Text(if (r.tool.settings) r.tool.runLabel.ifBlank { "Save" }
             else r.tool.runLabel.ifBlank { "Check the list" })
    }
}

/** The boxes of one group. Two that are the ends of one range are drawn as that range. */
@Composable
internal fun Fields(model: AppViewModel, shown: List<ToolOption>, values: Map<String, String>) {
    val ends = shown.filter { it.to.isNotBlank() }.map { it.to }.toSet()
    shown.forEach { o ->
        val end = shown.firstOrNull { it.name == o.to }
        if (o.name in ends) return@forEach
        key(o.name) {
            if (end == null) Field(model, o, values) else Column(Modifier.fillMaxWidth()) {
                var help by remember { mutableStateOf(false) }
                Between(o.pair, values[o.name].orEmpty(), values[end.name].orEmpty(), o.common,
                        { model.tools.set(o.name, it) }, { model.tools.set(end.name, it) },
                        enabled = !o.locked(values), number = o.kind == "number", toCommon = end.common) {
                    HelpKey(help) { help = !help }
                }
                if (help) { Line("From: ${o.help}"); Line("To: ${end.help}") }
            }
        }
    }
}

/** The words for more, ending where the boxes end, whatever room a finger needs beside them. */
@Composable
private fun HelpKey(open: Boolean, onClick: () -> Unit) =
    TextButton(onClick, Modifier.offset(x = 12.dp)) { Text(if (open) "Less" else "Help") }

/** One box, drawn from what the server says it is. */
@Composable
private fun Field(model: AppViewModel, o: ToolOption, values: Map<String, String>) {
    val value = values[o.name].orEmpty()
    val on = !o.locked(values)
    var help by remember { mutableStateOf(false) }
    fun set(v: String) = model.tools.set(o.name, v)

    @Composable fun Label() {
        Row(Modifier.padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(o.label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            if (o.help.isNotBlank()) HelpKey(help) { help = !help }
        }
    }
    Column(Modifier.fillMaxWidth()) {
        when (o.kind) {
            "flag" -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).toggleable(value == "true", enabled = on, role = Role.Switch) { set(it.toString()) },
                    verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = value == "true", onCheckedChange = null, enabled = on)
                    Gap(12.dp)
                    Text(o.label)
                }
                if (o.help.isNotBlank()) HelpKey(help) { help = !help }
            }
            "choice" -> {
                Label()
                // Two choices may share a label in different groups; the group tells them apart.
                val words = { c: Triple<String, String, String> -> if (c.third.isBlank()) c.second else "${c.third}: ${c.second}" }
                Pick("", o.choices.firstOrNull { it.first == value }?.let(words) ?: value.ifBlank { "Choose" },
                     o.choices.map { words(it) to it.first }, enabled = on) { set(it) }
            }
            "folder", "folders", "file" -> Places(model, o, value, on, { Label() }, ::set)
            else -> {
                Label()
                TextBox(value, ::set, enabled = on, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    visualTransformation = if (o.kind == "secret") PasswordVisualTransformation()
                                           else androidx.compose.ui.text.input.VisualTransformation.None,
                    keyboardOptions = KeyboardOptions(keyboardType = when (o.kind) {
                        // Not the plain number pad: it has no minus sign, and some take one.
                        "number" -> if ((o.min ?: -1.0) >= 0) KeyboardType.Decimal else KeyboardType.Text
                        "secret" -> KeyboardType.Password
                        else -> KeyboardType.Text
                    }))
                if (o.variables.isNotEmpty())
                    Pick("", "Add a part", o.variables.map { it.second to it.first }, enabled = on) { set("$value{$it}") }
            }
        }
        if (help) Line(o.help, Modifier.padding(top = 6.dp))
        if (!on) Line("Decided by another choice above.")
    }
}

/** Folders, or a file: what is chosen stands on a shelf, and a press on it chooses another in its place. */
@Composable
private fun Places(model: AppViewModel, o: ToolOption, value: String, on: Boolean,
                   label: @Composable () -> Unit, set: (String) -> Unit) {
    val file = o.kind == "file"
    val chosen = value.lines().map { it.trim() }.filter { it.isNotEmpty() }
    var picking by remember { mutableStateOf(false) }
    // The one being changed. Null while another is being added.
    var instead by remember { mutableStateOf<String?>(null) }
    fun pick(p: String?) { instead = p; picking = true }
    label()
    Shelf(enabled = on) {
        chosen.forEach { p ->
            PlaceRow(p, file = file, enabled = on, onChange = { pick(p) }, onRemove = { set((chosen - p).joinToString("\n")) })
        }
        if (chosen.isEmpty()) NoPlace(if (file) "Choose a file" else "Choose a folder", o.blank, file, on) { pick(null) }
        else if (o.several) ShelfKey(Ico.Plus, "Add a folder", on) { pick(null) }
    }
    if (picking) FolderPicker(o.label, if (file) "" else instead ?: chosen.lastOrNull().orEmpty(),
        files = file,
        look = { model.tools.browse(it, if (file) o.suffixes else emptyList()) },
        make = model.tools::makeFolder,
        onDismiss = { picking = false }) { got ->
        picking = false
        set(if (!o.several) got else (if (instead == null) chosen + got else chosen.map { if (it == instead) got else it })
            .distinct().joinToString("\n"))
    }
}

// ================================================================== check the list

private const val PAGE = 200

@Composable
private fun PlanList(model: AppViewModel, r: ToolRun, p: PlanView, modifier: Modifier) {
    var many by remember(r.id) { mutableStateOf(PAGE) }
    val nothing = p.rows.isEmpty()
    LazyColumn(modifier, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (p.blocked.isNotBlank()) Trouble(p.blocked)
                // Nothing known about where the phone was is no dead end: it can start now, or be told.
                if (r.local && r.tool.name == "geotag" && (p.blocked.isNotBlank() || nothing)) {
                    SideKey(onClick = { model.tools.open("pin", mapOf("folder" to r.values["folder"].orEmpty()), from = r.from) }) { Text("Put them all in one place") }
                    SideKey(onClick = { model.go(Where.TIMELINE) }) { Text("See where this phone was") }
                }
                else if (p.writes) {
                    Text(if (nothing) "Nothing to do." else p.headline, style = MaterialTheme.typography.headlineSmall)
                    if (!nothing) {
                        if (p.from.isNotBlank()) Line("From ${p.from}")
                        p.into.forEach { (what, where) -> Line(listOf(what, where).filter { it.isNotBlank() }.joinToString(": ")) }
                        if (p.risk.isNotBlank()) Text(p.risk, style = MaterialTheme.typography.bodyMedium)
                        if (p.undo.isNotBlank()) Line(p.undo)
                    }
                }
                p.stats.forEach { (what, n) -> Stat(what, n) }
                p.notes.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
                p.errors.forEach { Trouble(it) }
                if (p.moreOnPage) WordKey(onClick = { model.fullPage(r.tool.name) }) {
                    Text(if (r.local) "See the rest on the full page" else "See the rest on the full page of ${r.on}")
                }
            }
        }
        items(p.rows.take(many)) { row ->
            Column(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Which photo it is, seen: DSC_4711 says nothing on a phone.
                    if (com.photomanager.client.data.Backup.isShot(com.photomanager.client.data.Words.leafOf(row.source))) {
                        Thumb(model, row.source, "s", Modifier.size(56.dp).clip(MaterialTheme.shapes.small)); Gap(12.dp)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(row.name, style = MaterialTheme.typography.titleSmall)
                        if (row.detail.isNotBlank()) Line(row.detail)
                    }
                }
                row.act?.let { a ->
                    WordKey(onClick = { model.tools.open(a.task, mapOf(a.option to a.value), look = true, from = r.from) }) { Text(a.label) }
                }
                HorizontalDivider()
            }
        }
        if (p.rows.size > many) item {
            WordKey(onClick = { many += PAGE }) { Text("Show more of the ${"%,d".format(p.rows.size)}") }
        }
        if (p.skipped.isNotEmpty()) {
            item { Text("Left alone", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 14.dp)) }
            items(p.skipped.take(PAGE)) { (what, why) -> Text(what); Line(why) }
            if (p.skipped.size > PAGE) item { Line("and ${"%,d".format(p.skipped.size - PAGE)} more") }
        }
    }
    // Only what writes has something to apply. A report is already the answer.
    if (p.writes && !nothing && p.blocked.isBlank())
        Surface(Modifier.topRule(MaterialTheme.colorScheme.outlineVariant), color = MaterialTheme.colorScheme.surface) {
            MainKey(onClick = { model.tools.apply() }, modifier = Modifier.fillMaxWidth().padding(16.dp)) { Text(p.button) }
        }
}

// ================================================================== what happened

@Composable
private fun Outcome(model: AppViewModel, r: ToolRun, res: ToolResult, modifier: Modifier) {
    LazyColumn(modifier, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            // A run that went well gets the pencil's tick; one that did not says so without it.
            if (!res.cancelled && res.failed == 0)
                PencilMark(Mark.TICK, Modifier.padding(bottom = 10.dp).size(56.dp), width = 6.dp, millis = 420)
            Text(when {
                res.cancelled -> "Stopped after ${"%,d".format(res.done)}."
                r.tool.settings -> "Saved."
                else -> "${"%,d".format(res.done)} done" + if (res.failed > 0) ", ${"%,d".format(res.failed)} failed." else "."
            }, style = MaterialTheme.typography.headlineMedium)
        }
        items(res.stats) { (what, n) -> Stat(what, n) }
        items(res.details.take(500)) { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (res.photosIn.isNotBlank()) SideKey(onClick = { model.seeFolder(res.photosIn) }) { Text("See the photos") }
        if (res.undo.isNotBlank()) SideKey(onClick = {
            model.tools.open("undo", mapOf("no" to res.undo), look = true, from = r.from) }) { Text("Put it back") }
    }
    MainKey(onClick = { model.toolBack() }, modifier = Modifier.fillMaxWidth().padding(16.dp)) { Text("Done") }
}
