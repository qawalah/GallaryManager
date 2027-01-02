package com.photomanager.client.ui

import android.os.Build
import android.view.Window
import android.view.WindowManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat

/**
 * A page of its own over the one below, up to all four edges of the screen, with what is on it clear of the clock,
 * the navigation keys and the keyboard.
 *
 * `usePlatformDefaultWidth = false` is not the way to fill a screen. Compose then makes the page as tall as the screen it
 * is told about, and from Android 15 that is all of it, bars included, while the window still stops at the bars and
 * reports none. The page hung out of its window at the foot, and its last key lay under the navigation keys. Here the
 * window fills the screen because it is told to, and says that the page keeps clear of the bars by itself.
 */
@Composable
internal fun WholeScreen(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) =
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(decorFitsSystemWindows = false)) {
        val ground = MaterialTheme.colorScheme.background
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.fill(dark = ground.luminance() < 0.5f) }
        Surface(Modifier.fillMaxSize(), color = ground) { Column(Modifier.safeDrawingPadding(), content = content) }
    }

private fun Window.fill(dark: Boolean) {
    setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
    // A dialog's window stops at the bars by itself, and the page below would show behind the clock.
    attributes = attributes.apply {
        if (Build.VERSION.SDK_INT >= 30) { fitInsetsTypes = 0; fitInsetsSides = 0 }
        if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
    }
    // Without the flag a dialog's bars are black, whatever colour is asked for.
    addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
    @Suppress("DEPRECATION") run { statusBarColor = 0; navigationBarColor = 0 }
    clock(dark)
}

private fun Window.clock(dark: Boolean) =
    WindowCompat.getInsetsController(this, decorView).run { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark }

/**
 * The window in front says how the clock and the battery are drawn. A sheet says it by the phone's day or night, which
 * the app's own look may not follow, and a tall one reaches up behind them.
 */
@Composable
internal fun ClockOnSheet() {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    SideEffect { window?.clock(dark) }
}
