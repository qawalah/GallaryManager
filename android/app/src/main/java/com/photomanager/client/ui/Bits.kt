package com.photomanager.client.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.VisualTransformation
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

// ======================================================================= keys

private val Key = RoundedCornerShape(4.dp)

/** The one thing to do on a screen: printed in ink. */
@Composable
fun MainKey(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
            content: @Composable RowScope.() -> Unit) =
    Button(onClick, modifier.heightIn(min = 50.dp), enabled, shape = Key,
           contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp), content = content)

/** Anything else that can be pressed: an ink edge, no fill. */
@Composable
fun SideKey(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
            content: @Composable RowScope.() -> Unit) =
    OutlinedButton(onClick, modifier.heightIn(min = 48.dp), enabled, shape = Key,
                   border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = if (enabled) 1f else 0.4f)),
                   contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp), content = content)

/** Words that can be pressed, standing under other words: lined up with them, whatever room a finger needs. */
@Composable
fun WordKey(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    TextButton(onClick, modifier.offset(x = (-12).dp), enabled, shape = Key, content = content)

/** What was counted and how many. A long answer (a path) goes under its question, not against it. */
@Composable
fun Stat(what: String, says: String) =
    if (says.length > 18) Column(Modifier.padding(vertical = 2.dp)) { Line(what); Text(says, style = MaterialTheme.typography.bodySmall) }
    else Row(Modifier.padding(vertical = 2.dp)) { Line(what, Modifier.weight(1f)); Text(says, style = MaterialTheme.typography.bodySmall) }

/** A sheet of paper on the table. Flat: it is told from the table by its tone alone. */
@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Surface(modifier, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface) {
        Column(content = content)
    }

@Composable
fun TextBox(value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
            label: @Composable (() -> Unit)? = null, trailingIcon: @Composable (() -> Unit)? = null,
            singleLine: Boolean = false, visualTransformation: VisualTransformation = VisualTransformation.None,
            keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
            keyboardActions: androidx.compose.foundation.text.KeyboardActions = androidx.compose.foundation.text.KeyboardActions.Default) =
    OutlinedTextField(value, onValueChange, modifier, enabled, label = label, trailingIcon = trailingIcon,
        singleLine = singleLine, visualTransformation = visualTransformation, keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions, shape = Key,
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedContainerColor = MaterialTheme.colorScheme.surface, focusedContainerColor = MaterialTheme.colorScheme.surface,
            disabledContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.5f),
            unfocusedBorderColor = MaterialTheme.colorScheme.outline, focusedBorderColor = MaterialTheme.colorScheme.onSurface,
            cursorColor = LocalTable.current.pencil))

/** A hairline along the top edge. */
fun Modifier.topRule(colour: Color, width: Dp = 1.dp) = drawBehind {
    drawLine(colour, Offset(0f, width.toPx() / 2), Offset(size.width, width.toPx() / 2), width.toPx())
}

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
                       modifier = Modifier.size(width = each + 12.dp, height = 48.dp)) {
                Icon(
                    imageVector = if (n <= now) Ico.StarOn else Ico.Star,
                    contentDescription = "$n star${if (n == 1) "" else "s"}",
                    tint = if (tint == Color.Unspecified) MaterialTheme.colorScheme.onSurface else tint,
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
 * A grid tile: picture, its stars along the bottom, a play mark on a video, and
 * the pencil's loop when it is part of a selection. Press and hold starts a
 * selection; while one exists, a tap adds or removes.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PicTile(model: AppViewModel, pic: Pic, picked: Boolean, selecting: Boolean,
            onOpen: () -> Unit, onPick: () -> Unit) {
    val inset by animateFloatAsState(if (picked) 0.9f else 1f, tween(220, easing = Settle), label = "picked")
    Box(
        Modifier.aspectRatio(1f)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .combinedClickable(onClick = { if (selecting) onPick() else onOpen() },
                               onLongClick = onPick, onClickLabel = "Open", onLongClickLabel = "Pick")
            .semantics { contentDescription = pic.name + if (picked) ", picked" else "" },
    ) {
        Box(Modifier.fillMaxSize().graphicsLayer { scaleX = inset; scaleY = inset }) {
            Thumb(model, pic.path, "s", Modifier.fillMaxSize())
            if (pic.isVideo) PlayMark(Modifier.align(Alignment.Center))
            if (pic.isRaw) RawMark(Modifier.align(Alignment.TopEnd))
            if (pic.stars > 0 || pic.colour.isNotBlank()) Row(
                Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xB3000000))))
                    .padding(start = 5.dp, end = 5.dp, top = 12.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(pic.stars) {
                    Icon(Ico.StarOn, null, tint = StarColour, modifier = Modifier.size(12.dp))
                }
                Spacer(Modifier.weight(1f))
                colourOf(pic.colour)?.let {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(it).border(1.dp, Color(0xCCFFFFFF), CircleShape))
                }
            }
        }
        if (picked) PencilMark(Mark.LOOP, Modifier.fillMaxSize().padding(3.dp), width = 3.5.dp, under = Color(0x99FFFFFF))
    }
}

