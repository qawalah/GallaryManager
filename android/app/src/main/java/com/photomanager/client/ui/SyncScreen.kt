package com.photomanager.client.ui

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.photomanager.client.AppViewModel
import com.photomanager.client.Where
import com.photomanager.client.data.SyncDevice
import com.photomanager.client.phone.Share
import com.photomanager.client.phone.Storage
import com.photomanager.client.phone.SyncWorker

/** What the page on Transfer says before it is opened. */
@Composable
internal fun SyncDoor(model: AppViewModel) {
    val set by model.transfer.settings.collectAsStateWithLifecycle()
    val now by model.transfer.syncing.collectAsStateWithLifecycle()
    Panel(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { model.go(Where.SYNC) }) {
        Row(Modifier.padding(start = 16.dp, end = 14.dp, top = 14.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text("Synced folders", style = MaterialTheme.typography.headlineSmall)
                Line(when {
                    now.on -> if (now.total > 0) "Syncing ${now.done} of ${now.total}" else "Syncing"
                    !set.sync -> "Previews, photos to develop, and ratings the same on every device"
                    else -> set.syncSaid?.words ?: "On"
                }, Modifier.padding(top = 4.dp))
            }
            Icon(Ico.Forward, null)
        }
    }
}

/** A folder's state on a device, in words: the server's own answer. */
private fun said(d: SyncDevice, s: Share): String = when (d.state[s.key]) {
    "same" -> "In sync"; "behind" -> "Not up to date"; "waiting" -> "Waiting for the next sync"
    "gone" -> "The folder is not on the server right now"; else -> "Off"
}

