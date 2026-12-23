package com.photomanager.client

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.photomanager.client.data.Light
import com.photomanager.client.data.Server
import com.photomanager.client.phone.PhoneLibrary
import com.photomanager.client.ui.AlbumsScreen
import com.photomanager.client.ui.Art
import com.photomanager.client.ui.BackupScreen
import com.photomanager.client.ui.BrowseScreen
import com.photomanager.client.ui.CameraScreen
import com.photomanager.client.ui.CardScreen
import com.photomanager.client.ui.FilmProgress
import com.photomanager.client.ui.FoldersScreen
import com.photomanager.client.ui.HomeScreen
import com.photomanager.client.ui.Ico
import com.photomanager.client.ui.LocalTable
import com.photomanager.client.ui.Mark
import com.photomanager.client.ui.PageScreen
import com.photomanager.client.ui.PencilMark
import com.photomanager.client.ui.PhotoManagerTheme
import com.photomanager.client.ui.PhotosScreen
import com.photomanager.client.ui.RunsScreen
import com.photomanager.client.ui.SearchScreen
import com.photomanager.client.ui.ServersScreen
import com.photomanager.client.ui.SettingsScreen
import com.photomanager.client.ui.SignKey
import com.photomanager.client.ui.Thing
import com.photomanager.client.ui.ToolsScreen
import com.photomanager.client.ui.TransferScreen
import com.photomanager.client.ui.ViewerScreen
import com.photomanager.client.ui.rememberPhotoAccess
import com.photomanager.client.ui.topRule

class MainActivity : ComponentActivity() {

    private val model: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val kept by model.prefs.now.collectAsStateWithLifecycle()
            val dark = when (kept.look) { Light.PHONE -> isSystemInDarkTheme(); Light.DAY -> false; Light.NIGHT -> true }
            // The clock and the battery follow the app's own look, which may not be the phone's.
            LaunchedEffect(dark) { WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark } }
            PhotoManagerTheme(dark) { App(model) }
        }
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
    // photo deleted ten minutes earlier under "that mark did not save".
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

    // A wide window seats the three modes down its side, where the hands are.
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    val seats = viewer == null && server != null
    val m = MaterialTheme.colorScheme
    Scaffold(
        containerColor = m.background,
        snackbarHost = { SnackbarHost(bar) { Snackbar(it, shape = MaterialTheme.shapes.small) } },
        bottomBar = {
            // Hidden while a photo is open: the viewer is the whole screen.
            if (seats && !wide) NavigationBar(containerColor = m.surface, modifier = Modifier.topRule(m.outlineVariant)) {
                SEATS.forEach { (mode, words, icon) ->
                    val on = where.mode == mode
                    NavigationBarItem(on, { model.go(mode) }, { Icon(icon, contentDescription = words) },
                        label = { Text(words) }, colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = LocalTable.current.pencil, selectedTextColor = m.onSurface,
                            indicatorColor = Color.Transparent, unselectedIconColor = m.onSurfaceVariant,
                            unselectedTextColor = m.onSurfaceVariant))
                }
            }
        },
    ) { pad ->
        Row(Modifier.fillMaxSize()) {
            if (seats && wide) NavigationRail(containerColor = m.surface, modifier = Modifier.fillMaxHeight()) {
                SEATS.forEach { (mode, words, icon) ->
                    NavigationRailItem(where.mode == mode, { model.go(mode) }, { Icon(icon, contentDescription = words) },
                        Modifier.padding(vertical = 6.dp), label = { Text(words) }, colors = NavigationRailItemDefaults.colors(
                            selectedIconColor = LocalTable.current.pencil, selectedTextColor = m.onSurface,
                            indicatorColor = Color.Transparent, unselectedIconColor = m.onSurfaceVariant,
                            unselectedTextColor = m.onSurfaceVariant))
                }
            }
            // The viewer is drawn INSIDE the scaffold, over the screen but under
            // the snackbar - otherwise "Deleted. Undo" appears behind the photo.
            Box(Modifier.weight(1f).fillMaxHeight()) {
                Column(Modifier.fillMaxSize().padding(pad)) {
                    if (server != null && where.mode != null) {
                        if (where.mode != Mode.TRANSFER) Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) { LibraryMenu(model, server, known) }
                            if (where.mode == Mode.VIEW) SignKey(Ico.Search, "Search",
                                tint = if (where == Where.SEARCH) LocalTable.current.pencil else m.onSurface) { model.go(Where.SEARCH) }
                            SignKey(Ico.Settings, "Settings", Modifier.padding(end = 4.dp)) { model.go(Where.SETTINGS) }
                        }
                        if (where.mode == Mode.VIEW) Pages(where) { model.go(it) }
                    }
                    Screen(model, where, server == null, starting)
                }
                if (viewer != null) ViewerScreen(model)
            }
        }
    }
}

