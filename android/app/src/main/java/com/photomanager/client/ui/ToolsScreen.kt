package com.photomanager.client.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.selection.toggleable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.photomanager.client.AppViewModel
import com.photomanager.client.Step
import com.photomanager.client.ToolRun
import com.photomanager.client.Where
import com.photomanager.client.data.PlanView
import com.photomanager.client.data.Tool
import com.photomanager.client.data.ToolOption
import com.photomanager.client.data.ToolResult

/** Everything the library showing can do, under the headings its own page uses. */
@Composable
fun ToolsScreen(model: AppViewModel, modifier: Modifier = Modifier) {
    val run by model.tools.run.collectAsStateWithLifecycle()
    val r = run
    if (r != null) { ToolRunScreen(model, r, modifier); return }

    val all by model.tools.list.collectAsStateWithLifecycle()
    var find by rememberSaveable { mutableStateOf("") }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp),
               verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(find, { find = it }, singleLine = true, label = { Text("Find a tool") },
                    modifier = Modifier.weight(1f),
                    trailingIcon = { if (find.isNotEmpty()) IconButton({ find = "" }) { Icon(Icons.Filled.Close, "Clear") } })
                Gap()
                OutlinedButton(onClick = { model.go(Where.RUNS) }) { Text("Runs") }
            }
            if (all.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
            if (all.error.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(all.error, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                TextButton(onClick = { model.tools.load() }) { Text("Try again") }
            }
        }
        val want = find.trim()
        fun fits(t: Tool) = want.isEmpty() || t.title.contains(want, true) || t.line.contains(want, true)
        for (f in all.families) {
            val tools = f.tools.filter(::fits)
            if (tools.isEmpty()) continue
            item(key = "family:" + f.label) {
                Card(Modifier.fillMaxWidth()) {
                    // Folded, so the page is five headings and not fifty rows.
                    var open by rememberSaveable { mutableStateOf(false) }
                    val shown = open || want.isNotEmpty()
                    Row(Modifier.fillMaxWidth().clickable(enabled = want.isEmpty()) { open = !open }.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(f.label, style = MaterialTheme.typography.titleMedium)
                            if (f.note.isNotBlank()) Line(f.note)
                        }
                        Icon(if (shown) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                             if (shown) "Fold" else "Unfold")
                    }
                    if (shown) tools.forEach { t ->
                        HorizontalDivider()
                        Column(Modifier.fillMaxWidth().clickable { model.openTool(t) }.padding(14.dp)) {
                            Text(t.title)
                            if (t.line.isNotBlank()) Line(t.line)
                        }
                    }
                }
            }
        }
        if (want.isNotEmpty() && all.families.none { it.tools.any(::fits) })
            item { Line("No tool called that.") }
    }
}

@Composable
private fun ToolRunScreen(model: AppViewModel, r: ToolRun, modifier: Modifier) {
    val state = model.tools
    BackHandler { model.toolBack() }
    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { model.toolBack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Column(Modifier.weight(1f)) {
                Text(r.tool.title, style = MaterialTheme.typography.titleLarge, maxLines = 1,
                     overflow = TextOverflow.Ellipsis)
                Line("On ${r.on}")
            }
        }
        if (r.error.isNotBlank())
            Text(r.error, color = MaterialTheme.colorScheme.error,
                 modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp))
        when (r.step) {
            Step.SET_UP -> Form(model, r, Modifier.weight(1f))
            Step.LOOKING, Step.APPLYING -> Column(Modifier.padding(14.dp),
                                                  verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (r.step == Step.LOOKING) "Making the list. Nothing is changed yet."
                     else r.plan?.headline.orEmpty())
                if (r.total > 0) {
                    LinearProgressIndicator(progress = { r.done / r.total.toFloat() }, modifier = Modifier.fillMaxWidth())
                    Line("${"%,d".format(r.done)} of ${"%,d".format(r.total)}")
                } else LinearProgressIndicator(Modifier.fillMaxWidth())
                Line(r.now)
                OutlinedButton(onClick = { state.stop() }) { Text("Stop") }
            }
            Step.CHECK -> r.plan?.let { PlanList(model, r, it, Modifier.weight(1f)) }
            Step.DONE -> r.result?.let { Outcome(model, r, it, Modifier.weight(1f)) }
        }
    }
}

