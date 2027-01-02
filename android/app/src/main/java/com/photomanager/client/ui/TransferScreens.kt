package com.photomanager.client.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.photomanager.client.AppViewModel
import com.photomanager.client.Counted
import com.photomanager.client.ToolsState
import com.photomanager.client.Where
import com.photomanager.client.data.Api
import com.photomanager.client.phone.Blurry
import com.photomanager.client.phone.Hotspot
import com.photomanager.client.phone.Hours
import com.photomanager.client.phone.Locate
import com.photomanager.client.phone.PhoneService
import com.photomanager.client.phone.Storage
import com.photomanager.client.phone.TransferSettings
import com.photomanager.client.phone.What
import com.photomanager.client.phone.Whereabouts
import com.photomanager.client.data.Every
import com.photomanager.client.data.Loads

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
    val plugged by model.transfer.cards.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { model.transfer.listenForCards() }
    var emptying by remember { mutableStateOf(false) }

    val lens by animateFloatAsState(if (r.on) 0.86f else 0.3f, tween(500, easing = Settle), label = "lens")
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
           verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Transfer", style = MaterialTheme.typography.headlineLarge,
                 modifier = Modifier.weight(1f).semantics { heading() })
            SignKey(Ico.Settings, "Settings", Modifier.offset(x = 12.dp)) { model.go(Where.SETTINGS) }
        }
        val missing by model.transfer.missing.collectAsStateWithLifecycle()
        Way("Camera", if (r.on) "Receiving  ·  ${r.count} so far"
                      else if (missing.failed.isNotEmpty()) "${missing.failed.size} did not all arrive. Open to see which" else "Receive photos over Wi-Fi as they are taken",
            counts[What.INBOX], "in the inbox", { Art(Thing.CAMERA, it, open = lens) }) { model.go(Where.CAMERA) }
        Way("Card or USB camera",
            if (sending.what == What.CARD) "Sending ${sending.progress.done} of ${sending.progress.total}"
            else plugged.firstOrNull()?.let { "${it.name} is connected" }
                ?: "Send what is new on a card, a drive or a camera on its cable",
            counts[What.CARD], "on it", { Art(Thing.CARD, it) }) { model.go(Where.CARD) }
        Way("Phone backup",
            if (sending.what == What.PHONE) "Sending ${sending.progress.done} of ${sending.progress.total}"
            else "Copy this phone's photos and videos to a server",
            counts[What.PHONE], "on this phone", { Art(Thing.PHONE, it) }) { model.go(Where.BACKUP) }
        val found by model.transfer.timeline.collectAsStateWithLifecycle()
        Panel(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { model.go(Where.TIMELINE) }) {
            Row(Modifier.padding(start = 16.dp, end = 14.dp, top = 14.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Timeline", style = MaterialTheme.typography.headlineSmall)
                    Line(found?.takeIf { it.total > 0 }?.let { "${it.total} days, from this phone's photos and positions" }
                         ?: "Where this phone was, from its own photos", Modifier.padding(top = 4.dp))
                }
                Icon(Ico.Forward, null)
            }
        }
        if (binned > 0) Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Art(Thing.CANISTER, Modifier.size(52.dp))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text("Bin on this phone", style = MaterialTheme.typography.titleSmall)
                Line("${size(binned)} of deleted photos, still here")
            }
            SideKey(onClick = { emptying = true }) { Text("Empty it") }
        }
        Gap()
    }
    if (emptying) Sure("Empty the bin?", "${size(binned)} of deleted photos will be gone for good.", "Empty it",
                       { emptying = false }) { model.transfer.emptyBin() }
}

/** One of the ways: the thing the photos come from, and how many wait. */
@Composable
private fun Way(title: String, line: String, c: Counted?, where: String, art: @Composable (Modifier) -> Unit, onOpen: () -> Unit) =
    Panel(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onOpen)) {
        Row(Modifier.padding(start = 16.dp, end = 14.dp, top = 16.dp, bottom = 14.dp)) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(title, style = MaterialTheme.typography.headlineSmall)
                Line(line, Modifier.padding(top = 4.dp))
            }
            art(Modifier.size(104.dp))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).topRule(MaterialTheme.colorScheme.outlineVariant)
                .padding(top = 10.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (c != null && c.known && c.shots > 0) {
                Text("${c.shots}", style = MaterialTheme.typography.displaySmall)
                Line(if (c.waiting == 0) "$where, all sent" else "$where, ${c.waiting} not sent", Modifier.weight(1f).padding(start = 10.dp))
            } else Line("Nothing waits", Modifier.weight(1f))
            Icon(Ico.Forward, null)
        }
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
internal fun Head(title: String, onBack: () -> Unit) = Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    SignKey(Ico.Back, "Back", Modifier.offset(x = (-12).dp), onClick = onBack)
    Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.offset(x = (-8).dp).semantics { heading() })
}

