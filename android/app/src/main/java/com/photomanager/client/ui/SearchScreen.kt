package com.photomanager.client.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.photomanager.client.AppViewModel
import com.photomanager.client.Source
import com.photomanager.client.data.Ranges
import com.photomanager.client.data.Words

/** How many items the form is, before what was found. */
private const val FORM = 5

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
    // The ends of every range, by the name the server's Search has for them.
    var ends by remember { mutableStateOf(emptyMap<String, String>()) }
    var here by rememberSaveable { mutableStateOf(false) }

    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    // What was found begins under the whole form, below the edge of a phone: go there.
    androidx.compose.runtime.LaunchedEffect(hits) { if (hits.isNotEmpty()) list.scrollToItem(FORM) }

    Column(modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), state = list,
                   contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 28.dp),
                   verticalArrangement = Arrangement.spacedBy(10.dp)) {

            item {
                Text("Search", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
                // The folder open under Files is offered, not assumed: a search
                // that was quietly kept to it found nothing and did not say why.
                if (folder.path.isBlank()) Line("In the whole library")
                else Row(Modifier.fillMaxWidth().toggleable(here, role = Role.Checkbox) { here = it }.heightIn(min = 48.dp),
                         verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(here, null)
                    Gap(10.dp)
                    Text("Only in ${folder.path}", style = MaterialTheme.typography.bodyMedium)
                }
            }

            item { Picked(model, "camera", "Camera", camera) { camera = it } }
            item { Picked(model, "lens", "Lens", lens) { lens = it } }
            item { Picked(model, "tag", "Tags", tags) { tags = it } }

            item { ShotRanges(ends) { key, v -> ends = ends + (key to v) } }

            if (hits.isEmpty() && !busy) item {
                Empty(Thing.LOUPE, note.ifBlank { "Ask for any of these, or several at once" })
            } else if (note.isNotBlank()) item {
                Text(note, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
            }

            itemsIndexed(hits, key = { _, it -> it.path }) { n, hit ->
                // The viewer pages through what was found.
                Row(Modifier.fillMaxWidth().clickable { model.openViewer(Source.SEARCH, n) }
                    .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Thumb(model, hit.path, "s", Modifier.size(72.dp).clip(RoundedCornerShape(3.dp)))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(hit.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                             style = MaterialTheme.typography.titleSmall)
                        Text(hit.cells.drop(1).filter { it.isNotBlank() && it != "-" }
                                 .joinToString("  ·  "),
                             maxLines = 1, overflow = TextOverflow.Ellipsis,
                             style = MaterialTheme.typography.bodySmall,
                             color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        // Under the list and not at its end: in reach whichever box was filled in last.
        MainKey(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), onClick = {
            model.search(mapOf(
                "camera" to camera, "lens" to lens, "tags" to tags,
            ) + ends, if (here) folder.path else "")
        }, enabled = !busy) { Text(if (busy) "Looking…" else "Have a look") }
        if (busy) FilmProgress(Modifier.fillMaxWidth())
    }
}

/** Every range a photo can be asked about, for Search and for the filter over the grid: the same five in the same order. */
@Composable
internal fun ShotRanges(ask: Map<String, String>, settle: Boolean = false, stars: Boolean = true, shot: Boolean = true,
                        set: (String, String) -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        @Composable fun One(title: String, from: String, to: String, common: List<Pair<String, String>>) =
            Between(title, ask[from].orEmpty(), ask[to].orEmpty(), common, { set(from, it) }, { set(to, it) }, settle = settle)
        if (stars) One("Stars", "stars_from", "stars_to", Ranges.stars)
        if (!shot) return@Column
        One("Focal length (mm)", "focal_from", "focal_to", Ranges.focal)
        One("Aperture (f/)", "f_from", "f_to", Ranges.aperture)
        One("ISO", "iso_from", "iso_to", Ranges.iso)
        // Fastest first: "slower than" is where a range of speeds starts.
        One("Shutter speed", "slower_than", "faster_than", Ranges.shutter)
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
        TextBox(value, onValue, label = { Text(label) },
                          singleLine = true, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(6.dp))
        Column {
            SideKey(onClick = { open = true }, Modifier.height(56.dp)) {
                Text("Pick")
                Icon(Ico.Down, contentDescription = null, Modifier.size(18.dp))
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
