package com.photomanager.client.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.photomanager.client.AppViewModel
import com.photomanager.client.Show
import com.photomanager.client.data.Choice
import com.photomanager.client.data.Detail
import com.photomanager.client.data.Words

/**
 * Tags, picked from the library's own words.
 *
 * Type and the vocabulary narrows - starts-with first, then contains, each
 * with how often it is used, so a word used once is visibly a typo of one used
 * four hundred times. A word that is not there yet can be added in the same
 * keystrokes. Offering the library's words is the point: a free-text box is
 * how one library ends up holding "Doha", "doha" and "Doha " as three tags.
 *
 * [have] is what the photograph already carries (one photograph), or empty
 * for a selection - then every word offers Add and Remove.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagSheet(
    words: List<Pair<String, Int>>,
    have: List<String>,
    many: Boolean,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var typed by remember { mutableStateOf("") }
    val offered = Words.suggest(typed, words, if (many) emptyList() else have)
    val isNew = typed.isNotBlank() && !Words.known(typed, words, have)

    ModalBottomSheet(onDismissRequest = onDismiss) {
        ClockOnSheet()
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).navigationBarsPadding()) {
            Text(if (many) "Tag or untag the selection" else "Tags",
                 style = MaterialTheme.typography.headlineSmall)
            if (!many && have.isNotEmpty()) {
                have.forEach { w ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(w, modifier = Modifier.weight(1f))
                        IconButton(onClick = { onRemove(w) }) {
                            Icon(Ico.Close, contentDescription = "Take off $w")
                        }
                    }
                }
                HorizontalDivider()
            }
            TextBox(
                value = typed, onValueChange = { typed = it }, singleLine = true,
                label = { Text("Find or add a tag") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = {
                    if (typed.isNotBlank()) { onAdd(Words.spelledAs(typed, words)); typed = "" }
                }),
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            )
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                if (isNew) item {
                    Row(Modifier.fillMaxWidth().clickable { onAdd(typed.trim()); typed = "" }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(Ico.Plus, contentDescription = null)
                        Gap()
                        Text("Add a new tag \"${typed.trim()}\"")
                    }
                }
                items(offered, key = { it.first.lowercase() }) { (w, n) ->
                    Row(Modifier.fillMaxWidth()
                            .then(if (many) Modifier else Modifier.clickable { onAdd(w); typed = "" })
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(w, modifier = Modifier.weight(1f))
                        if (n > 0) Line("$n")
                        if (many) {
                            TextButton(onClick = { onAdd(w) }) { Text("Add") }
                            TextButton(onClick = { onRemove(w) }) { Text("Remove") }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Every criterion, each offered from what the library actually holds, with its
 * count. Drop-downs, not chips: typing a camera's name from memory is how
 * somebody searches a library of `DMC-GH4` files for "GH5" and finds nothing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilterSheet(model: AppViewModel, onDismiss: () -> Unit) {
    val grid by model.grid.collectAsStateWithLifecycle()
    val choices by model.choices.collectAsStateWithLifecycle()
    val ask = grid.ask

    @Composable
    fun One(title: String, key: String, rows: List<Choice>, value: (Choice) -> String = { it.name }) {
        if (rows.isEmpty()) return
        val now = ask[key].orEmpty()
        val shown = rows.firstOrNull { value(it) == now }?.label ?: if (now.isEmpty()) "Any" else now
        Pick(title, shown, listOf("Any" to "") + rows.map { "${it.label}  (${it.count})" to value(it) },
             modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) { model.setFilter(key, it) }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        ClockOnSheet()
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).navigationBarsPadding()
                   .verticalScroll(rememberScrollState())) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Filter", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                if (grid.filtered) TextButton(onClick = { model.clearFilters() }) { Text("Clear all") }
            }
            Pick("Show", grid.show.words, Show.entries.map { it.words to it },
                 modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) { model.setShow(it) }
            val kept by model.prefs.now.collectAsStateWithLifecycle()
            // A kind chosen below already says whether RAW files are wanted.
            if (ask["kinds"].isNullOrBlank()) RawsShown(kept.raws) { model.showRaws(it) }
            Box(Modifier.padding(vertical = 6.dp)) {
                ShotRanges(ask, settle = true, shot = false) { key, v -> model.setFilter(key, v) }
            }
            One("Camera", "camera", choices["camera"].orEmpty())
            One("Lens", "lens", choices["lens"].orEmpty())
            One("Tag", "tags", choices["tags"].orEmpty())
            One("Colour", "colour", choices["colour"].orEmpty())
            One("Kind", "kinds", choices["kinds"].orEmpty())
            One("Country", "country", choices["country"].orEmpty())
            One("Town", "city", choices["city"].orEmpty())
            val years = choices["years"].orEmpty()
            if (years.isNotEmpty()) {
                val now = ask["since"]?.take(4).orEmpty()
                Pick("Year", if (now.isEmpty()) "Any" else now,
                     listOf("Any" to "") + years.map { "${it.label}  (${it.count})" to it.name },
                     modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) { y ->
                    // since AND until in one ask, or "2023" means "2023 to today".
                    val next = ask.toMutableMap()
                    if (y.isEmpty()) { next.remove("since"); next.remove("until") }
                    else { next["since"] = "$y-01-01"; next["until"] = "$y-12-31" }
                    model.setFilters(next)
                }
            }
            Box(Modifier.padding(top = 12.dp)) { ShotRanges(ask, settle = true, stars = false) { key, v -> model.setFilter(key, v) } }
            Line("${grid.total} match.", Modifier.padding(vertical = 10.dp))
        }
    }
}

/** How it was taken, where, and the files that belong with it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailSheet(d: Detail, onDismiss: () -> Unit) {
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss) {
        ClockOnSheet()
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).navigationBarsPadding()
                   .verticalScroll(rememberScrollState()),
               verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(d.name, style = MaterialTheme.typography.headlineSmall)
            Line(d.folder)
            // The opening it was taken at, drawn as one. Only where a row starts with it: a lens has an f-number in its name.
            d.rows.firstNotNullOfOrNull { (_, v) -> Regex("^f/(\\d+(\\.\\d+)?)").find(v) }?.let { f ->
                Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Iris(openAt(f.groupValues[1].toFloat()), Modifier.size(64.dp))
                    Text(f.value, style = MaterialTheme.typography.displayMedium, modifier = Modifier.padding(start = 16.dp))
                }
            }
            d.rows.forEach { (k, v) ->
                Row { Text(k, modifier = Modifier.weight(0.4f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                      Text(v, modifier = Modifier.weight(0.6f)) }
            }
            if (d.tags.isNotEmpty()) Row {
                Text("Tags", modifier = Modifier.weight(0.4f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(d.tags.joinToString(", "), modifier = Modifier.weight(0.6f))
            }
            if (d.lat != null && d.lon != null) Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Position", modifier = Modifier.weight(0.4f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW,
                            Uri.parse("geo:${d.lat},${d.lon}?q=${d.lat},${d.lon}")))
                    } catch (e: Exception) { }
                }, modifier = Modifier.weight(0.6f)) {
                    Text(String.format(java.util.Locale.ROOT, "%.5f, %.5f", d.lat, d.lon))
                }
            }
            if (d.files.isNotEmpty()) {
                HorizontalDivider()
                Text("Files with it", style = MaterialTheme.typography.titleMedium)
                d.files.forEach { f ->
                    Column {
                        Text(f.what + if (!f.there) " (missing)" else "")
                        Line(Words.leafOf(f.path) + "  ·  " + Words.readableSize(f.size))
                    }
                }
            }
        }
    }
}
