package com.photomanager.client.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.photomanager.client.AppViewModel
import com.photomanager.client.Counted
import com.photomanager.client.ToolsState
import com.photomanager.client.Where
import com.photomanager.client.data.Api
import com.photomanager.client.phone.Blurry
import com.photomanager.client.phone.PhoneService
import com.photomanager.client.phone.Storage
import com.photomanager.client.phone.TransferSettings
import com.photomanager.client.phone.What

private fun size(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> "%.1f GB".format(bytes / 1e9)
    bytes >= 1_000_000 -> "%.0f MB".format(bytes / 1e6)
    else -> "${bytes / 1000} KB"
}

/** Into the phone from a camera, and out of it to a server. */
@Composable
fun TransferScreen(model: AppViewModel, modifier: Modifier = Modifier) {
    val r by model.transfer.receiving.collectAsStateWithLifecycle()
    val counts by model.transfer.counts.collectAsStateWithLifecycle()
    val sending by model.transfer.sending.collectAsStateWithLifecycle()
    val binned by model.transfer.binned.collectAsStateWithLifecycle()
    var emptying by remember { mutableStateOf(false) }

    @Composable fun Way(title: String, lines: List<String>, to: Where) =
        Card(Modifier.fillMaxWidth().clickable { model.go(to) }) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    lines.filter { it.isNotBlank() }.forEach { Line(it) }
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
            }
        }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
           verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Way("Camera", listOf(
            if (r.on) "Receiving  ·  ${r.count} so far" else "Receive photos over Wi-Fi as they are taken",
            waiting(counts[What.INBOX], "in the inbox")), Where.CAMERA)
        Way("Phone backup", listOf(
            if (sending.what == What.PHONE) "Sending ${sending.progress.done} of ${sending.progress.total}"
            else "Copy this phone's photos and videos to a server",
            waiting(counts[What.PHONE], "on this phone")), Where.BACKUP)
        if (binned > 0) Card(Modifier.fillMaxWidth()) {
            Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Bin on this phone"); Line("${size(binned)} of deleted photos, still here")
                }
                TextButton(onClick = { emptying = true }) { Text("Empty it") }
            }
        }
    }
    if (emptying) Sure("Empty the bin?", "${size(binned)} of deleted photos will be gone for good.", "Empty it",
                       { emptying = false }) { model.transfer.emptyBin() }
}

private fun waiting(c: Counted?, where: String): String = when {
    c == null || !c.known || c.shots == 0 -> ""
    c.waiting == 0 -> "${c.shots} $where, all sent"
    else -> "${c.shots} $where, ${c.waiting} not sent"
}

@Composable
internal fun Sure(title: String, text: String, yes: String, onDismiss: () -> Unit, onYes: () -> Unit) =
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = { Text(text) },
        confirmButton = { TextButton(onClick = { onDismiss(); onYes() }) { Text(yes, color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })

@Composable
private fun Head(title: String, onBack: () -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
    Text(title, style = MaterialTheme.typography.titleLarge)
}

@Composable
private fun OnOff(label: String, on: Boolean, note: String = "", set: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = set).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(label); if (note.isNotBlank()) Line(note) }
        Gap(12.dp)
        Switch(checked = on, onCheckedChange = null)
    }

/** Choices made once: one line says what they are set to, and a press opens them. */
@Composable
private fun Folded(title: String, now: String, content: @Composable () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (!open) Line(now)
            }
            Icon(if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, if (open) "Fold" else "Unfold")
        }
        if (open) Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                         verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) = Card(Modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        content()
    }
}

// ================================================================== the camera

