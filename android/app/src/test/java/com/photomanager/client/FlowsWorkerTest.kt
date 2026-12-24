package com.photomanager.client

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.photomanager.client.phone.FlowTimes
import com.photomanager.client.phone.FlowsWorker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Android is asked to wake the app for the flows only while one runs by itself. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class FlowsWorkerTest {
    @get:Rule val ready = WorkReady()

    @Test fun itLooksNoOftenerThanAndroidAllowsAndNoRarerThanHourly() {
        assertEquals(15L, FlowTimes(0, 5).look)
        assertEquals(30L, FlowTimes(0, 30).look)
        assertEquals(60L, FlowTimes(0, 10080).look)
    }

    @Test fun nothingStartsUntilAFlowIsDue() {
        val t = FlowTimes(next = 10_000, every = 60)
        assertFalse(t.due(9_000))
        assertTrue("Android's quarter of an hour is not to the second", t.due(9_900))
        assertFalse("no flow runs by itself", FlowTimes(0, 0).due(10_000))
    }

    @Test fun switchingTheLastFlowOffEndsIt() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        fun waiting() = WorkManager.getInstance(app).getWorkInfosForUniqueWork("flows").get()
            .count { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING }
        val far = System.currentTimeMillis() / 1000 + 86_400
        FlowsWorker.schedule(app, FlowTimes(far, 60)); FlowsWorker.schedule(app, FlowTimes(far, 60))
        assertEquals(1, waiting())
        FlowsWorker.schedule(app, FlowTimes(0, 0))
        assertEquals(0, waiting())
    }
}
