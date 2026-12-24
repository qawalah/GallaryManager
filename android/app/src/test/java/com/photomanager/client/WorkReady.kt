package com.photomanager.client

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.snapshots.ObserverHandle
import androidx.compose.runtime.snapshots.Snapshot
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import org.junit.rules.ExternalResource
import java.util.concurrent.atomic.AtomicBoolean

/**
 * What a phone has ready before the app opens, and the JVM does not. Goes
 * before the rule that opens the app.
 *
 * The app schedules its backup as it starts, and the error of a scheduler
 * nobody readied lands in whichever test comes next.
 *
 * Compose announces a changed state through one queue made once for the whole
 * process. Robolectric empties the main thread between tests, and the queue
 * then waits for ever for its turn: a later test hung for a minute on a change
 * nobody announced. So each test announces them on a main thread of its own.
 */
class WorkReady : ExternalResource() {
    private var watching: ObserverHandle? = null

    override fun before() {
        WorkManagerTestInitHelper.initializeTestWorkManager(ApplicationProvider.getApplicationContext())
        val main = Handler(Looper.getMainLooper())
        val asked = AtomicBoolean()
        watching = Snapshot.registerGlobalWriteObserver {
            if (asked.compareAndSet(false, true)) main.post { asked.set(false); Snapshot.sendApplyNotifications() }
        }
    }

    override fun after() { watching?.dispose() }
}
