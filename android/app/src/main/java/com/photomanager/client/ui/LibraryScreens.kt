package com.photomanager.client.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.photomanager.client.AppViewModel
import com.photomanager.client.Source
import com.photomanager.client.data.Pic
import com.photomanager.client.data.Words


// ===================================================================== Photos

/**
 * The whole library as one grid, newest first, with headings - asked for 120
 * at a time as the end comes into view. The headings come from the server's
 * view of everything that matched, not from the page in hand.
 */
@Composable
fun PhotosScreen(model: AppViewModel, modifier: Modifier = Modifier) {
    val grid by model.grid.collectAsStateWithLifecycle()
    val selected by model.selected.collectAsStateWithLifecycle()
    val batch by model.batch.collectAsStateWithLifecycle()
    var filtering by remember { mutableStateOf(false) }
    var tagging by remember { mutableStateOf(false) }
    val state = rememberLazyGridState()

    BackHandler(enabled = selected.isNotEmpty()) { model.clearSelection() }
    BackHandler(enabled = selected.isEmpty() && grid.album.isNotEmpty()) { model.closeAlbum() }

    LaunchedEffect(state, grid.items.size) {
        snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last -> if (last >= state.layoutInfo.totalItemsCount - 30) model.loadPhotos(false) }
    }

    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = if (grid.album.isEmpty()) 12.dp else 0.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (grid.album.isNotEmpty()) {
                SignKey(Ico.Back, "Back to albums") { model.closeAlbum() }
                Text(grid.albumTitle, style = MaterialTheme.typography.titleLarge,
                     modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                Pick("", if (grid.by == "date") "By date" else "By folder",
                     listOf("By date" to "date", "By folder" to "folder")) { model.setBy(it) }
                Line(if (grid.total > 0 && !grid.filtered) "${"%,d".format(grid.total)} photos" else "",
                     Modifier.weight(1f).padding(horizontal = 12.dp))
            }
            Box(contentAlignment = Alignment.Center) {
                SignKey(Ico.Filter, "Filter", enabled = grid.album.isEmpty()) { filtering = true }
                if (grid.filtered) PencilMark(Mark.LOOP, Modifier.size(44.dp), width = 2.5.dp)
            }
        }
        if (grid.album.isNotEmpty()) Line("Filters are put aside inside an album - an album is its own question.",
                                          Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp))
        else if (grid.filtered) Row(Modifier.padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Line("${grid.total} match  ·  " + (listOfNotNull(
                grid.show.takeIf { it != com.photomanager.client.Show.ALL }?.words) +
                (if ("near_lat" in grid.ask) listOf("taken within ${grid.ask["within_km"]?.toDoubleOrNull()?.let { if (it < 1) "${(it * 1000).toInt()} m" else "${it.toInt()} km" }} of there") else emptyList()) +
                grid.ask.filterKeys { it !in setOf("near_lat", "near_lon", "within_km") }.map { (k, v) -> "$k: $v" }).joinToString(", "), Modifier.weight(1f))
            TextButton(onClick = { model.clearFilters() }) { Text("Clear") }
        }
        if (grid.error.isNotBlank()) Trouble(grid.error, Modifier.padding(16.dp))

        Box(Modifier.weight(1f)) {
            PicGrid(model, grid.items, Source.PHOTOS, selected, state,
                    heading = { p -> grid.groups[p.group]?.let { it.label to "${it.count}" } ?: (p.group to "") }) {
                if (grid.loading) item(span = { GridItemSpan(maxLineSpan) }) {
                    FilmProgress(Modifier.fillMaxWidth().padding(16.dp))
                } else if (grid.items.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                    if (grid.filtered) Empty(Thing.LOUPE, "Nothing matches", "Take one of the filters off to see more.") {
                        SideKey(onClick = { model.clearFilters() }, Modifier.padding(top = 8.dp)) { Text("Clear the filters") }
                    } else Empty(Thing.CANISTER, "No photos here yet")
                }
            }
        }
        if (selected.isNotEmpty() || batch != null)
            SelectionBar(model, selected.size, batch) { tagging = true }
    }

    if (filtering) FilterSheet(model) { filtering = false }
    if (tagging) TagSheet(model.tagWords(), emptyList(), many = true,
                          onAdd = { w -> tagging = false; model.markSelected("Tagging") { api, p -> api.tag(p, w) } },
                          onRemove = { w -> tagging = false; model.markSelected("Untagging") { api, p -> api.untag(p, w) } },
                          onDismiss = { tagging = false })
}