@Composable
fun CameraScreen(model: AppViewModel, modifier: Modifier = Modifier) {
    val t = model.transfer
    val context = LocalContext.current
    val set by t.settings.collectAsStateWithLifecycle()
    val r by t.receiving.collectAsStateWithLifecycle()
    val counts by t.counts.collectAsStateWithLifecycle()
    var pinning by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }

    val start = rememberReceivingAccess(set.track) { PhoneService.receive(context) }
    val open = rememberPhotoAccess({ model.say(it) }) { start() }
    val inbox = counts[What.INBOX] ?: Counted()
    LaunchedEffect(r.count, r.doing) { t.recount() }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp),
           verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Head("Camera") { model.back() }

        Section(if (r.on) "Receiving" else "Receive") {
            if (r.on) {
                Text(when {
                    r.now.isNotBlank() -> "Receiving ${r.now}"
                    r.doing.isNotBlank() -> r.doing
                    r.cameras > 0 -> "Camera connected"
                    else -> "Waiting for the camera"
                })
                Line("${r.count} received" + if (r.last.isNotBlank()) "  ·  last ${r.last}" else "")
                if (set.track && PhoneService.canLocate(context)) Line("Positions written down: ${r.positions}")
            } else Line("Put the camera on this phone's hotspot or on the same Wi-Fi, " +
                        "and enter these in its FTP settings.")
            if (r.on && r.addresses.isEmpty())
                Text("This phone is on no Wi-Fi. Turn on its hotspot or join the camera's network.",
                     color = MaterialTheme.colorScheme.error)
            val at = if (r.on) r.addresses else remember { PhoneService.addresses() }
            Pair2("Address", at.joinToString(" or ").ifBlank { "Shown once on Wi-Fi or hotspot" })
            Pair2("Port", "${if (r.on) r.port else set.ftpPort}")
            Pair2("User", set.ftpUser)
            Pair2("Password", set.ftpPassword)
            Line("Plain FTP, not FTPS or SFTP.")
            if (r.error.isNotBlank()) Text(r.error, color = MaterialTheme.colorScheme.error)
            if (r.on) OutlinedButton(onClick = { PhoneService.stop(context) }) { Text("Stop receiving") }
            else Button(onClick = open) { Text("Start receiving") }
            if (!r.on) FtpLogin(set) { how -> t.change(how) }
        }

        Section("Inbox") {
            Line(waiting(inbox, "in the inbox").ifBlank { "Nothing in the inbox yet." })
            if (inbox.shots > 0) {
                Button(onClick = { model.seeInbox() }) { Text("See and rate them") }
                OutlinedButton(onClick = { model.onInbox("geotag", mapOf(
                    // This phone's track first, then its own photos of the same hour.
                    "phone" to Storage.camera.path.takeIf { Storage.camera.isDirectory }.orEmpty())) }) {
                    Text("Add locations")
                }
                OutlinedButton(onClick = { pinning = true }) { Text("Put them all in one place") }
                OutlinedButton(onClick = { model.onInbox("blur", emptyMap()) }) { Text("Find blurry photos") }
            }
        }

        Section("Send") {
            Destination(model, set, What.INBOX)
            val asking by t.checking.collectAsStateWithLifecycle()
            if (inbox.sent > 0) OutlinedButton(onClick = { clearing = true }, enabled = asking == null) {
                Text("Remove sent photos from this phone")
            }
        }

        Folded("As photos arrive", listOfNotNull(
            "add locations".takeIf { set.geotag },
            "tag the blurry ones".takeIf { set.onBlurry == Blurry.TAG },
            "move the blurry ones aside".takeIf { set.onBlurry == Blurry.ASIDE },
            "send to the server".takeIf { set.sendInbox },
        ).joinToString(", ").ifBlank { "nothing, they wait in the inbox" }.replaceFirstChar { it.uppercase() }) {
            OnOff("Write down where this phone is", set.track,
                  "While receiving, for a camera that does not know. Applies from the next start.") { v -> t.change { it.copy(track = v) } }
            OnOff("Add locations", set.geotag) { v -> t.change { it.copy(geotag = v) } }
            Pick("Blurry photos", set.onBlurry.words, Blurry.entries.map { it.words to it }) { v ->
                t.change { it.copy(blurry = v.name) }
            }
            OnOff("Send to the server", set.sendInbox, "On Wi-Fi, once the camera has been quiet for a moment.") { v ->
                t.change { it.copy(sendInbox = v) }
            }
        }
        Gap()
    }

    if (pinning) {
        var place by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { pinning = false }, title = { Text("Where were they taken?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(place, { place = it }, label = { Text("Map link or coordinates") }, singleLine = true)
                    val here = PhoneService.lastPosition(context)
                    if (here != null) TextButton(onClick = { place = here }) { Text("Where this phone is now") }
                    Line("Photos that already have a location keep it. You see the list before anything is written.")
                }
            },
            confirmButton = { TextButton(enabled = place.isNotBlank(), onClick = {
                pinning = false; model.onInbox("pin", mapOf("link" to place)) }) { Text("Check the list") } },
            dismissButton = { TextButton(onClick = { pinning = false }) { Text("Cancel") } })
    }
    if (clearing) Sure("Remove ${inbox.sent} sent photos?",
        "The server is asked first, and only what it still has in full is removed. Up to ${size(inbox.sentBytes)} is freed on this phone. This cannot be undone here.",
        "Remove", { clearing = false }) { t.clearSent() }
}

