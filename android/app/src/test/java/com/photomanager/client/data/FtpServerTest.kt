package com.photomanager.client.data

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
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList

/** Talks to the camera's door the way a camera does: a socket and the FTP words. */
class FtpServerTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var inbox: File
    private lateinit var ftp: FtpServer
    private val got = CopyOnWriteArrayList<File>()
    private val known = HashMap<Pair<String, String>, File>()
    private val twice = CopyOnWriteArrayList<File>()
    private val lost = CopyOnWriteArrayList<String>()
    private val told = CopyOnWriteArrayList<String>()

    @Before fun open() {
        inbox = tmp.newFolder("Inbox")
        serve(folders = false)
    }

    private fun serve(folders: Boolean) {
        ftp = FtpServer(inbox, "camera", "1234", object : FtpServer.Events {
            // Writing it down takes a moment, and the camera is answered after it.
            override fun arrived(file: File, sha: String, size: Long) = Thread.sleep(150)
            override fun received(file: File) { got += file }
            override fun failed(name: String, why: String) { lost += name; told += "failed $name, $why" }
            override fun began(name: String) { told += "began $name" }
            override fun came(name: String) { told += "came $name" }
            override fun already(name: String, sha: String, size: Long) = known[name to sha]
            override fun again(file: File) { twice += file }
        }, folders = folders)
        ftp.start(0)
    }

    @After fun shut() = ftp.stop()

    inner class Camera(signIn: Boolean = true) : AutoCloseable {
        val s = Socket("127.0.0.1", ftp.port).apply { soTimeout = 10_000 }
        private val r = s.getInputStream().bufferedReader()
        init {
            answer()
            if (signIn) { assertEquals(331, say("USER camera")); assertEquals(230, say("PASS 1234")) }
        }
        var last = ""
        private fun answer(): Int {
            var l = r.readLine() ?: return -1
            val code = l.take(3)
            while (!l.startsWith("$code ")) l = r.readLine()
            last = l
            return code.toInt()
        }
        fun say(line: String): Int { s.getOutputStream().write("$line\r\n".toByteArray()); return answer() }
        private fun passive(): Socket {
            assertEquals(227, say("PASV"))
            val n = last.substringAfter('(').substringBefore(')').split(',').map { it.toInt() }
            return Socket("127.0.0.1", n[4] * 256 + n[5])
        }
        fun store(name: String, data: ByteArray): Int {
            passive().use { d ->
                assertEquals(150, say("STOR $name"))
                d.getOutputStream().write(data)
            }
            return answer()
        }
        /** The Wi-Fi drops half way: the connection is reset rather than closed. */
        fun cut(name: String, data: ByteArray): Int {
            val d = passive()
            say("STOR $name")
            d.getOutputStream().write(data); d.getOutputStream().flush()
            Thread.sleep(200)
            d.setSoLinger(true, 0); d.close()
            return answer()
        }
        fun list(): String {
            val d = passive()
            say("LIST")
            return d.getInputStream().bufferedReader().readText().also { answer() }
        }
        fun answered() = answer()
        override fun close() = s.close()
    }

    private fun names() = inbox.walkTopDown().filter { it.isFile }.map { it.relativeTo(inbox).path }.sorted().toList()

    /** Every camera names a folder. The app decides where photos go, and the camera is none the wiser. */
    @Test fun theAppsFolderIsUsedAndNotTheCameras() {
        ftp.root = File(inbox, "Wedding")
        Camera().use { c ->
            assertEquals(257, c.say("MKD /DCIM")); assertEquals(257, c.say("MKD /DCIM/100MSDCF"))
            assertEquals(250, c.say("CWD /DCIM/100MSDCF")); assertEquals(257, c.say("PWD"))
            assertTrue("/DCIM/100MSDCF" in c.last)
            assertEquals(226, c.store("DSC1.JPG", byteArrayOf(1, 2, 3)))
            assertEquals(226, c.store("/a/b/DSC2.JPG", byteArrayOf(4)))
            assertTrue("DSC1.JPG" in c.list() && "DSC2" !in c.list())
            c.say("CWD /"); assertTrue("DCIM" in c.list())
        }
        assertEquals(listOf("Wedding/DSC1.JPG", "Wedding/DSC2.JPG"), names())
    }

    /** Raw files are all of one size, so a size is enough for a camera to leave the second one out. */
    @Test fun oneNameInTwoOfTheCamerasFoldersIsTwoPhotos() = Camera().use { c ->
        c.store("/100/DSC1.ARW", byteArrayOf(1, 1))
        assertEquals("not the other folder's", 550, c.say("SIZE /101/DSC1.ARW"))
        assertEquals(226, c.store("/101/DSC1.ARW", byteArrayOf(2, 2, 2)))
        assertEquals(213, c.say("SIZE /100/DSC1.ARW")); assertEquals("213 2", c.last)
        assertEquals(213, c.say("SIZE /101/DSC1.ARW")); assertEquals("213 3", c.last)
        assertEquals(listOf("DSC1.ARW", "DSC1_1.ARW"), names())
        assertEquals(250, c.say("DELE /101/DSC1.ARW"))
        assertArrayEquals("the other stays", byteArrayOf(1, 1), File(inbox, "DSC1.ARW").readBytes())
        assertEquals(550, c.say("DELE /101/DSC1.ARW"))
        c.store("/101/T.TMP", byteArrayOf(9))
        assertEquals(350, c.say("RNFR /101/T.TMP")); assertEquals(250, c.say("RNTO /101/DSC1.ARW"))
        assertEquals("213 1", c.run { say("SIZE /101/DSC1.ARW"); last })
    }

    /** Sent again after a location was written into it: its name is taken, by itself. */
    @Test fun sentAgainWithItsNameTakenIsStillNotKeptTwice() = Camera().use { c ->
        val photo = RealServer.photo(1)
        c.store("P1.JPG", photo)
        val here = File(inbox, "P1.JPG").apply { appendBytes(ByteArray(40)) }
        known["P1.JPG" to Backup.fingerprint(photo.inputStream())] = here
        assertEquals(226, c.store("P1.JPG", photo))
        assertEquals(listOf("P1.JPG"), names()); assertEquals(listOf(here), twice.toList())
    }

    @Test fun theLedgerKnowsAPhotoThatWasGivenANumber() {
        val ledger = Ledger(File(tmp.root, "sent.jsonl"))
        val f = File(inbox, "DSC1_2.JPG").apply { writeBytes(byteArrayOf(7)) }
        ledger.arrived(f, "abc", 1)
        assertEquals(f, ledger.here("DSC1.JPG", "abc"))
        for (n in listOf("DSC2.JPG", "DSC1.ARW", "DSC.JPG")) assertEquals(n, null, ledger.here(n, "abc"))
    }

    @Test fun aCameraMakesItsFolderAndSendsAPhoto() {
        ftp.stop(); serve(folders = true)
        Camera().use { c -> itsOwnFolder(c) }
    }

    private fun itsOwnFolder(c: Camera) {
        val photo = ByteArray(700_000) { (it * 7).toByte() }
        assertEquals(550, c.say("CWD 100MSDCF"))
        assertEquals(257, c.say("MKD 100MSDCF"))
        assertEquals(250, c.say("CWD 100MSDCF"))
        assertEquals(226, c.store("DSC00001.JPG", photo))
        val f = File(inbox, "100MSDCF/DSC00001.JPG")
        assertArrayEquals(photo, f.readBytes())
        assertEquals(listOf(f), got.toList())
        assertEquals(213, c.say("SIZE DSC00001.JPG"))
        assertTrue(c.last.endsWith("700000"))
        assertTrue("DSC00001.JPG" in c.list())
    }

    @Test fun activeModeWorksAndOnlyTowardTheCamera() = Camera().use { c ->
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { mine ->
            val p = mine.localPort
            assertEquals(200, c.say("PORT 127,0,0,1,${p / 256},${p % 256}"))
            assertEquals(150, c.say("STOR A.JPG"))
            mine.accept().use { it.getOutputStream().write(byteArrayOf(1, 2, 3)) }
            assertEquals(226, c.answered())
        }
        assertEquals(3L, File(inbox, "A.JPG").length())
        assertEquals(501, c.say("PORT 8,8,8,8,31,144"))
        assertEquals(501, c.say("PORT 127,0,0,1,0,22"))
        assertEquals(501, c.say("EPRT |1|8.8.8.8|8080|"))
    }

    @Test fun twoPhotosWithOneNameAreBothKeptAndOneSentTwiceIsNot() = Camera().use { c ->
        c.store("DSC1.JPG", byteArrayOf(1, 2)); c.store("DSC1.JPG", byteArrayOf(3, 4)); c.store("DSC1.JPG", byteArrayOf(1, 2))
        assertEquals(listOf("DSC1.JPG", "DSC1_1.JPG"), names())
        assertArrayEquals(byteArrayOf(1, 2), File(inbox, "DSC1.JPG").readBytes())
    }

    @Test fun halfAPhotoIsNotAPhoto() = Camera().use { c ->
        assertEquals(426, c.cut("DSC2.JPG", ByteArray(100_000)))
        assertEquals(emptyList<String>(), names())
        assertEquals(listOf("DSC2.JPG"), lost.toList())
        assertTrue(got.isEmpty())
        assertEquals("still signed in, and can send it again", 226, c.store("DSC2.JPG", ByteArray(10)))
    }

    /** By the camera's own name for it, told before the camera has its answer: the list of what is missing goes by this. */
    @Test fun whatBeganEndsInCameOrFailed() = Camera().use { c ->
        c.store("DSC1.JPG", byteArrayOf(1)); assertEquals(listOf("began DSC1.JPG", "came DSC1.JPG"), told.toList()); told.clear()
        c.store("/101/DSC1.JPG", byteArrayOf(2))
        assertEquals("kept as DSC1_1, and still DSC1 to the camera", listOf("began DSC1.JPG", "came DSC1.JPG"), told.toList()); told.clear()
        known["DSC1.JPG" to Backup.fingerprint(byteArrayOf(3).inputStream())] = File(inbox, "DSC1.JPG")
        c.store("DSC1.JPG", byteArrayOf(3)); assertEquals("here already", "came DSC1.JPG", told.last()); told.clear()
        c.cut("DSC2.JPG", ByteArray(100_000))
        assertEquals(listOf("began DSC2.JPG", "failed DSC2.JPG, the connection was lost"), told.toList()); told.clear()
        c.store("DSC3.JPG", ByteArray(0)); assertEquals("failed DSC3.JPG, nothing of it came", told.last()); told.clear()
        assertEquals(150, c.say("STOR DSC4.JPG")); assertEquals(425, c.answered())
        assertEquals(listOf("failed DSC4.JPG, the connection did not open"), told.toList()); told.clear()
        c.store("T.TMP", byteArrayOf(4)); c.say("RNFR T.TMP"); c.say("RNTO DSC5.JPG")
        assertEquals("came DSC5.JPG", told.last())
    }

    @Test fun nothingLeavesTheInboxOrThePhone() = Camera().use { c ->
        File(tmp.root, "secret.jpg").writeText("x")
        File(inbox, "old.jpg").writeText("old")
        c.store("../../out.jpg", byteArrayOf(1))
        assertFalse(File(tmp.root, "out.jpg").exists())
        assertTrue(File(inbox, "out.jpg").exists())
        assertEquals(550, c.say("SIZE ../secret.jpg"))
        assertEquals(550, c.say("RETR old.jpg"))
        assertEquals(550, c.say("DELE old.jpg"))
        assertEquals(550, c.say("RNFR old.jpg"))
        assertEquals("old", File(inbox, "old.jpg").readText())
        assertEquals("553", c.say("STOR .hidden").toString())
    }

    @Test fun aCameraMaySendUnderAnotherNameAndRename() = Camera().use { c ->
        c.store("TEMP.TMP", byteArrayOf(5))
        assertEquals(350, c.say("RNFR TEMP.TMP")); assertEquals(250, c.say("RNTO DSC9.JPG"))
        assertEquals(listOf("DSC9.JPG"), names())
        assertEquals(250, c.say("DELE DSC9.JPG"))
    }

    @Test fun withoutThePasswordNothing() {
        Camera(signIn = false).use { c ->
            assertEquals(530, c.say("STOR A.JPG")); assertEquals(530, c.say("LIST"))
            for (n in 1..3) { c.say("USER camera"); assertEquals(530, c.say("PASS guess$n")) }
            assertEquals("and then the door shuts", -1, try { c.say("NOOP") } catch (e: java.io.IOException) { -1 })
        }
        assertEquals(emptyList<String>(), names())
    }

    @Test fun onlyFromThisNetwork() {
        fun near(a: String) = FtpServer.isNear(InetAddress.getByName(a))
        assertTrue(near("192.168.1.9") && near("10.0.0.2") && near("172.16.3.4") && near("fd00::1"))
        assertFalse(near("8.8.8.8") || near("172.32.0.1") || near("2001:4860::1"))
    }

    /** Two shoots in one evening: each in a folder of its own, with the camera connected all the while. */
    @Test fun everyLoadGoesIntoItsOwnFolder() {
        ftp.root = File(inbox, "one")
        Camera().use { c ->
            assertEquals("a load that is still empty is a folder to the camera", 250, c.say("CWD /"))
            assertFalse("and no folder on the phone before its first photo", File(inbox, "one").exists())
            assertEquals(226, c.store("P1.JPG", RealServer.photo(1)))
            ftp.root = File(inbox, "two")
            assertEquals(226, c.store("P1.JPG", RealServer.photo(2)))
        }
        assertArrayEquals(RealServer.photo(1), File(inbox, "one/P1.JPG").readBytes())
        assertArrayEquals(RealServer.photo(2), File(inbox, "two/P1.JPG").readBytes())
    }

    /** A camera told to send its card again does not fill the next load with the last one. */
    @Test fun whatAnEarlierLoadHoldsIsNotKeptTwice() {
        val first = RealServer.photo(1)
        val old = File(inbox, "one/P1.JPG").apply { parentFile!!.mkdirs(); writeBytes(first + ByteArray(40)) }   // geotagged since
        known["P1.JPG" to Backup.fingerprint(first.inputStream())] = old
        ftp.root = File(inbox, "two")
        Camera().use { c ->
            assertEquals(226, c.store("P1.JPG", first))
            assertEquals("the size the camera sent, or it sends it again", 213, c.say("SIZE P1.JPG"))
            assertEquals("213 ${first.size}", c.last)
        }
        assertEquals(listOf(old), twice.toList())
        assertEquals(1, inbox.walkTopDown().count { it.isFile })
        old.delete()
        Camera().use { c -> assertEquals("gone from the phone, so it is taken in", 226, c.store("P1.JPG", first)) }
        assertTrue(File(inbox, "two/P1.JPG").isFile)
    }

    @Test fun aLoadIsNamedByItsTimeAndWhatItWas() {
        val at = java.time.LocalDateTime.of(2026, 12, 23, 14, 5)
        fun name(e: Every, n: String = "") = Loads.folder(inbox, e, n, at).path.removePrefix(inbox.path)
        assertEquals("/2026-12-23 14.05", name(Every.TIME))
        assertEquals("/2026-12-23 14.05 Sara and Ali", name(Every.TIME, " Sara/and: Ali. "))
        assertEquals("/2026-12-23", name(Every.DAY))
        assertEquals("", name(Every.NONE, "unused"))
        fun f(p: String, m: Long) = LocalFile(File(inbox, p), p, 1, m, m)
        val got = Loads.list(inbox, listOf(f("a.jpg", 1), f("2026-12-22 10.00/b.jpg", 2), f("2026-12-22 10.00/100/c.jpg", 3),
                                           f("2026-12-23 14.05/d.jpg", 4), f("2026-12-23 14.05/d.xmp", 4)), setOf(File(inbox, "a.jpg").path))
        assertEquals(listOf("2026-12-23 14.05" to 1, "2026-12-22 10.00" to 2, "Not in a folder" to 1), got.map { it.name to it.shots })
        assertEquals(listOf(0, 0, 1), got.map { it.waiting })
    }
}