@Composable
internal fun OnOff(label: String, on: Boolean, note: String = "", set: (Boolean) -> Unit) =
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
    Panel(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                if (!open) Line(now)
            }
            Icon(if (open) Ico.Fold else Ico.Down, if (open) "Fold" else "Unfold")
        }
        if (open) Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                         verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
}

@Composable
internal fun Section(title: String, content: @Composable () -> Unit) = Panel(Modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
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
    val loads by t.loads.collectAsStateWithLifecycle()
    var chosen by rememberSaveable { mutableStateOf("") }
    val load = loads.firstOrNull { it.path == chosen }
    val at = load?.path ?: Storage.inbox.path
    var pinning by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }

    val start = rememberReceivingAccess(set.locating != Locate.NEVER, set.hotspot) { PhoneService.receive(context) }
    val open = rememberPhotoAccess({ model.say(it) }) { start() }
    val inbox = counts[What.INBOX] ?: Counted()
    // And once more: a file written this moment is not counted yet.
    LaunchedEffect(r.count, r.doing) { t.recount(); kotlinx.coroutines.delay(5000); t.recount() }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
           verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Head("Camera") { model.back() }

        val lens by animateFloatAsState(if (r.on) 0.86f else 0.16f, tween(600, easing = Settle), label = "lens")
        Art(Thing.CAMERA, Modifier.fillMaxWidth().height(156.dp), open = lens)
        Section(if (r.on) "Receiving" else "Receive") {
            if (r.on) {
                Text(style = MaterialTheme.typography.titleMedium, text = when {
                    r.now.isNotBlank() -> "Receiving ${r.now}"
                    r.doing.isNotBlank() -> r.doing
                    r.cameras > 0 -> "Camera connected"
                    else -> "Waiting for the camera"
                })
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("${r.count}", style = MaterialTheme.typography.displayLarge)
                    Line("received" + if (r.last.isNotBlank()) ", last ${r.last}" else "", Modifier.padding(start = 10.dp, bottom = 10.dp))
                }
                if (r.load.isNotBlank()) Line("Into the folder ${r.load}")
                if (r.again > 0) Line("${r.again} were sent again and are here already")
                if (set.locating != Locate.NEVER && Whereabouts.allowed(context)) Line("Positions written down: ${r.positions}")
                if (r.placed.isNotBlank()) Line(r.placed)
            } else {
                OnOff("Start a hotspot for the camera", set.hotspot,
                      "The same network, password and address every time, so the camera is set up once.") { v ->
                    t.change { it.copy(hotspot = v) } }
                if (set.hotspot) Pick("Hotspot band", band(set.hotspotFast), listOf(false, true).map { band(it) to it }) { v ->
                    t.change { it.copy(hotspotFast = v) } }
                Line(if (set.hotspot) "Join this network on the camera, and enter the rest in its FTP settings."
                     else "Put the camera on this phone's hotspot or on the same Wi-Fi, and enter these in its FTP settings.")
            }
            val spot = r.hotspot
            if (spot != null) when {
                spot.error.isNotBlank() -> Trouble(spot.error)
                spot.address.isBlank() -> Line("Starting the hotspot")
                spot.address == Hotspot.USUAL -> Line((when (spot.joined) {
                    0 -> "The hotspot is on."; 1 -> "The hotspot is on, 1 device joined."
                    else -> "The hotspot is on, ${spot.joined} devices joined." }) +
                    " Android shows no icon for it, only this app's notification.")
                else -> Trouble("Android gave the hotspot another address than ${Hotspot.USUAL} this time, because this phone's Wi-Fi uses the same numbers. " +
                            "Leave that Wi-Fi and start again, or change it in the camera.")
            } else if (r.on && r.addresses.isEmpty())
                Trouble("This phone is on no Wi-Fi. Turn on its hotspot or join the camera's network.")
            val own = if (r.on) spot != null else set.hotspot
            if (own) {
                // Before Android 10 the name is Android's to choose, and known once it is on.
                val named = android.os.Build.VERSION.SDK_INT >= 29
                Pair2("Network", spot?.name.orEmpty().ifBlank { if (named) Hotspot.NAME else "Shown once it is on" })
                Pair2("Network password", spot?.password.orEmpty().ifBlank { if (named) set.hotspotPassword else "Shown once it is on" })
            }
            val at = when {
                own -> listOf(spot?.address.orEmpty().ifBlank { Hotspot.USUAL })
                r.on -> r.addresses
                else -> remember { PhoneService.addresses() }
            }
            Pair2("Address", at.joinToString(" or ").ifBlank { "Shown once on Wi-Fi or hotspot" })
            Pair2("Port", "${if (r.on) r.port else set.ftpPort}")
            Pair2("User", set.ftpUser)
            Pair2("Password", set.ftpPassword)
            Line("Plain FTP, not FTPS or SFTP.")
            if (r.error.isNotBlank()) Trouble(r.error)
            var called by remember { mutableStateOf("") }
            var naming by remember { mutableStateOf(false) }
            if (r.on) {
                SideKey(onClick = { called = ""; naming = true }) { Text("Start a new folder") }
                SideKey(onClick = { PhoneService.stop(context) }) { Text("Stop receiving") }
            } else {
                Pick("Folders in the inbox", set.every.words, Every.entries.map { it.words to it }) { v -> t.change { it.copy(loads = v.name) } }
                if (set.every != Every.NONE) {
                    TextBox(called, { called = it }, Modifier.fillMaxWidth(), label = { Text("Name of this shoot, if you like") }, singleLine = true)
                    Line("Photos go into ${Loads.folder(Storage.inbox, set.every, called).name}")
                }
                OnOff("Keep the camera's folders", set.cameraFolders,
                      if (set.cameraFolders) "The folder set in the camera is made inside this one."
                      else "The folder set in the camera is ignored. Everything goes where this page says.") { v ->
                    t.change { it.copy(cameraFolders = v) } }
                MainKey(onClick = {
                    // Kept first and read by the service, which starts a moment later.
                    t.startNamed(called) { open() }
                }) { Text("Start receiving") }
            }
            if (naming) AlertDialog(onDismissRequest = { naming = false }, title = { Text("A new folder from here") },
                text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextBox(called, { called = it }, label = { Text("Name, if you like") }, singleLine = true)
                    Line("The camera stays connected. Photos it sends from now on go into the new folder.")
                } },
                confirmButton = { TextButton(onClick = { naming = false; t.nextLoad(called) }) { Text("Start it") } },
                dismissButton = { TextButton(onClick = { naming = false }) { Text("Cancel") } })
            if (!r.on) FtpLogin(set) { how -> t.change(how) }
        }

        NotHere(t)

        Section("Inbox") {
            Line(waiting(inbox, "in the inbox").ifBlank { "Nothing in the inbox yet." })
            if (inbox.shots > 0) {
                if (loads.size > 1) {
                    fun words(l: com.photomanager.client.data.Load) = "${l.name}, ${l.shots}"
                    Pick("Work on", load?.let(::words) ?: "All ${loads.size} folders",
                         listOf("All ${loads.size} folders" to "") + loads.map { words(it) to it.path }, Modifier.fillMaxWidth()) { chosen = it }
                    if (load != null) Line(if (load.waiting == 0) "All of it is sent" else "${load.waiting} of ${load.shots} not sent")
                }
                SideKey(onClick = { model.seeInbox(at) }) { Text("See and rate them") }
                SideKey(onClick = { model.onInbox("geotag", mapOf("folder" to at)) }) { Text("Add locations") }
                SideKey(onClick = { pinning = true }) { Text("Put them all in one place") }
                SideKey(onClick = { model.onInbox("blur", mapOf("folder" to at)) }) { Text("Find blurry photos") }
            }
        }

        Section("Send") {
            Destination(model, set, What.INBOX)
            val asking by t.checking.collectAsStateWithLifecycle()
            if (inbox.sent > 0) SideKey(onClick = { clearing = true }, enabled = asking == null) {
                Text("Remove sent photos from this phone")
            }
        }

        OnServer(model, set)

        Locations(model, set)

        Folded("As photos arrive", listOfNotNull(
            "tag the blurry ones".takeIf { set.onBlurry == Blurry.TAG },
            "move the blurry ones aside".takeIf { set.onBlurry == Blurry.ASIDE },
            "send to the server".takeIf { set.sendInbox },
        ).joinToString(", ").ifBlank { "nothing, they wait in the inbox" }.replaceFirstChar { it.uppercase() }) {
            Pick("Blurry photos", set.onBlurry.words, Blurry.entries.map { it.words to it }) { v ->
                t.change { it.copy(blurry = v.name) }
            }
            OnOff("Send to the server", set.sendInbox, "Once the camera has been quiet for a moment, and every hour after.") { v ->
                t.change { it.copy(sendInbox = v) }
            }
            if (set.sendInbox) Conditions(set, What.INBOX, { v -> t.change { it.copy(inboxWifiOnly = v) } },
                { v -> t.change { it.copy(inboxChargingOnly = v) } }) { v -> t.change { it.copy(inboxHours = v) } }
        }
        Gap()
    }

    if (pinning) {
        var place by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { pinning = false }, title = { Text("Where were they taken?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextBox(place, { place = it }, label = { Text("Map link or coordinates") }, singleLine = true)
                    val here = PhoneService.lastPosition(context)
                    if (here != null) TextButton(onClick = { place = here }) { Text("Where this phone is now") }
                    Line("Photos that already have a location keep it. You see the list before anything is written.")
                }
            },
            confirmButton = { TextButton(enabled = place.isNotBlank(), onClick = {
                pinning = false; model.onInbox("pin", mapOf("link" to place, "folder" to at)) }) { Text("Check the list") } },
            dismissButton = { TextButton(onClick = { pinning = false }) { Text("Cancel") } })
    }
    if (clearing) Sure("Remove ${inbox.sent} sent photos?",
        "The server is asked first, and only what it still has in full is removed. Up to ${size(inbox.sentBytes)} is freed on this phone. This cannot be undone here.",
        "Remove", { clearing = false }) { t.clearSent() }
}

