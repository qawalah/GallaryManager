package com.photomanager.client.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.photomanager.client.AppViewModel
import com.photomanager.client.Batch
import com.photomanager.client.data.Api
import com.photomanager.client.data.Pic

/**
 * Five stars, where tapping the one that is already lit clears it - without
 * that there is no way back to "not rated" at all.
 */
@Composable
fun Stars(
    now: Int,
    tint: Color = Color.Unspecified,
    each: Dp = 34.dp,
    onSet: (Int) -> Unit,
) {
    Row {
        for (n in 1..5) {
            IconButton(onClick = { onSet(if (now == n) 0 else n) },
                       modifier = Modifier.size(each + 10.dp)) {
                Icon(
                    imageVector = if (n <= now) Icons.Filled.Star else Icons.Outlined.StarOutline,
                    contentDescription = "$n star${if (n == 1) "" else "s"}",
                    tint = if (tint == Color.Unspecified) MaterialTheme.colorScheme.primary else tint,
                    modifier = Modifier.size(each),
                )
            }
        }
    }
}

/** One thumbnail through the app's image loader, which carries the password gate. */
@Composable
fun Thumb(model: AppViewModel, path: String, size: String = "m", modifier: Modifier = Modifier,
          fit: ContentScale = ContentScale.Crop) {
    val context = LocalContext.current
    // Observed so a tile drawn while the address was being re-picked asks again
    // once one has proved itself, instead of staying blank.
    val chosen by model.link.chosen.collectAsStateWithLifecycle()
    val api: Api? = model.api()
    val url = if (chosen != null) api?.thumbUrl(path, size) else null
    AsyncImage(
        model = ImageRequest.Builder(context).data(url).crossfade(true).build(),
        imageLoader = model.images,
        contentDescription = null,
        contentScale = fit,
        modifier = modifier,
    )
}

/**
 * A grid tile: picture, its stars along the bottom, a play mark on a clip, and
 * a tick when it is part of a selection. Press and hold starts a selection;
 * while one exists, a tap adds or removes.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PicTile(model: AppViewModel, pic: Pic, picked: Boolean, selecting: Boolean,
            onOpen: () -> Unit, onPick: () -> Unit) {
    Box(
        Modifier.aspectRatio(1f).clip(RoundedCornerShape(3.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .then(if (picked) Modifier.border(3.dp, MaterialTheme.colorScheme.primary,
                                              RoundedCornerShape(3.dp)) else Modifier)
            .combinedClickable(onClick = { if (selecting) onPick() else onOpen() },
                               onLongClick = onPick, onClickLabel = "Open", onLongClickLabel = "Pick")
            .semantics { contentDescription = pic.name + if (picked) ", picked" else "" },
    ) {
        Thumb(model, pic.path, "s", Modifier.fillMaxSize())
        if (pic.isVideo) Icon(Icons.Filled.PlayCircle, contentDescription = "clip",
                              tint = Color.White, modifier = Modifier.align(Alignment.Center))
        if (pic.stars > 0 || pic.colour.isNotBlank()) Row(
            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .background(Color(0x88000000)).padding(horizontal = 3.dp, vertical = 1.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(pic.stars) {
                Icon(Icons.Filled.Star, null, tint = Color(0xFFFFC53D), modifier = Modifier.size(11.dp))
            }
            Spacer(Modifier.weight(1f))
            colourOf(pic.colour)?.let {
                Box(Modifier.size(9.dp).clip(CircleShape).background(it))
            }
        }
        if (picked) Icon(Icons.Filled.CheckCircle, contentDescription = "picked",
                         tint = MaterialTheme.colorScheme.primary,
                         modifier = Modifier.align(Alignment.TopEnd).padding(3.dp))
    }
}

fun colourOf(name: String): Color? = MarkColours.firstOrNull { it.first == name }?.second

/**
 * A choice as a drop-down: a button that names what is chosen, and a menu.
 * Used everywhere a choice is offered - never chips, pills or segmented rows.
 */
@Composable
fun <T> Pick(
    label: String,
    current: String,
    options: List<Pair<String, T>>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onPick: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick = { open = true }, enabled = enabled) {
            Column {
                if (label.isNotEmpty()) Text(label, style = MaterialTheme.typography.labelSmall,
                                             color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(current, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (words, value) ->
                DropdownMenuItem(text = { Text(words) }, onClick = { open = false; onPick(value) })
            }
        }
    }
}

/** What a selection can have done to it, and the progress while it happens. */
@Composable
fun SelectionBar(model: AppViewModel, count: Int, batch: Batch?, onTag: () -> Unit) {
    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            if (batch != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (batch.running) "${batch.label}: ${batch.done + batch.failed} of ${batch.total}"
                        else "Done: ${batch.done} of ${batch.total}" +
                             if (batch.failed > 0) ", ${batch.failed} failed" else "",
                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    if (batch.running) TextButton(onClick = { model.stop() }) { Text("Stop") }
                    else TextButton(onClick = { model.hideBatch() }) { Text("Hide") }
                }
                LinearProgressIndicator(
                    progress = { if (batch.total == 0) 0f else (batch.done + batch.failed) / batch.total.toFloat() },
                    modifier = Modifier.fillMaxWidth())
            }
            if (count > 0 && batch?.running != true) Row(verticalAlignment = Alignment.CenterVertically,
                                                          horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("$count picked", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.weight(1f))
                Pick("", "Stars", listOf("No stars" to 0) + (1..5).map { "$it star${if (it > 1) "s" else ""}" to it }) { n ->
                    model.markSelected(if (n == 0) "Clearing stars" else "Rating") { api, p -> api.stars(p, n) }
                }
                Pick("", "Colour", listOf("No colour" to "") + MarkColours.map { it.first.replaceFirstChar { c -> c.uppercase() } to it.first }) { c ->
                    model.markSelected("Colouring") { api, p -> api.colour(p, c) }
                }
            }
            if (count > 0 && batch?.running != true) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = onTag) { Text("Tag or untag…") }
                TextButton(onClick = { model.deleteSelected() }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { model.clearSelection() }) { Text("Clear") }
            }
        }
    }
}

@Composable
fun Line(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.bodySmall,
         color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)
}

@Composable
fun Gap(w: Dp = 8.dp) = Spacer(Modifier.width(w))

// Sizes are `data.Words.readableSize` - it is pure Kotlin so it can be tested.
