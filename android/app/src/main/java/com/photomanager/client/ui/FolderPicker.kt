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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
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
    /** Makes a folder in the one shown and answers its path. Without it there is no New folder. */
    make: (suspend (String, String) -> String)? = null,
    onDismiss: () -> Unit, onPick: (String) -> Unit,
) {
    var at by remember { mutableStateOf(start) }
    var shown by remember { mutableStateOf<ToolsState.Places?>(null) }
    var loading by remember { mutableStateOf(true) }
    var naming by remember { mutableStateOf(false) }
    var trouble by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    LaunchedEffect(at) {
        loading = true; trouble = ""
        var got = look(at)
        // A remembered folder that has gone since: begin at the top instead.
        if (got.error.isNotBlank() && got.items.isEmpty() && at == start && at.isNotBlank()) got = look("")
        shown = got; loading = false
    }
    val s = shown
    val up = s?.parent?.takeIf { it != s.path }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BackHandler(enabled = up != null) { at = up.orEmpty() }
        if (naming && make != null && s != null) Named("New folder", "", "Make it", { naming = false }) { name ->
            scope.launch {
                loading = true; trouble = ""
                // Made, it is opened: it is the one that was wanted.
                try { at = make(s.path, name) }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { trouble = e.message ?: "It could not be made." ; loading = false }
            }
        }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.safeDrawingPadding()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { at = up.orEmpty() }, enabled = up != null) {
                        Icon(Ico.Back, "Up a folder")
                    }
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleLarge)
                        Line(s?.path.orEmpty())
                    }
                    if (make != null && !files && !s?.path.isNullOrBlank() && s?.error.isNullOrBlank())
                        SignKey(Ico.Plus, "New folder") { naming = true }
                    IconButton(onClick = onDismiss) { Icon(Ico.Close, "Close") }
                }
                if (loading) FilmProgress(Modifier.fillMaxWidth())
                if (s != null && s.error.isNotBlank())
                    Trouble(s.error, Modifier.padding(16.dp))
                if (trouble.isNotBlank()) Trouble(trouble, Modifier.padding(16.dp))
                LazyColumn(Modifier.weight(1f)) {
                    if (s != null && s.items.isEmpty() && !loading && s.error.isBlank())
                        item { Line(if (files) "Nothing to choose here." else "No folders inside.", Modifier.padding(16.dp)) }
                    items(s?.items.orEmpty(), key = { it.path }) { p ->
                        Row(Modifier.fillMaxWidth().clickable(enabled = !loading) {
                                if (p.file) onPick(p.path) else at = p.path
                            }.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (p.file) Ico.Page else Ico.Folder, null)
                            Gap(12.dp)
                            Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (!files) MainKey(onClick = { onPick(s!!.path) },
                                   enabled = !loading && !s?.path.isNullOrBlank() && s?.error.isNullOrBlank(),
                                   modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                    Text("Use " + s?.path.orEmpty().trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')
                        .ifBlank { "this folder" }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