private fun band(fast: Boolean) = if (fast) "5 GHz, faster" else "2.4 GHz, for every camera"

@Composable
private fun Pair2(what: String, value: String) =
    // Read off this screen and typed into a camera with a joystick, so it is set to be read at arm's length.
    Row(Modifier.fillMaxWidth().topRule(MaterialTheme.colorScheme.outlineVariant).padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Line(what, Modifier.weight(0.34f))
        Box(Modifier.weight(0.66f)) {
            androidx.compose.foundation.text.selection.SelectionContainer {
                Text(value, style = if (value.length > 15) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleLarge)
            }
        }
    }

@Composable
private fun FtpLogin(set: TransferSettings, change: ((TransferSettings) -> TransferSettings) -> Unit) {
    var open by remember { mutableStateOf(false) }
    if (!open) { WordKey(onClick = { open = true }) { Text(if (set.hotspot) "Change port, user or passwords" else "Change port, user or password") }; return }
    var port by remember { mutableStateOf(set.ftpPort.toString()) }
    var user by remember { mutableStateOf(set.ftpUser) }
    var word by remember { mutableStateOf(set.ftpPassword) }
    var spot by remember { mutableStateOf(set.hotspotPassword) }
    val p = port.toIntOrNull()
    // Android keeps the ports below 1024 to itself.
    val good = p != null && p in 1024..65535 && user.isNotBlank() && word.isNotBlank() &&
        (!set.hotspot || Hotspot.goodPassword(spot))
    TextBox(port, { port = it }, label = { Text("Port, 1024 to 65535") }, singleLine = true,
                      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
    TextBox(user, { user = it }, label = { Text("User") }, singleLine = true)
    TextBox(word, { word = it }, label = { Text("Password") }, singleLine = true)
    if (set.hotspot) TextBox(spot, { spot = it }, label = { Text("Network password, 8 to 63 characters") }, singleLine = true)
    Row {
        MainKey(enabled = good, onClick = {
            open = false
            change { it.copy(ftpPort = p!!, ftpUser = user.trim(), ftpPassword = word.trim(),
                                hotspotPassword = if (Hotspot.goodPassword(spot)) spot else it.hotspotPassword) }
        }) { Text("Save") }
        Gap()
        TextButton(onClick = { open = false }) { Text("Cancel") }
    }
}

// ================================================================== a card

/**
 * What the camera did not get across. Two sections, because one is known and
 * the other is a guess, and a guess under the same heading reads as a fact.
 */
@Composable
private fun NotHere(t: com.photomanager.client.TransferState) {
    val missing by t.missing.collectAsStateWithLifecycle()
    var clearing by remember { mutableStateOf(false) }
    var allFailed by rememberSaveable { mutableStateOf(false) }
    var allGaps by rememberSaveable { mutableStateOf(false) }
    val few = 8
    if (missing.failed.isNotEmpty()) Section("Did not all arrive") {
        val time = remember { java.time.format.DateTimeFormatter.ofLocalizedDateTime(java.time.format.FormatStyle.MEDIUM, java.time.format.FormatStyle.SHORT) }
        Trouble("The camera began to send ${if (missing.failed.size == 1) "this one" else "these ${missing.failed.size}"}, and not all of it came.")
        for (f in if (allFailed) missing.failed else missing.failed.take(few)) Column {
            Text(f.name)
            Line(java.time.Instant.ofEpochMilli(f.at).atZone(java.time.ZoneId.systemDefault()).format(time) + "  ·  " + f.why +
                 if (f.before) ". One of this name came earlier, so it may be here already" else "")
        }
        if (missing.failed.size > few && !allFailed) WordKey(onClick = { allFailed = true }) { Text("Show all ${missing.failed.size}") }
        Line("Send them again from the camera, or the whole day: what is still on this phone is not kept twice. Each leaves this list once it arrives.")
        SideKey(onClick = { clearing = true }) { Text("Clear this list") }
    }
    if (missing.gaps.isNotEmpty()) Section("Possibly missing") {
        Line("Only a guess, from numbers left out between the photos that came. " +
             "A photo you deleted, or did not send, leaves the same gap. The app cannot see what is on the camera.")
        for (g in if (allGaps) missing.gaps else missing.gaps.take(few)) Column {
            Text(if (g.many == 1) "${g.from}?" else "${g.from} to ${g.to}?")
            Line(if (g.many == 1) "1 number left out" else "${g.many} numbers left out")
        }
        if (missing.gaps.size > few && !allGaps) WordKey(onClick = { allGaps = true }) { Text("Show all ${missing.gaps.size}") }
        Line("Photos missing before the first or after the last one that came leave no gap, and are not listed.")
        SideKey(onClick = { t.hideGaps() }) { Text("Hide these") }
    }
    if (clearing) Sure("Clear the list?", "The app forgets which ${missing.failed.size} did not all arrive. Nothing on the camera or this phone is removed.",
                       "Clear", { clearing = false }) { t.clearFailed() }
}

/** A card in a reader, a drive, or a camera on its cable: what is new on it, straight to the server. */
@Composable
fun CardScreen(model: AppViewModel, modifier: Modifier = Modifier) {
    val t = model.transfer
    val context = LocalContext.current
    val set by t.settings.collectAsStateWithLifecycle()
    val here by t.cards.collectAsStateWithLifecycle()
    val now by t.card.collectAsStateWithLifecycle()
    val sending by t.sending.collectAsStateWithLifecycle()
    var allowed by remember { mutableStateOf(Storage.allowed(context)) }
    val ask = rememberPhotoAccess({ model.say(it) }) { allowed = true; t.refreshCards() }
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()) { if (it != null) t.pickCard(it) }

    // Connected is reason enough to look. Looking sends nothing.
    LaunchedEffect(here, set.server, set.inboxInto) {
        if (sending.what == What.CARD) return@LaunchedEffect
        val still = here.firstOrNull { it.id == now.source?.id }
        when {
            still != null -> t.look(still)
            here.size == 1 -> t.look(here.first())
            else -> t.forgetCard()
        }
    }
    // Looked at again once a sending ends: quick, and the only honest count.
    val ended = set.last[What.CARD.name]?.at
    var seen by remember { mutableStateOf(ended) }
    LaunchedEffect(ended, sending.what) {
        if (ended != seen && sending.what != What.CARD) { seen = ended; now.source?.takeIf { it in here }?.let(t::look) }
    }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
           verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Head("Card or USB camera") { model.back() }
        Art(Thing.CARD, Modifier.fillMaxWidth().height(156.dp))

        Section("What is connected") {
            if (here.isEmpty()) Line("Nothing yet. Connect a card reader, or the camera with its USB connection set to PTP or MTP.")
            else if (here.size == 1) Text(here.first().name)
            else Pick("Look at", now.source?.name ?: "Choose one", here.map { it.name to it }) { t.look(it) }
            if (!allowed) {
                Line("Cards show up here once Gallery Manager may see files.")
                MainKey(onClick = ask) { Text("Allow") }
            }
            SideKey(onClick = { pick.launch(null) }) { Text("Choose the card or a folder on it") }
        }

        if (now.source != null) Section("On it") {
            when {
                now.doing.isNotBlank() -> {
                    if (now.total > 0) FilmProgress(progress = { now.done / now.total.toFloat() }, modifier = Modifier.fillMaxWidth())
                    else FilmProgress(Modifier.fillMaxWidth())
                    Line(now.doing + if (now.total > 0) "  ·  ${now.done} of ${now.total}" else "")
                }
                now.error.isNotBlank() -> Trouble(now.error)
                !now.looked -> Line("Choose the server below, and what is new on it is found.")
                now.shots == 0 -> Text("No photos or videos.")
                now.new == 0 && now.gone == 0 -> Text("All ${now.shots} are backed up.")
                now.new == 0 -> Text("Nothing new.")
                else -> Row(verticalAlignment = Alignment.Bottom) {
                    Text("${now.new}", style = MaterialTheme.typography.displayLarge)
                    Line("of ${now.shots} are not backed up yet", Modifier.padding(start = 10.dp, bottom = 10.dp))
                }
            }
            if (now.looked && now.new > 0) {
                val days = now.days.filter { it.new > 0 }
                val as_ = remember { java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM) }
                days.take(7).forEach { d ->
                    Line("${d.day.format(as_)}  ·  " + if (d.new == d.shots) "${d.new} new" else "${d.new} new of ${d.shots}")
                }
                if (days.size > 7) Line("${days.drop(7).sumOf { it.new }} more from earlier days")
            }
            if (now.looked && now.gone > 0) {
                Trouble("${now.gone} sent before were not found on the server now.")
                Line("Deleted there, or renamed and changed since. They are not sent again by themselves.")
                SideKey(enabled = sending.what != What.CARD, onClick = { t.sendGone() }) { Text("Send them too") }
            }
            if (now.looked && !now.asked)
                Line("This server is older than 4.4.0, so only what this phone sent before is recognized.")
            if (now.doing.isBlank() && sending.what != What.CARD) WordKey(onClick = { now.source?.let(t::look) }) { Text("Check again") }
        }

        Section("Send") {
            Destination(model, set, What.CARD)
            Line("Nothing on the card is changed or removed. Each copy is checked after it lands.")
        }

        Locations(model, set)

        OnServer(model, set)
        Gap()
    }
}