@Composable
fun SyncScreen(model: AppViewModel, modifier: Modifier = Modifier) {
    val t = model.transfer
    val set by t.settings.collectAsStateWithLifecycle()
    val now by t.syncing.collectAsStateWithLifecycle()
    val seen by t.synced.collectAsStateWithLifecycle()
    val copies by t.copies.collectAsStateWithLifecycle()
    val known by model.known.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(Storage.allowed(context)) }
    var picking by remember { mutableStateOf<Share?>(null) }
    var dropping by remember { mutableStateOf<Share?>(null) }
    var paying by remember { mutableStateOf(false) }
    val ask = rememberPhotoAccess({ model.say(it) }) { allowed = true; t.syncNow() }
    val servers = known.filterNot { it.local }
    val target = servers.firstOrNull { it.id == set.server }
    LaunchedEffect(servers.size, set.server) {
        if (set.server.isBlank() && servers.size == 1) t.choose(servers.first(), quietly = true)
    }
    LaunchedEffect(set.server, set.syncSaid) { t.lookAtSync() }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
           verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Head("Synced folders") { model.back() }
        if (!allowed) Section("Photos on this phone") {
            Line("Gallery Manager needs to reach them before it can sync.")
            MainKey(onClick = ask) { Text("Allow") }
        }
        Section("Sync") {
            if (servers.isEmpty()) {
                Line("No server yet. Add the NAS or the PC first.")
                SideKey(onClick = { model.go(Where.SERVERS) }) { Text("Add a server") }
            } else {
                Pick("Server", target?.name ?: "Choose a server", servers.map { it.name to it }) { t.choose(it) }
                if (target != null) OnOff("Sync this phone with ${target.name}", set.sync,
                    "Each device keeps only what you switch on for it") { t.sync(it) }
            }
            if (seen.error.isNotBlank() && target != null) Trouble(seen.error)
            if (set.sync && target != null) {
                if (now.on) {
                    if (now.total > 0) FilmProgress(progress = { now.done / now.total.toFloat() }, modifier = Modifier.fillMaxWidth())
                    else FilmProgress(Modifier.fillMaxWidth())
                    Line(if (now.total > 0) "${now.done} of ${now.total}  ·  ${now.doing}" else now.doing)
                    SideKey(onClick = { t.stopSync() }) { Text("Stop") }
                } else {
                    MainKey(onClick = { if (t.metered()) paying = true else t.syncNow() }) { Text("Sync now") }
                    set.syncSaid?.let {
                        val at = DateUtils.getRelativeTimeSpanString(it.at).toString()
                        if (it.trouble) Trouble("$at: ${it.words}") else Line("$at: ${it.words}")
                    }
                }
                OnOff("Only on Wi-Fi", set.syncWifiOnly, "Sync now does not wait for it") { v -> t.change { it.copy(syncWifiOnly = v) } }
            }
        }
        val me = seen.me
        if (set.sync && target != null && me != null) {
            Section("On this phone") {
                for (s in Share.entries) {
                    val there = seen.folders.firstOrNull { it.key == s.key }
                    val on = me.wants[s.key] == true
                    val none = s.folder && there != null && there.path.isBlank()
                    OnOff(s.words, on, if (none) "Not chosen in Setup on ${target.name}" else if (on) said(me, s) else s.why) { t.keep(s, it) }
                    if (s.folder && on) {
                        val at = SyncWorker.folder(set, s).path
                        Shelf {
                            PlaceRow(at, said = at.removePrefix(Storage.main.path + "/"), onChange = { picking = s })
                            if (allowed) ShelfKey(Ico.Folder, "See what is in it") { model.seeOnPhone(at) }
                        }
                        if (s == Share.PREVIEWS) Pick("Room for previews", room(me.room),
                            (listOf(5, 10, 25, 50, 100, 250, 0) + me.room).distinct().sortedBy { if (it == 0) Int.MAX_VALUE else it }.map { room(it) to it }) { t.previewRoom(it) }
                    }
                    val n = copies[s] ?: 0
                    if (s.folder && s != Share.DEVELOPED && !on && n > 0)
                        SideKey(onClick = { dropping = s }) { Text(if (n == 1) "Remove 1 copy" else "Remove $n copies") }
                }
            }
            if (seen.others.isNotEmpty()) Section("Other devices") {
                for (d in seen.others) Column(Modifier.padding(vertical = 4.dp)) {
                    Text(d.name, style = MaterialTheme.typography.titleMedium)
                    val has = Share.entries.filter { d.wants[it.key] == true }
                    Line(if (has.isEmpty()) "Keeps nothing" else has.joinToString("\n") { "${it.words}: ${said(d, it).lowercase()}" })
                    Line("Last here ${DateUtils.getRelativeTimeSpanString(d.seen)}")
                }
                Line("What they keep can be changed on them, or on Activity on the server's page.")
            }
            seen.folders.firstOrNull { it.key == "arrivals" }?.let { inbox ->
                Section("Camera inbox") {
                    Line(if (inbox.path.isBlank()) "No Inbox is chosen in Setup on ${target.name}." else "New photos wait on ${target.name} in")
                    if (inbox.path.isNotBlank()) Shelf { PlaceRow(inbox.path)
                        if (set.inboxInto != inbox.path) ShelfKey(null, "Send the camera's photos there") { t.change { it.copy(inboxInto = inbox.path) } } }
                    SideKey(onClick = { model.go(Where.CAMERA) }) { Text("Open Camera") }
                }
            }
        }
        Gap()
    }
    if (paying) Sure("Sync on mobile data?", "This phone is not on Wi-Fi. Copying folders may cost money.", "Sync", { paying = false }) { t.syncNow() }
    picking?.let { s ->
        FolderPicker("${s.words} on this phone", SyncWorker.folder(set, s).takeIf { it.isDirectory }?.path ?: "",
            look = { t.phoneFolders(it) }, make = { where, name -> t.makePhoneFolder(where, name) }, onDismiss = { picking = null }) { got ->
            picking = null; t.syncInto(s, got)
        }
    }
    dropping?.let { s ->
        Sure("Remove the copies of ${s.words}?", "They stay on the server. A file you changed here stays on this phone as well.", "Remove",
             { dropping = null }) { t.dropCopies(s) }
    }
}

private fun room(gb: Int) = if (gb == 0) "No limit" else "$gb GB, newest first"
