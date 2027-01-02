package com.photomanager.client.data

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** What the phone tells the real server about a batch, and what it reads of what the server does. */
class GoingTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var nas: RealServer
    private val into get() = File(nas.top, "DCIM/From phone").path

    @Before fun up() { nas = RealServer(tmp.newFolder("nas")); runBlocking { nas.link.again() }; Api.device = "Hamza's Pixel é" }
    @After fun down() { Api.device = ""; nas.close() }

    @Test fun theServerShowsHowFarThePhoneIsAndHowItEnded() = runBlocking {
        val inbox = tmp.newFolder("inbox")
        for (n in 1..3) File(inbox, "DSC$n.JPG").writeBytes(RealServer.photo(n))
        val files = Backup.scan(listOf(inbox), listOf(inbox), System.currentTimeMillis() + 60_000)
        var clock = 0L
        val telling = Telling(nas.api, into, "Camera inbox") { clock += 2000; clock }
        val seen = ArrayList<Job>()
        var last = BackupProgress()
        val r = Backup.send(nas.api, into, "nas", files, Ledger(File(tmp.root, "sent.jsonl"))) { p ->
            last = p; telling.at(p)
            seen += Going.jobs(nas.api.jobs()).filter { it.title.startsWith("Receiving") }
        }
        assertEquals(3, r.sent)
        val second = seen[1]
        assertEquals("Receiving: Camera inbox", second.title)
        assertEquals(1 to 3, second.done to second.total)
        assertTrue(second.note, second.note.startsWith("from Hamza's Pixel é  ·  1 of 3  ·  DSC"))
        assertFalse("the phone is what sends, and it stops there", second.stops)
        telling.end(last, r)
        val jobs = Going.jobs(nas.api.jobs())
        assertTrue(jobs.none { it.title.startsWith("Receiving") })
        assertEquals("from Hamza's Pixel é  ·  3 new", jobs.first { it.title == "Received: Camera inbox" }.note)
    }

    @Test fun aServerThatDoesNotListenIsAskedOnceAndThePhotosGo() = runBlocking {
        var clock = 0L; var asked = 0
        // A folder it will not take: the same road as a server that has no such address.
        val telling = Telling(nas.api, "/not/allowed", "Phone backup") { clock += 2000; asked++; clock }
        repeat(3) { telling.at(BackupProgress(it, 3)) }
        assertTrue(Going.jobs(nas.api.jobs()).none { it.title.startsWith("Receiving") })
    }

    @Test fun theDiskIsSaidWithWhoseWorkItIsAndNeverGuessed() {
        fun disk(d: String) = Going.disk(Json.parseToJsonElement("""{"disk":$d}""") as JsonObject)
        assertEquals(listOf("Disk: reading 0 KB/s, writing 20.0 MB/s", "Gallery Manager 19.0 MB/s, other programs 1.0 MB/s"),
            disk("""{"read":0,"write":20971520,"app_read":0,"app_write":19922944}"""))
        assertEquals(emptyList<String>(), disk("""{"read":null,"write":null,"app_read":5,"app_write":5}"""))
        assertEquals(1, disk("""{"read":1024,"write":0,"app_read":null,"app_write":null}""").size)
        assertEquals(emptyList<String>(), Going.disk(JsonObject(mapOf("disk" to JsonPrimitive("old")))))
    }

    @Test fun aFolderIsMadeWhileChoosingOne() = runBlocking {
        val made = nas.api.makeFolder(nas.top.path, "Tokyo trip").let { (it["path"] as JsonPrimitive).content }
        assertTrue(File(made).isDirectory)
        try { nas.api.makeFolder(nas.top.path, "Tokyo trip"); fail() } catch (e: ApiError) { assertTrue(e.message!!, "already there" in e.message!!) }
    }

    @Test fun aPhotoIsFetchedWholeToBeSharedAndNothingIsLeftOfOneThatCannotBe() = runBlocking {
        val there = File(nas.top, "DCIM/Trip one/A & B.jpg").apply { parentFile!!.mkdirs(); writeBytes(RealServer.photo()) }
        val to = File(tmp.root, "out.jpg")
        nas.api.download(there.path, to)
        assertArrayEquals(there.readBytes(), to.readBytes())
        val no = File(tmp.root, "no.jpg")
        try { nas.api.download(there.path + "x", no); fail() } catch (e: ApiError) { assertEquals(404, e.code) }
        assertFalse(no.exists())
    }
}