/** Where the phone was, and putting it into photos from a camera that does not know. The same for both ways in. */
@Composable
internal fun Locations(model: AppViewModel, set: TransferSettings, onTimeline: Boolean = false) {
    val t = model.transfer
    val context = LocalContext.current
    val kept by t.positions.collectAsStateWithLifecycle()
    var forgetting by remember { mutableStateOf(false) }
    var wanted by remember { mutableStateOf(set.locating) }
    // Its notification is the only sign that it is on.
    val tell = rememberReceivingAccess(track = false, hotspot = false) {}
    val ask = rememberLocationAccess({ model.say(it) }) {
        t.change { it.copy(locate = wanted.name) }
        if (wanted == Locate.ALWAYS) tell()
    }
    LaunchedEffect(set.last) { t.countPositions() }
    Folded("Locations", if (set.locating == Locate.NEVER && !set.insert) "Off" else
        set.locating.words + if (set.insert) ", put into new photos" else "") {
        Pick("Write down where this phone is", set.locating.words, Locate.entries.map { it.words to it }) { v ->
            wanted = v
            if (v == Locate.NEVER) t.change { it.copy(locate = v.name) } else ask(v.closed)
        }
        Line(when (set.locating) {
            Locate.NEVER -> "Photos from a camera without GPS get no location by themselves."
            Locate.CAMERA -> "Every minute while receiving, every 15 seconds with a camera connected. Applies from the next start."
            Locate.ALWAYS -> "Every minute while you move, every ten minutes while you stay. A notification shows that it is on. It uses some battery."
            Locate.DAY -> "About every 15 minutes, less while the phone lies still. While receiving, every minute, and every 15 seconds with a camera connected."
        })
        if (set.locating.closed && !Whereabouts.allDay(context)) {
            Trouble("Android only allows it while the app is open.")
            SideKey(onClick = { wanted = set.locating; ask(true) }) { Text("Allow all the time") }
        }
        if (set.locating != Locate.NEVER) Share(model, set)
        OnOff("Put them into new photos", set.insert,
              "By the time each photo was taken, so the camera's clock has to be right. A location a photo already has is kept.") { v ->
            t.change { it.copy(insert = v) } }
        if (set.insert && set.unplaced.isNotEmpty())
            Line("Some photos on the server have no location yet. They are tried again for three days, in case another phone tells it more.")
        set.placedSaid?.let { Line("${ago(it.at)}: ${it.words}") }
        Line(if (kept.first == 0) "None written down yet." else "${"%,d".format(kept.first)} kept on this phone, since ${kept.second}. " +
             if (set.share) "" else "Only the days of the photos you send go to the server with them.")
        if (!onTimeline) SideKey(onClick = { model.go(Where.TIMELINE) }) { Text("See the Timeline") }
        if (kept.first > 0) WordKey(onClick = { forgetting = true }) { Text("Forget them") }
    }
    if (forgetting) Sure("Forget where this phone was?", "${"%,d".format(kept.first)} positions are removed from this phone. Photos keep the locations they have." +
                         if (set.shared.isEmpty()) "" else " What was sent to a server stays there.",
                         "Forget", { forgetting = false }) { t.forgetPositions() }
}

