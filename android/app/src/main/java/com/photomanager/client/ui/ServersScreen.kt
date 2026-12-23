package com.photomanager.client.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.photomanager.client.AppViewModel
import com.photomanager.client.data.Found
import com.photomanager.client.data.Server

/**
 * The list of servers, which is the thing this release is about.
 *
 * A server is shown by the NAME it gave itself, never by its address: "NAS" and
 * "the PC" are what they are called out loud, and two IP addresses in a list is
 * a list nobody can read. The address is there, small, underneath, because when
 * something IS wrong it is the first thing anyone wants to see.
 */
@Composable
fun ServersScreen(model: AppViewModel, modifier: Modifier = Modifier) {
    val known by model.known.collectAsStateWithLifecycle()
    val current by model.server.collectAsStateWithLifecycle()
    val found by model.found.collectAsStateWithLifecycle()
    val looking by model.looking.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val probes by model.probes.collectAsStateWithLifecycle()
    val chosen by model.link.chosen.collectAsStateWithLifecycle()

    var typed by remember { mutableStateOf("") }
    var word by remember { mutableStateOf("") }
    var askingFor by remember { mutableStateOf<Found?>(null) }

    val phone = rememberPhotoAccess({ model.say(it) }) { model.openPhone() }

    LazyColumn(modifier.fillMaxWidth(),
               contentPadding = PaddingValues(16.dp),
               verticalArrangement = Arrangement.spacedBy(10.dp)) {

        // The first time, before there is anything to list: what this is.
        if (known.isEmpty()) item {
            Column(Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 20.dp)) {
                Art(Thing.FOLDERS, Modifier.size(148.dp))
                Text("Gallery Manager", style = MaterialTheme.typography.headlineLarge,
                     modifier = Modifier.padding(top = 22.dp, bottom = 8.dp).semantics { heading() })
                Text("Sort, rate and find your photos, on this phone or on your own server.",
                     color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        else item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Servers", style = MaterialTheme.typography.headlineLarge,
                     modifier = Modifier.weight(1f).semantics { heading() })
                IconButton(onClick = { model.refreshAll() }) {
                    Icon(Ico.Again, contentDescription = "Look again")
                }
            }
        }

        item {
            // One of the libraries like any other, so it sits at the top of the
            // list of them - and it is the one that needs no address.
            val here = known.firstOrNull { it.local }
            Panel(Modifier.fillMaxWidth().clickable(enabled = !busy) { phone() }) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Machine(Thing.PHONE, here != null && here.id == current?.id)
                    Column(Modifier.weight(1f)) {
                        Text("This phone", style = MaterialTheme.typography.titleMedium)
                        Line("Rate, tag and sort the photos on this phone. No server needed.")
                    }
                    if (busy) FilmProgress(Modifier.width(64.dp))
                }
            }
        }

        items(known.filterNot { it.local }, key = { it.id }) { s ->
            ServerRow(
                server = s,
                current = s.id == current?.id,
                probes = if (s.id == current?.id) probes else emptyMap(),
                using = if (s.id == current?.id && chosen?.serverId == s.id) chosen?.address else null,
                onOpen = { model.show(s.id) },
                onForget = { model.forget(s.id) },
                onPassword = { model.setPassword(s.id, it) },
                // Both act on THIS row's server, whichever one is selected.
                onAdd = { model.addAddress(s.id, it) },
                onDrop = { model.dropAddress(s.id, it) },
            )
        }

        item {
            Text("On this network", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 18.dp, bottom = 4.dp))
            if (known.none { !it.local }) Line("The NAS or the PC this app talks to. Let it look, or type the address.",
                                               Modifier.padding(bottom = 10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                MainKey(onClick = { model.lookForServers() }, enabled = !looking) {
                    Icon(Ico.Nearby, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (looking) "Looking…" else "Find on this network")
                }
            }
            if (looking) FilmProgress(Modifier.fillMaxWidth().padding(top = 10.dp))
            Text("Finds servers on this Wi-Fi only. Over a VPN or Tailscale, type the address. " +
                 "An address for a server already here is added to it.",
                 style = MaterialTheme.typography.bodySmall,
                 modifier = Modifier.padding(top = 8.dp),
                 color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        items(found.filter { f -> known.none { it.id == f.id } }, key = { it.id }) { f ->
            Panel(Modifier.fillMaxWidth().clickable {
                if (f.locked) askingFor = f else model.connectTo(f, "")
            }) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(f.name, style = MaterialTheme.typography.titleMedium,
                             modifier = Modifier.weight(1f))
                        if (f.locked) Icon(Ico.Lock,
                                           contentDescription = "needs a password")
                    }
                    Text(f.url, style = MaterialTheme.typography.bodySmall,
                         color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (askingFor?.id == f.id) {
                        TextBox(
                            value = word, onValueChange = { word = it },
                            label = { Text("Password") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Go),
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        )
                        Row(Modifier.padding(top = 6.dp)) {
                            MainKey(onClick = {
                                model.connectTo(f, word); word = ""; askingFor = null
                            }, enabled = !busy) { Text("Connect") }
                            Spacer(Modifier.width(8.dp))
                            TextButton(onClick = { askingFor = null; word = "" }) {
                                Text("Cancel")
                            }
                        }
                    }
                }
            }
        }

        item {
            Spacer(Modifier.height(10.dp))
            Text("Or type an address", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 6.dp))
            TextBox(
                value = typed, onValueChange = { typed = it },
                singleLine = true,
                label = { Text("192.168.0.24:8842") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri,
                                                  imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            TextBox(
                value = word, onValueChange = { word = it },
                singleLine = true,
                label = { Text("Password, if it has one") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password,
                                                  imeAction = ImeAction.Go),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            MainKey(onClick = { model.connect(typed, word); typed = ""; word = "" },
                   enabled = !busy && typed.isNotBlank(),
                   modifier = Modifier.padding(top = 8.dp)) {
                Text(if (busy) "Asking…" else "Connect")
            }
        }

        item {
            Line("App ${com.photomanager.client.BuildConfig.VERSION_NAME}" +
                 (current?.release?.takeIf { it.isNotBlank() }?.let { "  ·  server $it" } ?: ""))
        }
    }
}

