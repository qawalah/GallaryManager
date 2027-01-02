package com.photomanager.client.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.photomanager.client.AppViewModel
import com.photomanager.client.Entry
import com.photomanager.client.data.Words

/**
 * The files themselves, and moving them about: press and hold to pick, then
 * copy, move, rename or delete. The library's File explorer opens here.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun BrowseScreen(model: AppViewModel, modifier: Modifier = Modifier) {
    val folder by model.folder.collectAsStateWithLifecycle()
    val status by model.status.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val kept by model.prefs.now.collectAsStateWithLifecycle()

    val picked by model.files.picked.collectAsStateWithLifecycle()
    val fetching by model.batch.collectAsStateWithLifecycle()
    val carrying by model.files.carrying.collectAsStateWithLifecycle()
    var making by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf<String?>(null) }
    var onFolders by remember { mutableStateOf<List<String>?>(null) }
    var carry by remember { mutableStateOf<Boolean?>(null) }          // true is move, false is copy
    // What was picked in one folder is not to be moved by a press in another.
    LaunchedEffect(folder.path) { model.files.clear() }
    BackHandler(enabled = picked.isNotEmpty()) { model.files.clear() }

    Column(modifier.fillMaxSize()) {

        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { model.up() }, enabled = folder.parent.isNotEmpty()) {
                Icon(Ico.Up, contentDescription = "Up one folder")
            }
            Column(Modifier.weight(1f)) {
                Text(Words.leafOf(folder.path),
                     style = MaterialTheme.typography.titleLarge,
                     maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (folder.path.isNotEmpty()) SignKey(Ico.Plus, "New folder") { making = true }
            IconButton(onClick = { model.openFolder(folder.path) }) {
                Icon(Ico.Again, contentDescription = "Read it again")
            }
        }

        // Where you are, as a drop-down of every level above - and the server's
        // roots when there is nowhere else to be. A menu, not a row of chips.
        val places = if (folder.crumbs.isNotEmpty()) folder.crumbs else folder.roots
        if (places.isNotEmpty() || folder.path.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                                                                 verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).padding(end = 12.dp)) {
                if (places.isNotEmpty()) Pick(if (folder.crumbs.isNotEmpty()) "Go to" else "Start at",
                    places.lastOrNull()?.first.orEmpty(), places.map { it.first to it.second }) { model.openFolder(it) }
            }
            // While something is picked, the tools are offered for that, beside how much it is.
            if (folder.path.isNotEmpty() && picked.isEmpty()) ToolsKey { onFolders = listOf(folder.path) }
        }

        if (busy) FilmProgress(Modifier.fillMaxWidth())

        // After the listing, never before - it reads the front of every file in
        // the folder, and a listing that waited for it would look broken.
        if (status.isNotEmpty()) {
            val bits = buildList {
                status["photos"]?.takeIf { it > 0 }?.let { add("$it photos") }
                status["rated"]?.takeIf { it > 0 }?.let { add("$it rated") }
                status["located"]?.takeIf { it > 0 }?.let { add("$it placed") }
                status["undated"]?.takeIf { it > 0 }?.let { add("$it with no date") }
                status["raws"]?.takeIf { it > 0 }?.let { add("$it RAW") }
                status["videos"]?.takeIf { it > 0 }?.let { add("$it video") }
            }
            if (bits.isNotEmpty()) Text(
                bits.joinToString("   ·   "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }

        LazyVerticalGrid(
            columns = GridCells.Adaptive((kept.tiles.dp + 8).dp),
            contentPadding = PaddingValues(bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            // Folders full width, because a folder is a place and a photograph
            // is a thing, and a grid that mixes them reads as neither.
            items(folder.folders, key = { it.path },
                  span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { f ->
                Row(Modifier.fillMaxWidth()
                        .combinedClickable(onClick = { if (picked.isEmpty()) model.openFolder(f.path) else model.files.pick(f.path) },
                                           onLongClick = { model.files.pick(f.path) }, onLongClickLabel = "Pick")
                        .padding(vertical = 14.dp, horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Ico.Folder, contentDescription = null,
                         tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(12.dp))
                    Text(f.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                         modifier = Modifier.weight(1f))
                    if (f.path in picked) PencilMark(Mark.TICK, Modifier.size(22.dp), width = 2.5.dp)
                }
            }

            itemsIndexed(folder.pictures) { index, p ->
                Box(Modifier.aspectRatio(1f)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .combinedClickable(onClick = { if (picked.isEmpty()) model.openViewer(com.photomanager.client.Source.FILES, index)
                                                       else model.files.pick(p.path) },
                                           onLongClick = { model.files.pick(p.path) }, onLongClickLabel = "Pick")
                        .semantics { contentDescription = p.name + if (p.path in picked) ", picked" else "" }) {
                    Thumb(model, p.path, "m", Modifier.fillMaxSize())
                    if (p.isVideo) PlayMark(Modifier.align(Alignment.Center))
                    if (p.kind == "raw") RawMark(Modifier.align(Alignment.TopEnd))
                    if (p.path in picked) PencilMark(Mark.LOOP, Modifier.fillMaxSize().padding(3.dp), width = 3.5.dp, under = Color(0x99FFFFFF))
                }
            }
            if (folder.folders.isEmpty() && folder.pictures.isEmpty() && !busy && folder.path.isNotEmpty()) item(
                span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                Empty(Thing.ARCHIVE, "Nothing to show in this folder")
            }

            // Everything else in the folder, by name. A file manager that hides files is not one.
            items(folder.files.filterNot { it.showable }, key = { it.path },
                  span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { f ->
                Row(Modifier.fillMaxWidth()
                        .combinedClickable(onClick = { model.files.pick(f.path) }, onLongClick = { model.files.pick(f.path) })
                        .padding(vertical = 12.dp, horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Ico.Page, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Gap(12.dp)
                    Text(f.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (f.path in picked) PencilMark(Mark.TICK, Modifier.size(22.dp), width = 2.5.dp)
                    else if (f.size > 0) Line(Words.readableSize(f.size))
                }
            }
        }

        val c = carrying
        if (c != null) Surface(color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.topRule(MaterialTheme.colorScheme.outlineVariant).padding(horizontal = 14.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text((if (c.move) "Moving" else "Copying") + if (c.total > 0) " ${c.done} of ${c.total}" else "", Modifier.weight(1f))
                    TextButton(onClick = { model.files.stop() }) { Text("Stop") }
                }
                FilmProgress(progress = { if (c.total == 0) 0f else c.done / c.total.toFloat() }, modifier = Modifier.fillMaxWidth())
            }
        }
        else if (fetching?.running == true) Surface(color = MaterialTheme.colorScheme.surface) {
            Row(Modifier.topRule(MaterialTheme.colorScheme.outlineVariant).padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("${fetching!!.label}: ${fetching!!.done} of ${fetching!!.total}", Modifier.weight(1f))
                TextButton(onClick = { model.stop() }) { Text("Stop") }
            }
        }
        else if (picked.isNotEmpty()) Surface(color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.topRule(MaterialTheme.colorScheme.outlineVariant).padding(horizontal = 14.dp, vertical = 8.dp),
                   verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${picked.size} picked", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    // A tool takes folders. With a file among them there is none that takes all that was picked.
                    val dirs = folder.folders.map { it.path }.filter { it in picked }
                    if (dirs.size == picked.size) ToolsKey { onFolders = dirs }
                    TextButton(onClick = { model.files.clear() }) { Text("Clear") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SideKey(onClick = { carry = false }) { Text("Copy") }
                    SideKey(onClick = { carry = true }) { Text("Move") }
                    if (picked.size == 1) SideKey(onClick = { naming = picked.first() }) { Text("Rename") }
                    // A folder is not something another app can take.
                    if (folder.folders.none { it.path in picked }) SignKey(Ico.Share, "Share") { model.share(picked.toList()) }
                    SignKey(Ico.Trash, "Delete", tint = MaterialTheme.colorScheme.error) { model.files.delete() }
                }
            }
        }
    }

    onFolders?.let { FolderTools(model, it) { onFolders = null } }
    carry?.let { move ->
        FolderPicker(if (move) "Move to" else "Copy to", folder.path, look = { model.tools.browse(it) }, make = model.tools::makeFolder, onDismiss = { carry = null }) { into ->
            carry = null; model.files.carry(into, move)
        }
    }
    if (making) Named("New folder", "", "Make it", { making = false }) { model.files.newFolder(folder.path, it) }
    naming?.let { path -> Named("Rename", Words.leafOf(path), "Rename", { naming = null }) { model.files.rename(path, it) } }
}

@Composable
internal fun Named(title: String, was: String, yes: String, onDismiss: () -> Unit, onYes: (String) -> Unit) {
    var name by remember { mutableStateOf(was) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) },
        text = { TextBox(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true) },
        confirmButton = { TextButton(enabled = name.isNotBlank() && name != was, onClick = { onDismiss(); onYes(name.trim()) }) { Text(yes) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

/** Compose has no indexed `items` for grids in every version; this is one. */
private fun androidx.compose.foundation.lazy.grid.LazyGridScope.itemsIndexed(
    list: List<Entry>,
    itemContent: @Composable (Int, Entry) -> Unit,
) {
    items(count = list.size, key = { list[it].path }) { index ->
        itemContent(index, list[index])
    }
}
