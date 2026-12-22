package com.photomanager.client.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.Checkbox
import com.photomanager.client.Source
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.photomanager.client.data.Words

/**
 * Find photographs by what they are, not by what they are called.
 *
 * Camera, lens and tag are PICKED from what the library actually holds rather
 * than typed: a free-text box invites "GH4", "gh-4" and "Lumix GH4", two of
 * which find nothing and none of which tell you why.
 */
@Composable
fun SearchScreen(model: AppViewModel, modifier: Modifier = Modifier) {
    val hits by model.hits.collectAsStateWithLifecycle()
    val note by model.foundNote.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val folder by model.folder.collectAsStateWithLifecycle()

    var camera by remember { mutableStateOf("") }
    var lens by remember { mutableStateOf("") }
    var tags by remember { mutableStateOf("") }
    var focalFrom by remember { mutableStateOf("") }
    var focalTo by remember { mutableStateOf("") }
    var starsFrom by remember { mutableStateOf("") }
    var here by rememberSaveable { mutableStateOf(false) }

    Column(modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f),
                   contentPadding = PaddingValues(14.dp),
                   verticalArrangement = Arrangement.spacedBy(8.dp)) {

            item {
                Text("Search", style = MaterialTheme.typography.headlineSmall)
                // The folder open under Files is offered, not assumed: a search
                // that was quietly kept to it found nothing and did not say why.
                if (folder.path.isBlank()) Line("In the whole library")
                else Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(here, { here = it })
                    Text("Only in ${folder.path}", style = MaterialTheme.typography.bodySmall)
                }
            }

            item { Picked(model, "camera", "Camera", camera) { camera = it } }
            item { Picked(model, "lens", "Lens", lens) { lens = it } }
            item { Picked(model, "tag", "Tags", tags) { tags = it } }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(focalFrom, { focalFrom = it },
                                      label = { Text("Focal from (mm)") },
                                      singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(focalTo, { focalTo = it },
                                      label = { Text("to (mm)") },
                                      singleLine = true, modifier = Modifier.weight(1f))
                }
            }
            item {
                OutlinedTextField(starsFrom, { starsFrom = it },
                                  label = { Text("At least this many stars") },
                                  singleLine = true, modifier = Modifier.fillMaxWidth())
            }

            item {
                Button(onClick = {
                    model.search(mapOf(
                        "camera" to camera, "lens" to lens, "tags" to tags,
                        "focal_from" to focalFrom, "focal_to" to focalTo,
                        "stars_from" to starsFrom,
                    ), if (here) folder.path else "")
                }, enabled = !busy) { Text(if (busy) "Looking…" else "Have a look") }
            }

            if (note.isNotBlank()) item {
                Text(note, style = MaterialTheme.typography.bodyMedium,
                     color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            itemsIndexed(hits, key = { _, it -> it.path }) { n, hit ->
                // The viewer pages through what was found.
                Row(Modifier.fillMaxWidth().clickable { model.openViewer(Source.SEARCH, n) }
                    .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Thumb(model, hit.path, "s", Modifier.size(52.dp).clip(RoundedCornerShape(6.dp)))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(hit.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                             style = MaterialTheme.typography.bodyMedium)
                        Text(hit.cells.drop(1).filter { it.isNotBlank() && it != "-" }
                                 .joinToString("  ·  "),
                             maxLines = 1, overflow = TextOverflow.Ellipsis,
                             style = MaterialTheme.typography.bodySmall,
                             color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

/**
 * A box with a Pick beside it, filled from `/api/values`.
 *
 * Typed is still allowed - somebody knows what their lens is called - but the
 * list is what the library actually holds, with counts, so an empty result is
 * a fact about the library rather than a spelling mistake.
 */
@Composable
private fun Picked(
    model: AppViewModel,
    dim: String,
    label: String,
    value: String,
    onValue: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    var options by remember { mutableStateOf<List<Pair<String, Int>>>(emptyList()) }

    LaunchedEffect(open) {
        if (open && options.isEmpty()) options = model.valuesFor(dim)
    }

    Row(verticalAlignment = Alignment.Bottom) {
        OutlinedTextField(value, onValue, label = { Text(label) },
                          singleLine = true, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(6.dp))
        Column {
            TextButton(onClick = { open = true }) {
                Text("Pick")
                Icon(Icons.Filled.ExpandMore, contentDescription = null)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                if (options.isEmpty()) DropdownMenuItem(
                    text = { Text("Nothing in the library says one") },
                    onClick = { open = false })
                options.take(60).forEach { (name, n) ->
                    DropdownMenuItem(
                        text = { Text("$name   ($n)") },
                        onClick = {
                            // The list shows "Lumix GH5 (DC-GH5)" so you can see
                            // which body it is; the box gets the name alone,
                            // because the whole label matches neither the code
                            // in the file nor the name and would find nothing.
                            onValue(Words.nameFromLabel(name))
                            open = false
                        })
                }
            }
        }
    }
}