/** What the library lives on, ticked with the pencil when it is the one showing. */
@Composable
private fun Machine(thing: Thing, showing: Boolean) =
    Box(Modifier.padding(end = 14.dp).size(56.dp)) {
        Art(thing, Modifier.fillMaxSize())
        if (showing) PencilMark(Mark.TICK, Modifier.align(Alignment.BottomEnd).size(34.dp)
            .semantics { contentDescription = "showing now" }, width = 4.dp, under = MaterialTheme.colorScheme.surface)
    }

@Composable
private fun ServerRow(
    server: Server,
    current: Boolean,
    probes: Map<String, com.photomanager.client.data.Probe>,
    using: String?,
    onOpen: () -> Unit,
    onForget: () -> Unit,
    onPassword: (String) -> Unit,
    onAdd: (String) -> Unit,
    onDrop: (String) -> Unit,
) {
    var asking by remember { mutableStateOf(false) }
    var forgetting by remember { mutableStateOf(false) }
    if (forgetting) Sure("Forget ${server.name}?",
        "Its addresses and password go from this app. Nothing changes on the server.", "Forget",
        { forgetting = false }, onForget)
    var word by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var another by remember { mutableStateOf("") }

    Panel(Modifier.fillMaxWidth().clickable { onOpen() }) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Machine(if (server.platform == "windows" || server.platform == "darwin") Thing.PC else Thing.NAS, current)
                Column(Modifier.weight(1f)) {
                    Text(server.name, style = MaterialTheme.typography.titleMedium)
                    if (server.release.isNotBlank()) Line("Gallery Manager ${server.release}")
                }
                if (server.locked && server.password.isEmpty())
                    Icon(Ico.Lock, contentDescription = "needs a password",
                         tint = MaterialTheme.colorScheme.error)
                IconButton(onClick = { forgetting = true }) {
                    Icon(Ico.Trash, contentDescription = "Forget this one")
                }
            }
            Gap()
            // Every way in, which one is carrying the connection, and how quick it was.
            server.ways.forEach { a ->
                val p = probes[a]
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(a.removePrefix("http://").removePrefix("https://") +
                             if (a == using) ", in use" else "",
                             style = MaterialTheme.typography.bodyMedium)
                        Line(com.photomanager.client.data.Words.howToReach(a).words + when {
                            p == null -> ""
                            p.impostor -> "  ·  answered as a different server"
                            p.answered -> "  ·  ${p.millis} ms"
                            else -> "  ·  no answer"
                        })
                    }
                    if (server.ways.size > 1) TextButton(onClick = { onDrop(a) }) { Text("Remove") }
                }
            }
            if (!adding) WordKey(onClick = { adding = true }) { Text("Add another address") }
            else {
                TextBox(value = another, onValueChange = { another = it }, singleLine = true,
                                  label = { Text("e.g. a Tailscale address") },
                                  keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                                  modifier = Modifier.fillMaxWidth())
                Row {
                    MainKey(onClick = { onAdd(another); another = ""; adding = false },
                           enabled = another.isNotBlank()) { Text("Add") }
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = { adding = false; another = "" }) { Text("Cancel") }
                }
            }
            if (server.locked && !asking) {
                WordKey(onClick = { asking = true }) {
                    Text(if (server.password.isEmpty()) "Enter its password" else "Change its password")
                }
            }
            if (asking) {
                TextBox(
                    value = word, onValueChange = { word = it },
                    label = { Text("Password") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password,
                                                      imeAction = ImeAction.Go),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                Row(Modifier.padding(top = 6.dp)) {
                    MainKey(onClick = { onPassword(word); word = ""; asking = false }) {
                        Text("Save")
                    }
                    Spacer(Modifier.width(8.dp))
                    SideKey(onClick = { asking = false; word = "" }) {
                        Text("Cancel")
                    }
                }
            }
        }
    }
}
