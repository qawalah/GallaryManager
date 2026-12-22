package com.photomanager.client.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.photomanager.client.AppViewModel
import com.photomanager.client.Entry
import com.photomanager.client.data.Words

@Composable
fun BrowseScreen(model: AppViewModel, modifier: Modifier = Modifier) {
    val folder by model.folder.collectAsStateWithLifecycle()
    val status by model.status.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val server by model.server.collectAsStateWithLifecycle()

    Column(modifier.fillMaxSize()) {

        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { model.up() }, enabled = folder.parent.isNotEmpty()) {
                Icon(Icons.Filled.ArrowUpward, contentDescription = "Up one folder")
            }
            Column(Modifier.weight(1f)) {
                Text(server?.name.orEmpty(),
                     style = MaterialTheme.typography.labelMedium,
                     color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(Words.leafOf(folder.path),
                     style = MaterialTheme.typography.titleMedium,
                     maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = { model.openFolder(folder.path) }) {
                Icon(Icons.Filled.Refresh, contentDescription = "Read it again")
            }
        }

        // Where you are, as a drop-down of every level above - and the server's
        // roots when there is nowhere else to be. A menu, not a row of chips.
        val places = if (folder.crumbs.isNotEmpty()) folder.crumbs else folder.roots
        if (places.isNotEmpty()) Pick(if (folder.crumbs.isNotEmpty()) "Go to" else "Start at",
                                      places.lastOrNull()?.first.orEmpty(), places.map { it.first to it.second },
                                      modifier = Modifier.padding(horizontal = 12.dp)) { model.openFolder(it) }

        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())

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
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }

        LazyVerticalGrid(
            columns = GridCells.Adaptive(112.dp),
            contentPadding = PaddingValues(10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            // Folders full width, because a folder is a place and a photograph
            // is a thing, and a grid that mixes them reads as neither.
            items(folder.folders, key = { it.path },
                  span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { f ->
                Row(Modifier.fillMaxWidth().clickable { model.openFolder(f.path) }
                        .padding(vertical = 12.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Folder, contentDescription = null,
                         tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(12.dp))
                    Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            itemsIndexed(folder.pictures) { index, p ->
                Box(Modifier.aspectRatio(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { model.openViewer(com.photomanager.client.Source.FILES, index) }) {
                    Thumb(model, p.path, "m", Modifier.fillMaxSize())
                    if (p.isVideo) Icon(
                        Icons.Filled.PlayCircle, contentDescription = "video",
                        modifier = Modifier.align(Alignment.Center).height(34.dp),
                        tint = androidx.compose.ui.graphics.Color.White,
                    )
                }
            }

            if (folder.others > 0) item(
                span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }
            ) {
                Text("${folder.others} other file(s) not shown",
                     style = MaterialTheme.typography.bodySmall,
                     color = MaterialTheme.colorScheme.onSurfaceVariant,
                     modifier = Modifier.padding(8.dp))
            }
        }
    }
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
