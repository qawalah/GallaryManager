package com.photomanager.client.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.photomanager.client.AppViewModel
import com.photomanager.client.Where
import com.photomanager.client.data.Light
import com.photomanager.client.data.Opens
import com.photomanager.client.data.Tiles
import com.photomanager.client.data.ZoomBy
import com.photomanager.client.phone.Locate
import kotlinx.coroutines.launch

/**
 * Two kinds of setting, and they are kept apart: what this app keeps on this
 * phone, and what the library showing keeps about itself. The second is the
 * server's own list in the server's own sections, so a setting added there is
 * here the same day.
 */
@Composable
fun SettingsScreen(model: AppViewModel, modifier: Modifier = Modifier) {
    val kept by model.prefs.now.collectAsStateWithLifecycle()
    val showing by model.server.collectAsStateWithLifecycle()
    val known by model.known.collectAsStateWithLifecycle()
    val tools by model.tools.list.collectAsStateWithLifecycle()
    val send by model.transfer.settings.collectAsStateWithLifecycle()

    var lesson by remember { mutableStateOf(false) }
    if (lesson) ScrubberLesson(kept.zoomBy) { lesson = false; model.prefs.change { it.copy(lessonSeen = true) } }

    LazyColumn(modifier.fillMaxSize().testTag("settings"), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp),
               verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Head("Settings") { model.back() } }
        item {
            Section("This app") {
                Asked("Look", kept.look.words, Light.entries.map { it.words to it }) { v -> model.prefs.change { it.copy(look = v) } }
                Asked("Opens on", kept.opens.words, Opens.entries.map { it.words to it }) { v -> model.prefs.change { it.copy(opens = v) } }
                Asked("Photo size", kept.tiles.words, Tiles.entries.map { it.words to it }) { v -> model.prefs.change { it.copy(tiles = v) } }
                RawsShown(kept.raws) { model.showRaws(it) }
                Pictures(model)
            }
        }
        item {
            Section("Home screen") {
                kept.homeOrder.forEachIndexed { i, p ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        val on = p !in kept.homeOff
                        Row(Modifier.weight(1f).heightIn(min = 48.dp).toggleable(on, role = Role.Switch) { yes ->
                                model.prefs.change { it.copy(homeOff = if (yes) it.homeOff - p else it.homeOff + p) }
                            }, verticalAlignment = Alignment.CenterVertically) {
                            Text(p.words, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).padding(end = 12.dp))
                            Switch(checked = on, onCheckedChange = null)
                        }
                        SignKey(Ico.Up, "Move ${p.words} up", enabled = i > 0) { model.prefs.change { it.up(p) } }
                    }
                }
            }
        }
        item {
            Doors("Libraries and transfer") {
                val away = known.count { !it.local }
                Door("Servers", when (away) { 0 -> "None yet"; 1 -> "1 server"; else -> "$away servers" }) { model.go(Where.SERVERS) }
                Door("Camera", "Port ${send.ftpPort}, " + if (send.locating == Locate.NEVER) "locations off" else "locations on") { model.go(Where.CAMERA) }
                Door("Phone backup", if (send.auto) "Every hour" else "By hand") { model.go(Where.BACKUP) }
                Door("Synced folders", if (send.sync) "On" else "Off", last = true) { model.go(Where.SYNC) }
            }
        }
        item {
            Section("Date bar") {
                Line("How dragging along the date bar on the Timeline goes from years into months and days.")
                Asked("Zoom by", kept.zoomBy.words, ZoomBy.entries.map { it.words to it }) { v -> model.prefs.change { it.copy(zoomBy = v) } }
                if (kept.zoomBy != ZoomBy.PULL) Asked("Hold for", "${kept.holdMs} ms", (250..1200 step 50).map { "$it ms" to it }) { v -> model.prefs.change { it.copy(holdMs = v) } }
                SideKey(onClick = { lesson = true }) { Text("See how the date bar works") }
            }
        }
        item {
            Column(Modifier.padding(top = 18.dp)) {
                Text("On ${showing?.name.orEmpty()}", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
                Line("Kept by the library itself, for everybody who opens it.", Modifier.padding(top = 2.dp))
                if (tools.loading) FilmProgress(Modifier.fillMaxWidth().padding(top = 10.dp))
                if (tools.error.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
                    Trouble(tools.error, Modifier.weight(1f))
                    TextButton(onClick = { model.tools.load() }) { Text("Try again") }
                }
            }
        }
        items(tools.settings, key = { "section:" + it.label }) { f ->
            Doors(f.label) {
                f.tools.forEachIndexed { i, t -> Door(t.title, t.line, last = i == f.tools.lastIndex) { model.openTool(t) } }
            }
        }
        item {
            Line("App ${com.photomanager.client.BuildConfig.VERSION_NAME}" +
                 (showing?.release?.takeIf { it.isNotBlank() }?.let { "  ·  server $it" } ?: ""), Modifier.padding(top = 8.dp))
        }
    }
}

/** A choice with its name beside it, so three of them read as a list and not as three keys. */
@Composable
private fun <T> Asked(label: String, now: String, all: List<Pair<String, T>>, onPick: (T) -> Unit) =
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).padding(end = 12.dp))
        Pick("", now, all) { onPick(it) }
    }

/** The same switch in App settings and in Filter. */
@Composable
fun RawsShown(on: Boolean, set: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(on, role = Role.Switch, onValueChange = set),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text("Show RAW files", style = MaterialTheme.typography.titleMedium)
            Line("In Photos, Albums and Folders, each beside its photo")
        }
        Switch(checked = on, onCheckedChange = null)
    }

/** The small pictures kept on the phone so a grid seen before is there at once. */
@Composable
private fun Pictures(model: AppViewModel) {
    val scope = rememberCoroutineScope()
    var held by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(Unit) { held = model.picturesKept() }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text("Saved previews", style = MaterialTheme.typography.titleMedium)
            Line(held?.let { if (it < 1000) "None" else com.photomanager.client.data.Words.readableSize(it) } ?: "Counting")
        }
        SideKey(onClick = { scope.launch { model.forgetPictures(); held = model.picturesKept() } }, enabled = (held ?: 0) >= 1000) { Text("Clear") }
    }
}

@Composable
private fun Doors(title: String, content: @Composable () -> Unit) = Panel(Modifier.fillMaxWidth()) {
    Text(title, style = MaterialTheme.typography.titleLarge,
         modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp).semantics { heading() })
    content()
}

/** A line that leads to a page of its own, saying what is set there now. */
@Composable
private fun Door(title: String, line: String, last: Boolean = false, onOpen: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen).heightIn(min = 56.dp)
            .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (line.isNotBlank()) Line(line, Modifier.padding(top = 1.dp))
        }
        Icon(Ico.Forward, null, Modifier.padding(start = 8.dp))
    }
    if (!last) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
}