/** Telling the server all of it, for photos that reach it from another device. */
@Composable
private fun Share(model: AppViewModel, set: TransferSettings) {
    val t = model.transfer
    val known by model.known.collectAsStateWithLifecycle()
    val servers = known.filterNot { it.local }
    OnOff("Send them to the server", set.share,
          "Every hour, from today on. Photos another device sends there, such as a tablet, then get their location too. " +
          "Turn it on only on the phone you carry.") { v ->
        t.change { it.sharing(v) } }
    if (!set.share) return
    LaunchedEffect(servers.size, set.server) {
        if (set.server.isBlank() && servers.size == 1) t.choose(servers.first(), quietly = true)
    }
    if (servers.isEmpty()) {
        Line("No server yet. Add the NAS or the PC first.")
        SideKey(onClick = { model.go(Where.SERVERS) }) { Text("Add a server") }
        return
    }
    Pick("Server", servers.firstOrNull { it.id == set.server }?.name ?: "Choose a server", servers.map { it.name to it }) { t.choose(it) }
    if (servers.none { it.id == set.server }) return
    val last = set.shareSaid
    if (last == null) Line("None sent yet.") else "${ago(last.at)}: ${last.words}".let { if (last.trouble) Trouble(it) else Line(it) }
    SideKey(onClick = { t.shareNow() }) { Text("Send them now") }
}