@Composable
private fun Pair2(what: String, value: String) = Row {
    Line(what, Modifier.weight(0.35f))
    androidx.compose.foundation.text.selection.SelectionContainer(Modifier.weight(0.65f)) { Text(value) }
}

@Composable
private fun FtpLogin(set: TransferSettings, change: ((TransferSettings) -> TransferSettings) -> Unit) {
    var open by remember { mutableStateOf(false) }
    if (!open) { TextButton(onClick = { open = true }) { Text("Change port, user or password") }; return }
    var port by remember { mutableStateOf(set.ftpPort.toString()) }
    var user by remember { mutableStateOf(set.ftpUser) }
    var word by remember { mutableStateOf(set.ftpPassword) }
    val p = port.toIntOrNull()
    // Android keeps the ports below 1024 to itself.
    val good = p != null && p in 1024..65535 && user.isNotBlank() && word.isNotBlank()
    OutlinedTextField(port, { port = it }, label = { Text("Port, 1024 to 65535") }, singleLine = true,
                      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
    OutlinedTextField(user, { user = it }, label = { Text("User") }, singleLine = true)
    OutlinedTextField(word, { word = it }, label = { Text("Password") }, singleLine = true)
    Row {
        Button(enabled = good, onClick = {
            open = false
            change { it.copy(ftpPort = p!!, ftpUser = user.trim(), ftpPassword = word.trim()) }
        }) { Text("Save") }
        Gap()
        TextButton(onClick = { open = false }) { Text("Cancel") }
    }
}

// ================================================================== sending

/** Which server, which folder on it, and the button. The same for both kinds. */
@Composable
private fun Destination(model: AppViewModel, set: TransferSettings, what: What) {
    val t = model.transfer
    val known by model.known.collectAsStateWithLifecycle()
    val sending by t.sending.collectAsStateWithLifecycle()
    val counts by t.counts.collectAsStateWithLifecycle()
    val servers = known.filterNot { it.local }
    // One server is not a choice.
    LaunchedEffect(servers.size, set.server) {
        if (set.server.isBlank() && servers.size == 1) t.choose(servers.first(), quietly = true)
    }
    val target = servers.firstOrNull { it.id == set.server }
    val into = if (what == What.PHONE) set.backupInto else set.inboxInto
    var picking by remember { mutableStateOf(false) }
    var paying by remember { mutableStateOf(false) }
    val go = rememberPhotoAccess({ model.say(it) }) { if (t.metered()) paying = true else t.send(what) }
    val waits = counts[what]
    val checking by t.checking.collectAsStateWithLifecycle()
    if (paying) Sure("Send on mobile data?", "This phone is not on Wi-Fi. ${size(waits?.waitingBytes ?: 0)} would go over a connection that may cost money.",
                     "Send", { paying = false }) { t.send(what) }

    if (servers.isEmpty()) {
        Line("No server yet. Add the NAS or the PC first.")
        OutlinedButton(onClick = { model.go(Where.SERVERS) }) { Text("Add a server") }
        return
    }
    Pick("Server", target?.name ?: "Choose a server", servers.map { it.name to it }) { t.choose(it) }
    if (target == null) return
    Line("Into")
    Text(into)
    TextButton(onClick = { picking = true }) { Text("Change folder") }
    val p = sending.progress
    when (sending.what) {
        what -> {
            if (p.total > 0) LinearProgressIndicator(progress = { p.done / p.total.toFloat() }, modifier = Modifier.fillMaxWidth())
            else LinearProgressIndicator(Modifier.fillMaxWidth())
            Line(if (p.total > 0) "${p.done} of ${p.total}  ·  ${p.now}" else "Looking for new ones")
            OutlinedButton(onClick = { t.stopSending() }) { Text("Stop") }
            LaunchedEffect(p.done) { if (p.done % 20 == 0) t.recount() }
        }
        else -> {
            Button(onClick = go) {
                val n = counts[what]?.waiting ?: 0
                Text(if (n > 0) "Send $n now" else "Send now")
            }
            set.last[what.name]?.let {
                val at = android.text.format.DateUtils.getRelativeTimeSpanString(it.at).toString()
                if (it.trouble) Text("$at: ${it.words}", color = MaterialTheme.colorScheme.error) else Line("$at: ${it.words}")
            }
            set.behind(what)?.takeIf { (waits?.waiting ?: 0) > 0 }?.let {
                Text("Nothing has finished sending for $it days.", color = MaterialTheme.colorScheme.error)
            }
            if ((waits?.sent ?: 0) > 0) {
                val asking = checking?.takeIf { !it.over }
                OutlinedButton(onClick = { t.check(what) }, enabled = checking == null) { Text("Check the server's copies") }
                if (asking?.what == what) Line("Asking the server. ${asking.done} of ${asking.total}")
            }
            LaunchedEffect(set.last[what.name]) { t.recount() }
        }
    }
    waits?.passed?.takeIf { it.isNotEmpty() }?.let { kinds ->
        Text("${kinds.values.sum()} not sent, the server does not take this kind: ${kinds.keys.sorted().joinToString(", ")}",
             color = MaterialTheme.colorScheme.error)
    }
    checking?.takeIf { it.over && it.what == what }?.let { c ->
        Sure("Send ${c.missing.size} files again?",
             "${target.name} no longer has them as they were sent. Any deleted there on purpose would come back.",
             "Send again", { t.forgetCheck() }) { t.sendMissing(c) }
    }
    if (picking) {
        var api by remember { mutableStateOf<Api?>(null) }
        FolderPicker("Folder on ${target.name}", into, look = { at ->
            if (api == null) api = t.apiOf(target)
            val a = api
            if (a == null) ToolsState.Places(at, null, emptyList(), "${target.name} did not answer.")
            else model.tools.browse(at, with = a)
        }, onDismiss = { picking = false }) { got ->
            picking = false
            t.change { if (what == What.PHONE) it.copy(backupInto = got) else it.copy(inboxInto = got) }
        }
    }
}

@Composable
fun BackupScreen(model: AppViewModel, modifier: Modifier = Modifier) {
    val t = model.transfer
    val set by t.settings.collectAsStateWithLifecycle()
    val counts by t.counts.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(Storage.allowed(context)) }
    val ask = rememberPhotoAccess({ model.say(it) }) { allowed = true; t.recount() }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp),
           verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Head("Phone backup") { model.back() }
        if (!allowed) Section("Photos on this phone") {
            Line("Gallery Manager needs to see them before it can send them.")
            Button(onClick = ask) { Text("Allow") }
        }
        Section("Send") {
            val c = counts[What.PHONE]
            if (c != null && c.known) Line(waiting(c, "on this phone").ifBlank { "No photos in these folders." } +
                                           if (c.waiting > 0) "  ·  ${size(c.waitingBytes)}" else "")
            if (c != null && c.away.isNotEmpty())
                Text("Not readable now, so not backed up: ${c.away.joinToString(", ")}", color = MaterialTheme.colorScheme.error)
            Destination(model, set, What.PHONE)
            Line("Each copy is checked as it arrives. Nothing is removed from this phone. " +
                 "A photo you change here later updates its own copy.")
        }
        Section("From these folders") {
            val shown = set.folders.ifEmpty { listOf(Storage.camera.path) }
            shown.forEach { f ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(f.removePrefix(Storage.main.path + "/"), modifier = Modifier.weight(1f))
                    if (shown.size > 1) IconButton(onClick = { t.change { it.copy(folders = shown - f) } }) {
                        Icon(Icons.Filled.Close, "Remove $f")
                    }
                }
            }
            OutlinedButton(onClick = { adding = true }, enabled = allowed) { Text("Add a folder") }
        }
        Section("By itself") {
            OnOff("Back up every hour", set.auto) { v -> t.change { it.copy(auto = v) } }
            // Nothing to decide about something that is off.
            if (set.auto) {
                OnOff("Only on Wi-Fi", set.wifiOnly) { v -> t.change { it.copy(wifiOnly = v) } }
                OnOff("Only while charging", set.chargingOnly) { v -> t.change { it.copy(chargingOnly = v) } }
            }
        }
        Gap()
    }
    if (adding) FolderPicker("Folder to back up", "", look = { t.phoneFolders(it) }, onDismiss = { adding = false }) { got ->
        adding = false
        t.change { it.copy(folders = (it.folders.ifEmpty { listOf(Storage.camera.path) } + got).distinct()) }
    }
}