/** On a video, wherever one is shown small. */
@Composable
fun PlayMark(modifier: Modifier = Modifier, size: Dp = 34.dp) =
    Box(modifier.size(size).background(Color(0x99000000), CircleShape), contentAlignment = Alignment.Center) {
        Icon(Ico.Play, contentDescription = "video", tint = Color.White, modifier = Modifier.size(size * 0.56f))
    }

/** On a RAW file in a grid, which otherwise looks the same as the JPEG beside it. */
@Composable
fun RawMark(modifier: Modifier = Modifier) =
    Text("RAW", style = MaterialTheme.typography.labelSmall, color = Color.White,
         modifier = modifier.background(Color(0x99000000)).padding(horizontal = 5.dp, vertical = 2.dp))

/**
 * A photo as a slide: the card it sits in, the window, and what is written on
 * the card. [title] is over the window and [under] below it, as on a real one.
 */
@Composable
fun Slide(model: AppViewModel, pic: Pic, title: String, under: String, modifier: Modifier = Modifier,
          large: Boolean = false, onOpen: () -> Unit) {
    val t = LocalTable.current
    val touch = remember { MutableInteractionSource() }
    val down by touch.collectIsPressedAsState()
    val lift by animateFloatAsState(if (down) 0.97f else 1f, tween(180, easing = Settle), label = "slide")
    val edge = if (large) 14.dp else 8.dp
    val small = MaterialTheme.typography.labelSmall
    Column(modifier.graphicsLayer { scaleX = lift; scaleY = lift }
               .clip(RoundedCornerShape(if (large) 8.dp else 6.dp)).background(t.mount)
               .border(1.dp, t.mountEdge, RoundedCornerShape(if (large) 8.dp else 6.dp))
               .clickable(touch, null, onClickLabel = "Open", role = Role.Button, onClick = onOpen)
               .semantics(mergeDescendants = true) { contentDescription = "$title, ${pic.name}" }
               .padding(horizontal = edge, vertical = if (large) 10.dp else 6.dp)) {
        Text(title, style = if (large) MaterialTheme.typography.titleMedium else small, maxLines = 1,
             color = if (large) MaterialTheme.colorScheme.onSurface else t.print, overflow = TextOverflow.Ellipsis)
        Box(Modifier.padding(vertical = if (large) 8.dp else 5.dp).fillMaxWidth().aspectRatio(1.5f)
                .clip(RoundedCornerShape(3.dp)).background(t.film)) {
            Thumb(model, pic.path, if (large) "l" else "m", Modifier.fillMaxSize())
            if (pic.isVideo) PlayMark(Modifier.align(Alignment.Center))
        }
        if (under.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
            Text(under, style = small, color = t.print, maxLines = 1, overflow = TextOverflow.Ellipsis,
                 modifier = Modifier.weight(1f))
            if (large) repeat(pic.stars) { Icon(Ico.StarOn, null, tint = t.pencil, modifier = Modifier.size(12.dp)) }
        }
    }
}

/** A slide with nothing in it yet, while the photos are on their way. */
@Composable
fun BlankSlide(modifier: Modifier = Modifier) {
    val t = LocalTable.current
    Box(modifier.aspectRatio(1.18f).background(t.mount, MaterialTheme.shapes.large)
            .border(1.dp, t.mountEdge, MaterialTheme.shapes.large), contentAlignment = Alignment.Center) {
        Box(Modifier.padding(horizontal = 14.dp).fillMaxWidth().aspectRatio(1.5f)
                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(3.dp)))
    }
}