private fun ago(at: Long) = android.text.format.DateUtils.getRelativeTimeSpanString(at).toString()

/** What comes after: the server's own tools, on the photos that were sent to it. */
@Composable
private fun OnServer(model: AppViewModel, set: TransferSettings) {
    val known by model.known.collectAsStateWithLifecycle()
    val name = known.firstOrNull { it.id == set.server && !it.local }?.name ?: return
    if (set.inboxInto.isBlank()) return
    Section("Then, on $name") {
        Line("On everything in ${set.inboxInto}. You see the list before anything is changed.")
        SideKey(onClick = { model.seeSent() }) { Text("See and rate them") }
        for ((tool, words) in listOf("geotag" to "Add locations", "blur" to "Find blurry photos", "duplicates" to "Find duplicates",
                                     "cull" to "Cull by rating", "bydate" to "Sort into folders"))
            SideKey(onClick = { model.onSent(tool) }) { Text(words) }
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
        SideKey(onClick = { model.go(Where.SERVERS) }) { Text("Add a server") }
        return
    }
    Pick("Server", target?.name ?: "Choose a server", servers.map { it.name to it }) { t.choose(it) }
    if (target == null) return
    Line("Into")
    Text(into, style = MaterialTheme.typography.titleSmall)
    WordKey(onClick = { picking = true }) { Text("Change folder") }
    val p = sending.progress
    when (sending.what) {
        what -> {
            if (p.total > 0) FilmProgress(progress = { p.done / p.total.toFloat() }, modifier = Modifier.fillMaxWidth())
            else FilmProgress(Modifier.fillMaxWidth())
            Line(if (p.total > 0) "${p.done} of ${p.total}  ·  ${p.now}" else "Looking for new ones")
            SideKey(onClick = { t.stopSending() }) { Text("Stop") }
            if (what != What.CARD) LaunchedEffect(p.done) { if (p.done % 20 == 0) t.recount() }
        }
        else -> {
            val n = counts[what]?.waiting ?: 0
            // A card is looked through first, and with nothing new there is nothing to press.
            if (n > 0 || what != What.CARD) MainKey(onClick = go) { Text(if (n > 0) "Send $n now" else "Send now") }
            set.last[what.name]?.let {
                val at = android.text.format.DateUtils.getRelativeTimeSpanString(it.at).toString()
                if (it.trouble) Trouble("$at: ${it.words}") else Line("$at: ${it.words}")
            }
            set.behind(what)?.takeIf { (waits?.waiting ?: 0) > 0 }?.let {
                Trouble("Nothing has finished sending for $it days.")
            }
            if ((waits?.sent ?: 0) > 0) {
                val asking = checking?.takeIf { !it.over }
                SideKey(onClick = { t.check(what) }, enabled = checking == null) { Text("Check the server's copies") }
                if (asking?.what == what) Line("Asking the server. ${asking.done} of ${asking.total}")
            }
            if (what != What.CARD) LaunchedEffect(set.last[what.name]) { t.recount() }
        }
    }
    waits?.passed?.takeIf { it.isNotEmpty() }?.let { kinds ->
        Trouble("${kinds.values.sum()} not sent, the server does not take this kind: ${kinds.keys.sorted().joinToString(", ")}")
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
        }, make = { where, name -> model.tools.makeFolder(where, name, api) }, onDismiss = { picking = false }) { got ->
            picking = false
            t.change { if (what == What.PHONE) it.copy(backupInto = got) else it.copy(inboxInto = got) }
        }
    }
}

