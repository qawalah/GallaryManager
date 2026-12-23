package com.photomanager.client

import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import org.junit.rules.ExternalResource

/**
 * The app schedules its backup as it starts. On a phone the manifest has
 * readied Android's scheduler by then; on the JVM nothing has, and the error
 * lands in whichever test comes next. Goes before the rule that opens the app.
 */
class WorkReady : ExternalResource() {
    override fun before() =
        WorkManagerTestInitHelper.initializeTestWorkManager(ApplicationProvider.getApplicationContext())
}