/** A folder's outline: a tab on the left, a short slope, and the body. */
private val FolderShape = GenericShape { size, _ ->
    val w = size.width; val h = size.height
    val tab = h * 0.13f; val end = w * 0.34f; val r = h * 0.1f
    moveTo(0f, r)
    quadraticTo(0f, 0f, r, 0f)
    lineTo(end - r * 0.6f, 0f)
    quadraticTo(end, 0f, end + r * 0.5f, r * 0.5f)
    lineTo(end + tab, tab)
    lineTo(w - r, tab)
    quadraticTo(w, tab, w, tab + r)
    lineTo(w, h - r)
    quadraticTo(w, h, w - r, h)
    lineTo(r, h)
    quadraticTo(0f, h, 0f, h - r)
    close()
}

/** The same folder small, in a row that names it. */
@Composable
fun FolderDrawing(modifier: Modifier = Modifier) = Box(modifier.clip(FolderShape).background(MaterialTheme.colorScheme.outline))

/** A folder: one shape, filled with its own photo, or plain grey when there is no picture to show. */
@Composable
fun FolderWith(model: AppViewModel, cover: String, modifier: Modifier = Modifier) =
    FolderAround(modifier) { if (cover.isNotBlank()) Thumb(model, cover, "s", Modifier.fillMaxSize()) }

@Composable
internal fun FolderAround(modifier: Modifier = Modifier, photo: @Composable () -> Unit) =
    Box(modifier.size(width = 64.dp, height = 50.dp).clip(FolderShape).background(MaterialTheme.colorScheme.outlineVariant)) { photo() }

/** Nothing here, said with what would be, and what to do about it. */
@Composable
fun Empty(thing: Thing, words: String, more: String = "", modifier: Modifier = Modifier,
          action: @Composable () -> Unit = {}) =
    Column(modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 36.dp),
           horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Art(thing, Modifier.size(112.dp))
        Text(words, style = MaterialTheme.typography.titleLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
             modifier = Modifier.padding(top = 10.dp))
        if (more.isNotBlank()) Text(more, style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        action()
    }

/** Something went wrong, in words, with the sign that says so. */
@Composable
fun Trouble(words: String, modifier: Modifier = Modifier) = Row(modifier, verticalAlignment = Alignment.Top) {
    Icon(Ico.Warning, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
    Gap()
    Text(words, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}

fun colourOf(name: String): Color? = MarkColours.firstOrNull { it.first == name }?.second

/**
 * A choice as a drop-down: a key that names what is chosen, and a menu.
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
    val c = MaterialTheme.colorScheme
    Box(modifier, propagateMinConstraints = true) {
        Row(Modifier.clip(Key).background(c.surfaceVariant)
                .clickable(enabled, role = Role.DropdownList) { open = true }
                .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
                .heightIn(min = 48.dp).padding(start = 14.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f, fill = false)) {
                if (label.isNotEmpty()) Text(label, style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
                Text(current, style = MaterialTheme.typography.labelLarge, color = c.onSurface,
                     maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Ico.Down, contentDescription = null, tint = c.onSurfaceVariant,
                 modifier = Modifier.padding(start = 8.dp).size(20.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (words, value) ->
                // What is chosen carries the pencil's tick, so the menu says where it stands.
                DropdownMenuItem(text = { Text(words) }, onClick = { open = false; onPick(value) },
                    trailingIcon = if (words == current) ({ PencilMark(Mark.TICK, Modifier.size(18.dp), width = 2.dp) }) else null)
            }
        }
    }
}

/** A square key with a sign on it, big enough for a thumb. */
@Composable
fun SignKey(icon: ImageVector, says: String, modifier: Modifier = Modifier, enabled: Boolean = true,
            tint: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) =
    IconButton(onClick, modifier.size(48.dp), enabled) {
        Icon(icon, says, tint = if (enabled) tint else tint.copy(alpha = 0.35f))
    }

/** What a selection can have done to it, and the progress while it happens. */
@Composable
fun SelectionBar(model: AppViewModel, count: Int, batch: Batch?, onTag: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.topRule(MaterialTheme.colorScheme.outlineVariant).padding(horizontal = 14.dp, vertical = 8.dp)) {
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
                FilmProgress(
                    progress = { if (batch.total == 0) 0f else (batch.done + batch.failed) / batch.total.toFloat() },
                    modifier = Modifier.fillMaxWidth())
            }
            if (count > 0 && batch?.running != true) Row(verticalAlignment = Alignment.CenterVertically,
                                                          horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    // The count, with the pencil's loop round it: the same mark the picked tiles carry.
                    Text("$count picked", style = MaterialTheme.typography.titleMedium,
                         modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                    PencilMark(Mark.LOOP, Modifier.matchParentSize(), width = 2.dp)
                }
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
                TextButton(onClick = { model.shareSelected() }) { Text("Share") }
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
