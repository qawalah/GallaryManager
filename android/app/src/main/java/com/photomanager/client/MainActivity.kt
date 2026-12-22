package com.photomanager.client

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.photomanager.client.ui.AlbumsScreen
import com.photomanager.client.ui.BrowseScreen
import com.photomanager.client.ui.FoldersScreen
import com.photomanager.client.ui.HomeScreen
import com.photomanager.client.ui.MoreScreen
import com.photomanager.client.ui.PhotosScreen
import com.photomanager.client.ui.PhotoManagerTheme
import com.photomanager.client.ui.RunsScreen
import com.photomanager.client.ui.SearchScreen
import com.photomanager.client.ui.ServersScreen
import com.photomanager.client.ui.ViewerScreen

class MainActivity : ComponentActivity() {

    private val model: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { PhotoManagerTheme { App(model) } }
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

    val under = where in setOf(Where.SEARCH, Where.FILES, Where.RUNS, Where.SERVERS)
    androidx.activity.compose.BackHandler(enabled = under && viewer == null && server != null) {
        model.go(Where.MORE)
    }

    Scaffold(
        snackbarHost = { SnackbarHost(bar) },
        bottomBar = {
            // Hidden while a photograph is open: the viewer is the whole screen.
            if (viewer == null && server != null) NavigationBar {
                Tab(where == Where.HOME, "Home", Icons.Filled.Home) { model.go(Where.HOME) }
                Tab(where == Where.PHOTOS, "Photos", Icons.Filled.PhotoLibrary) { model.go(Where.PHOTOS) }
                Tab(where == Where.ALBUMS, "Albums", Icons.Filled.Collections) { model.go(Where.ALBUMS) }
                Tab(where == Where.FOLDERS, "Folders", Icons.Filled.Folder) { model.go(Where.FOLDERS) }
                Tab(where == Where.MORE || under, "More", Icons.Filled.MoreHoriz) { model.go(Where.MORE) }
            }
        },
    ) { pad ->
        val m = Modifier.padding(pad)
        // The viewer is drawn INSIDE the scaffold, over the screen but under
        // the snackbar - otherwise "Deleted. Undo" appears behind the photograph.
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
        if (server == null) ServersScreen(model, m)
        else when (where) {
            Where.HOME -> HomeScreen(model, m)
            Where.PHOTOS -> PhotosScreen(model, m)
            Where.ALBUMS -> AlbumsScreen(model, m)
            Where.FOLDERS -> FoldersScreen(model, m)
            Where.MORE -> MoreScreen(model, m)
            Where.SEARCH -> SearchScreen(model, m)
            Where.FILES -> BrowseScreen(model, m)
            Where.RUNS -> RunsScreen(model, m)
            Where.SERVERS -> ServersScreen(model, m)
        }
        if (viewer != null) ViewerScreen(model)
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Tab(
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