/** A contact sheet: the photos close together, and a strip of film with its name wherever the group changes. */
@Composable
fun PicGrid(
    model: AppViewModel,
    items: List<Pic>,
    source: Source,
    selected: Set<String>,
    state: androidx.compose.foundation.lazy.grid.LazyGridState,
    heading: ((Pic) -> Pair<String, String>)? = null,
    before: (LazyGridScope.() -> Unit)? = null,
    after: LazyGridScope.() -> Unit = {},
) {
    val kept by model.prefs.now.collectAsStateWithLifecycle()
    LazyVerticalGrid(GridCells.Adaptive(kept.tiles.dp.dp), state = state, modifier = Modifier.fillMaxSize(),
                     contentPadding = PaddingValues(bottom = 24.dp),
                     horizontalArrangement = Arrangement.spacedBy(3.dp),
                     verticalArrangement = Arrangement.spacedBy(3.dp)) {
        before?.invoke(this)
        @Composable
        fun tile(p: Pic, i: Int) = PicTile(model, p, p.path in selected, selected.isNotEmpty(),
                                           onOpen = { model.openViewer(source, i) },
                                           onPick = { model.select(p.path) })
        if (heading == null) {
            itemsIndexed(items, key = { _, p -> p.path }) { i, p -> tile(p, i) }
        } else {
            // A heading wherever the group changes; the index handed to the
            // viewer is still the photograph's place in the one list.
            var start = 0
            while (start < items.size) {
                val g = items[start].group
                var end = start
                while (end < items.size && items[end].group == g) end++
                val first = items[start]
                val from = start
                item(key = "h:$g:$from", span = { GridItemSpan(maxLineSpan) }) {
                    val (words, count) = heading(first)
                    Rebate(words, count, Modifier.padding(top = if (from == 0) 0.dp else 16.dp, bottom = 1.dp))
                }
                items(end - start, key = { k -> items[from + k].path }) { k -> tile(items[from + k], from + k) }
                start = end
            }
        }
        after()
    }
}

// ===================================================================== Albums

/** Each album is a small stack of slides with its newest photo on top. */
@Composable
fun AlbumsScreen(model: AppViewModel, modifier: Modifier = Modifier) {
    val albums by model.albums.collectAsStateWithLifecycle()
    val t = LocalTable.current
    LazyVerticalGrid(GridCells.Adaptive(150.dp), modifier.fillMaxSize(),
                     contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 28.dp),
                     horizontalArrangement = Arrangement.spacedBy(18.dp),
                     verticalArrangement = Arrangement.spacedBy(22.dp)) {
        if (albums.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Empty(Thing.STAMP, "No albums yet", "They fill themselves as photos are rated and tagged.")
        }
        items(albums.size) { i ->
            val a = albums[i]
            Column(Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button) { model.openAlbum(a) }) {
                Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                    // The ones underneath, squared up and a little to one side.
                    val card = RoundedCornerShape(6.dp)
                    if (a.count > 2) Box(Modifier.fillMaxSize().padding(start = 12.dp, bottom = 12.dp).background(t.mount, card).border(1.dp, t.mountEdge, card))
                    if (a.count > 1) Box(Modifier.fillMaxSize().padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 6.dp).background(t.mount, card).border(1.dp, t.mountEdge, card))
                    Box(Modifier.fillMaxSize().padding(end = 12.dp, top = 12.dp).background(t.mount, card).border(1.dp, t.mountEdge, card)
                            .padding(9.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                        if (a.cover.isNotBlank()) Thumb(model, a.cover, "m", Modifier.fillMaxSize())
                    }
                }
                Text(a.title, style = MaterialTheme.typography.titleMedium, maxLines = 1,
                     overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                Line("${"%,d".format(a.count)}  ·  ${a.why}")
            }
        }
    }
}

