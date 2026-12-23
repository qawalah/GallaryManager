package com.photomanager.client

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.photomanager.client.data.Server
import com.photomanager.client.phone.PhoneLibrary
import com.photomanager.client.ui.AlbumsScreen
import com.photomanager.client.ui.BackupScreen
import com.photomanager.client.ui.BrowseScreen
import com.photomanager.client.ui.CameraScreen
import com.photomanager.client.ui.CardScreen
import com.photomanager.client.ui.FoldersScreen
import com.photomanager.client.ui.HomeScreen
import com.photomanager.client.ui.PageScreen
import com.photomanager.client.ui.PhotoManagerTheme
import com.photomanager.client.ui.PhotosScreen
import com.photomanager.client.ui.RunsScreen
import com.photomanager.client.ui.SearchScreen
import com.photomanager.client.ui.ServersScreen
import com.photomanager.client.ui.ToolsScreen
import com.photomanager.client.ui.TransferScreen
import com.photomanager.client.ui.ViewerScreen
import com.photomanager.client.ui.rememberPhotoAccess

class MainActivity : ComponentActivity() {

    private val model: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { PhotoManagerTheme { App(model) } }
        if (savedInstanceState == null) plugged(intent)
    }

    override fun onNewIntent(intent: android.content.Intent) { super.onNewIntent(intent); plugged(intent) }

    /** A camera was connected, and Android opened the app for it. */
    private fun plugged(intent: android.content.Intent?) {
        if (intent?.action == android.hardware.usb.UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            model.transfer.refreshCards(); model.go(Where.CARD)
        }
    }
}

@Composable
private fun App(model: AppViewModel) {
    val where by model.where.collectAsStateWithLifecycle()
    val server by model.server.collectAsStateWithLifecycle()
    val note by model.note.collectAsStateWithLifecycle()
    val viewer by model.viewer.collectAsStateWithLifecycle()
    val bar = remember { SnackbarHostState() }

    // A message arrives here once. It offers Undo only if THIS message carries
    // one - asking "is there something to undo" instead offered to restore a
    // photograph deleted ten minutes earlier under "that mark did not save".
    LaunchedEffect(note) {
        val n = note ?: return@LaunchedEffect
        val result = bar.showSnackbar(
            message = n.text,
            actionLabel = if (n.undo != null) "Undo" else null,
            withDismissAction = true,
            duration = if (n.undo != null) androidx.compose.material3.SnackbarDuration.Long
                       else androidx.compose.material3.SnackbarDuration.Short,
        )
        if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) n.undo?.invoke()
        model.clearNote(n)
    }

    val known by model.known.collectAsStateWithLifecycle()
    val starting by model.starting.collectAsStateWithLifecycle()
    // Declared before the screens, so whatever a screen does with Back (an open
    // album, a folder to walk out of, a tool's list) comes first.
    androidx.activity.compose.BackHandler(enabled = viewer == null && server != null && where != Where.HOME) {
        model.back()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(bar) },
        topBar = {
            if (viewer == null && server != null && where != Where.SERVERS) Column(Modifier.statusBarsPadding()) {
                if (where.mode != Mode.TRANSFER) LibraryMenu(model, server, known)
                if (where.mode == Mode.VIEW) Pages(where) { model.go(it) }
            }
        },
        bottomBar = {
            // Hidden while a photograph is open: the viewer is the whole screen.
            if (viewer == null && server != null) NavigationBar {
                Seat(where.mode == Mode.VIEW, "View", Icons.Filled.PhotoLibrary) { model.go(Mode.VIEW) }
                Seat(where.mode == Mode.TOOLS, "Tools", Icons.Filled.Build) { model.go(Mode.TOOLS) }
                Seat(where.mode == Mode.TRANSFER, "Transfer", Icons.Filled.SwapVert) { model.go(Mode.TRANSFER) }
            }
        },
    ) { pad ->
        val m = Modifier.padding(pad)
        // The viewer is drawn INSIDE the scaffold, over the screen but under
        // the snackbar - otherwise "Deleted. Undo" appears behind the photograph.
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
        if (server == null && starting) Column(m.padding(24.dp)) {
            Text("Starting the library on this phone…")
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))
        }
        else if (server == null) ServersScreen(model, m)
        else when (where) {
            Where.HOME -> HomeScreen(model, m)
            Where.PHOTOS -> PhotosScreen(model, m)
            Where.ALBUMS -> AlbumsScreen(model, m)
            Where.FOLDERS -> FoldersScreen(model, m)
            Where.SEARCH -> SearchScreen(model, m)
            Where.FILES -> BrowseScreen(model, m)
            Where.RUNS -> RunsScreen(model, m)
            Where.TOOLS -> ToolsScreen(model, m)
            Where.PAGE -> PageScreen(model, m)
            Where.TRANSFER -> TransferScreen(model, m)
            Where.CAMERA -> CameraScreen(model, m)
            Where.CARD -> CardScreen(model, m)
            Where.BACKUP -> BackupScreen(model, m)
            Where.SERVERS -> ServersScreen(model, m)
        }
        if (viewer != null) ViewerScreen(model)
        }
    }
}

/** Whose photos these are, and the way to somebody else's. */
@Composable
private fun LibraryMenu(model: AppViewModel, showing: Server?, known: List<Server>) {
    var open by remember { mutableStateOf(false) }
    val phone = rememberPhotoAccess({ model.say(it) }) { model.openPhone() }
    Box(Modifier.padding(horizontal = 4.dp)) {
        TextButton(onClick = { open = true }) {
            Text(showing?.name.orEmpty(), style = MaterialTheme.typography.titleMedium)
            Icon(Icons.Filled.ArrowDropDown, contentDescription = "Change library")
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(PhoneLibrary.NAME) }, onClick = { open = false; phone() })
            known.filterNot { it.local }.forEach { s ->
                DropdownMenuItem(text = { Text(s.name) }, onClick = { open = false; model.show(s.id) })
            }
            HorizontalDivider()
            DropdownMenuItem(text = { Text("Servers…") }, onClick = { open = false; model.go(Where.SERVERS) })
        }
    }
}

/** The pages of the library. Tabs with a line under one, because these are places and not choices. */
@Composable
private fun Pages(where: Where, go: (Where) -> Unit) {
    val all = listOf(Where.HOME to "Home", Where.PHOTOS to "Photos", Where.ALBUMS to "Albums",
                     Where.FOLDERS to "Folders", Where.SEARCH to "Search", Where.FILES to "Files")
    ScrollableTabRow(selectedTabIndex = all.indexOfFirst { it.first == where }.coerceAtLeast(0), edgePadding = 4.dp,
                       modifier = Modifier.testTag("pages")) {
        all.forEach { (to, words) -> Tab(selected = to == where, onClick = { go(to) }, text = { Text(words) }) }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Seat(
    on: Boolean,
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    NavigationBarItem(
        selected = on,
        enabled = enabled,
        onClick = onClick,
        icon = { Icon(icon, contentDescription = label) },
        label = { Text(label) },
    )
}
