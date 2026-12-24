package com.photomanager.client

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import com.photomanager.client.phone.BackupWorker
import com.photomanager.client.phone.Hours
import com.photomanager.client.phone.TransferSettings
import com.photomanager.client.phone.TransferStore
import com.photomanager.client.phone.What
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalTime

/** The conditions of a backup, against Android's own scheduler. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HoursWorkTest {
    @get:Rule val work = WorkReady()
    private val app get() = ApplicationProvider.getApplicationContext<Context>()
    private val open get() = LocalTime.now().hour.let { Hours(true, it, (it + 2) % 24) }
    private val shut get() = LocalTime.now().hour.let { Hours(true, (it + 3) % 24, (it + 5) % 24) }

    private fun named(name: String): List<WorkInfo> = WorkManager.getInstance(app).getWorkInfosForUniqueWork(name).get()
    private fun run(what: What, vararg more: Pair<String, Any>, tags: List<String> = emptyList()) = runBlocking {
        TestListenableWorkerBuilder<BackupWorker>(app).setTags(tags)
            .setInputData(workDataOf("what" to what.name, *more)).build().doWork() }
    private fun set(how: TransferSettings) = runBlocking { TransferStore(app).change { how } }

    @Before fun fresh() = set(TransferSettings())

    @Test fun outsideItsHoursItWaitsForThemAndSaysNothing() {
        set(TransferSettings(auto = true, hours = shut, chargingOnly = true))
        assertEquals(ListenableWorker.Result.success(), run(What.PHONE))
        run(What.PHONE)
        val one = named("hours-PHONE-false").single()
        assertEquals(WorkInfo.State.ENQUEUED, one.state)
        assertTrue("${one.initialDelayMillis}", one.initialDelayMillis in 2 * 3600_000L..3 * 3600_000L)
        assertTrue(one.constraints.requiresCharging())
        assertEquals(NetworkType.UNMETERED, one.constraints.requiredNetworkType)
        assertTrue("nothing went wrong", runBlocking { TransferStore(app).now() }.last.isEmpty())
    }

    @Test fun byHandWaitsForNothing() {
        set(TransferSettings(auto = true, hours = shut))
        run(What.PHONE, "by_hand" to true)
        assertTrue(named("hours-PHONE-false").isEmpty())
        assertTrue("it ran", "PHONE" in runBlocking { TransferStore(app).now() }.last)
    }

    @Test fun insideItsHoursItRuns() {
        set(TransferSettings(sendInbox = true, inboxHours = open, hours = shut))
        run(What.INBOX)
        assertTrue(named("hours-INBOX-false").isEmpty())
        assertTrue("INBOX" in runBlocking { TransferStore(app).now() }.last)
    }

    @Test fun turnedOffItDoesNotRunButTheRestOfAPressStillWaitsItsTurn() {
        set(TransferSettings(hours = shut))
        run(What.PHONE)
        assertTrue(named("hours-PHONE-false").isEmpty())
        run(What.PHONE, "rest" to true)
        assertEquals(1, named("hours-PHONE-true").size)
    }

    @Test fun theHourlyOnesCarryTheirOwnConditions() {
        BackupWorker.schedule(app, TransferSettings(auto = true, wifiOnly = false, sendInbox = true, inboxChargingOnly = true))
        val phone = named("backup").single().constraints; val inbox = named("inbox").single().constraints
        assertEquals(NetworkType.CONNECTED, phone.requiredNetworkType); assertEquals(false, phone.requiresCharging())
        assertEquals(NetworkType.UNMETERED, inbox.requiredNetworkType); assertEquals(true, inbox.requiresCharging())
    }
}
