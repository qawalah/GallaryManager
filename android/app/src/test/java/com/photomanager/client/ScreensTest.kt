package com.photomanager.client

import com.photomanager.client.ui.largest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import android.os.Looper
import org.robolectric.Shadows.shadowOf
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.assertCountEquals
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
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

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

    @get:Rule(order = 0) val work = WorkReady()
    @get:Rule(order = 1) val ui = createAndroidComposeRule<MainActivity>()

    private val server = System.getProperty("pm.server").orEmpty()
    private lateinit var vm: AppViewModel

    @Before fun connect() {
        assumeTrue("no PM_TEST_SERVER given", server.isNotBlank())
        vm = ViewModelProvider(ui.activity)[AppViewModel::class.java]
        // Kept from the test before as well, and each test begins with the app as it comes.
        vm.prefs.change { com.photomanager.client.data.AppSettings() }
        vm.go(Where.HOME)
        vm.connect(server, "")
        until(30_000) { vm.home.value.board != null }
        // The server is remembered from the test before, and saying so covers the
        // buttons at the bottom for as long as it is said.
        until(30_000) { !vm.busy.value }
        vm.note.value?.let { vm.clearNote(it) }
        ui.waitForIdle()
    }

    /** An answer from the network waits in the main thread's queue; Compose's own wait does not run it, nor move the clock
     *  a delay is waiting on. */
    private fun until(millis: Long, what: () -> Boolean) =
        ui.waitUntil(millis) { shadowOf(Looper.getMainLooper()).idleFor(20, TimeUnit.MILLISECONDS); what() }

    /** One of the library's pages, on the row under its name. */
    private fun page(words: String) =
        ui.onNode(hasText(words) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
                  and hasAnyAncestor(hasTestTag("pages"))).performScrollTo().performClick()

    /** Search, on the key beside the library's name: in reach from every page of View. */
    private fun search() {
        ui.onNodeWithContentDescription("Search").performClick()
        until(5_000) { vm.where.value == Where.SEARCH }
    }

    private fun back() {
        ui.waitForIdle()                 // Back is only heard once the page is drawn
        ui.activity.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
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

    @Test fun aCardIsLookedThroughAndOnlyWhatIsNewIsOffered() {
        val fixtures = generateSequence(java.io.File(".").absoluteFile) { it.parentFile }
            .map { java.io.File(it, "tests/fixtures") }.first { it.isDirectory }
        val card = java.io.File(ui.activity.cacheDir, "card/DCIM/100TEST").apply { mkdirs() }
        // Bytes no server has seen, whatever was sent to it before.
        java.io.File(card, "DSC_9001.JPG").writeBytes(java.io.File(fixtures, "burst1.jpg").readBytes() + "${System.nanoTime()}".toByteArray())
        ui.onNodeWithText("Transfer").performClick()
        ui.onNodeWithText("Card or USB camera").performScrollTo().performClick()
        assertEquals(Where.CARD, vm.where.value)
        ui.onNodeWithText("Nothing yet.", substring = true).assertExists()
        until(15_000) { vm.transfer.settings.value.inboxInto.isNotBlank() }
        ui.waitForIdle()
        vm.transfer.look(com.photomanager.client.phone.CardSource.Folder(card.parentFile!!.parentFile!!, "Test card"))
        until(20_000) { vm.transfer.card.value.looked || vm.transfer.card.value.error.isNotBlank() }
        assertEquals("", vm.transfer.card.value.error)
        until(5_000) { ui.onAllNodesWithText("of 1 are not backed up yet").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Send 1 now").performScrollTo().assertExists()
        ui.onNodeWithText("Sort into folders").performScrollTo().performClick()
        until(15_000) { vm.where.value == Where.TOOLS && vm.tools.run.value != null }
        val run = vm.tools.run.value!!
        assertEquals("bydate", run.tool.name)
        assertEquals(vm.transfer.settings.value.inboxInto, run.values["folder"])
        assertTrue(run.values["into"].orEmpty().isNotBlank())
        ui.waitForIdle()
        ui.activity.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        until(5_000) { vm.where.value == Where.CARD }
    }

    @Test fun homeShowsTheLibrary() {
        ui.onNodeWithTag("home").performScrollToNode(hasText("Library figures"))
        ui.onNodeWithText("Everything, all trees").assertDoesNotExist()
        ui.onNodeWithText("Library figures").performClick()
        ui.onNodeWithText("Everything, all trees").assertExists()
        // Below the newest photos since 3.0.0, so it is scrolled to.
        ui.onNodeWithTag("home").performScrollToNode(hasText("Which camera"))
        ui.onAllNodesWithText("Which camera").fetchSemanticsNodes().let { assertTrue(it.isNotEmpty()) }
    }

    /** Shut, then the first few, then all of it, and as it was left the next time. */
    @Test fun aSectionOfHomeOpensInTwoSteps() {
        val c = vm.home.value.board!!.charts.first { it.dim == "camera" }
        assertTrue("the sample has more cameras than the first few", c.rows.size > 3)
        val few = largest(c.rows, 3); val least = (c.rows - few.toSet()).first()
        fun shown(b: com.photomanager.client.data.Bucket) =
            ui.onAllNodesWithText(b.label, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        ui.onNodeWithTag("home").performScrollToNode(hasText(c.title))
        assertTrue(few.none { shown(it) })
        ui.onNodeWithText(c.title).performClick(); ui.waitForIdle()
        assertTrue(few.all { shown(it) } && !shown(least))
        ui.onNodeWithText("Show all ${c.rows.size}").performScrollTo().performClick(); ui.waitForIdle()
        assertTrue(shown(least))
        assertEquals(mapOf("camera" to com.photomanager.client.data.Fold.ALL),
                     com.photomanager.client.data.AppPrefs(vm.getApplication()).now.value.homeOpen)
        ui.onNodeWithText(c.title).performScrollTo().performClick(); ui.waitForIdle()
        assertTrue(c.rows.none { shown(it) })
    }

    @Test fun aBarOnHomeAsksThePhotosGrid() {
        vm.prefs.change { it.copy(homeOpen = mapOf("camera" to com.photomanager.client.data.Fold.ALL)) }
        ui.onNodeWithTag("home").performScrollToNode(hasText("Which camera"))
        ui.onNodeWithText("Lumix GH4 (DMC-GH4)", useUnmergedTree = true).performScrollTo().performClick()
        until(15_000) { vm.grid.value.items.isNotEmpty() && !vm.grid.value.loading }
        assertEquals(Where.PHOTOS, vm.where.value)
        assertEquals("DMC-GH4", vm.grid.value.ask["camera"])
    }

    @Test fun photosAlbumsAndFoldersEachShowSomething() {
        page("Photos")
        until(15_000) { vm.grid.value.items.isNotEmpty() }
        val first = vm.grid.value.items.first()
        until(5_000) { ui.onAllNodes(hasContentDescription(first.name)).fetchSemanticsNodes().isNotEmpty() }

        page("Albums")
        until(15_000) { vm.albums.value.isNotEmpty() }
        ui.onNodeWithText(vm.albums.value.first().title).assertExists()

        page("Folders")
        until(15_000) { vm.inside.value.inside != null }
        val f = vm.inside.value.inside!!.folders.first()
        ui.onNodeWithText(f.name).performClick()
        until(15_000) { vm.inside.value.inside?.where == f.path }
        // Back to where it was with the up arrow.
        ui.onNodeWithContentDescription("Up a folder").performClick()
        until(15_000) { vm.inside.value.inside?.where != f.path }
    }

    /** Drag up on a photograph, and the stars land on THAT photograph, on the server. */
    @Test fun draggingUpRatesThePhotographUnderTheFinger() {
        page("Photos")
        until(15_000) { vm.grid.value.items.size >= 2 }
        val pic = vm.grid.value.items[0]
        val had = stars(pic.path)
        try {
            ui.onNode(hasContentDescription(pic.name)).performClick()
            until(5_000) { vm.viewer.value != null }
            ui.waitForIdle()
            ui.onNodeWithTag("page:" + pic.name).performTouchInput {
                // ~40% of the height: five stars arrive at 45%, so four or five.
                swipeUp(startY = height * 0.75f, endY = height * 0.35f, durationMillis = 400)
            }
            until(10_000) { stars(pic.path) >= 4 }
            assertTrue(stars(pic.path) >= 4)
            // A sideways swipe turns the page and rates nothing.
            val now = stars(pic.path)
            ui.onNodeWithTag("page:" + pic.name).performTouchInput { swipeLeft() }
            until(5_000) { ui.onAllNodes(hasText("2 of ", substring = true)).fetchSemanticsNodes().isNotEmpty() }
            assertEquals(now, stars(pic.path))
        } finally {
            post("""{"do":"stars","path":${Json.encodeToString(kotlinx.serialization.serializer(), pic.path)},"value":$had}""")
        }
    }

    /** Cull mode: right keeps and moves on, left rejects with its own word, Undo puts it back. */
    @Test fun cullModeJudgesAndUndoes() {
        page("Photos")
        until(15_000) { vm.grid.value.items.size >= 3 }
        val items = vm.grid.value.items
        val keep = items[0]; val reject = items[1]
        ui.onNode(hasContentDescription(keep.name)).performClick()
        until(5_000) { vm.viewer.value != null }
        ui.onNodeWithText("Cull").performClick()
        until(5_000) { vm.culling.value }

        ui.onNodeWithTag("page:" + keep.name).performTouchInput { swipeRight() }
        until(5_000) { vm.culled.value.size == 1 }
        assertTrue(vm.culled.value.single().did == Marking.Judgement.Keep)
        until(5_000) { ui.onAllNodes(hasText("1 judged", substring = true)).fetchSemanticsNodes().isNotEmpty() }

        ui.waitForIdle()
        ui.onNodeWithTag("page:" + reject.name).performTouchInput { swipeLeft() }
        until(10_000) { tags(reject.path).any { it.equals(Marking.REJECT_WORD, true) } }
        assertEquals(reject.path, vm.culled.value.last().path)

        ui.onNodeWithContentDescription("Undo the last one").performClick()
        until(10_000) { tags(reject.path).none { it.equals(Marking.REJECT_WORD, true) } }
        assertEquals(1, vm.culled.value.size)
    }

    /** Two photographs picked from the grid, rated together, and checked on the server. */
    @Test fun aSelectionIsRatedTogether() {
        page("Photos")
        until(15_000) { vm.grid.value.items.size >= 2 }
        val a = vm.grid.value.items[0]; val b = vm.grid.value.items[1]
        val had = listOf(stars(a.path), stars(b.path))
        try {
            ui.onNode(hasContentDescription(a.name)).performTouchInput { longClick() }
            until(3_000) { vm.selected.value.size == 1 }
            ui.onNode(hasContentDescription(b.name)).performClick()
            until(3_000) { vm.selected.value.size == 2 }
            ui.onNodeWithText("Stars").performClick()
            until(5_000) { ui.onAllNodesWithText("2 stars").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("2 stars").performClick()
            until(15_000) { vm.batch.value?.running == false }
            assertEquals(2, stars(a.path)); assertEquals(2, stars(b.path))
            assertTrue(vm.selected.value.isEmpty())
        } finally {
            listOf(a, b).zip(had).forEach { (p, n) ->
                post("""{"do":"stars","path":${Json.encodeToString(kotlinx.serialization.serializer(), p.path)},"value":$n}""")
            }
        }
    }

    @Test fun theDetailsPanelOpensFromTheViewer() {
        page("Photos")
        until(15_000) { vm.grid.value.items.isNotEmpty() }
        val pic = vm.grid.value.items[0]
        ui.onNode(hasContentDescription(pic.name)).performClick()
        until(5_000) { vm.viewer.value != null }
        ui.onNodeWithContentDescription("Details").performClick()
        until(10_000) { vm.detail.value != null }
        until(5_000) { ui.onAllNodesWithText("Camera").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun theFilterSheetNarrowsTheGrid() {
        page("Photos")
        until(15_000) { vm.grid.value.items.isNotEmpty() }
        val all = vm.grid.value.total
        ui.onNodeWithContentDescription("Filter").performClick()
        ui.onNodeWithText("Everything").performClick()
        ui.onNodeWithText("Not rated yet").performClick()
        until(15_000) { !vm.grid.value.loading && vm.grid.value.show == Show.UNRATED }
        assertTrue(vm.grid.value.total < all)
        assertTrue(vm.grid.value.items.all { it.stars == 0 })
    }

    /** RAW files stay out of the grid until asked for, in Filter or in App settings, and then open like any photo. */
    @Test fun rawFilesAreShownWhenAskedFor() {
        page("Photos")
        until(15_000) { vm.grid.value.items.isNotEmpty() && !vm.grid.value.loading }
        val photos = vm.grid.value.total
        fun shown() = !vm.grid.value.loading && vm.grid.value.items.any { it.isRaw }
        assertTrue(vm.grid.value.items.none { it.isRaw })
        ui.onNodeWithContentDescription("Filter").performClick()
        ui.onNodeWithText("Show RAW files").performClick()
        until(15_000) { shown() }
        ui.runOnUiThread { vm.setShow(Show.UNRATED) }
        until(15_000) { !vm.grid.value.loading && vm.grid.value.show == Show.UNRATED }
        assertTrue("with another filter on", vm.grid.value.items.any { it.isRaw } && vm.grid.value.items.any { !it.isRaw })
        ui.runOnUiThread { vm.setFilters(mapOf("kinds" to "video"), Show.ALL) }
        until(15_000) { !vm.grid.value.loading && vm.grid.value.items.isNotEmpty() }
        assertTrue("a kind that was chosen is left alone", vm.grid.value.items.all { it.isVideo })
        ui.runOnUiThread { vm.clearFilters() }
        until(15_000) { shown() }

        // The sample keeps them in a folder of their own, so each follows its photo.
        val at = vm.grid.value.items.indexOfFirst { it.isRaw }
        val raw = vm.grid.value.items[at]
        val photo = vm.grid.value.items[at - 1]
        assertEquals(photo.name.substringBeforeLast('.'), raw.name.substringBeforeLast('.'))
        ui.runOnUiThread { vm.openInside(photo.path.substringBeforeLast('/')) }
        until(15_000) { vm.inside.value.inside?.items?.any { it.path == raw.path } == true }
        assertTrue("kept for the next start", com.photomanager.client.data.AppPrefs(vm.getApplication()).now.value.raws)

        ui.runOnUiThread { vm.showRaws(false) }
        until(15_000) { !vm.grid.value.loading && vm.grid.value.items.isNotEmpty() && vm.grid.value.items.none { it.isRaw } }
        assertEquals(photos, vm.grid.value.total)
        until(15_000) { vm.inside.value.inside?.items?.none { it.isRaw } == true }
    }

    /** A range is picked at each end from the values a camera has, or typed; the grid asks again by itself. */
    @Test fun aRangeIsPickedFromTheFilter() {
        page("Photos")
        until(15_000) { vm.grid.value.items.isNotEmpty() }
        ui.onNodeWithContentDescription("Filter").performClick()
        ui.waitForIdle()
        // Stars, focal length, aperture, ISO, shutter speed: five names, a From and a To under each.
        for (name in listOf("Stars", "Focal length (mm)", "Aperture (f/)", "ISO", "Shutter speed"))
            ui.onNodeWithText(name).assertExists()
        ui.onAllNodesWithText("From")[3].performScrollTo().performClick()
        ui.onNodeWithText("ISO 400").performScrollTo().performClick()
        until(15_000) { vm.grid.value.ask["iso_from"] == "400" && !vm.grid.value.loading }
        ui.onAllNodesWithText("To")[3].performScrollTo().performClick()
        ui.onNodeWithText("Type a number").performScrollTo().performClick()
        ui.onNode(hasSetTextAction()).performTextInput("640")
        until(15_000) { vm.grid.value.ask["iso_to"] == "640" && !vm.grid.value.loading }
        vm.clearFilters()
    }

    /** The server says which boxes are the two ends of one range, and a tool's form draws them as one. */
    @Test fun aToolsRangesAreDrawnAsPairs() {
        vm.go(Mode.TOOLS)
        until(15_000) { vm.tools.list.value.families.isNotEmpty() }
        val search = vm.tools.list.value.families.flatMap { it.tools }.first { it.name == "search" }
        assertEquals("iso_to", search.options.first { it.name == "iso_from" }.to)
        ui.runOnUiThread { vm.tools.open("search") }
        until(10_000) { vm.tools.run.value?.tool?.name == "search" }
        ui.waitForIdle()
        ui.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Exposure"))
        ui.onNodeWithText("Exposure").performClick()
        ui.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Shutter speed"))
        ui.onNodeWithText("Aperture (f/)").assertExists()
        ui.onAllNodesWithText("ISO from").assertCountEquals(0)
    }

    /** Every page there was before the three modes is still a press or two away. */
    @Test fun theMapHasASeatOfItsOwn() {
        ui.onNodeWithText("Map").performClick()
        assertEquals(Where.TIMELINE, vm.where.value)
        ui.onNodeWithText("Where this phone was").assertExists()
        page("Photo map")
        until(20_000) { vm.pins.value.all.isNotEmpty() }
        // Nothing is fetched from anybody else until that was answered, and it is asked once.
        assertTrue(!vm.prefs.now.value.streets)
        ui.onNodeWithText("Not now").performClick(); ui.waitForIdle()
        ui.onNodeWithText("Show the streets?").assertDoesNotExist()
        assertTrue(!vm.prefs.now.value.streets && vm.prefs.now.value.streetsAsked)
        val pin = vm.pins.value.all[0]; val zoom = vm.pins.value.zoom
        ui.runOnUiThread { vm.photosNear(pin, zoom) }
        until(20_000) { vm.where.value == Where.PHOTOS && vm.grid.value.total > 0 && !vm.grid.value.loading }
        if (zoom <= com.photomanager.client.data.Pins.COUNTED) assertEquals("what the pin said is what it opens", pin.count, vm.grid.value.total)
        ui.onNodeWithText("taken within", substring = true).assertExists()
        ui.runOnUiThread { vm.back() }
        assertEquals("back to the map it was pressed on", Where.MAP, vm.where.value)
        assertTrue(vm.grid.value.ask.isEmpty())
        // From Transfer the Timeline goes back to Transfer, from the bar it does not.
        ui.runOnUiThread { vm.go(Where.TRANSFER); vm.go(Where.TIMELINE); vm.back() }
        assertEquals(Where.TRANSFER, vm.where.value)
        ui.runOnUiThread { vm.go(Where.HOME); vm.go(Where.TIMELINE); vm.back() }
        assertEquals(Where.HOME, vm.where.value)
    }

    @Test fun theThreeModesReachEveryPage() {
        for ((words, at) in listOf("Files" to Where.FILES, "Albums" to Where.ALBUMS)) {
            page(words)
            until(5_000) { vm.where.value == at }
        }
        search()
        page("Albums")
        ui.onNodeWithText("Transfer").performClick()
        ui.onNodeWithText("Phone backup").performClick()
        assertEquals(Where.BACKUP, vm.where.value)
        // The only server there is, chosen without being asked for.
        until(15_000) { vm.transfer.settings.value.backupInto.isNotBlank() }
        assertTrue(vm.transfer.settings.value.backupInto.contains("From phone"))
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithText("Camera").performClick()
        ui.onNodeWithText("Start receiving").assertExists()
        ui.onNodeWithText("2121").assertExists()
        ui.onNodeWithText("Locations").performScrollTo().performClick()
        ui.onNodeWithText("Put them into new photos").assertExists()
        ui.onNodeWithText("None written down yet.").assertExists()
        ui.onNodeWithText("Send them to the server").performScrollTo().performClick()
        until(5_000) { vm.transfer.settings.value.share }
        ui.onNodeWithText("None sent yet.").performScrollTo().assertExists()
        ui.onNodeWithText("Send them to the server").performScrollTo().performClick()
        until(5_000) { !vm.transfer.settings.value.share }
        ui.onNodeWithText("As photos arrive").performScrollTo().performClick()
        ui.onNodeWithText("Blurry photos", substring = true).assertExists()
        ui.onNodeWithText("View").performClick()
        ui.waitForIdle()
        assertEquals("a seat goes back to the page it was left on", Where.ALBUMS, vm.where.value)
        ui.waitForIdle()                 // Back is only heard once the page is drawn
        ui.activity.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        until(5_000) { vm.where.value == Where.HOME }
        ui.onNodeWithContentDescription("Change library").performClick()
        until(5_000) { ui.onAllNodesWithText("This phone").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Servers…").performClick()
        until(5_000) { vm.where.value == Where.SERVERS }
        ui.waitForIdle()                 // Back is only heard once the page is drawn
        ui.activity.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        until(5_000) { vm.where.value == Where.HOME }
    }

    /** Form, list, back to the form with everything still in it. Nothing is applied. */
    @Test fun aToolIsFoundFilledInAndItsListLookedAt() {
        ui.onNodeWithText("Tools").performClick()
        until(15_000) { vm.tools.list.value.families.isNotEmpty() }
        val blur = vm.tools.list.value.families.flatMap { it.tools }.first { it.name == "blur" }
        ui.onNodeWithText("Find a tool").performTextInput(blur.title)
        ui.onAllNodesWithText(blur.title).filterToOne(hasClickAction() and !hasSetTextAction()).performClick()
        until(10_000) { vm.tools.run.value?.tool?.name == "blur" }
        until(15_000) { vm.grid.value.items.isNotEmpty() }
        vm.tools.set("folder", vm.grid.value.items.first().path.substringBeforeLast('/'))
        ui.onNodeWithText("Check the list").performClick()
        until(60_000) { vm.tools.run.value?.step == Step.CHECK || vm.tools.run.value?.error?.isNotBlank() == true }
        assertEquals("", vm.tools.run.value!!.error)
        ui.waitForIdle()
        ui.onNodeWithContentDescription("Back").performClick()
        assertEquals(Step.SET_UP, vm.tools.run.value!!.step)
        ui.onNodeWithContentDescription("Back").performClick()
        assertEquals(null, vm.tools.run.value)
        assertEquals(Where.TOOLS, vm.where.value)
        ui.onNodeWithText("Runs").performClick()
        assertEquals(Where.RUNS, vm.where.value)
    }

    /** Share fetches the photo and offers exactly that one to the other apps, to read and no more. */
    @Test fun anOpenPhotoIsSharedToAnotherApp() {
        page("Photos")
        until(15_000) { vm.grid.value.items.isNotEmpty() }
        vm.openViewer(Source.PHOTOS, 0)
        until(5_000) { ui.onAllNodes(hasContentDescription("Share")).fetchSemanticsNodes().isNotEmpty() }
        val p = vm.grid.value.items.first()
        ui.onNodeWithContentDescription("Share").performClick()
        var got: android.content.Intent? = null
        until(20_000) { shadowOf(ui.activity).nextStartedActivity?.let { got = it }; got != null }
        @Suppress("DEPRECATION") val send = got!!.getParcelableExtra<android.content.Intent>(android.content.Intent.EXTRA_INTENT)!!
        assertEquals(android.content.Intent.ACTION_SEND, send.action)
        assertTrue(send.type!!, send.type!!.startsWith("image/"))
        assertTrue(send.flags and android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        @Suppress("DEPRECATION") val uri = send.getParcelableExtra<android.net.Uri>(android.content.Intent.EXTRA_STREAM)!!
        assertEquals(p.name, uri.lastPathSegment)
        // Read where the app put it: its application is kept from the first test of a run, with that one's folders.
        assertTrue(File(vm.getApplication<android.app.Application>().cacheDir, uri.path!!).length() > 1000)
        assertEquals(null, vm.batch.value)
        vm.closeViewer()
    }

    /** New folder is offered while choosing where the camera's photos go. */
    @Test fun aFolderCanBeMadeWhereTheCameraPhotosGo() {
        vm.go(Where.CAMERA)
        val s = vm.server.value!!
        vm.transfer.choose(s)
        until(15_000) { vm.transfer.settings.value.inboxInto.isNotBlank() }
        val was = vm.transfer.settings.value
        ui.waitForIdle()
        ui.onNodeWithText("Change folder").performScrollTo().performClick()
        until(15_000) { ui.onAllNodes(hasContentDescription("New folder")).fetchSemanticsNodes().isNotEmpty() }
        // A text box in a dialog never comes to rest under Robolectric, so the name is given past it.
        // GoingTest makes the folder on a real server, and the typing was tried on an emulator.
        val name = "Batch ${System.nanoTime()}"
        val made = kotlinx.coroutines.runBlocking { vm.tools.makeFolder(vm.tools.browse("").items.first().path, name) }
        assertTrue(made, made.endsWith("/$name"))
        vm.transfer.change { was }
    }

    /** A photo found is a photo opened, with the rest of what was found beside it. */
    @Test fun whatSearchFindsOpensAndTheNextSearchStillSeesTheWholeLibrary() {
        page("Files")
        until(15_000) { vm.folder.value.path.isNotBlank() }
        val f = vm.folder.value.folders.first()
        vm.openFolder(f.path)
        until(15_000) { vm.folder.value.path == f.path }
        search()
        ui.onNodeWithText("Only in ${f.path}").assertExists()
        ui.onNodeWithText("Have a look").performClick()
        until(60_000) { vm.hits.value.isNotEmpty() }
        ui.waitForIdle()
        ui.onNodeWithText(vm.foundNote.value).assertIsDisplayed()
        ui.onNodeWithText(vm.hits.value.first().name).assertIsDisplayed()
        assertTrue("the whole library, not the folder open under Files",
                   vm.hits.value.any { !it.path.startsWith(f.path) })
        ui.waitForIdle()
        vm.openViewer(Source.SEARCH, 1)
        until(5_000) { ui.onAllNodes(hasText("2 of ${vm.hits.value.size}")).fetchSemanticsNodes().isNotEmpty() }
        until(10_000) { vm.marks.value[vm.hits.value[1].path]?.loaded == true }
    }

    /** The photos in the Inbox, sorted into the library from the phone, seen there, and put back. */
    @Test fun photosWaitingAreSortedSeenAndPutBack() {
        until(15_000) { vm.home.value.waiting > 0 }
        val inbox = File(vm.home.value.inbox)
        val was = inbox.walkTopDown().filter { it.isFile }.map { it.path }.toSet()
        ui.onNodeWithText("Sort them").performClick()
        until(15_000) { vm.tools.run.value?.tool?.name == "bydate" }
        assertEquals(inbox.path, vm.tools.run.value!!.values["folder"])
        ui.onNodeWithText("Check the list").performClick()
        until(60_000) { vm.tools.run.value?.step == Step.CHECK || vm.tools.run.value?.error?.isNotBlank() == true }
        assertEquals("", vm.tools.run.value!!.error)
        ui.waitForIdle()
        ui.onNodeWithText(vm.tools.run.value!!.plan!!.button).performClick()
        until(60_000) { vm.tools.run.value?.step == Step.DONE }
        val res = vm.tools.run.value!!.result!!
        assertTrue(res.done > 0 && res.undo.isNotBlank() && res.photosIn.isNotBlank())
        assertTrue(inbox.walkTopDown().filter { it.isFile }.map { it.path }.toSet() != was)
        until(5_000) { ui.onAllNodesWithText("Put it back").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Put it back").performClick()
        until(60_000) { vm.tools.run.value?.let { it.tool.name == "undo" && it.step == Step.CHECK } == true }
        ui.waitForIdle()
        ui.onNodeWithText(vm.tools.run.value!!.plan!!.button).performClick()
        until(60_000) { vm.tools.run.value?.step == Step.DONE }
        assertEquals(was, inbox.walkTopDown().filter { it.isFile }.map { it.path }.toSet())
    }

    /** What the app keeps for itself, chosen by hand and in force at once. */
    @Test fun theAppHasSettingsOfItsOwn() {
        ui.onNodeWithContentDescription("Settings").performClick()
        until(5_000) { vm.where.value == Where.SETTINGS }
        ui.onNodeWithText("Same as the phone").performClick(); ui.onNodeWithText("Dark").performClick()
        ui.onNodeWithText("Medium").performClick(); ui.onNodeWithText("Large").performClick()
        vm.prefs.change { it.copy(opens = com.photomanager.client.data.Opens.PHOTOS) }
        ui.waitForIdle()
        val s = vm.prefs.now.value
        assertEquals(com.photomanager.client.data.Light.NIGHT, s.look)
        assertEquals(com.photomanager.client.data.Tiles.LARGE, s.tiles)
        assertEquals("kept for the next start", s, com.photomanager.client.data.AppPrefs(vm.getApplication()).now.value)
        back()
        until(5_000) { vm.where.value == Where.HOME }
    }

    /** Not everybody wants to be met by their newest photos. */
    @Test fun homeShowsWhatIsAskedOfItAndInThatOrder() {
        until(20_000) { vm.home.value.latest != null && vm.home.value.board != null }
        ui.onNodeWithText("All photos").assertExists()
        ui.onNodeWithTag("home").performScrollToNode(hasText("Edit Home"))
        ui.onNodeWithText("Edit Home").performClick()
        until(5_000) { vm.where.value == Where.SETTINGS }
        ui.onNodeWithTag("settings").performScrollToNode(hasText("Latest photos"))
        ui.onNodeWithText("Latest photos").performClick()
        ui.onNodeWithTag("settings").performScrollToNode(hasText("Charts"))
        ui.onNodeWithContentDescription("Move Charts up").performClick()
        ui.waitForIdle()
        val part = com.photomanager.client.data.HomePart.entries
        val kept = com.photomanager.client.data.AppPrefs(vm.getApplication()).now.value
        assertEquals(setOf(part[0]), kept.homeOff)
        assertEquals(listOf(part[0], part[1], part[2], part[4], part[3]), kept.homeOrder)
        back(); until(5_000) { vm.where.value == Where.HOME }
        ui.waitForIdle()
        ui.onNodeWithText("All photos").assertDoesNotExist()
    }

    /** The library's own settings are under the same roof, and each step back is the one before it. */
    @Test fun theLibrarysSettingsAreInSettingsAndBackWalksOut() {
        ui.onNodeWithText("Tools").performClick()
        until(15_000) { vm.tools.list.value.settings.isNotEmpty() }
        assertTrue(vm.tools.list.value.families.none { f -> f.tools.any { it.settings } })
        ui.onNodeWithContentDescription("Settings").performClick()
        ui.onNodeWithText("Servers").performScrollTo().performClick()
        until(5_000) { vm.where.value == Where.SERVERS }
        back(); until(5_000) { vm.where.value == Where.SETTINGS }
        ui.onNodeWithTag("settings").performScrollToNode(hasText("Setup"))
        ui.onNodeWithText("Setup").performClick()
        until(15_000) { vm.where.value == Where.TOOLS && vm.tools.run.value?.tool?.name == "setup" }
        back(); until(5_000) { vm.where.value == Where.SETTINGS }
        back(); until(5_000) { vm.where.value == Where.TOOLS }
    }

    @Test fun aSettingIsFoundFromTools() {
        ui.onNodeWithText("Tools").performClick()
        until(15_000) { vm.tools.list.value.settings.isNotEmpty() }
        ui.onNodeWithText("Find a tool").performTextInput("Password")
        ui.onAllNodesWithText("Password").filterToOne(hasClickAction() and !hasSetTextAction()).performClick()
        until(10_000) { vm.tools.run.value?.tool?.name == "password" }
    }

    @Test fun forgettingAServerIsAskedAbout() {
        ui.onNodeWithContentDescription("Change library").performClick()
        ui.onNodeWithText("Servers…").performClick()
        until(5_000) { vm.where.value == Where.SERVERS }
        ui.onNodeWithContentDescription("Forget this one").performClick()
        ui.onNodeWithText("Cancel").performClick()
        assertTrue(vm.known.value.any { !it.local })
    }

    /** The editors were the web page inside the app, with the web page's own bar at its foot. */
    @Test fun everyEditorIsAScreenOfTheAppsOwn() {
        vm.go(Mode.TOOLS)
        until(15_000) { vm.tools.list.value.families.isNotEmpty() }
        val all = vm.tools.list.value.let { it.families + it.settings }.flatMap { it.tools }
        for (name in listOf("bands", "cameras", "rename", "flows")) {
            ui.runOnUiThread { vm.openTool(all.first { it.name == name }) }
            until(5_000) { vm.tools.run.value?.tool?.name == name }
            ui.waitForIdle()
            assertEquals(Where.TOOLS, vm.where.value)
            ui.onNodeWithText("On the server ${vm.server.value!!.name}").assertExists()
            ui.onNodeWithText("Open the full page of ${vm.server.value!!.name}").assertExists()
            ui.runOnUiThread { vm.toolBack() }
        }
        ui.runOnUiThread { vm.openTool(all.first { it.name == "files" }) }
        until(5_000) { vm.where.value == Where.FILES }
        assertEquals(null, vm.tools.run.value)
    }

    @Test fun aFileIsCopiedToAnotherFolderFromFiles() {
        page("Files")
        until(15_000) { vm.folder.value.path.isNotBlank() }
        val top = vm.folder.value.path
        ui.runOnUiThread { vm.openFolder(vm.grid.value.items.firstOrNull()?.path?.substringBeforeLast('/') ?: vm.home.value.latest!![0].path.substringBeforeLast('/')) }
        until(15_000) { vm.folder.value.path != top && vm.folder.value.files.filter { it.showable }.isNotEmpty() }
        val here = File(vm.folder.value.path); val one = vm.folder.value.files.filter { it.showable }.first()
        ui.onNodeWithContentDescription(one.name).performTouchInput { down(center); advanceEventTime(800); up() }
        until(5_000) { vm.files.picked.value == setOf(one.path) }
        ui.onNodeWithText("1 picked").assertExists()
        val to = File(here, "copied here")
        ui.runOnUiThread { vm.files.newFolder(here.path, to.name) }
        until(15_000) { to.isDirectory }
        try {
            ui.runOnUiThread { vm.files.carry(to.path, move = false) }
            until(30_000) { File(to, one.name).isFile && vm.files.carrying.value == null }
            assertEquals("done with, so nothing stays picked", emptySet<String>(), vm.files.picked.value)
            assertTrue(File(one.path).isFile)
        } finally { to.deleteRecursively() }
    }

    /** A tool from the list in an open folder: at its set-up step with that folder in it, and nothing asked of the server yet. */
    private fun openHere(tool: String, box: String, folders: List<String>) {
        val t = vm.tools.list.value.families.flatMap { it.tools }.first { it.name == tool }
        until(5_000) { ui.onAllNodes(hasTestTag("tools for a folder")).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("tools for a folder").performScrollToNode(hasText(t.title) and hasClickAction())
        ui.onNode(hasText(t.title) and hasClickAction() and hasAnyAncestor(hasTestTag("tools for a folder"))).performClick()
        until(15_000) { vm.where.value == Where.TOOLS && vm.tools.run.value?.tool?.name == tool }
        val run = vm.tools.run.value!!
        assertEquals(folders.joinToString("\n"), run.values[box])
        assertEquals(Step.SET_UP, run.step)
        assertEquals("", run.id)
    }

    @Test fun aToolIsOpenedOnTheFolderOpenInFilesAndBackIsThatFolder() {
        page("Files")
        until(15_000) { vm.folder.value.path.isNotBlank() && vm.folder.value.folders.isNotEmpty() }
        val f = vm.folder.value.folders.first()
        ui.onNodeWithText(f.name).performClick()
        until(15_000) { vm.folder.value.path == f.path }
        ui.onNodeWithTag("folder tools").performClick()
        until(15_000) { vm.tools.list.value.families.isNotEmpty() }
        openHere("geotag", "folder", listOf(f.path))
        ui.waitForIdle()
        // Seen on the form as a folder, and every step back is one step.
        ui.onNodeWithTag("place:${f.path}").assertExists()
        back()
        until(5_000) { vm.where.value == Where.FILES }
        assertEquals(f.path, vm.folder.value.path)
        assertEquals(null, vm.tools.run.value)
    }

    @Test fun aToolIsOpenedOnTheFolderOpenInFolders() {
        page("Folders")
        until(15_000) { vm.inside.value.inside != null }
        val f = vm.inside.value.inside!!.folders.first()
        ui.onNodeWithText(f.name).performClick()
        until(15_000) { vm.inside.value.inside?.where == f.path }
        ui.waitForIdle()
        ui.onNodeWithTag("folder tools").performClick()
        until(15_000) { vm.tools.list.value.families.isNotEmpty() }
        // Read from the folder, written somewhere else: the folder goes into the first and not the second.
        openHere("timeline", "folders", listOf(f.path))
        assertTrue(f.path != vm.tools.run.value!!.values["out"])
        // The list and back to the form are steps of the tool, and only then is it the folder again.
        ui.onNodeWithText("Check the list").performClick()
        until(60_000) { vm.tools.run.value?.step == Step.CHECK || vm.tools.run.value?.error?.isNotBlank() == true }
        ui.waitForIdle()
        if (vm.tools.run.value!!.step == Step.CHECK) { back(); until(5_000) { vm.tools.run.value?.step == Step.SET_UP }; ui.waitForIdle() }
        back()
        until(5_000) { vm.where.value == Where.FOLDERS }
        assertEquals(f.path, vm.inside.value.inside?.where)
    }

    /** What takes one folder is not offered for two, and a file among them is not a folder at all. */
    @Test fun aToolIsOpenedOnTheFoldersThatWerePicked() {
        page("Files")
        until(15_000) { vm.folder.value.folders.size >= 2 }
        ui.waitForIdle()                 // what was picked is let go when a folder comes on, this one too
        val two = vm.folder.value.folders.take(2)
        two.forEach { f -> ui.runOnUiThread { vm.files.pick(f.path) } }
        ui.waitForIdle()
        ui.onNodeWithText("2 picked").assertExists()
        ui.onNodeWithTag("folder tools").performClick()
        until(15_000) { vm.tools.list.value.families.isNotEmpty() }
        val offered = com.photomanager.client.data.Tools.forFolders(vm.tools.list.value.families, 2).flatMap { it.tools }.map { it.name }
        assertTrue("geotag" !in offered && "bydate" in offered)
        ui.onNodeWithText("2 folders").assertExists()
        openHere("bydate", "folder", two.map { it.path })
        back()
        until(15_000) { vm.where.value == Where.FILES && !vm.busy.value }
        ui.waitForIdle()
        ui.runOnUiThread { vm.files.clear(); vm.files.pick(two[0].path); vm.files.pick("/a/photo.jpg") }
        ui.waitForIdle()
        ui.onNodeWithText("2 picked").assertExists()
        ui.onNodeWithTag("folder tools").assertDoesNotExist()
        ui.runOnUiThread { vm.files.clear() }
    }

    /** A folder a tool moved or deleted is not what Back shows: the one it was in is. */
    @Test fun aFolderThatIsGoneGivesWayToTheOneItWasIn() {
        page("Files")
        until(15_000) { vm.folder.value.path.isNotBlank() && !vm.busy.value }
        val top = vm.folder.value.path
        val gone = File(top, "gone ${System.nanoTime()}").apply { mkdirs() }
        ui.runOnUiThread { vm.openFolder(gone.path) }
        until(15_000) { vm.folder.value.path == gone.path }
        gone.delete()
        ui.runOnUiThread { vm.openFolder(gone.path, orElse = vm.folder.value.parent) }
        until(15_000) { vm.folder.value.path == top }
    }

    /** A chosen folder is a row with its name, the way there, a cross, and another one a press away. */
    @Test fun aChosenFolderIsARowOfItsOwn() {
        val long = "/volume1/homes/Somebody/Photos/Inbox/2027-01-01 23.56"
        fun chosen() = vm.tools.run.value!!.values["folder"]!!.lines().filter { it.isNotBlank() }
        ui.runOnUiThread { vm.tools.open("bydate", mapOf("folder" to "$long\n/volume1/Photos/2025", "into" to "")); vm.go(Where.TOOLS) }
        until(15_000) { vm.tools.run.value?.tool?.name == "bydate" }
        ui.waitForIdle()
        ui.onNodeWithText("2027-01-01 23.56").assertIsDisplayed()
        ui.onNode(hasContentDescription(long), useUnmergedTree = true).assertExists()
        // Empty, with what that means in the server's own words.
        ui.onNodeWithText("Blank builds them inside the folder being sorted.", substring = true).assertExists()
        ui.onNodeWithText("Add a folder").performClick()
        until(15_000) { ui.onAllNodes(hasContentDescription("Close")).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithContentDescription("Close").performClick(); ui.waitForIdle()
        ui.onNodeWithContentDescription("Remove /volume1/Photos/2025").performClick(); ui.waitForIdle()
        assertEquals(listOf(long), chosen())
        // Pressed, the picker opens, and what is chosen there takes its place. This server has no such folder, so it is at the top.
        ui.onNodeWithText("2027-01-01 23.56").performClick()
        val first = kotlinx.coroutines.runBlocking { vm.tools.browse("").items.first() }
        until(20_000) { ui.onAllNodes(hasText(com.photomanager.client.data.Words.leafOf(first.name)) and hasContentDescription(first.name) and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        ui.onNode(hasText(com.photomanager.client.data.Words.leafOf(first.name)) and hasContentDescription(first.name) and hasClickAction()).performClick()
        until(20_000) { ui.onAllNodes(hasText("Use ", substring = true) and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        val use = ui.onNode(hasText("Use ", substring = true) and hasClickAction())
        until(20_000) { runCatching { use.assertIsEnabled() }.isSuccess }
        use.performClick(); ui.waitForIdle()
        assertEquals(listOf(first.path), chosen())
        ui.onNodeWithContentDescription("Remove ${chosen()[0]}").performClick(); ui.waitForIdle()
        assertEquals(emptyList<String>(), chosen())
        ui.onAllNodesWithText("Choose a folder", substring = true).assertCountEquals(2)
        ui.runOnUiThread { vm.tools.close() }
    }
}
