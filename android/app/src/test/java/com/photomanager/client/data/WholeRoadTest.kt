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

    private fun scan() = Backup.scan(listOf(inbox), listOf(inbox), System.currentTimeMillis() + 60_000)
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
        // Each box of tools comes in the server's own colour, and it is one the app can paint.
        Tools.families(o).forEach { assertTrue("${it.label} came in \"${it.tone}\"",
            it.tone in listOf("blue", "teal", "orange", "purple", "grey", "paper")) }
        val tools = (Tools.families(o) + Tools.settings(o)).flatMap { it.tools }
        assertEquals("each once", tools.size, tools.map { it.name }.toSet().size)
        val all = o.list("tasks").filterNot { it.bool("inline") }.map { it.str("name") }.toSet()
        assertEquals(all, tools.map { it.name }.toSet())
        // The library's settings come in its own sections, and none is left lying among the tools.
        assertEquals(o.list("settings_sections").map { it.str("label") }, Tools.settings(o).map { it.label })
        assertTrue(Tools.families(o).flatMap { it.tools }.none { it.name in o.words("settings_tasks") })
        assertEquals("a server without sections still lists them all", Tools.settings(o).sumOf { it.tools.size },
                     Tools.settings(kotlinx.serialization.json.JsonObject(o - "settings_sections")).single().tools.size)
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

    /** The tools put a photo's date back after writing into it, and a new rating is often as long as the old one. */
    @Test fun anEditThatKeepsTheSizeAndTheDateIsStillSent() {
        val f = File(inbox, "DSC1.JPG").apply { writeBytes(RealServer.photo()); setLastModified(1_700_000_000_000) }
        send()
        assertTrue(Backup.due(scan(), ledger, "nas").isEmpty())
        Thread.sleep(20)
        val b = f.readBytes(); b[b.size - 5] = (b[b.size - 5] + 1).toByte()
        f.writeBytes(b); f.setLastModified(1_700_000_000_000)
        assertEquals(listOf("DSC1.JPG"), Backup.due(scan(), ledger, "nas").map { it.rel })
        assertFalse("and it is not taken for a sent one when room is made",
                    ledger.sentWhole("nas", scan().first()))
        assertEquals(1, send().sent)
        assertArrayEquals(b, File(into, "DSC1.JPG").readBytes())
        assertTrue(ledger.sentWhole("nas", scan().first()))
    }

    /** Sorting the phone's own photos by date must not send every one of them again. */
    @Test fun aPhotoMovedOnThePhoneIsNotSentTwice() {
        val f = File(inbox, "DSC1.JPG").apply { writeBytes(RealServer.photo()) }
        send()
        File(inbox, "2024/05").mkdirs()
        assertTrue(f.renameTo(File(inbox, "2024/05/DSC1.JPG")))
        val r = send()
        assertEquals(0 to 1, r.sent to r.already)
        assertEquals(listOf("DSC1.JPG"), held())
        assertTrue(Backup.due(scan(), ledger, "nas").isEmpty())
    }

    /** Two copies of one photo on the phone are two files there: an edit to one leaves the other's copy alone. */
    @Test fun twoCopiesOnThePhoneKeepACopyEach() {
        File(inbox, "a.JPG").writeBytes(RealServer.photo()); File(inbox, "b.JPG").writeBytes(RealServer.photo())
        send()
        assertEquals(listOf("a.JPG", "b.JPG"), held())
    }

    @Test fun aNameThatWasTakenIsNotTakenAgainByAPhoneThatForgot() {
        File(into).mkdirs()
        File(into, "DSC1.JPG").writeBytes(RealServer.photo(2))
        File(inbox, "DSC1.JPG").writeBytes(RealServer.photo())
        send()
        assertEquals(2, held().size)
        ledger = Ledger(File(tmp.root, "another.jsonl"))
        send()
        assertEquals(2, held().size)
    }

    @Test fun aCardIsBackedUpBesideThePhoneAndNotOverIt() {
        val main = tmp.newFolder("main"); val card = tmp.newFolder("card")
        for (r in listOf(main, card)) File(r, "DCIM/Camera/IMG_1.jpg").apply { parentFile!!.mkdirs(); writeText(r.name) }
        val got = Backup.scan(listOf(File(main, "DCIM"), File(card, "DCIM")), listOf(main, card),
                              System.currentTimeMillis() + 60_000)
        assertEquals(setOf("DCIM/Camera/IMG_1.jpg", "SD card/DCIM/Camera/IMG_1.jpg"), got.map { it.rel }.toSet())
    }

    /** What the phone offers to send and what the server takes are two lists that have to stay one. */
    @Test fun theServerTakesEveryKindThePhoneSends() {
        val src = generateSequence(File(".").absoluteFile) { it.parentFile }.map { File(it, "core/photo.py") }
            .first { it.isFile }.readText()
        val exts = listOf("JPEG_EXTS", "OTHER_IMAGE_EXTS", "RAW_EXTS", "SIDECAR_EXTS", "VIDEO_EXTS", "VIDEO_COMPANION_EXTS")
            .flatMap { n -> Regex("\"\\.(\\w+)\"").findAll(Regex("(?m)^$n = \\{([^}]*)").find(src)!!.groupValues[1])
                .map { it.groupValues[1] } }.toSet()
        assertEquals(exts, exts.filter { Backup.wanted("x.$it") }.toSet())
        assertEquals(exts, Backup.KINDS)
    }

    @Test fun aLongLookAtWhatIsThereIsAskedInPieces() {
        val f = File("x")
        val big = List(5) { LocalFile(f, "v$it.mp4", 900_000_000, 0) } + List(450) { LocalFile(f, "p$it.jpg", 1000, 0) }
        val parts = Backup.pieces(big)
        assertEquals(455, parts.sumOf { it.size })
        assertTrue(parts.all { p -> p.size <= 200 && (p.size == 1 || p.sumOf { it.size } <= 1_000_000_000) })
    }

    private fun put(name: String, bytes: ByteArray, at: Long) =
        File(inbox, name).apply { parentFile!!.mkdirs(); writeBytes(bytes); setLastModified(at) }

    /** The name was taken at home, so the photo gets a number, and its RAW and sidecar the same one. */
    @Test fun aShotKeepsOneNameWhenItsNameWasTaken() {
        File(into).mkdirs()
        File(into, "DSC1.JPG").writeBytes(RealServer.photo(2))
        // Written in the wrong order, as a camera does with its RAW first.
        put("DSC1.RW2", "a raw file".toByteArray(), 1_700_000_000_000)
        put("DSC1.xmp", "<x:xmpmeta xmlns:x='adobe:ns:meta/'/>".toByteArray(), 1_700_000_001_000)
        put("DSC1.JPG", RealServer.photo(), 1_700_000_002_000)
        assertEquals(3, send().sent)
        assertEquals(listOf("DSC1.JPG", "DSC1_1.JPG", "DSC1_1.RW2", "DSC1_1.xmp"), held())
    }

    @Test fun aRawThatArrivesLaterFindsItsPhoto() {
        File(into).mkdirs()
        File(into, "DSC1.JPG").writeBytes(RealServer.photo(2))
        put("DSC1.JPG", RealServer.photo(), 1_700_000_002_000)
        send()
        put("DSC1.RW2", "a raw file".toByteArray(), 1_700_000_000_000)
        send()
        assertEquals(listOf("DSC1.JPG", "DSC1_1.JPG", "DSC1_1.RW2"), held())
    }

    /** Room was made on the phone, and the camera has started its numbers again. */
    @Test fun aClearedNameIsFreeForAnotherPhoto() {
        val f = put("DSC1.JPG", RealServer.photo(), 1_700_000_000_000)
        send()
        assertTrue(ledger.sentWhole("nas", scan().first()) && f.delete())
        ledger.forget("nas", f.path)
        ledger = Ledger(File(tmp.root, "sent.jsonl"))
        assertEquals("and it is remembered as cleared", null, ledger.of("nas", f.path))
        put("DSC1.JPG", RealServer.photo(2), 1_700_000_005_000)
        assertEquals(1, send().sent)
        assertEquals(listOf("DSC1.JPG", "DSC1_1.JPG"), held())
        // The first one, copied from the card once more, is there already.
        put("again/DSC9.JPG", RealServer.photo(), 1_700_000_009_000)
        val r = send()
        assertEquals(0 to 1, r.sent to r.already)
    }

    @Test fun aPhoneThatForgotFindsACopyUnderItsNumber() {
        File(into).mkdirs()
        File(into, "DSC1.JPG").writeBytes(RealServer.photo(2))
        put("DSC1.JPG", RealServer.photo(), 1_700_000_000_000)
        send()
        ledger = Ledger(File(tmp.root, "another.jsonl"))
        val r = send()
        assertEquals(0 to 1, r.sent to r.already)
        assertEquals("DSC1_1.JPG", ledger.of("nas", File(inbox, "DSC1.JPG").path)?.rel)
    }

    @Test fun whatBelongsToOneShot() {
        for (n in listOf("a.JPG", "a.RW2", "a.xmp", "a.JPG.xmp", "a.MP4")) assertEquals("/d.x/a", Backup.shot("/d.x/$n"))
        assertEquals("/d.x/a.b", Backup.shot("/d.x/a.b.JPG"))
        assertEquals("/d.x/.hidden", Backup.shot("/d.x/.hidden"))
    }

    private fun check() = runBlocking { Backup.check(nas.api, into, "nas", scan(), ledger)!! }

    /** The server's copy was the reason to let the phone's go, and it is not there any more. */
    @Test fun aCopyLostOnTheServerIsNoticedAndSentAgain() {
        put("DSC1.JPG", RealServer.photo(), 1_700_000_000_000)
        send()
        assertEquals(1, check().here.size)
        assertTrue(File(into, "DSC1.JPG").delete())
        assertTrue("the phone still believes it", Backup.due(scan(), ledger, "nas").isEmpty())
        val got = check()
        assertEquals(0 to 1, got.here.size to got.missing.size)
        assertTrue(Backup.removable(scan(), got.here).isEmpty())
        ledger.lose("nas", got.missing.first().file.path)
        ledger = Ledger(File(tmp.root, "sent.jsonl"))
        assertEquals(1, send().sent)
        assertEquals(listOf("DSC1.JPG"), held())
        assertEquals(1, check().here.size)
    }

    /** A rating given at home changes the file there and not the picture in it. */
    @Test fun aCopyRatedAtHomeStillCounts() = runBlocking {
        put("DSC1.JPG", RealServer.photo(), 1_700_000_000_000)
        send()
        nas.api.stars(File(into, "DSC1.JPG").path, 3)
        assertFalse(RealServer.photo().contentEquals(File(into, "DSC1.JPG").readBytes()))
        assertEquals(1, check().here.size)
    }

    @Test fun aShotLeavesThePhoneWholeOrNotAtAll() {
        put("DSC1.JPG", RealServer.photo(), 1_700_000_000_000)
        put("DSC1.RW2", "a raw file".toByteArray(), 1_700_000_000_000)
        put("DSC2.JPG", RealServer.photo(2), 1_700_000_000_000)
        send()
        File(into, "DSC1.RW2").delete()
        assertEquals(listOf("DSC2.JPG"), Backup.removable(scan(), check().here).map { it.file.name })
    }

    /** Cleared from the phone, lost at home, and copied from the card once more. */
    @Test fun aRecordOfAClearedPhotoIsNotTheServersWord() {
        val f = put("DSC1.JPG", RealServer.photo(), 1_700_000_000_000)
        send(); f.delete(); ledger.forget("nas", f.path)
        File(into, "DSC1.JPG").delete()
        put("again/DSC1.JPG", RealServer.photo(), 1_700_000_009_000)
        val r = send()
        assertEquals(1 to 0, r.sent to r.already)
        assertEquals(listOf("again/DSC1.JPG"), held())
    }

    @Test fun editsLeftOutAreSaid() {
        fun side(v: String) = ("<x:xmpmeta xmlns:x='adobe:ns:meta/'><rdf:RDF xmlns:rdf='http://www.w3.org/1999/02/22-rdf-syntax-ns#'>" +
            "<rdf:Description xmlns:crs='http://ns.adobe.com/camera-raw-settings/1.0/' crs:Exposure2012='$v'/></rdf:RDF></x:xmpmeta>").toByteArray()
        File(into).mkdirs(); File(into, "DSC1.xmp").writeBytes(side("-1.00"))
        put("DSC1.xmp", side("+1.25"), 1_700_000_000_000)
        val r = send()
        assertEquals(listOf("DSC1.xmp"), r.failed.map { it.first })
        assertEquals("so it stays on the phone", 1, check().missing.size)
    }

    @Test fun oneLongVideoDoesNotHoldUpThePhotos() {
        fun f(n: String, size: Long) = LocalFile(File("/d/$n"), n, size, 0)
        val got = Backup.order(listOf(f("b.MP4", 9_000_000_000), f("a.MP4", 2_000_000_000), f("c.JPG", 5), f("d.RW2", 5), f("d.JPG", 5)))
        assertEquals(listOf("c.JPG", "d.JPG", "d.RW2", "a.MP4", "b.MP4"), got.map { it.rel })
    }

    @Test fun whatIsNotSentIsCounted() {
        for (n in listOf("a.gif", "b.GIF", "c.avif", "_Culled/d.gif", "e.JPG", "notes.txt"))
            put(n, "x".toByteArray(), 1_700_000_000_000)
        assertEquals(mapOf("gif" to 2, "avif" to 1), Backup.passedOver(listOf(inbox)))
        val away = File(inbox, "no card")
        assertEquals(listOf(away), Backup.missing(listOf(inbox, away)))
    }

    private fun nasFile(rel: String, bytes: ByteArray) =
        File(nas.top, rel).apply { parentFile!!.mkdirs(); writeBytes(bytes) }

    /** Copied by a computer, renamed and sorted: found by what it is, and not sent. */
    @Test fun aPhotoTheServerHasSomewhereElseIsNotSent() = runBlocking {
        nasFile("DCIM/2022/06/2022-06-01_DSC1_a.JPG", RealServer.photo())
        nasFile("DCIM/_Culled/DSC2.JPG", RealServer.photo(2))
        File(inbox, "100/DSC1.JPG").apply { parentFile!!.mkdirs(); writeBytes(RealServer.photo()) }
        File(inbox, "DSC2.JPG").writeBytes(RealServer.photo(2))
        File(inbox, "DSC3.JPG").writeBytes(RealServer.later())
        val r = send()
        assertEquals("only the one it lacks", 1 to 2, r.sent to r.already)
        assertEquals(listOf("DSC3.JPG"), held())
        assertTrue(Backup.due(scan(), ledger, "nas").isEmpty())
        val got = Backup.check(nas.api, into, "nas", scan(), ledger)!!
        assertEquals("and Check the server's copies agrees", 0, got.missing.size)
        // The RAW of that shot, arriving later, goes under the name the shot has there.
        File(inbox, "100/DSC1.RW2").writeText("raw")
        assertEquals(1, send().sent)
        assertEquals(listOf("100/2022-06-01_DSC1_a.RW2", "DSC3.JPG"), held())
    }

    /** Same name, same size, another picture: in doubt it is sent. */
    @Test fun aLookalikeOnTheServerDoesNotStopAPhoto() {
        val other = RealServer.photo().also { it[it.size - 5] = (it[it.size - 5] + 1).toByte() }
        nasFile("DCIM/2022/DSC1.JPG", other)
        File(inbox, "DSC1.JPG").writeBytes(RealServer.photo())
        assertEquals(1, send().sent)
        assertArrayEquals(RealServer.photo(), File(into, "DSC1.JPG").readBytes())
    }

    /** Its stars are in a sidecar, which would belong to nothing in a folder without the photo. */
    @Test fun aShotWithASidecarStaysWhole() {
        nasFile("DCIM/2022/DSC1.JPG", RealServer.photo())
        File(inbox, "DSC1.JPG").writeBytes(RealServer.photo())
        File(inbox, "DSC1.xmp").writeText("<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"/>")
        assertEquals(2, send().sent)
        assertEquals(listOf("DSC1.JPG", "DSC1.xmp"), held())
    }

    /** Cut off anywhere, the next run sends the others and nothing twice. */
    @Test fun aSendingThatWasStoppedGoesOnWhereItWas() = runBlocking {
        val all = listOf(RealServer.photo(), RealServer.photo(2), RealServer.later())
        all.forEachIndexed { n, b -> File(inbox, "DSC$n.JPG").writeBytes(b) }
        nas.link.again()
        var looks = 0
        val first = Backup.send(nas.api, into, "nas", scan(), ledger, stopped = { ++looks > 3 })
        assertEquals("Stopped.", first.stopped); assertTrue(first.sent in 1..2)
        ledger = Ledger(File(tmp.root, "sent.jsonl"))
        val second = send()
        assertEquals(3, first.sent + second.sent); assertEquals(0, second.already)
        assertEquals(3, held().size)
    }

    @Test fun aServerThatGoesAwayInTheMiddleIsSaidToHaveBeenCutOff() = runBlocking {
        File(inbox, "DSC1.JPG").writeBytes(RealServer.photo()); File(inbox, "DSC2.JPG").writeBytes(RealServer.photo(2))
        nas.link.again()
        val r = Backup.send(nas.api, into, "nas", scan(), ledger) { if (it.done == 1) nas.close() }
        assertTrue(r.cut && r.offline); assertEquals(1, r.sent)
    }

    /** Cut off at twenty of forty megabytes, the rest is all that goes, and only as long as it fits. */
    @Test fun aLongVideoGoesOnWhereItStopped() = runBlocking {
        val bytes = ByteArray(40 shl 20) { (it * 31 + it / 977).toByte() }
        val f = File(inbox, "CLIP.MP4").apply { writeBytes(bytes) }
        val sha = Backup.fingerprint(f)
        fun torn() = object : java.io.FilterInputStream(f.inputStream()) {
            var left = 20 shl 20
            override fun read(b: ByteArray, at: Int, n: Int): Int {
                if (left <= 0) throw java.io.IOException("out of range")
                return super.read(b, at, minOf(n, left)).also { left -= it }
            }
        }
        nas.link.again()
        suspend fun held() = nas.api.uploadHeld(into, "CLIP.MP4", f.length(), sha)!!
        suspend fun cut() = try {
            Backup.deliver(nas.api, into, "CLIP.MP4", f.lastModified(), f.length(), sha, "", ::torn) { false }
            error("it was cut off")
        } catch (e: ApiError) { assertEquals(0, e.code) }
        cut()
        val had = held()
        assertTrue("$had", had in (15L shl 20)..(20L shl 20))
        assertTrue("nothing to see of it yet", File(into).walkTopDown().none { it.isFile && !it.name.startsWith(".") })
        var read = 0L
        val counted = { object : java.io.FilterInputStream(f.inputStream()) {
            override fun read(b: ByteArray, at: Int, n: Int) = super.read(b, at, n).also { if (it > 0) read += it } } }
        Backup.deliver(nas.api, into, "CLIP.MP4", f.lastModified(), f.length(), sha, "", counted) { false }
        assertEquals("only the rest was sent", f.length() - had, read)
        assertArrayEquals(bytes, File(into, "CLIP.MP4").readBytes())
        assertEquals(listOf("CLIP.MP4"), this@WholeRoadTest.held())

        // A first part damaged on the server's disk does not end up in a photo library.
        File(into, "CLIP.MP4").delete(); cut()
        File(into).listFiles()!!.single { it.name.endsWith(".held.part") }.let { p ->
            java.io.RandomAccessFile(p, "rw").use { it.seek(5); it.write(0); it.write(1) } }
        assertEquals(1, send().sent)
        assertArrayEquals(bytes, File(into, "CLIP.MP4").readBytes())
    }
}
