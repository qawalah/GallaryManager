package com.photomanager.client

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.lifecycle.ViewModelProvider
import com.photomanager.client.data.Marking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * The screens, composed and driven with synthetic touches against a REAL
 * Photo Manager server holding the sample library.
 *
 * Not a phone: Robolectric draws Compose on the JVM, and the touches are
 * injected through Compose's own pointer pipeline - which is exactly the path
 * the hand-written gesture detector sits on, so the arithmetic, the axis
 * decision and the hand-back to the pager are all exercised for real. What it
 * cannot say is how any of it FEELS under a thumb.
 *
 *   PM_TEST_SERVER=http://127.0.0.1:8899 ./gradlew testDebugUnitTest
 *
 * Skipped when no server is given. Marks it makes are put back where it can.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreensTest {

    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private val server = System.getProperty("pm.server").orEmpty()
    private lateinit var vm: AppViewModel

    @Before fun connect() {
        assumeTrue("no PM_TEST_SERVER given", server.isNotBlank())
        vm = ViewModelProvider(ui.activity)[AppViewModel::class.java]
        vm.connect(server, "")
        ui.waitUntil(30_000) { vm.home.value.board != null }
    }

    private fun photo(path: String): JsonObject {
        val c = URL("$server/api/photo?path=" + URLEncoder.encode(path, "UTF-8")).openConnection()
        return Json.parseToJsonElement(c.getInputStream().bufferedReader().readText()) as JsonObject
    }

    private fun post(body: String) {
        val c = URL("$server/api/photo").openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true
        c.outputStream.use { it.write(body.toByteArray()) }
        c.inputStream.close()
    }

    private fun stars(path: String) = photo(path)["stars"]!!.jsonPrimitive.int
    private fun tags(path: String) = photo(path)["tags"]!!.jsonArray.map { it.jsonPrimitive.content }

    @Test fun homeShowsTheLibrary() {
        ui.onNodeWithText("Photographs").assertExists()
        ui.onAllNodesWithText("Which camera").fetchSemanticsNodes().let { assertTrue(it.isNotEmpty()) }
    }

    @Test fun aBarOnHomeAsksThePhotosGrid() {
        ui.onNodeWithText("Lumix GH4 (DMC-GH4)", useUnmergedTree = true).performClick()
        ui.waitUntil(15_000) { vm.grid.value.items.isNotEmpty() && !vm.grid.value.loading }
        assertEquals(Where.PHOTOS, vm.where.value)
        assertEquals("DMC-GH4", vm.grid.value.ask["camera"])
    }

    @Test fun photosAlbumsAndFoldersEachShowSomething() {
        ui.onNodeWithText("Photos").performClick()
        ui.waitUntil(15_000) { vm.grid.value.items.isNotEmpty() }
        val first = vm.grid.value.items.first()
        ui.waitUntil(5_000) { ui.onAllNodes(hasContentDescription(first.name)).fetchSemanticsNodes().isNotEmpty() }

        ui.onNodeWithText("Albums").performClick()
        ui.waitUntil(15_000) { vm.albums.value.isNotEmpty() }
        ui.onNodeWithText(vm.albums.value.first().title).assertExists()

        ui.onNodeWithText("Folders").performClick()
        ui.waitUntil(15_000) { vm.inside.value.inside != null }
        val f = vm.inside.value.inside!!.folders.first()
        ui.onNodeWithText(f.name).performClick()
        ui.waitUntil(15_000) { vm.inside.value.inside?.where == f.path }
        // Back to where it was with the up arrow.
        ui.onNodeWithContentDescription("Up a folder").performClick()
        ui.waitUntil(15_000) { vm.inside.value.inside?.where != f.path }
    }

    /** Drag up on a photograph, and the stars land on THAT photograph, on the server. */
    @Test fun draggingUpRatesThePhotographUnderTheFinger() {
        ui.onNodeWithText("Photos").performClick()
        ui.waitUntil(15_000) { vm.grid.value.items.size >= 2 }
        val pic = vm.grid.value.items[0]
        val had = stars(pic.path)
        try {
            ui.onNode(hasContentDescription(pic.name)).performClick()
            ui.waitUntil(5_000) { vm.viewer.value != null }
            ui.waitForIdle()
            ui.onNodeWithTag("page:" + pic.name).performTouchInput {
                // ~40% of the height: five stars arrive at 45%, so four or five.
                swipeUp(startY = height * 0.75f, endY = height * 0.35f, durationMillis = 400)
            }
            ui.waitUntil(10_000) { stars(pic.path) >= 4 }
            assertTrue(stars(pic.path) >= 4)
            // A sideways swipe turns the page and rates nothing.
            val now = stars(pic.path)
            ui.onNodeWithTag("page:" + pic.name).performTouchInput { swipeLeft() }
            ui.waitUntil(5_000) { ui.onAllNodes(hasText("2 of ", substring = true)).fetchSemanticsNodes().isNotEmpty() }
            assertEquals(now, stars(pic.path))
        } finally {
            post("""{"do":"stars","path":${Json.encodeToString(kotlinx.serialization.serializer(), pic.path)},"value":$had}""")
        }
    }

    /** Cull mode: right keeps and moves on, left rejects with its own word, Undo puts it back. */
    @Test fun cullModeJudgesAndUndoes() {
        ui.onNodeWithText("Photos").performClick()
        ui.waitUntil(15_000) { vm.grid.value.items.size >= 3 }
        val items = vm.grid.value.items
        val keep = items[0]; val reject = items[1]
        ui.onNode(hasContentDescription(keep.name)).performClick()
        ui.waitUntil(5_000) { vm.viewer.value != null }
        ui.onNodeWithText("Cull").performClick()
        ui.waitUntil(5_000) { vm.culling.value }

        ui.onNodeWithTag("page:" + keep.name).performTouchInput { swipeRight() }
        ui.waitUntil(5_000) { vm.culled.value.size == 1 }
        assertTrue(vm.culled.value.single().did == Marking.Judgement.Keep)
        ui.waitUntil(5_000) { ui.onAllNodes(hasText("1 judged", substring = true)).fetchSemanticsNodes().isNotEmpty() }

        ui.waitForIdle()
        ui.onNodeWithTag("page:" + reject.name).performTouchInput { swipeLeft() }
        ui.waitUntil(10_000) { tags(reject.path).any { it.equals(Marking.REJECT_WORD, true) } }
        assertEquals(reject.path, vm.culled.value.last().path)

        ui.onNodeWithContentDescription("Undo the last one").performClick()
        ui.waitUntil(10_000) { tags(reject.path).none { it.equals(Marking.REJECT_WORD, true) } }
        assertEquals(1, vm.culled.value.size)
    }

    /** Two photographs picked from the grid, rated together, and checked on the server. */
    @Test fun aSelectionIsRatedTogether() {
        ui.onNodeWithText("Photos").performClick()
        ui.waitUntil(15_000) { vm.grid.value.items.size >= 2 }
        val a = vm.grid.value.items[0]; val b = vm.grid.value.items[1]
        val had = listOf(stars(a.path), stars(b.path))
        try {
            ui.onNode(hasContentDescription(a.name)).performTouchInput { longClick() }
            ui.waitUntil(3_000) { vm.selected.value.size == 1 }
            ui.onNode(hasContentDescription(b.name)).performClick()
            ui.waitUntil(3_000) { vm.selected.value.size == 2 }
            ui.onNodeWithText("Stars").performClick()
            ui.onNodeWithText("2 stars").performClick()
            ui.waitUntil(15_000) { vm.batch.value?.running == false }
            assertEquals(2, stars(a.path)); assertEquals(2, stars(b.path))
            assertTrue(vm.selected.value.isEmpty())
        } finally {
            listOf(a, b).zip(had).forEach { (p, n) ->
                post("""{"do":"stars","path":${Json.encodeToString(kotlinx.serialization.serializer(), p.path)},"value":$n}""")
            }
        }
    }

    @Test fun theDetailsPanelOpensFromTheViewer() {
        ui.onNodeWithText("Photos").performClick()
        ui.waitUntil(15_000) { vm.grid.value.items.isNotEmpty() }
        val pic = vm.grid.value.items[0]
        ui.onNode(hasContentDescription(pic.name)).performClick()
        ui.waitUntil(5_000) { vm.viewer.value != null }
        ui.onNodeWithContentDescription("Details").performClick()
        ui.waitUntil(10_000) { vm.detail.value != null }
        ui.waitUntil(5_000) { ui.onAllNodesWithText("Camera").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun theFilterSheetNarrowsTheGrid() {
        ui.onNodeWithText("Photos").performClick()
        ui.waitUntil(15_000) { vm.grid.value.items.isNotEmpty() }
        val all = vm.grid.value.total
        ui.onNodeWithContentDescription("Filter").performClick()
        ui.onNodeWithText("Everything").performClick()
        ui.onNodeWithText("Not rated yet").performClick()
        ui.waitUntil(15_000) { !vm.grid.value.loading && vm.grid.value.show == Show.UNRATED }
        assertTrue(vm.grid.value.total < all)
        assertTrue(vm.grid.value.items.all { it.stars == 0 })
    }
}
