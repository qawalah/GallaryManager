package com.photomanager.client.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.photomanager.client.phone.Hotspot
import com.photomanager.client.phone.Storage
import com.photomanager.client.phone.Whereabouts

/**
 * Ask for the phone's photos, and go on with what was pressed once they are
 * given. Android splits it over a dialog and a settings screen; whoever comes
 * back from either finds the app doing what they asked, not a button to press
 * again.
 */
@Composable
fun rememberPhotoAccess(refused: (String) -> Unit, then: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val go by rememberUpdatedState(then)
    val no by rememberUpdatedState(refused)
    val screen = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (Storage.allowed(context)) go()
        else no("Gallery Manager still may not see the photos on this phone.")
    }
    val dialog = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        when {
            Storage.allowed(context) -> go()
            !Storage.whole(context) || Build.VERSION.SDK_INT < 30 -> {
                // Android stops showing a dialog that was refused twice. The
                // app's own page in Settings is then the only way.
                no("Allow photos and videos for Gallery Manager, then come back.")
                screen.launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                     Uri.parse("package:${context.packageName}")))
            }
            else -> screen.launch(Storage.askScreen(context))
        }
    }
    return {
        when {
            Storage.allowed(context) -> go()
            Storage.whole(context) && Build.VERSION.SDK_INT >= 30 -> screen.launch(Storage.askScreen(context))
            else -> dialog.launch(Storage.dialogs)
        }
    }
}

/**
 * The notification, the location if a track is kept, and what Android wants for
 * a hotspot. All may be refused; receiving goes on without, and says what is missing.
 */
@Composable
fun rememberReceivingAccess(track: Boolean, hotspot: Boolean, then: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val go by rememberUpdatedState(then)
    val dialog = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { go() }
    return {
        val ask = buildList {
            if (Build.VERSION.SDK_INT >= 33 && !Storage.has(context, Manifest.permission.POST_NOTIFICATIONS))
                add(Manifest.permission.POST_NOTIFICATIONS)
            if (hotspot && Build.VERSION.SDK_INT >= 33 && !Storage.has(context, Hotspot.permission)) add(Hotspot.permission)
            // Before Android 13 a hotspot is started with the exact location or not at all.
            if ((track && !Whereabouts.allowed(context)) ||
                (hotspot && Build.VERSION.SDK_INT < 33 && !Storage.has(context, Hotspot.permission))) {
                add(Manifest.permission.ACCESS_COARSE_LOCATION); add(Manifest.permission.ACCESS_FINE_LOCATION)
            }
        }
        if (ask.isEmpty()) go() else dialog.launch(ask.toTypedArray())
    }
}

/**
 * The location, and for all day also with the app closed. Android wants the
 * second asked by itself, after the first, and answers it on a settings screen.
 */
@Composable
fun rememberLocationAccess(refused: (String) -> Unit, then: () -> Unit): (Boolean) -> Unit {
    val context = LocalContext.current
    val go by rememberUpdatedState(then)
    val no by rememberUpdatedState(refused)
    val always = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (Whereabouts.allDay(context)) go()
        else no("For all day, choose Allow all the time under Location. Until then it is only written down while receiving.")
    }
    val wanted = androidx.compose.runtime.remember { booleanArrayOf(false) }
    fun next() = if (wanted[0] && !Whereabouts.allDay(context)) always.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) else go()
    val first = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (Whereabouts.allowed(context)) next()
        else no("Allow location for Gallery Manager in Android's settings first.")
    }
    return { allDay ->
        wanted[0] = allDay
        if (Whereabouts.allowed(context)) next()
        else first.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
    }
}
