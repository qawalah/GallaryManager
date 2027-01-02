package com.photomanager.client

import android.Manifest
import android.app.AppOpsManager
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import com.photomanager.client.data.RealServer
import com.photomanager.client.data.Servers
import com.photomanager.client.data.Synced
import com.photomanager.client.data.list
import com.photomanager.client.phone.BackupWorker
import com.photomanager.client.phone.Share
import com.photomanager.client.phone.Storage
import com.photomanager.client.phone.SyncWorker
import com.photomanager.client.phone.TransferSettings
import com.photomanager.client.phone.TransferStore
import com.photomanager.client.phone.What
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment
import java.io.File

/** The phone's own side of syncing: what it asks of the server, when, and where things land. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SyncWorkTest {
    @get:Rule val work = WorkReady()
    @get:Rule val tmp = TemporaryFolder()
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private lateinit var nas: RealServer
    private fun named(name: String): List<WorkInfo> = WorkManager.getInstance(app).getWorkInfosForUniqueWork(name).get()
    private fun set(how: TransferSettings) = runBlocking { TransferStore(app).change { how } }
    private fun now() = runBlocking { TransferStore(app).now() }
    private fun run() = runBlocking { TestListenableWorkerBuilder<SyncWorker>(app).build().doWork() }
    private fun devices() = runBlocking { nas.api.get("/api/sync", emptyList()).list("devices").map(Synced::device) }

    @Before fun up() = runBlocking {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_MEDIA_LOCATION)
        // All files access, as Android's own screen for it gives it.
        ShadowEnvironment.addExternalDir("phone")
        @Suppress("DEPRECATION")
        shadowOf(app.getSystemService(AppOpsManager::class.java)).setMode("android:manage_external_storage",
            android.os.Process.myUid(), app.packageName, AppOpsManager.MODE_ALLOWED)
        assertTrue("the test's own set-up", Storage.allowed(app))
        nas = RealServer(tmp.newFolder("nas")); nas.link.again()
        for (d in listOf("Previews", "Develop", "Developed")) File(nas.top, d).mkdirs()
        nas.api.save("setup", mapOf("library" to File(nas.top, "DCIM").path, "previews" to File(nas.top, "Previews").path,
                                    "develop" to File(nas.top, "Develop").path, "inbox" to File(nas.top, "Developed").path))
        Servers(app).remember(nas.server)
        set(TransferSettings(server = nas.server.id, sync = true, device = "tab"))
    }
    @After fun down() { nas.close(); set(TransferSettings()) }

    @Test fun eachDeviceGetsOnlyWhatIsSwitchedOnForIt() {
        File(nas.top, "Previews/2022/a.jpg").apply { parentFile!!.mkdirs(); writeBytes(RealServer.photo()) }
        File(nas.top, "Develop/b.jpg").writeBytes(RealServer.photo(2))
        run()
        val previews = SyncWorker.folder(now(), Share.PREVIEWS); val develop = SyncWorker.folder(now(), Share.DEVELOP)
        assertFalse("nobody asked for it", previews.exists() || develop.exists())
        assertEquals("", runBlocking { SyncWorker.want(app, mapOf("previews" to true)) })
        run()
        assertTrue(now().syncSaid.toString(), File(previews, "2022/a.jpg").isFile)
        assertFalse(develop.exists())
        assertEquals("same", devices().single().state["previews"])
        assertEquals("off", devices().single().state["develop"])
        // A copy of the server's own file is not sent back to it as a photo of this phone.
        val set = now().copy(folders = listOf(File(Storage.main, "Pictures").path))
        File(Storage.main, "Pictures/mine.jpg").apply { writeBytes(RealServer.photo(3)); setLastModified(1_600_000_000_000) }
        assertEquals(listOf("mine.jpg"), BackupWorker.files(app, What.PHONE, set).map { it.file.name })
        assertEquals(1, runBlocking { SyncWorker.drop(app, Share.PREVIEWS) })
        assertFalse(File(previews, "2022/a.jpg").exists())
    }

    @Test fun anEditSavedOnTheTabletReachesTheDevelopedFolder() {
        runBlocking { SyncWorker.want(app, mapOf("developed" to true)) }
        File(SyncWorker.folder(now(), Share.DEVELOPED), "DSC1-edit.jpg").apply { parentFile!!.mkdirs(); writeBytes(RealServer.photo()); setLastModified(1_600_000_000_000) }
        run()
        assertTrue(now().syncSaid.toString(), File(nas.top, "Developed/DSC1-edit.jpg").isFile)
        assertEquals("same", devices().single().state["developed"])
    }

    @Test fun offMeansNothingIsAskedOrDone() {
        SyncWorker.schedule(app, now())
        assertEquals(1, named("sync").size)
        assertEquals(NetworkType.UNMETERED, named("sync").single().constraints.requiredNetworkType)
        set(now().copy(sync = false)); SyncWorker.schedule(app, now())
        assertEquals(WorkInfo.State.CANCELLED, named("sync").single().state)
        SyncWorker.soon(app, now())
        assertTrue(named("sync-soon").isEmpty())
        run()
        assertTrue(devices().isEmpty())
    }

    @Test fun aHundredRatingsAreOneSync() {
        repeat(3) { SyncWorker.soon(app, now()) }
        assertEquals(1, named("sync-soon").count { !it.state.isFinished })
    }
}
