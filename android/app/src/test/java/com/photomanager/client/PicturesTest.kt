package com.photomanager.client

import android.graphics.Bitmap
import android.os.Looper
import android.graphics.Canvas
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.lifecycle.ViewModelProvider
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Every screen, drawn and saved to `app/build/screens/`, so a change of look is
 * looked at and not imagined: a phone by day and by night, a tablet, and a
 * small phone with large words. Look at the pictures after changing a screen.
 *
 * Needs a server holding the sample library, exactly as [ScreensTest] does,
 * and changes nothing on it.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PicturesTest {

    @get:Rule(order = 0) val work = WorkReady()
    @get:Rule(order = 1) val ui = createAndroidComposeRule<MainActivity>()
    private val server = System.getProperty("pm.server").orEmpty()
    private lateinit var vm: AppViewModel
    private var set = ""

    @Test @Config(sdk = [34], qualifiers = "w411dp-h891dp-notnight-xhdpi") fun phoneByDay() = walk("day")
    @Test @Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xhdpi") fun phoneByNight() = walk("night")
    @Test @Config(sdk = [34], qualifiers = "w1000dp-h700dp-notnight-mdpi") fun tablet() = walk("tablet")
    @Test @Config(sdk = [34], qualifiers = "w360dp-h640dp-notnight-xhdpi", fontScale = 1.3f) fun smallPhoneLargeWords() = walk("large")

    private fun until(millis: Long, what: () -> Boolean) =
        ui.waitUntil(millis) { shadowOf(Looper.getMainLooper()).idleFor(20, TimeUnit.MILLISECONDS); what() }

    /** Real time, not the test's: the test's clock runs ahead of the network. */
    private fun settle(times: Int) = repeat(times) {
        Thread.sleep(60); shadowOf(Looper.getMainLooper()).idleFor(60, TimeUnit.MILLISECONDS); ui.mainClock.advanceTimeBy(60)
    }

    private fun shot(name: String) {
        settle(6)
        draw()                    // a photo is asked for once its place has been drawn
        settle(14)
        val picture = draw()
        File(File("build/screens").apply { mkdirs() }, "$set-$name.png").outputStream().use {
            picture.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    /** Every window there is, the page and then whatever stands over it. */
    private fun draw(): Bitmap {
        val windows = ui.onAllNodes(isRoot()).fetchSemanticsNodes().map { (it.root as ViewRootForTest).view.rootView }.distinct()
        lateinit var picture: Bitmap
        ui.runOnUiThread {
            picture = Bitmap.createBitmap(windows.first().width, windows.first().height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(picture)
            windows.forEach { w ->
                val at = IntArray(2).also { w.getLocationOnScreen(it) }
                canvas.save(); canvas.translate(at[0].toFloat(), at[1].toFloat()); w.draw(canvas); canvas.restore()
            }
        }
        return picture
    }

    private fun walk(which: String) {
        assumeTrue("no PM_TEST_SERVER given", server.isNotBlank())
        set = which
        vm = ViewModelProvider(ui.activity)[AppViewModel::class.java]
        shot("00-first-run")
        vm.connect(server, "")
        until(30_000) { vm.home.value.board != null && !vm.home.value.latest.isNullOrEmpty() && !vm.busy.value }
        vm.note.value?.let { vm.clearNote(it) }
        shot("01-home")
        val fold = com.photomanager.client.data.Fold.entries
        ui.onNodeWithTag("home").performScrollToNode(androidx.compose.ui.test.hasText("How far along")); shot("02-home-shut")
        ui.onNodeWithTag("home").performScrollToNode(androidx.compose.ui.test.hasText("Edit Home")); shot("02-home-shut-end")
        val dims = vm.home.value.board!!.charts.map { it.dim }
        vm.prefs.change { it.copy(homeOpen = (dims + "figures" + "meters").associateWith { fold[1] }) }
        ui.onNodeWithTag("home").performScrollToIndex(2); shot("03-home-some")
        vm.prefs.change { it.copy(homeOpen = (dims + "figures" + "meters").associateWith { fold[2] }) }
        ui.onNodeWithTag("home").performScrollToNode(androidx.compose.ui.test.hasText("Focal length")); shot("04-home-all")
        vm.prefs.change { it.copy(homeOpen = emptyMap()) }
        vm.go(Where.PHOTOS); until(20_000) { vm.grid.value.items.isNotEmpty() }; shot("05-photos")
        ui.onNode(hasContentDescription(vm.grid.value.items[1].name)).performTouchInput { down(center); advanceEventTime(700); up() }
        ui.onNode(hasContentDescription(vm.grid.value.items[4].name)).performClick()
        shot("06-photos-picked"); vm.clearSelection()
        ui.onNodeWithContentDescription("Filter").performClick(); shot("06-photos-filter")
        ui.activity.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }; ui.waitForIdle()
        vm.go(Where.ALBUMS); until(20_000) { vm.albums.value.isNotEmpty() }; shot("07-albums")
        vm.go(Where.FOLDERS); until(20_000) { vm.inside.value.inside != null }; shot("08-folders")
        vm.inside.value.inside!!.folders.first().path.let { f -> ui.runOnUiThread { vm.openInside(f) }; until(20_000) { vm.inside.value.inside?.where == f } }; shot("08-folder-open")
        vm.go(Where.SEARCH); shot("09-search")
        vm.go(Where.FILES); until(20_000) { vm.folder.value.path.isNotEmpty() || vm.folder.value.roots.isNotEmpty() }; shot("10-files")
        vm.home.value.latest!![0].path.substringBeforeLast('/').let { f ->
            ui.runOnUiThread { vm.openFolder(f) }; until(20_000) { vm.folder.value.path == f }; settle(10)
            ui.runOnUiThread { vm.files.pick(vm.folder.value.files.filter { it.showable }[0].path) }; shot("10-files-picked"); ui.runOnUiThread { vm.files.clear() } }
        vm.folder.value.parent.let { f -> ui.runOnUiThread { vm.openFolder(f) }; until(20_000) { vm.folder.value.path == f && !vm.busy.value }; settle(6) }
        vm.tools.load(); until(20_000) { vm.tools.list.value.families.isNotEmpty() }
        ui.onNodeWithTag("folder tools").performClick(); shot("10-folder-tools")
        ui.onNodeWithTag("tools for a folder").performScrollToIndex(20); shot("10-folder-tools-further")
        ui.activity.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }; settle(10)
        ui.onNodeWithTag("library").performClick(); shot("10-library-menu")
        ui.onNodeWithText("Server, over the network").performClick(); ui.waitForIdle()
        vm.go(Mode.TOOLS); until(20_000) { vm.tools.list.value.families.isNotEmpty() }; shot("11-tools")
        ui.onNodeWithText(vm.tools.list.value.families.first().label).performClick(); shot("12-tools-open")
        vm.go(Where.RUNS); shot("13-runs"); vm.back()
        val tool = vm.tools.list.value.families.flatMap { it.tools }.first { it.name == "organise" || it.name == "organize" || !it.settings }
        ui.runOnUiThread { vm.openTool(tool) }; until(20_000) { vm.tools.run.value != null }; shot("14-tool")
        ui.runOnUiThread { vm.tools.look() }
        until(60_000) { vm.tools.run.value?.let { it.step == Step.CHECK || it.error.isNotBlank() } == true }; shot("15-tool-list")
        val check = ui.onNodeWithTag("check")
        vm.tools.run.value!!.plan!!.groups.first().let { g ->
            check.performScrollToNode(androidx.compose.ui.test.hasText(g.label.substringBefore("  ("))); ui.onNodeWithText(g.label.substringBefore("  (")).performClick(); shot("15-tool-list-folder")
            ui.onNodeWithText(g.label.substringBefore("  (")).performScrollTo().performClick() }
        check.performScrollToNode(androidx.compose.ui.test.hasText("Details")); ui.onNodeWithText("Details").performClick()
        check.performTouchInput { swipeUp() }; shot("15-tool-list-details")
        ui.runOnUiThread { vm.toolBack(); vm.toolBack() }
        // Folders as they stand on a form: none, one with a long way to it, several, and where they are chosen.
        val long = "/volume1/homes/Somebody/Photos/Inbox/2027-01-01 23.56"
        for ((n, v) in listOf("none" to "", "one" to long, "several" to "$long\n/volume1/homes/Somebody/Photos/2026/Spain\n/volume1/homes/Somebody/Photos/2025")) {
            ui.runOnUiThread { vm.tools.open("bydate", mapOf("folder" to v, "into" to if (v.isEmpty()) "" else "/volume1/homes/Somebody/Photos")) }
            until(20_000) { vm.tools.run.value?.values?.get("folder") == v }; shot("15-places-$n") }
        ui.onNodeWithText("2025").performScrollTo().performClick(); shot("15-places-choosing")
        ui.onNodeWithContentDescription("Close").performClick(); ui.waitForIdle()
        ui.runOnUiThread { vm.toolBack(); vm.tools.open("retime", mapOf("mode" to "photo")) }; until(20_000) { vm.tools.run.value?.tool?.name == "retime" }; shot("15-places-file")
        ui.runOnUiThread { vm.toolBack() }
        for (name in listOf("bands", "cameras", "rename", "flows")) {
            ui.runOnUiThread { vm.openTool(vm.tools.list.value.let { it.families + it.settings }.flatMap { it.tools }.first { it.name == name }) }
            settle(20); shot("15-$name"); ui.runOnUiThread { vm.toolBack() }
        }
        vm.go(Mode.TRANSFER); shot("16-transfer"); vm.go(Where.TIMELINE); shot("16-timeline")
        vm.prefs.change { it.copy(streets = false, streetsAsked = false) }      // kept from the walk before
        vm.go(Where.MAP); until(20_000) { vm.pins.value.all.isNotEmpty() }; shot("16-map-asks")
        ui.onNodeWithText("Show streets").performClick(); shot("16-map")
        vm.go(Where.CAMERA); shot("17-camera")
        com.photomanager.client.phone.PhoneService.roll(vm.getApplication()).let { r ->
            // Numbers of its own for each walk: what one hid stays hidden for the next.
            val at = "DSC0" + (listOf("day", "night", "tablet", "large").indexOf(set) * 2 + 1)
            for (n in listOf(568, 569, 570, 574, 576)) r.came("$at$n.JPG")
            r.failed("${at}569.ARW", "the connection was lost"); r.failed("${at}570.JPG", "this phone is full")
            until(20_000) { vm.transfer.missing.value.failed.size == 2 }
            ui.onNodeWithText("Did not all arrive").performScrollTo(); shot("17-camera-failed")
            ui.onNodeWithText("Hide these").performScrollTo(); shot("17-camera-missing")
            ui.onNodeWithText("Hide these").performClick(); until(20_000) { vm.transfer.missing.value.gaps.isEmpty() }
            ui.onNodeWithText("Clear this list").performScrollTo().performClick(); ui.onNodeWithText("Clear").performClick()
            until(20_000) { vm.transfer.missing.value.failed.isEmpty() }
        }
        vm.transfer.change { it.copy(hotspot = true) }; until(20_000) { vm.transfer.settings.value.hotspot }
        shot("17-camera-hotspot"); vm.transfer.change { it.copy(hotspot = false) }
        ui.onNodeWithText("Locations").performScrollTo().performClick()
        vm.transfer.change { it.copy(share = true, locate = com.photomanager.client.phone.Locate.ALWAYS.name) }
        until(5_000) { vm.transfer.settings.value.share }
        ui.waitForIdle(); ui.onNodeWithText("Send them now").performScrollTo(); shot("17-locations")
        vm.transfer.change { it.copy(share = false, locate = "") }
        vm.go(Where.CARD); shot("17-card"); vm.go(Where.BACKUP); shot("18-backup")
        ui.onNodeWithText("Add a folder").performScrollTo(); shot("18-backup-folders")
        val was = vm.transfer.settings.value
        vm.transfer.change { it.copy(auto = true, hours = com.photomanager.client.phone.Hours(true)) }
        until(20_000) { vm.transfer.settings.value.hours.on }
        ui.waitForIdle(); ui.onNodeWithText("Send now does not wait for these.").performScrollTo(); shot("18-backup-hours")
        vm.transfer.change { was }
        vm.go(Where.SYNC); shot("18-sync-off")
        ui.runOnUiThread { vm.transfer.sync(true) }; until(30_000) { vm.transfer.synced.value.me != null }
        ui.runOnUiThread { vm.transfer.keep(com.photomanager.client.phone.Share.PREVIEWS, true) }
        until(30_000) { vm.transfer.synced.value.me?.wants?.get("previews") == true }; shot("18-sync")
        ui.onNodeWithText("Open Camera").performScrollTo(); shot("18-sync-end")
        ui.runOnUiThread { vm.transfer.sync(false) }; until(30_000) { !vm.transfer.settings.value.sync }
        vm.go(Where.SERVERS); shot("19-servers")
        vm.go(Where.SETTINGS); until(20_000) { vm.tools.list.value.settings.isNotEmpty() }; shot("19-settings")
        ui.onNodeWithTag("settings").performScrollToIndex(4); shot("19-settings-datebar"); ui.onNodeWithTag("settings").performScrollToIndex(5); shot("19-settings-library")
        vm.go(Where.HOME); ui.runOnUiThread { vm.openLatest(0) }; until(20_000) { vm.viewer.value != null }; shot("20-viewer")
        ui.runOnUiThread { vm.setCulling(true) }; shot("21-cull")
        val on = hasTestTag("page:" + vm.home.value.latest!![0].name)
        ui.onNode(on).performTouchInput { down(center); moveBy(androidx.compose.ui.geometry.Offset(-width * 0.2f, 0f)); moveBy(androidx.compose.ui.geometry.Offset(-width * 0.2f, 0f)) }
        shot("22-reject")
        ui.onNode(on).performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(width * 0.39f, 0f)); up() }
        ui.runOnUiThread { vm.setCulling(false); vm.loadDetail(vm.home.value.latest!![0].path) }
        until(20_000) { vm.detail.value != null }; shot("23-details")
        // This phone's own library does not run here, so its Timeline is drawn from made-up days.
        val days = listOf(24.0 to 11.4, 23.0 to 0.0, 21.0 to 132.0).map { (d, km) ->
            com.photomanager.client.data.PlaceDay(java.time.LocalDate.of(2026, 12, d.toInt()), 34, 120, "09:10", if (km == 0.0) "09:10" else "18:42", km,
                (0..(km.toInt() * 2).coerceAtMost(30)).map { i -> 24.5 + kotlin.math.sin(i / 4.0) / 50 to 39.6 + i / 700.0 }) }
        val way = com.photomanager.client.data.DayWay(days[0].day, listOf(
            (0..60).map { i -> com.photomanager.client.data.Spot(33_000 + i * 240, 24.5 + kotlin.math.sin(i / 9.0) / 60, 39.6 + i / 1500.0) },
            listOf(com.photomanager.client.data.Spot(62_000, 24.53, 39.62)), listOf(com.photomanager.client.data.Spot(67_320, 24.5, 39.6))), 34)
        // Nine years with gaps in them, for the date bar.
        val all = (0L..3280L).filter { (it * 7919) % 11 < 4 && it % 400 > 60 }.map { java.time.LocalDate.of(2017, 12, 12).plusDays(it) } + days.map { it.day }.reversed()
        val asked = mutableListOf<java.time.LocalDate>()
        val lesson = androidx.compose.runtime.mutableStateOf(false)
        ui.activity.runOnUiThread { ui.activity.setContentView(androidx.compose.ui.platform.ComposeView(ui.activity).apply { setContent {
            com.photomanager.client.ui.PhotoManagerTheme { androidx.compose.material3.Surface {
                com.photomanager.client.ui.TimelineDays(com.photomanager.client.data.PhoneTimeline(812, 4301, null, all.size, days, all.distinct(), all.distinct().map { (it.dayOfYear * 37) % 90 + 1 }), false,
                    scan = {}, way = way, show = { asked += it }) {}
                if (lesson.value) com.photomanager.client.ui.ScrubberLesson(com.photomanager.client.data.ZoomBy.BOTH) {} } } } }) }
        settle(6)
        ui.onNodeWithContentDescription("Time of day").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(43_800f) }
        ui.onNodeWithText("12:10").assertExists()
        shot("24-timeline")
        // Along the years, then pulled up into months and days. Letting go opens a day there is something for.
        val bar = ui.onNodeWithContentDescription("Day"); bar.performScrollTo()
        bar.performTouchInput { down(center); moveBy(androidx.compose.ui.geometry.Offset(-width * 0.2f, 0f)) }; shot("25-bar-years")
        bar.performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(0f, -60 * density)) }; shot("25-bar-months")
        bar.performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(0f, -48 * density)) }; shot("25-bar-days")
        org.junit.Assert.assertTrue("nothing opens before the finger is lifted", asked.isEmpty())
        bar.performTouchInput { up() }; settle(6)
        org.junit.Assert.assertEquals(1, asked.size); org.junit.Assert.assertTrue(asked[0] in all)
        lesson.value = true; settle(20); shot("26-lesson")
    }
}