/** When something may be sent by itself. A press of Send waits for none of it. */
@Composable
private fun Conditions(set: TransferSettings, what: What, wifi: (Boolean) -> Unit, charging: (Boolean) -> Unit, hours: (Hours) -> Unit) {
    val h = set.hours(what)
    OnOff("Only on Wi-Fi", set.wifi(what), set = wifi)
    OnOff("Only while charging", set.charging(what), set = charging)
    OnOff("Only during certain hours", h.on) { hours(h.copy(on = it)) }
    if (h.on) {
        val every = (0..23).map { Hours.clock(it) to it }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Pick("From", Hours.clock(h.from), every, Modifier.weight(1f)) { hours(h.copy(from = it)) }
            Pick("Until", Hours.clock(h.until), every, Modifier.weight(1f)) { hours(h.copy(until = it)) }
        }
        if (h.from == h.until) Line("The same hour twice means all day.")
    }
    Line("Send now does not wait for these.")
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

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
           verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Head("Phone backup") { model.back() }
        Art(Thing.PHONE, Modifier.fillMaxWidth().height(140.dp))
        if (!allowed) Section("Photos on this phone") {
            Line("Gallery Manager needs to see them before it can send them.")
            MainKey(onClick = ask) { Text("Allow") }
        }
        Section("Send") {
            val c = counts[What.PHONE]
            if (c != null && c.known) Line(waiting(c, "on this phone").ifBlank { "No photos in these folders." } +
                                           if (c.waiting > 0) "  ·  ${size(c.waitingBytes)}" else "")
            if (c != null && c.away.isNotEmpty())
                Trouble("Not readable now, so not backed up: ${c.away.joinToString(", ")}")
            Destination(model, set, What.PHONE)
            Line("What the server has already, in any folder, is not sent again. Each copy is checked as it arrives. Nothing is removed from this phone. " +
                 "A photo you change here later updates its own copy.")
        }
        Section("From these folders") {
            val shown = set.folders.ifEmpty { listOf(Storage.camera.path) }
            shown.forEach { f ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(f.removePrefix(Storage.main.path + "/"), modifier = Modifier.weight(1f))
                    if (shown.size > 1) IconButton(onClick = { t.change { it.copy(folders = shown - f) } }) {
                        Icon(Ico.Close, "Remove $f")
                    }
                }
            }
            SideKey(onClick = { adding = true }, enabled = allowed) { Text("Add a folder") }
        }
        Section("By itself") {
            OnOff("Back up every hour", set.auto) { v -> t.change { it.copy(auto = v) } }
            // Nothing to decide about something that is off.
            if (set.auto) Conditions(set, What.PHONE, { v -> t.change { it.copy(wifiOnly = v) } },
                { v -> t.change { it.copy(chargingOnly = v) } }) { v -> t.change { it.copy(hours = v) } }
        }
        Gap()
    }
    if (adding) FolderPicker("Folder to back up", "", look = { t.phoneFolders(it) }, onDismiss = { adding = false }) { got ->
        adding = false
        t.change { it.copy(folders = (it.folders.ifEmpty { listOf(Storage.camera.path) } + got).distinct()) }
    }
}
