package com.photomanager.client

import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsCompat.Type
import com.photomanager.client.data.Detail
import com.photomanager.client.ui.DetailSheet
import com.photomanager.client.ui.FolderPicker
import com.photomanager.client.ui.PhotoManagerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * What stands over a page keeps clear of the clock and the navigation keys (owner, 2027-01-02: "Use 2027-01-01 23.56" lay
 * under Home and Back on Android 15 and could hardly be pressed).
 *
 * Robolectric has no bars, so they are handed to the window as Android hands them, and its screen is as tall as the
 * display, as Android 15 says it is. What the window manager does with a window's size is not here: that was looked at on
 * an emulator.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-mdpi")
class ClearOfTheBarsTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private val clock = 24
    private val keys = 48

    private fun show(dark: Boolean = false, what: @Composable () -> Unit) {
        ui.setContent { PhotoManagerTheme(dark, what) }
        ui.waitForIdle()
    }

    private fun windowOf(node: SemanticsNodeInteraction): View = (node.fetchSemanticsNode().root as ViewRootForTest).view.rootView

    private fun bars(window: View, keyboard: Int = 0) {
        val said = WindowInsetsCompat.Builder()
            .setInsets(Type.statusBars(), Insets.of(0, clock, 0, 0)).setVisible(Type.statusBars(), true)
            .setInsets(Type.navigationBars(), Insets.of(0, 0, 0, keys)).setVisible(Type.navigationBars(), true)
            .setInsets(Type.ime(), Insets.of(0, 0, 0, keyboard)).setVisible(Type.ime(), keyboard > 0).build()
        ui.runOnUiThread { ViewCompat.dispatchApplyWindowInsets(window, said) }
        shadowOf(Looper.getMainLooper()).idle(); ui.waitForIdle()
    }

    private fun top(n: SemanticsNodeInteraction) = n.fetchSemanticsNode().boundsInWindow.top
    private fun foot(n: SemanticsNodeInteraction) = n.fetchSemanticsNode().boundsInWindow.bottom

    private val here = ToolsState.Places("/volume1/Photos/Inbox/2027-01-01 23.56", "/volume1/Photos/Inbox",
        (1..40).map { ToolsState.Place("Folder $it", "/volume1/Photos/Inbox/2027-01-01 23.56/$it", false, true) }, "")

    @Test fun theKeyThatChoosesAFolderIsAboveTheNavigationKeys() {
        var got = ""
        show { FolderPicker("Folders to sort", here.path, look = { here }, onDismiss = {}) { got = it } }
        val use = ui.onNodeWithText("Use 2027-01-01 23.56")
        val window = windowOf(use)
        bars(window)
        assertEquals("the page fills the screen", 891, window.height)
        assertTrue("foot at ${foot(use)}", foot(use) <= 891 - keys)
        assertTrue("and not floating far above them", foot(use) >= 891 - keys - 24)
        assertTrue("the title is clear of the clock", top(ui.onNodeWithText("Folders to sort")) >= clock)
        // With a keyboard up it goes above that.
        bars(window, keyboard = 300)
        assertTrue("foot at ${foot(use)}", foot(use) <= 891 - 300)
        bars(window)
        use.performClick()
        assertEquals(here.path, got)
    }

    private fun clockIsDark(words: String): Boolean {
        val window = (dialogLayout(windowOf(ui.onNodeWithText(words))) as androidx.compose.ui.window.DialogWindowProvider).window
        val c = WindowCompat.getInsetsController(window, window.decorView)
        assertEquals(c.isAppearanceLightStatusBars, c.isAppearanceLightNavigationBars)
        return c.isAppearanceLightStatusBars
    }

    private fun dialogLayout(v: View): View? = if (v is androidx.compose.ui.window.DialogWindowProvider) v
        else (v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { dialogLayout(g.getChildAt(it)) } }

    private fun picker(dark: Boolean) = show(dark) { FolderPicker("Folders to sort", here.path, look = { here }, onDismiss = {}) {} }
    private fun sheet(dark: Boolean) = show(dark) { DetailSheet(detail) {} }

    /** The app's own look decides, which may not be the phone's: this one has its day look. */
    @Test fun theClockIsDarkOverAPageByDay() { picker(false); assertTrue(clockIsDark("Folders to sort")) }
    @Test fun theClockIsLightOverAPageByNight() { picker(true); assertTrue(!clockIsDark("Folders to sort")) }
    @Test fun theClockIsLightOverASheetByNight() { sheet(true); assertTrue(!clockIsDark("DSC1.jpg")) }

    private val detail = Detail(name = "DSC1.jpg", folder = "Spain", rows = (1..60).map { "Row $it" to "value $it" },
                                tags = emptyList(), files = emptyList(), lat = null, lon = null)

    /** The sheets have windows of Material's own making, which does this already. Held here, should that change. */
    @Test fun theLastLineOfASheetCanBeReadAboveTheNavigationKeys() {
        sheet(dark = false)
        val last = ui.onNode(hasText("value 60"))
        bars(windowOf(last))
        last.performScrollTo(); ui.waitForIdle()
        assertTrue("foot at ${foot(last)}", foot(last) <= 891 - keys)
    }
}
