package com.photomanager.client.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.photomanager.client.data.Ranges
import kotlinx.coroutines.delay

/** What the drop-down hands back for "let me type it". No value a range holds can be this. */
private const val TYPED = "\u0000"

/**
 * One range: its name, and From and To side by side.
 *
 * Each end is a drop-down of the values a camera or a lens marks, because a thumb picks f/2.8 faster than it types it,
 * with a box one tap further on for anything else. `settle` is for a screen that asks again at every change: a typed
 * value is handed on once the typing stops and only when it is a whole number, not at every key.
 */
@Composable
fun Between(
    title: String,
    from: String, to: String,
    common: List<Pair<String, String>>,
    onFrom: (String) -> Unit, onTo: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    settle: Boolean = false,
    number: Boolean = true,
    toCommon: List<Pair<String, String>> = common,
    beside: @Composable () -> Unit = {},
) = Column(modifier.fillMaxWidth()) {
    if (title.isNotEmpty()) Row(Modifier.padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        beside()
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        End(title, "From", from, common, onFrom, Modifier.weight(1f), enabled, settle, number)
        End(title, "To", to, toCommon, onTo, Modifier.weight(1f), enabled, settle, number)
    }
}

@Composable
private fun End(title: String, cap: String, value: String, common: List<Pair<String, String>>, onValue: (String) -> Unit,
                modifier: Modifier, enabled: Boolean, settle: Boolean, number: Boolean) {
    var typing by rememberSaveable(title, cap) { mutableStateOf(false) }
    if (common.isNotEmpty() && !typing) {
        Pick(cap, Ranges.say(value, common), listOf("Any" to "") + common + ("Type a number" to TYPED),
             modifier, enabled) { if (it == TYPED) typing = true else onValue(it) }
        return
    }
    var text by remember(value) { mutableStateOf(value) }
    val here = remember { FocusRequester() }
    // Only a box somebody asked for takes the keyboard; one that is always a box waits to be tapped.
    LaunchedEffect(typing) { if (typing) here.requestFocus() }
    if (settle) LaunchedEffect(text) {
        delay(700)
        if (text != value && Ranges.ready(text)) onValue(text.trim())
    }
    TextBox(text, { text = it; if (!settle) onValue(it) }, modifier.focusRequester(here), enabled,
        label = { Text(cap) }, singleLine = true,
        // A shutter speed needs a slash, which no number pad has.
        keyboardOptions = KeyboardOptions(keyboardType =
            if (number && common.none { '/' in it.second }) KeyboardType.Decimal else KeyboardType.Text),
        trailingIcon = if (common.isEmpty()) null else ({
            IconButton(onClick = {
                if (settle && text != value && Ranges.ready(text)) onValue(text.trim())
                typing = false
            }) { Icon(Ico.Down, "Pick from the list") }
        }))
}
