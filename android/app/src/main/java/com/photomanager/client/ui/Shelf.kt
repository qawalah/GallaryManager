package com.photomanager.client.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.photomanager.client.data.Words

/** Where chosen folders stand: one box of the same tone as a drop-down, a rule between one thing on it and the next. */
@Composable
internal fun Shelf(modifier: Modifier = Modifier, enabled: Boolean = true, rows: @Composable () -> Unit) =
    Column(modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.outlineVariant)
               .alpha(if (enabled) 1f else 0.45f), verticalArrangement = Arrangement.spacedBy(1.dp)) { rows() }

/** The room every row leaves for its drawing, so that names stand under names. */
private val Sign: Dp = 36.dp

@Composable
private fun ShelfRow(onClick: (() -> Unit)?, says: String, enabled: Boolean, tall: Dp, modifier: Modifier = Modifier,
                     end: @Composable () -> Unit = {}, content: @Composable () -> Unit) =
    Row(modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).heightIn(min = tall), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).then(if (onClick == null) Modifier.semantics(mergeDescendants = true) {}
                else Modifier.clickable(enabled, says, Role.Button, onClick)).heightIn(min = tall)
                .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically) { content() }
        end()
    }

/**
 * A folder somebody chose: its drawing, its own name in full, and under it the way there, cut in the middle when it is
 * longer than the row. Pressed, another is chosen in its place.
 */
@Composable
internal fun PlaceRow(path: String, said: String = path, file: Boolean = false, enabled: Boolean = true,
                      onChange: (() -> Unit)? = null, onRemove: (() -> Unit)? = null) =
    ShelfRow(onChange, "Change", enabled, 64.dp, Modifier.testTag("place:$path"),
             end = { if (onRemove != null) SignKey(Ico.Close, "Remove $path", enabled = enabled, onClick = onRemove) }) {
        if (file) Box(Modifier.size(Sign, 28.dp), contentAlignment = Alignment.Center) { Icon(Ico.Page, null) }
        else FolderDrawing(Modifier.size(Sign, 28.dp))
        Column(Modifier.padding(start = 12.dp)) {
            Text(Words.leafOf(path).ifBlank { path }, style = MaterialTheme.typography.titleMedium)
            if (said.isNotBlank()) WayThere(said)
        }
    }

@Composable
internal fun WayThere(path: String) = BoxWithConstraints {
    val type = MaterialTheme.typography.bodySmall
    val measure = rememberTextMeasurer()
    val room = constraints.maxWidth
    val words = remember(path, room, type) { Words.shorter(path) { measure.measure(it, type, maxLines = 1, softWrap = false).size.width <= room } }
    Text(words, style = type, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
         modifier = Modifier.semantics { contentDescription = path })
}

/** Nothing chosen yet: what to press, and what it means to leave it so, when the server says. */
@Composable
internal fun NoPlace(words: String, blank: String, file: Boolean, enabled: Boolean, onClick: () -> Unit) =
    ShelfRow(onClick, words, enabled, 64.dp) {
        Box(Modifier.width(Sign), contentAlignment = Alignment.Center) {
            Icon(if (file) Ico.Page else Ico.Folder, null, tint = MaterialTheme.colorScheme.outline) }
        Column(Modifier.padding(start = 12.dp)) {
            Text(words, style = MaterialTheme.typography.titleMedium)
            if (blank.isNotBlank()) Line(blank)
        }
    }

/** The last row: add one more, or change the one there is. */
@Composable
internal fun ShelfKey(icon: ImageVector?, words: String, enabled: Boolean = true, onClick: () -> Unit) =
    ShelfRow(onClick, words, enabled, 48.dp) {
        Box(Modifier.width(Sign), contentAlignment = Alignment.Center) { if (icon != null) Icon(icon, null, Modifier.size(20.dp).alpha(if (enabled) 1f else 0.45f)) }
        Text(words, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 12.dp).alpha(if (enabled) 1f else 0.45f))
    }
