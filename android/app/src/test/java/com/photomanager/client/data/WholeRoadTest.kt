package com.photomanager.client.data

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Camera -> phone -> the phone's own tools -> the server at home, with nothing
 * pretended: two copies of the real server, one being the phone and one the NAS.
 */
class WholeRoadTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var phone: RealServer
    private lateinit var nas: RealServer
    private lateinit var inbox: File
    private lateinit var ledger: Ledger
    private val into get() = File(nas.top, "DCIM/From phone").path

    @Before fun up() {
        phone = RealServer(tmp.newFolder("phone")); nas = RealServer(tmp.newFolder("nas"))
        inbox = File(phone.top, "DCIM/Inbox").apply { mkdirs() }
        ledger = Ledger(File(tmp.root, "sent.jsonl"))
    }
    @After fun down() { phone.close(); nas.close() }

    private fun scan() = Backup.scan(listOf(inbox), inbox, System.currentTimeMillis() + 60_000)
    private fun send(files: List<LocalFile> = Backup.due(scan(), ledger, "nas")) = runBlocking {
        nas.link.again(); Backup.send(nas.api, into, "nas", files, ledger)
    }
    private fun held() = File(into).walkTopDown().filter { it.isFile }
        .map { it.relativeTo(File(into)).path }.sorted().toList()

    @Test fun aPhotoIsGeotaggedOnThePhoneAndSentHome() = runBlocking {
        phone.link.again()
        File(inbox, "DSC1.JPG").writeBytes(RealServer.photo())
        val got = Tools.runNow(phone.api, "pin", mapOf("folder" to inbox.path, "link" to "24.467, 39.611"))
        assertEquals(1, got.done)
        assertFalse("the place is in the photo", RealServer.photo().contentEquals(File(inbox, "DSC1.JPG").readBytes()))
        val r = send()
        assertEquals(1, r.sent); assertTrue(r.failed.isEmpty() && r.stopped.isEmpty())
        assertArrayEquals(File(inbox, "DSC1.JPG").readBytes(), File(into, "DSC1.JPG").readBytes())
        assertTrue(Backup.due(scan(), ledger, "nas").isEmpty())
        assertTrue("and is still known after a restart",
                   Backup.due(scan(), Ledger(File(tmp.root, "sent.jsonl")), "nas").isEmpty())
    }

    @Test fun aRatingGivenAfterwardsUpdatesTheOneCopy() = runBlocking {
        phone.link.again()
        val f = File(inbox, "DSC1.JPG").apply { writeBytes(RealServer.photo()) }
        send()
        phone.api.stars(f.path, 4)
        val due = Backup.due(scan(), ledger, "nas")
        assertTrue(due.any { it.rel == "DSC1.JPG" })
        assertTrue(send().failed.isEmpty())
        assertEquals(1, held().count { it.endsWith(".JPG") })
        assertArrayEquals(f.readBytes(), File(into, "DSC1.JPG").readBytes())
    }

    @Test fun aPhoneThatForgotDoesNotSendItAllAgain() {
        File(inbox, "DSC1.JPG").writeBytes(RealServer.photo())
        send()
        ledger = Ledger(File(tmp.root, "another.jsonl"))
        val r = send()
        assertEquals(0 to 1, r.sent to r.already)
        assertEquals(listOf("DSC1.JPG"), held())
    }

    @Test fun whatWasSortedAwayAtHomeIsNotSentAgain() {
        File(inbox, "DSC1.JPG").writeBytes(RealServer.photo())
        send()
        File(into, "DSC1.JPG").renameTo(File(nas.top, "DCIM/2022.JPG"))
        assertTrue(Backup.due(scan(), ledger, "nas").isEmpty())
    }

    @Test fun culledHiddenAndOtherFilesStay() {
        for (n in listOf("_Culled/a.JPG", ".b.JPG", "#recycle/c.JPG", "notes.txt", "100/d.RW2", "100/d.xmp"))
            File(inbox, n).apply { parentFile!!.mkdirs(); writeText("x") }
        assertEquals(setOf("100/d.RW2", "100/d.xmp"), scan().map { it.rel }.toSet())
    }

    @Test fun aServerThatIsNotThereIsSaidAndNothingIsMarkedSent() {
        File(inbox, "DSC1.JPG").writeBytes(RealServer.photo())
        nas.close()
        val r = send()
        assertTrue(r.offline); assertEquals(0, r.sent)
        assertEquals(1, Backup.due(scan(), ledger, "nas").size)
    }

    @Test fun everyToolTheServerHasIsOffered() = runBlocking {
        phone.link.again()
        val o = phone.api.tasks()
        val tools = Tools.families(o).flatMap { it.tools }
        assertEquals("each once", tools.size, tools.map { it.name }.toSet().size)
        val all = o.list("tasks").filterNot { it.bool("inline") }.map { it.str("name") }.toSet()
        assertEquals(all, tools.map { it.name }.toSet())
        assertEquals("no kind of box this app cannot draw", emptySet<String>(),
                     tools.flatMap { it.options }.map { it.kind }.toSet() -
                     setOf("flag", "folder", "folders", "number", "text", "choice", "file", "secret", "pattern"))
        val blur = tools.first { it.name == "blur" }
        assertEquals("tag", blur.defaults()["do"])
        assertEquals("true", blur.defaults()["in_file"])
    }

    @Test fun aPlanSaysWhatItWouldDoAndSearchFindsPhotos() = runBlocking {
        phone.link.again()
        File(inbox, "DSC1.JPG").writeBytes(RealServer.photo())
        val id = phone.api.plan("pin", mapOf("folder" to inbox.path, "link" to "1.5, 2.5")).str("id")
        var s = phone.api.progress(id)
        while (s.str("phase") == "planning") { Thread.sleep(50); s = phone.api.progress(id) }
        val p = Tools.plan(s["plan"] as kotlinx.serialization.json.JsonObject)
        assertEquals("", p.blocked)
        assertTrue(p.writes); assertEquals(1, p.rows.size); assertEquals(inbox.path, p.from)
        assertTrue(p.headline, p.headline.contains(" 1 "))
        assertEquals("looking changes nothing", RealServer.photo().size, File(inbox, "DSC1.JPG").readBytes().size)
        val found = phone.api.search(emptyMap(), listOf(inbox.path))
        assertEquals(1, found.list("rows").size)
    }

    /** The page inside the app gets a cookie, never the password, and the cookie is enough. */
    @Test fun theServersPageOpensSignedIn() = runBlocking {
        phone.link.again()
        val (base, cookie, origin) = phone.api.signIn()
        assertEquals(phone.server.url, origin)
        assertFalse("word" in cookie)
        fun page(with: String?) = (java.net.URL("$base/api/tasks").openConnection() as java.net.HttpURLConnection)
            .apply { if (with != null) setRequestProperty("Cookie", with) }.responseCode
        assertEquals(401, page(null))
        assertEquals(200, page(cookie.substringBefore(';')))
    }
}
