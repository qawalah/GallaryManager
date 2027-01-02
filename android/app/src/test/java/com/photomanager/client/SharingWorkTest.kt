package com.photomanager.client

import android.Manifest
import android.app.Application
import android.content.Intent
import android.location.Location
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import com.photomanager.client.data.Positions
import com.photomanager.client.data.RealServer
import com.photomanager.client.data.Servers
import com.photomanager.client.phone.BackupWorker
import com.photomanager.client.phone.Locate
import com.photomanager.client.phone.PlaceWorker
import com.photomanager.client.phone.ShareWorker
import com.photomanager.client.phone.Storage
import com.photomanager.client.phone.TrackService
import com.photomanager.client.phone.TransferSettings
import com.photomanager.client.phone.TransferStore
import com.photomanager.client.phone.What
import com.photomanager.client.phone.Whereabouts
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime

/** A phone that writes down where it is all the time and tells the server, and a tablet that only sends the photos. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SharingWorkTest {
    @get:Rule val work = WorkReady()
    @get:Rule val tmp = TemporaryFolder()
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private fun named(name: String): List<WorkInfo> = WorkManager.getInstance(app).getWorkInfosForUniqueWork(name).get()
    private fun set(how: TransferSettings) = runBlocking { TransferStore(app).change { how } }
    private fun now() = runBlocking { TransferStore(app).now() }
    private fun place() = runBlocking { TestListenableWorkerBuilder<PlaceWorker>(app).build().doWork() }
    private fun started(): Intent? = shadowOf(app).nextStartedService

    @Before fun fresh() { set(TransferSettings()); Whereabouts.kept(app).forget(); while (started() != null) Unit }

    @Test fun allTheTimeNeedsAndroidsLeaveAndEndsWhenItIsTurnedOff() {
        Whereabouts.schedule(app, TransferSettings(locate = Locate.ALWAYS.name))
        assertNull("not allowed with the app closed", started())
        allow()
        Whereabouts.schedule(app, TransferSettings(locate = Locate.ALWAYS.name))
        assertEquals(TrackService::class.java.name, started()?.component?.className)
        assertEquals("and a look now and then in case it was ended", 1, named("positions").size)
        Whereabouts.schedule(app, TransferSettings(locate = Locate.CAMERA.name))
        assertEquals(TrackService::class.java.name, shadowOf(app).nextStoppedService?.component?.className)
        assertNull(started())
        assertEquals(WorkInfo.State.CANCELLED, named("positions").single().state)
    }

    private fun allow() = shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_BACKGROUND_LOCATION)

    @Test fun aNightInOnePlaceIsNotAThousandLines() {
        fun at(minute: Long, lat: Double, metres: Float = 10f) = Location("x").apply {
            time = minute * 60_000; latitude = lat; longitude = 39.6; accuracy = metres }
        val home = at(0, 24.5)
        assertTrue(TrackService.worth(null, home))
        assertFalse("still there", TrackService.worth(home, at(5, 24.5001)))
        assertTrue("still there, and ten minutes on", TrackService.worth(home, at(10, 24.5)))
        assertTrue("a hundred metres on", TrackService.worth(home, at(1, 24.501)))
        assertTrue("the clock was ahead and was set right", TrackService.worth(at(600, 24.5), home))
        assertFalse("or only badly measured", TrackService.worth(home, at(1, 24.501, 200f)))
    }

    @Test fun itIsOffUntilTurnedOnAndThenFromThatDay() {
        ShareWorker.schedule(app, TransferSettings(server = "x"))
        assertTrue(named("share").isEmpty())
        val on = TransferSettings(server = "x").sharing(true, LocalDate.of(2026, 12, 20))
        assertEquals(LocalDate.of(2026, 12, 20).atStartOfDay(java.time.ZoneId.systemDefault()).toEpochSecond(), on.shareFrom)
        ShareWorker.schedule(app, on)
        assertEquals("a NAS at home needs no internet", NetworkType.NOT_REQUIRED, named("share").single().constraints.requiredNetworkType)
        ShareWorker.schedule(app, on.sharing(false))
        assertEquals(WorkInfo.State.CANCELLED, named("share").single().state)
    }

    /** The whole road, in the order it goes wrong: photo first, positions after. */
    @Test @Config(sdk = [28]) fun theTabletSendsThePhotoAndThePhoneItsPlace() {
        RealServer(tmp.newFolder("nas")).use { nas ->
            shadowOf(app).grantPermissions(*Storage.dialogs)
            runBlocking { Servers(app).remember(nas.server) }
            val into = File(nas.top, "DCIM/Camera inbox").path
            set(TransferSettings(server = nas.server.id, inboxInto = into))
            File(Storage.inbox, "shoot/1.JPG").apply { parentFile!!.mkdirs(); writeBytes(RealServer.photo())
                setLastModified(System.currentTimeMillis() - 60_000) }
            runBlocking { TestListenableWorkerBuilder<BackupWorker>(app)
                .setInputData(androidx.work.workDataOf("what" to What.INBOX.name, "by_hand" to true)).build().doWork() }
            val there = File(into, "shoot/1.JPG")
            assertTrue("${now().last}", there.isFile)
            val waits = "${nas.server.id}|${File(into, "shoot").path}"
            assertEquals(setOf(waits), now().unplaced.keys)
            assertEquals(1, named("place").size)
            assertEquals("nobody told it anything yet", ListenableWorker.Result.retry(), place())

            val taken = LocalDateTime.parse("2022-07-14T18:03:22")
            val log: Positions = Whereabouts.kept(app)
            log.note(taken.minusMinutes(2), 180, 24.9, 39.6, 8f); log.note(taken.plusMinutes(2), 180, 24.9, 39.6, 8f)
            runBlocking { assertEquals("Choose the server first.", ShareWorker.share(app)) }
            runBlocking { TransferStore(app).change { it.sharing(true) } }
            runBlocking { assertEquals("from before it was turned on", "The server has all of them.", ShareWorker.share(app)) }
            runBlocking { TransferStore(app).change { it.copy(shareFrom = 0) } }
            runBlocking { assertEquals("2 positions sent.", ShareWorker.share(app)) }
            runBlocking { assertEquals("The server has all of them.", ShareWorker.share(app)) }

            assertEquals(ListenableWorker.Result.success(), place())
            assertTrue(now().unplaced.isEmpty())
            assertEquals("1 photo on the server got a location.", now().placedSaid?.words)
            assertFalse(there.readBytes().contentEquals(RealServer.photo()))
        }
    }

    @Test fun afterThreeDaysItIsLetGo() {
        val now = System.currentTimeMillis()
        set(TransferSettings(unplaced = mapOf("gone|/a" to now - PlaceWorker.KEEP - 1, "gone|/b" to now)))
        assertEquals(ListenableWorker.Result.retry(), place())
        assertEquals(setOf("gone|/b"), now().unplaced.keys)
    }
}
