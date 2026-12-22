package com.photomanager.client.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.photomanager.client.ToolsState

/**
 * Walk to a folder (or a file) and choose it. Full screen: a path is long and
 * a dialog's width of it is the part that is the same for every folder.
 */
@Composable
fun FolderPicker(
    title: String, start: String, files: Boolean = false,
    look: suspend (String) -> ToolsState.Places,
    onDismiss: () -> Unit, onPick: (String) -> Unit,
) {
    var at by remember { mutableStateOf(start) }
    var shown by remember { mutableStateOf<ToolsState.Places?>(null) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(at) {
        loading = true
        var got = look(at)
        // A remembered folder that has gone since: begin at the top instead.
        if (got.error.isNotBlank() && got.items.isEmpty() && at == start && at.isNotBlank()) got = look("")
        shown = got; loading = false
    }
    val s = shown
    val up = s?.parent?.takeIf { it != s.path }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BackHandler(enabled = up != null) { at = up.orEmpty() }
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { at = up.orEmpty() }, enabled = up != null) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Up a folder")
                    }
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleMedium)
                        Line(s?.path.orEmpty())
                    }
                    IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "Close") }
                }
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (s != null && s.error.isNotBlank())
                    Text(s.error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(12.dp))
                LazyColumn(Modifier.weight(1f)) {
                    if (s != null && s.items.isEmpty() && !loading && s.error.isBlank())
                        item { Line(if (files) "Nothing to choose here." else "No folders inside.", Modifier.padding(16.dp)) }
                    items(s?.items.orEmpty(), key = { it.path }) { p ->
                        Row(Modifier.fillMaxWidth().clickable(enabled = !loading) {
                                if (p.file) onPick(p.path) else at = p.path
                            }.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (p.file) Icons.AutoMirrored.Filled.InsertDriveFile else Icons.Filled.Folder, null)
                            Gap(12.dp)
                            Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (!files) Button(onClick = { onPick(s!!.path) },
                                   enabled = !loading && !s?.path.isNullOrBlank() && s?.error.isNullOrBlank(),
                                   modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                    Text("Use " + s?.path.orEmpty().trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')
                        .ifBlank { "this folder" }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
