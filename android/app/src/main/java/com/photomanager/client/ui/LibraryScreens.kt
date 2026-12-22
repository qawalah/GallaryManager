package com.photomanager.client.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import com.photomanager.client.Where
import com.photomanager.client.data.Pic

// ===================================================================== Home

/**
 * The same tiles, meters and charts as the web app's Home, in the same order.
 * Charts are bars across rather than donuts: a donut at one hand's width is
 * five slices and a legend nobody can read. Every bar is a question - tap it
 * and the Photos grid asks it.
 */
@Composable
fun HomeScreen(model: AppViewModel, modifier: Modifier = Modifier) {
    val home by model.home.collectAsStateWithLifecycle()
    val server by model.server.collectAsStateWithLifecycle()
    val board = home.board

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp),
               verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(server?.name ?: "Home", style = MaterialTheme.typography.headlineSmall)
                    if (board != null && board.measured.isNotBlank()) Line("Counted ${board.measured}")
                }
                IconButton(onClick = { model.loadHome() }) { Icon(Icons.Filled.Refresh, "Count again") }
            }
            if (home.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (home.error.isNotBlank()) Text(home.error, color = MaterialTheme.colorScheme.error)
            if (board != null && !board.ready) Line("The index is still being built; these numbers will grow.")
        }
        if (board != null) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    board.tiles.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { t ->
                                Card(Modifier.weight(1f)) {
                                    Column(Modifier.padding(12.dp)) {
                                        Line(t.label)
                                        Text(t.value, style = MaterialTheme.typography.headlineSmall)
                                        if (t.note.isNotBlank()) Line(t.note)
                                    }
                                }
                            }
                            if (pair.size == 1) Box(Modifier.weight(1f))
                        }
                    }
                }
            }
            items(board.meters) { m ->
                Column {
                    Row { Text(m.label, modifier = Modifier.weight(1f)); Line("${m.have} of ${m.of}") }
                    LinearProgressIndicator(progress = { if (m.of == 0) 0f else m.have / m.of.toFloat() },
                                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                }
            }
            items(board.charts.filter { it.rows.isNotEmpty() }) { c ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(c.title, style = MaterialTheme.typography.titleSmall)
                        if (c.note.isNotBlank()) Line(c.note)
                        val top = c.rows.maxOf { it.count }.coerceAtLeast(1)
                        c.rows.forEach { b ->
                            Column(Modifier.fillMaxWidth()
                                       .clickable(enabled = b.ask.isNotEmpty()) { model.askPhotos(b.ask) }
                                       .padding(vertical = 2.dp)) {
                                Row {
                                    Text(b.label, modifier = Modifier.weight(1f), maxLines = 1,
                                         overflow = TextOverflow.Ellipsis,
                                         style = MaterialTheme.typography.bodyMedium)
                                    Line("${b.count}")
                                }
                                Box(Modifier.fillMaxWidth(b.count / top.toFloat()).height(6.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(MaterialTheme.colorScheme.primary))
                            }
                        }
                        if (c.more > 0) Line("and ${c.more} more")
                    }
                }
            }
        }
    }
}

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
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (grid.album.isNotEmpty()) {
                IconButton(onClick = { model.closeAlbum() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to albums")
                }
                Text(grid.albumTitle, style = MaterialTheme.typography.titleMedium,
                     modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                Text("Photos", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                Pick("", if (grid.by == "date") "By date" else "By folder",
                     listOf("By date" to "date", "By folder" to "folder")) { model.setBy(it) }
            }
            IconButton(onClick = { filtering = true }, enabled = grid.album.isEmpty()) {
                Icon(Icons.Filled.FilterList, "Filter",
                     tint = if (grid.filtered) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface)
            }
        }
        if (grid.album.isNotEmpty()) Line("Filters are put aside inside an album - an album is its own question.",
                                          Modifier.padding(horizontal = 14.dp))
        else if (grid.filtered) Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Line("${grid.total} match  ·  " + (listOfNotNull(
                grid.show.takeIf { it != com.photomanager.client.Show.ALL }?.words) +
                grid.ask.map { (k, v) -> "$k: $v" }).joinToString(", "), Modifier.weight(1f))
            TextButton(onClick = { model.clearFilters() }) { Text("Clear") }
        }
        if (grid.error.isNotBlank()) Text(grid.error, color = MaterialTheme.colorScheme.error,
                                          modifier = Modifier.padding(14.dp))

        Box(Modifier.weight(1f)) {
            PicGrid(model, grid.items, Source.PHOTOS, selected, state,
                    heading = { p -> grid.groups[p.group]?.let { "${it.label}  ·  ${it.count}" } ?: p.group }) {
                if (grid.loading) item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else if (grid.items.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                    Line("Nothing here." + if (grid.filtered) " Try fewer filters." else "",
                         Modifier.padding(20.dp))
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

/** A grid of photographs with a heading wherever the group changes. */
@Composable
fun PicGrid(
    model: AppViewModel,
    items: List<Pic>,
    source: Source,
    selected: Set<String>,
    state: androidx.compose.foundation.lazy.grid.LazyGridState,
    heading: ((Pic) -> String)? = null,
    before: (LazyGridScope.() -> Unit)? = null,
    after: LazyGridScope.() -> Unit = {},
) {
    LazyVerticalGrid(GridCells.Adaptive(104.dp), state = state, modifier = Modifier.fillMaxSize(),
                     contentPadding = PaddingValues(4.dp),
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
                    Text(heading(first), style = MaterialTheme.typography.titleSmall,
                         modifier = Modifier.padding(start = 4.dp, top = 10.dp, bottom = 4.dp))
                }
                items(end - start, key = { k -> items[from + k].path }) { k -> tile(items[from + k], from + k) }
                start = end
            }
        }
        after()
    }
}

// ===================================================================== Albums

@Composable
fun AlbumsScreen(model: AppViewModel, modifier: Modifier = Modifier) {
    val albums by model.albums.collectAsStateWithLifecycle()
    LazyVerticalGrid(GridCells.Adaptive(150.dp), modifier.fillMaxSize(),
                     contentPadding = PaddingValues(10.dp),
                     horizontalArrangement = Arrangement.spacedBy(10.dp),
                     verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text("Albums", style = MaterialTheme.typography.titleLarge)
        }
        if (albums.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Line("No albums yet. They fill themselves as photographs are rated and tagged.")
        }
        items(albums.size) { i ->
            val a = albums[i]
            Column(Modifier.clickable { model.openAlbum(a) }) {
                Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)) {
                    if (a.cover.isNotBlank()) Thumb(model, a.cover, "m", Modifier.fillMaxSize())
                }
                Text(a.title, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                     overflow = TextOverflow.Ellipsis)
                Line("${a.count}  ·  ${a.why}")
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
            IconButton(onClick = { model.insideUp() },
                       enabled = i != null && (i.up.isNotEmpty() || (i.atTop && i.roots > 1 && view.path.isNotEmpty()))) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Up a folder")
            }
            LazyRow(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                val crumbs = i?.crumbs.orEmpty()
                items(crumbs.size) { n ->
                    val c = crumbs[n]
                    if (n > 0) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                    TextButton(onClick = { model.openInside(c.path) }) { Text(c.name, maxLines = 1) }
                }
            }
            IconButton(onClick = { model.openInside(view.path) }) { Icon(Icons.Filled.Refresh, "Again") }
        }
        if (view.loading && i == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (view.error.isNotBlank()) Text(view.error, color = MaterialTheme.colorScheme.error,
                                          modifier = Modifier.padding(12.dp))
        Box(Modifier.weight(1f)) {
            PicGrid(model, i?.items.orEmpty(), Source.FOLDERS, selected, state, before = {
                val folders = i?.folders.orEmpty()
                items(folders.size, span = { GridItemSpan(maxLineSpan) }) { n ->
                    val f = folders[n]
                    Row(Modifier.fillMaxWidth().clickable { model.openInside(f.path) }.padding(6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.height(56.dp).aspectRatio(1f).clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center) {
                            if (f.cover.isNotBlank()) Thumb(model, f.cover, "s", Modifier.fillMaxSize())
                            else Icon(Icons.Filled.Folder, null)
                        }
                        Gap(12.dp)
                        Column(Modifier.weight(1f)) {
                            Text(f.name, style = MaterialTheme.typography.titleSmall)
                            Line(listOfNotNull("${f.photos} photos",
                                               f.videos.takeIf { it > 0 }?.let { "$it clips" },
                                               f.newest.takeIf { it.isNotBlank() }?.let { "newest $it" })
                                     .joinToString("  ·  "))
                        }
                    }
                }
                if (folders.isNotEmpty() && i?.items?.isNotEmpty() == true)
                    item(span = { GridItemSpan(maxLineSpan) }) { HorizontalDivider(Modifier.padding(vertical = 6.dp)) }
            })
        }
        if (selected.isNotEmpty() || batch != null)
            SelectionBar(model, selected.size, batch) { tagging = true }
    }
    if (tagging) TagSheet(model.tagWords(), emptyList(), many = true,
                          onAdd = { w -> tagging = false; model.markSelected("Tagging") { api, p -> api.tag(p, w) } },
                          onRemove = { w -> tagging = false; model.markSelected("Untagging") { api, p -> api.untag(p, w) } },
                          onDismiss = { tagging = false })
}

// ===================================================================== More

@Composable
fun MoreScreen(model: AppViewModel, modifier: Modifier = Modifier) {
    val server by model.server.collectAsStateWithLifecycle()
    Column(modifier.fillMaxSize().padding(8.dp)) {
        Text("More", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(8.dp))
        listOf(
            Triple("Search", "Camera, lens, focal length, stars and tags", Where.SEARCH),
            Triple("Files", "Every file on the server, folder by folder", Where.FILES),
            Triple("Runs", "What the server is doing, and what just finished", Where.RUNS),
            Triple("Servers", "The NAS, the PC, and every address each answers on", Where.SERVERS),
        ).forEach { (title, line, to) ->
            Column(Modifier.fillMaxWidth().clickable { model.go(to) }.padding(12.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Line(line)
            }
            HorizontalDivider()
        }
        Line("App ${com.photomanager.client.BuildConfig.VERSION_NAME}" +
             (server?.release?.takeIf { it.isNotBlank() }?.let { "  ·  server $it" } ?: ""),
             Modifier.padding(12.dp))
    }
}
