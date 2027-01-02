package com.photomanager.client.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.photomanager.client.AppViewModel
import com.photomanager.client.data.Tools
import com.photomanager.client.data.Words

/** What can be done here, offered where the folder is open. */
@Composable
internal fun ToolsKey(modifier: Modifier = Modifier, onClick: () -> Unit) =
    SideKey(onClick, modifier.testTag("folder tools")) { Icon(Ico.Box, null, Modifier.size(20.dp)); Gap(8.dp); Text("Tools") }

/** More than a screen of them, and looking for one by name is quicker than reading. */
private const val LONG = 12

/**
 * The library's tools that take a folder, under the headings Tools uses. One pressed opens with these folders filled in,
 * at its set-up step: nothing is looked at or changed by the press.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FolderTools(model: AppViewModel, folders: List<String>, onDismiss: () -> Unit) {
    val all by model.tools.list.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { if (model.tools.list.value.families.isEmpty()) model.tools.load() }
    val fit = remember(all.families, folders.size) { Tools.forFolders(all.families, folders.size) }
    var finding by remember { mutableStateOf(false) }
    var find by remember { mutableStateOf("") }
    val want = find.trim()
    val shown = fit.mapNotNull { f ->
        val some = f.tools.filter { want.isEmpty() || it.title.contains(want, true) || it.line.contains(want, true) }
        if (some.isEmpty()) null else f.copy(tools = some)
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        ClockOnSheet()
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Line("Tools for")
                Text(if (folders.size == 1) Words.leafOf(folders[0]) else "${folders.size} folders",
                     style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
            }
            if (!finding && fit.sumOf { it.tools.size } > LONG) SignKey(Ico.Search, "Find a tool") { finding = true }
        }
        if (finding) TextBox(find, { find = it }, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                             label = { Text("Find a tool") }, singleLine = true)
        if (all.loading) FilmProgress(Modifier.fillMaxWidth())
        if (all.error.isNotBlank()) Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Trouble(all.error, Modifier.weight(1f))
            TextButton(onClick = { model.tools.load() }) { Text("Try again") }
        }
        LazyColumn(Modifier.weight(1f, fill = false).testTag("tools for a folder"), contentPadding = PaddingValues(bottom = 16.dp)) {
            shown.forEach { f ->
                item(key = "family:" + f.label) {
                    // The end of the box these come out of: its colour, as on Tools and across the top of the tool.
                    val t = LocalTable.current
                    Text(f.label, style = MaterialTheme.typography.titleMedium, color = t.onBox(f.tone),
                         modifier = Modifier.fillMaxWidth().background(t.box(f.tone)).padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() })
                }
                itemsIndexed(f.tools, key = { _, it -> f.label + "/" + it.name }) { n, tool ->
                    if (n > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    Column(Modifier.fillMaxWidth().clickable { onDismiss(); model.openToolOn(tool, folders) }.padding(horizontal = 16.dp, vertical = 13.dp)) {
                        Text(tool.title, style = MaterialTheme.typography.titleMedium)
                        if (tool.line.isNotBlank()) Line(tool.line, Modifier.padding(top = 2.dp))
                    }
                }
            }
            if (shown.isEmpty() && !all.loading && all.error.isBlank()) item {
                Line(if (want.isEmpty()) "No tool here takes " + (if (folders.size == 1) "a folder." else "several folders at once.") else "No tool called that.",
                     Modifier.padding(16.dp))
            }
        }
    }
}