// ===================================================================== Folders

/**
 * A folder you walk into: where you are, the folders here with a cover and a
 * count, and the photographs in THIS folder. Not the timeline sorted by folder,
 * which cannot say a folder has sub-folders until you have scrolled past
 * everything in it.
 */
@Composable
fun FoldersScreen(model: AppViewModel, modifier: Modifier = Modifier) {
    val view by model.inside.collectAsStateWithLifecycle()
    val selected by model.selected.collectAsStateWithLifecycle()
    val batch by model.batch.collectAsStateWithLifecycle()
    var tagging by remember { mutableStateOf(false) }
    var onFolder by remember { mutableStateOf<String?>(null) }
    val state = rememberLazyGridState()
    val i = view.inside

    BackHandler(enabled = selected.isNotEmpty()) { model.clearSelection() }
    BackHandler(enabled = selected.isEmpty() && i != null && (i.up.isNotEmpty() ||
                         (i.atTop && i.roots > 1 && view.path.isNotEmpty()))) { model.insideUp() }

    LaunchedEffect(state, i?.items?.size) {
        snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last -> if (last >= state.layoutInfo.totalItemsCount - 30) model.openInside(view.path, more = true) }
    }

    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            SignKey(Ico.Back, "Up a folder",
                    enabled = i != null && (i.up.isNotEmpty() || (i.atTop && i.roots > 1 && view.path.isNotEmpty()))) { model.insideUp() }
            // The end of the way is the folder that is open, so that is the part in sight.
            val way = rememberLazyListState()
            LaunchedEffect(i?.where) { i?.crumbs?.size?.takeIf { it > 0 }?.let { way.scrollToItem(it - 1) } }
            LazyRow(Modifier.weight(1f), way, verticalAlignment = Alignment.CenterVertically) {
                val crumbs = i?.crumbs.orEmpty()
                items(crumbs.size) { n ->
                    val c = crumbs[n]
                    if (n > 0) Icon(Ico.Forward, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { model.openInside(c.path) }) { Text(c.name, maxLines = 1) }
                }
            }
            // Above several trees there is no folder open to run anything on.
            if (!i?.where.isNullOrBlank()) ToolsKey { onFolder = i?.where }
            SignKey(Ico.Again, "Again") { model.openInside(view.path) }
        }
        if (view.loading && i == null) FilmProgress(Modifier.fillMaxWidth())
        if (view.error.isNotBlank()) Trouble(view.error, Modifier.padding(16.dp))
        Box(Modifier.weight(1f)) {
            PicGrid(model, i?.items.orEmpty(), Source.FOLDERS, selected, state, before = {
                val folders = i?.folders.orEmpty()
                items(folders.size, span = { GridItemSpan(maxLineSpan) }) { n ->
                    val f = folders[n]
                    Row(Modifier.fillMaxWidth().clickable { model.openInside(f.path) }.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        FolderWith(model, f.cover)
                        Gap(16.dp)
                        Column(Modifier.weight(1f)) {
                            Text(f.name, style = MaterialTheme.typography.titleMedium)
                            Line(Words.inFolder(f.photos, f.videos, f.newest))
                        }
                    }
                }
                if (folders.isNotEmpty() && i?.items?.isNotEmpty() == true)
                    item(span = { GridItemSpan(maxLineSpan) }) { Rebate("In this folder", "${if (i.total > 0) i.total else i.items.size}", Modifier.padding(top = 10.dp, bottom = 1.dp)) }
            })
        }
        if (selected.isNotEmpty() || batch != null)
            SelectionBar(model, selected.size, batch) { tagging = true }
    }
    onFolder?.let { FolderTools(model, listOf(it)) { onFolder = null } }
    if (tagging) TagSheet(model.tagWords(), emptyList(), many = true,
                          onAdd = { w -> tagging = false; model.markSelected("Tagging") { api, p -> api.tag(p, w) } },
                          onRemove = { w -> tagging = false; model.markSelected("Untagging") { api, p -> api.untag(p, w) } },
                          onDismiss = { tagging = false })
}
