package com.photomanager.client

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.photomanager.client.data.PlanView
import com.photomanager.client.data.PlansToRead
import com.photomanager.client.data.ToolResult
import com.photomanager.client.data.Tools
import com.photomanager.client.ui.CheckList
import com.photomanager.client.ui.Outcome
import com.photomanager.client.ui.PhotoManagerTheme
import com.photomanager.client.ui.Working
import com.photomanager.client.ui.lasted
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * What a tool will do, the wait for it and what came of it, drawn from answers made here, so it runs without a server.
 * The height is what the app's own bars leave of an ordinary phone. Each page is saved to `app/build/screens/check-*.png` as well: by day, by night, and on a small phone with large words.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h520dp-notnight-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CheckListTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private val tool = Tools.tool(PlansToRead.sort()).copy(name = "bydate", title = "Sort into folders")
    private var applied = 0

    private fun show(dark: Boolean = false, what: @Composable () -> Unit) {
        ui.setContent { PhotoManagerTheme(dark) { Surface(Modifier.fillMaxSize(), color = androidx.compose.material3.MaterialTheme.colorScheme.background) { what() } } }
        ui.waitForIdle()
    }

    private fun check(p: PlanView, dark: Boolean = false) = show(dark) {
        Column { CheckList(ToolRun(tool, "NAS", emptyMap(), Step.CHECK, "1", plan = p), p, Modifier.weight(1f),
            photo = { path, m -> Box(m.background(Color(0xFF6E8299 + path.hashCode() % 64 * 0x010101))) },
            onApply = { applied++ }, onFullPage = {}, onAct = {}) }
    }

    private fun shot(name: String) {
        ui.waitForIdle()
        val w = (ui.onNode(isRoot()).fetchSemanticsNode().root as ViewRootForTest).view.rootView
        val picture = Bitmap.createBitmap(w.width, w.height, Bitmap.Config.ARGB_8888)
        ui.runOnUiThread { w.draw(Canvas(picture)) }
        File(File("build/screens").apply { mkdirs() }, "check-$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun to(words: String, part: Boolean = false) = ui.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(words, substring = part))
    private fun absent(words: String) = ui.onAllNodesWithText(words, substring = true).fetchSemanticsNodes().isEmpty()

    /** What the owner could not find: how many of what, whether it is safe, and which folders. All on the first screen. */
    @Test fun theSortIsReadWithoutScrolling() {
        check(Tools.plan(PlansToRead.sort())); shot("sort-day")
        for (s in listOf("Move 422 files", "205 photos, 204 RAW files and 13 sidecars.", "Into 4 new folders", "2026/12", "2019/04", "Move 422"))
            ui.onNodeWithText(s).assertIsDisplayed()
        ui.onNodeWithText("Nothing is overwritten", substring = true).assertIsDisplayed()
        ui.onNodeWithText("The Destination folder is blank", substring = true).assertIsDisplayed()
        // Where they are built stands under the heading. Where they come from is a folder by its name, and its whole path when pressed.
        ui.onNode(hasContentDescription(PlansToRead.INBOX)).assertIsDisplayed()
        to("From, and new folders built in", part = true)
        ui.onNodeWithText("From, and new folders built in", substring = true).performClick(); ui.waitForIdle()
        ui.onAllNodesWithText(PlansToRead.INBOX, substring = true).fetchSemanticsNodes().let { n -> assertTrue(n.any { it.config[SemanticsProperties.Text].size > 1 }) }
        to("Move 422 files")
        assertTrue("noughts wait under Details", absent("Videos filed by their own date"))
        ui.onNodeWithText("Move 422").performClick(); assertEquals(1, applied)
    }

    @Test fun everyFigureNoteAndFolderIsUnderDetails() {
        val p = Tools.plan(PlansToRead.sort())
        check(p)
        to("Details"); ui.onNodeWithText("Details").assertHeightIsAtLeast(48.dp).performClick(); shot("sort-details")
        for ((what, _) in p.stats.filter { !it.second.startsWith("/") }) ui.onNodeWithText(what.trim()).assertExists()
        for (n in p.notes) assertTrue(n, !absent(n) || n.startsWith("The Destination"))
        ui.onNodeWithText("Previews tree", substring = true).assertExists()
    }

    @Test fun aFolderOpensToItsPhotosAndAPhotoToItsPaths() {
        check(Tools.plan(PlansToRead.sort()))
        fun state(s: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, s)
        to("2026/12"); ui.onNode(hasText("2026/12") and state("Closed")).performClick(); ui.waitForIdle()
        ui.onNode(hasText("2026/12") and state("Open")).assertExists()
        ui.onNodeWithText("DSC04701.JPG").assertExists()
        ui.onNodeWithText("DSC04701.JPG").performClick(); shot("sort-folder")
        ui.onNodeWithText("${PlansToRead.INBOX}/2026/12/DSC04701.JPG").assertExists()
        to("Show more of the 187"); ui.onNodeWithText("Show more of the 187").performClick(); ui.waitForIdle()
        to("DSC04792.JPG")
    }

    @Test fun byNight() { check(Tools.plan(PlansToRead.sort()), dark = true); shot("sort-night") }

    @Config(sdk = [34], qualifiers = "w360dp-h640dp-notnight-xhdpi", fontScale = 1.5f)
    @Test fun onASmallPhoneWithLargeWords() { check(Tools.plan(PlansToRead.sort())); shot("sort-large")
        ui.onNode(hasScrollToNodeAction()).performTouchInput { swipeUp() }; shot("sort-large-further")
        ui.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Destination folder is blank", substring = true))
        for (s in listOf("Into 4 new folders", "2019/04", "Details")) { to(s); ui.onNodeWithText(s).assertExists() } }

    @Test fun whatCannotBeTakenBackIsSaidAsWhatItIs() {
        check(Tools.plan(PlansToRead.strip())); shot("strip")
        ui.onNodeWithText("High risk. The location is removed from the file itself.", substring = true).assertIsDisplayed()
        ui.onNodeWithText("Folders unreadable").assertIsDisplayed()
        to("251 left alone"); ui.onNodeWithText("251 left alone").performClick(); ui.waitForIdle()
        to("250"); ui.onNode(hasText("250") and hasText("already without a location") and hasClickAction()).performClick(); shot("strip-left")
        to("DSC_1.JPG"); ui.onNodeWithText("DSC_1.JPG").assertExists()
        to("it could not be checked"); ui.onNodeWithText("a.RW2").assertExists()
    }

    @Test fun aRefusalIsSeenFirstAndCannotBeApplied() {
        val why = "1 folder could not be read, so this is not the whole folder."
        check(Tools.plan(PlansToRead.strip(why))); shot("blocked")
        ui.onNodeWithText(why).assertIsDisplayed()
        ui.onNodeWithText("could not read /volume1/Photos/2020", substring = true).assertIsDisplayed()
        ui.onAllNodesWithText("Strip the location from 3").fetchSemanticsNodes().let { assertTrue(it.isEmpty()) }
    }

    @Test fun aReportShowsItsFiguresAndNothingToApply() {
        check(Tools.plan(PlansToRead.report())); shot("report")
        for (s in listOf("1.6 TB", "0 B", "48,211", "2021/San Francisco")) ui.onNodeWithText(s).assertIsDisplayed()
        ui.onNodeWithText("2021/San Francisco").performClick(); ui.waitForIdle()
        ui.onNodeWithText("737 KB").assertExists()
    }

    private fun waiting(r: ToolRun, dark: Boolean = false) = show(dark) { Column { Working(r, Modifier.weight(1f)) { applied++ } } }

    @Test fun theWaitCountsWhenTheServerDoes() {
        val at = ToolRun(tool.copy(groups = listOf(com.photomanager.client.data.ToolGroup("", false, listOf(
            com.photomanager.client.data.ToolOption("folder", "Folders", "folders", "", setting = "library"))))),
            "NAS", mapOf("folder" to PlansToRead.INBOX), Step.LOOKING, "1", done = 1204, total = 12410, now = "DSC04711_a_name_far_too_long_for_one_line_of_a_phone_that_is_held_upright.JPG")
        waiting(at); shot("waiting")
        ui.onNodeWithText("Nothing is changed yet.").assertIsDisplayed()
        ui.onNodeWithText("1,204").assertIsDisplayed(); ui.onNodeWithText("of 12,410").assertIsDisplayed()
        ui.onNode(hasContentDescription(PlansToRead.INBOX)).assertExists()
        ui.onNodeWithText("Stop").performClick(); assertEquals(1, applied)
    }

    @Test fun theWaitOnAServerThatDoesNotCount() {
        waiting(ToolRun(tool, "NAS", emptyMap(), Step.LOOKING, "1"), dark = true); shot("waiting-night")
        ui.onNodeWithText("Looking through the folders").assertIsDisplayed()
        assertEquals("59 s", lasted(59)); assertEquals("2 min 5 s", lasted(125))
    }

    @Test fun theWaitWhileItWorksSaysWhatIsBeingDone() {
        waiting(ToolRun(tool, "NAS", emptyMap(), Step.APPLYING, "1", 90, 422, plan = Tools.plan(PlansToRead.sort()))); shot("applying")
        ui.onNodeWithText("Move 422 files").assertIsDisplayed(); ui.onNodeWithText("Nothing is overwritten", substring = true).assertIsDisplayed()
    }

    private fun outcome(res: ToolResult) = show { Column { Outcome(ToolRun(tool, "NAS", emptyMap(), Step.DONE, "1", result = res), res, Modifier.weight(1f), {}, {}, {}) } }

    @Test fun whatHappenedSaysWhereThePhotosAre() {
        outcome(ToolResult(422, 0, false, listOf("Files moved" to "422", "Failed" to "0", "Empty folders tidied" to "0"),
            listOf("Every photo is under the year and month it was taken. Anything without a capture time is exactly where it was."), "12", PlansToRead.INBOX)); shot("done")
        for (s in listOf("422 done.", "Files moved", "See the photos", "Put it back", "Done")) ui.onNodeWithText(s).assertIsDisplayed()
        ui.onNodeWithText("The photos are in", substring = true).assertIsDisplayed()
        assertTrue(absent("Empty folders tidied")); ui.onNodeWithText("Details").performClick(); ui.waitForIdle()
        ui.onNodeWithText("Empty folders tidied").assertExists()
    }

    @Test fun whatFailedIsReadWithoutPressing() {
        outcome(ToolResult(400, 22, false, listOf("Files moved" to "400", "Failed" to "22"), (1..22).map { "DSC_$it.JPG: permission denied" })); shot("failed")
        ui.onNodeWithText("400 done, 22 failed.").assertIsDisplayed(); ui.onNodeWithText("DSC_1.JPG: permission denied").assertIsDisplayed()
        to("DSC_22.JPG", part = true)
    }
}