// ================================================================== set up

@Composable
private fun Form(model: AppViewModel, r: ToolRun, modifier: Modifier) {
    LazyColumn(modifier, contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            if (r.tool.summary.isNotBlank()) Text(r.tool.summary, style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { model.fullPage(r.tool.name) }) { Text("Open on the server's page") }
        }
        // Keyed by the tool: one form's open groups are not the next one's.
        items(r.tool.groups, key = { r.tool.name + "/" + it.name }) { g ->
            val shown = g.options.filter { it.shown(r.values) }
            if (shown.isEmpty()) return@items
            if (g.name.isBlank()) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                shown.forEach { key(it.name) { Field(model, it, r.values) } }
            } else Card(Modifier.fillMaxWidth()) {
                var open by rememberSaveable { mutableStateOf(
                    (!g.advanced && !r.tool.foldGroups) || g.name in r.tool.openGroups) }
                Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(g.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Icon(if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                         if (open) "Fold" else "Unfold")
                }
                if (open) Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                                 verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    shown.forEach { key(it.name) { Field(model, it, r.values) } }
                }
            }
        }
    }
    Button(onClick = { model.tools.look() }, modifier = Modifier.fillMaxWidth().padding(14.dp)) {
        Text(if (r.tool.settings) r.tool.runLabel.ifBlank { "Save" }
             else r.tool.runLabel.ifBlank { "Check the list" })
    }
}

/** One box, drawn from what the server says it is. */
@Composable
private fun Field(model: AppViewModel, o: ToolOption, values: Map<String, String>) {
    val value = values[o.name].orEmpty()
    val on = !o.locked(values)
    var help by remember { mutableStateOf(false) }
    fun set(v: String) = model.tools.set(o.name, v)

    @Composable fun Label() {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(o.label, modifier = Modifier.weight(1f))
            if (o.help.isNotBlank()) TextButton(onClick = { help = !help }) { Text(if (help) "Less" else "Help") }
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
                if (o.help.isNotBlank()) TextButton(onClick = { help = !help }) { Text(if (help) "Less" else "Help") }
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
                OutlinedTextField(value, ::set, enabled = on, singleLine = true, modifier = Modifier.fillMaxWidth(),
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
        if (help) Line(o.help)
        if (!on) Line("Decided by another choice above.")
    }
}

@Composable
private fun Places(model: AppViewModel, o: ToolOption, value: String, on: Boolean,
                   label: @Composable () -> Unit, set: (String) -> Unit) {
    val many = o.many || o.kind == "folders"
    val chosen = value.lines().map { it.trim() }.filter { it.isNotEmpty() }
    var picking by remember { mutableStateOf(false) }
    label()
    chosen.forEach { p ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(p, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = { set((chosen - p).joinToString("\n")) }, enabled = on) {
                Icon(Icons.Filled.Close, "Remove $p")
            }
        }
    }
    OutlinedButton(onClick = { picking = true }, enabled = on) {
        Text(when {
            o.kind == "file" -> if (chosen.isEmpty()) "Choose a file" else "Choose another file"
            chosen.isEmpty() -> "Choose a folder"
            many -> "Add a folder"
            else -> "Choose another folder"
        })
    }
    if (picking) FolderPicker(o.label, if (o.kind == "file") "" else chosen.lastOrNull().orEmpty(),
        files = o.kind == "file",
        look = { model.tools.browse(it, if (o.kind == "file") o.suffixes else emptyList()) },
        onDismiss = { picking = false }) { got ->
        picking = false
        set(if (many) (chosen + got).distinct().joinToString("\n") else got)
    }
}