private val SEATS = listOf(Triple(Mode.VIEW, "View", Ico.Slide), Triple(Mode.TOOLS, "Tools", Ico.Box),
                           Triple(Mode.TRANSFER, "Transfer", Ico.Swap))

@Composable
private fun ColumnScope.Screen(model: AppViewModel, where: Where, none: Boolean, starting: Boolean) {
    // Photos take all the width there is; what is read or filled in keeps to a page's.
    val page = Modifier.weight(1f).align(Alignment.CenterHorizontally).widthIn(max = 720.dp)
    val all = Modifier.weight(1f)
    if (none && starting) Column(page.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally,
                                 verticalArrangement = Arrangement.Center) {
        Art(Thing.PHONE, Modifier.size(140.dp))
        Text("Starting the library on this phone…", style = MaterialTheme.typography.titleLarge,
             textAlign = TextAlign.Center, modifier = Modifier.padding(top = 24.dp, bottom = 16.dp))
        FilmProgress(Modifier.width(220.dp))
    }
    else if (none) ServersScreen(model, page)
    else when (where) {
        Where.HOME -> HomeScreen(model, all)
        Where.PHOTOS -> PhotosScreen(model, all)
        Where.ALBUMS -> AlbumsScreen(model, all)
        Where.FOLDERS -> FoldersScreen(model, all)
        Where.SEARCH -> SearchScreen(model, page)
        Where.FILES -> BrowseScreen(model, all)
        Where.RUNS -> RunsScreen(model, page)
        Where.TOOLS -> ToolsScreen(model, page)
        Where.PAGE -> PageScreen(model, all)
        Where.TRANSFER -> TransferScreen(model, page)
        Where.CAMERA -> CameraScreen(model, page)
        Where.CARD -> CardScreen(model, page)
        Where.BACKUP -> BackupScreen(model, page)
        Where.SETTINGS -> SettingsScreen(model, page)
        Where.SERVERS -> ServersScreen(model, page)
    }
}

/** Whose photos these are, and the way to somebody else's. */
@Composable
private fun LibraryMenu(model: AppViewModel, showing: Server?, known: List<Server>) {
    var open by remember { mutableStateOf(false) }
    val phone = rememberPhotoAccess({ model.say(it) }) { model.openPhone() }
    Box(Modifier.padding(start = 6.dp)) {
        TextButton(onClick = { open = true }, shape = MaterialTheme.shapes.small,
                   colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                   contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
            Text(showing?.name.orEmpty(), style = MaterialTheme.typography.labelLarge)
            Icon(Ico.Down, contentDescription = "Change library", Modifier.padding(start = 4.dp).size(18.dp))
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

/**
 * The pages of the library, named at the size of a title because each one IS
 * the title of what is under it. Where you are is underlined with the pencil.
 * Search is a key above them: as the fifth of six it lay past the edge of a phone.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Pages(where: Where, go: (Where) -> Unit) {
    val all = listOf(Where.HOME to "Home", Where.PHOTOS to "Photos", Where.ALBUMS to "Albums",
                     Where.FOLDERS to "Folders", Where.FILES to "Files")
    Row(Modifier.fillMaxWidth().testTag("pages").horizontalScroll(rememberScrollState()).selectableGroup()
            .padding(horizontal = 8.dp)) {
        all.forEach { (to, words) ->
            val on = to == where
            val near = remember { BringIntoViewRequester() }
            LaunchedEffect(on) { if (on) near.bringIntoView() }
            Box(Modifier.bringIntoViewRequester(near)
                    .selectable(on, role = Role.Tab, onClick = { go(to) })
                    .heightIn(min = 48.dp).padding(horizontal = 8.dp), contentAlignment = Alignment.CenterStart) {
                // All five on a phone of ordinary width: one past the edge is a page nobody finds.
                Text(words, style = MaterialTheme.typography.titleMedium,
                     color = if (on) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.outline)
                if (on) PencilMark(Mark.LINE, Modifier.matchParentSize().wrapContentHeight(Alignment.Bottom).height(9.dp),
                                   width = 3.5.dp, key = where)
            }
        }
    }
}