// ================================================================== check the list

private const val PAGE = 200

@Composable
private fun PlanList(model: AppViewModel, r: ToolRun, p: PlanView, modifier: Modifier) {
    var many by remember(r.id) { mutableStateOf(PAGE) }
    val nothing = p.rows.isEmpty()
    LazyColumn(modifier, contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (p.blocked.isNotBlank()) Text(p.blocked, color = MaterialTheme.colorScheme.error)
                else if (p.writes) {
                    Text(if (nothing) "Nothing to do." else p.headline, style = MaterialTheme.typography.titleMedium)
                    if (!nothing) {
                        if (p.from.isNotBlank()) Line("From ${p.from}")
                        p.into.forEach { (what, where) -> Line(listOf(what, where).filter { it.isNotBlank() }.joinToString(": ")) }
                        if (p.risk.isNotBlank()) Text(p.risk, style = MaterialTheme.typography.bodyMedium)
                        if (p.undo.isNotBlank()) Line(p.undo)
                    }
                }
                p.stats.forEach { (what, n) -> Row { Line(what, Modifier.weight(1f)); Line(n) } }
                p.notes.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
                p.errors.forEach { Text(it, color = MaterialTheme.colorScheme.error) }
                if (p.moreOnPage) TextButton(onClick = { model.fullPage(r.tool.name) }) {
                    Text("See the charts on the server's page")
                }
            }
        }
        items(p.rows.take(many)) { row ->
            Column(Modifier.fillMaxWidth()) {
                Text(row.name)
                if (row.detail.isNotBlank()) Line(row.detail)
                row.act?.let { a ->
                    TextButton(onClick = { model.tools.open(a.task, mapOf(a.option to a.value), look = true) }) { Text(a.label) }
                }
                HorizontalDivider()
            }
        }
        if (p.rows.size > many) item {
            TextButton(onClick = { many += PAGE }) { Text("Show more of the ${"%,d".format(p.rows.size)}") }
        }
        if (p.skipped.isNotEmpty()) {
            item { Text("Left alone", style = MaterialTheme.typography.titleSmall) }
            items(p.skipped.take(PAGE)) { (what, why) -> Text(what); Line(why) }
            if (p.skipped.size > PAGE) item { Line("and ${"%,d".format(p.skipped.size - PAGE)} more") }
        }
    }
    // Only what writes has something to apply. A report is already the answer.
    if (p.writes && !nothing && p.blocked.isBlank())
        Surface(tonalElevation = 3.dp) {
            Button(onClick = { model.tools.apply() }, modifier = Modifier.fillMaxWidth().padding(14.dp)) { Text(p.button) }
        }
}

// ================================================================== what happened

@Composable
private fun Outcome(model: AppViewModel, r: ToolRun, res: ToolResult, modifier: Modifier) {
    LazyColumn(modifier, contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            Text(when {
                res.cancelled -> "Stopped after ${"%,d".format(res.done)}."
                r.tool.settings -> "Saved."
                else -> "${"%,d".format(res.done)} done" + if (res.failed > 0) ", ${"%,d".format(res.failed)} failed." else "."
            }, style = MaterialTheme.typography.titleMedium)
        }
        items(res.stats) { (what, n) -> Row { Line(what, Modifier.weight(1f)); Line(n) } }
        items(res.details.take(500)) { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (res.photosIn.isNotBlank()) OutlinedButton(onClick = { model.seeFolder(res.photosIn) }) { Text("See the photos") }
        if (res.undo.isNotBlank()) OutlinedButton(onClick = {
            model.tools.open("undo", mapOf("no" to res.undo), look = true) }) { Text("Put it back") }
    }
    Button(onClick = { model.toolBack() }, modifier = Modifier.fillMaxWidth().padding(14.dp)) { Text("Done") }
}
