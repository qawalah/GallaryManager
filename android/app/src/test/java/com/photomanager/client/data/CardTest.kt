package com.photomanager.client.data

import com.photomanager.client.phone.Cards
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.io.InputStream

/** A camera's card against the real server, after everything that happens between two shoots. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CardTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var nas: RealServer
    private lateinit var card: File
    private lateinit var ledger: Ledger
    private val into get() = File(nas.top, "DCIM/Camera inbox")
    private val place = "nas|inbox"

    @Before fun up() {
        nas = RealServer(tmp.newFolder("nas")); card = tmp.newFolder("card")
        ledger = Ledger(File(tmp.root, "sent.jsonl"))
        runBlocking { nas.link.again() }
    }
    @After fun down() = nas.close()

    private var clock = 1_700_000_000_000
    private fun put(rel: String, n: Int, at: Long = clock.also { clock += 60_000 }) = File(card, rel).apply {
        parentFile!!.mkdirs(); writeBytes(RealServer.photo(n)); setLastModified(at) }
    private fun files(): List<CardFile> = card.walkTopDown().filter { it.isFile }.map { Cards.OnDisk(card, it) }.toList()
    private fun look(files: List<CardFile> = files(), ask: Boolean = true) = runBlocking {
        Card.look(nas.api, into.path, place, files, ledger, ask) }
    private fun send(look: Look = look()) = runBlocking { Card.send(nas.api, into.path, place, look, ledger) }
    private fun forgets() { ledger = Ledger(File(tmp.root, "other${clock++}.jsonl")) }
    private fun held() = into.walkTopDown().filter { it.isFile }.map { it.relativeTo(into).path }.sorted().toList()

    @Test fun aCardIsSentOnceAndThenKnown() {
        val a = put("DCIM/100MSDCF/DSC_0001.JPG", 1); put("DCIM/100MSDCF/DSC_0002.JPG", 2)
        assertEquals(2, look().new.size)
        val r = send()
        assertEquals(2, r.sent); assertTrue(r.failed.toString(), r.failed.isEmpty() && r.stopped.isEmpty())
        assertEquals(listOf("100MSDCF/DSC_0001.JPG", "100MSDCF/DSC_0002.JPG"), held())
        assertArrayEquals(a.readBytes(), File(into, "100MSDCF/DSC_0001.JPG").readBytes())
        assertEquals(0, look().new.size)
        // The next shoot on the same card: only that.
        put("DCIM/100MSDCF/DSC_0003.JPG", 3)
        assertEquals(listOf("DSC_0003.JPG"), look().new.map { it.name })
    }

    @Test fun aFormattedCardStartsItsNumbersAgain() {
        put("DCIM/100MSDCF/DSC_0001.JPG", 1); send()
        put("DCIM/100MSDCF/DSC_0001.JPG", 2).run { val at = lastModified(); writeBytes(RealServer.later()); setLastModified(at) }
        assertEquals(1, look().new.size)
        send()
        assertEquals("both are kept", 2, held().size)
        assertEquals(0, look().new.size)
    }

    @Test fun whatWasDeletedOnTheServerSinceDoesNotComeBack() {
        put("DCIM/100MSDCF/DSC_0001.JPG", 1); send()
        assertEquals(0, look().gone.size)
        into.deleteRecursively()
        val seen = look()
        assertEquals("not by itself", 0, seen.new.size)
        assertEquals("and never called backed up", listOf("DSC_0001.JPG"), seen.gone.map { it.name })
        // Unless somebody says so.
        assertEquals(1, send(seen.again()).sent)
        assertEquals(listOf("100MSDCF/DSC_0001.JPG"), held())
        assertEquals(0, look().run { new.size + gone.size })
    }

    @Test fun whatTheServerWasFoundToHaveLostIsNewOnACard() {
        put("DCIM/100MSDCF/DSC_0001.JPG", 1); send()
        ledger.lose(place, "card/100MSDCF/DSC_0001.JPG")
        assertEquals(1, look(ask = false).new.size)
        ledger = Ledger(File(tmp.root, "sent.jsonl"))
        assertEquals("also after the app is opened again", 1, look(ask = false).new.size)
    }

    @Test fun photosFromAComputerAreKnownAfterSortingAndRating() = runBlocking {
        put("DCIM/100MSDCF/DSC_0001.JPG", 1); put("DCIM/100MSDCF/DSC_0002.JPG", 2); put("DCIM/100MSDCF/DSC_0003.JPG", 3)
        val sorted = File(nas.top, "DCIM/2026/12/2026-12-20_DSC_0001.JPG").apply { parentFile!!.mkdirs(); writeBytes(RealServer.photo(1)) }
        File(nas.top, "DCIM/2026/_Culled/Riyadh.jpg").apply { parentFile!!.mkdirs(); writeBytes(RealServer.photo(2)) }
        nas.api.stars(sorted.path, 5)
        assertTrue("the rating is in the file", !sorted.readBytes().contentEquals(RealServer.photo(1)))
        assertEquals(listOf("DSC_0003.JPG"), look().new.map { it.name })
        // Found once, written down: an old server need not be asked again.
        assertEquals(1, look(ask = false).new.size)
    }

    @Test fun whatCameOverWifiAndWasChangedOnThePhoneIsKnown() = runBlocking {
        val f = put("DCIM/100MSDCF/DSC_0001.JPG", 1); put("DCIM/100MSDCF/DSC_0002.JPG", 2)
        val inbox = tmp.newFolder("inbox")
        val here = File(inbox, "DSC_0001.JPG").apply { writeBytes(f.readBytes()) }
        ledger.arrived(here, Backup.fingerprint(here), here.length())
        assertEquals("received is not backed up", 2, look(ask = false).new.size)
        here.writeBytes(RealServer.photo(3))                 // geotagged, say
        fun all() = Backup.scan(listOf(inbox), listOf(inbox), System.currentTimeMillis() + 60_000)
        assertEquals(1, Backup.send(nas.api, into.path, place, all(), ledger).sent)
        here.delete(); ledger.forget(place, here.path)
        ledger = Ledger(File(tmp.root, "sent.jsonl"))        // and after a restart
        assertEquals(listOf("DSC_0002.JPG"), look(ask = false).new.map { it.name })
    }

    @Test fun aNameUsedAgainOverWifiIsNotTheOldPhoto() = runBlocking {
        val inbox = tmp.newFolder("inbox"); val here = File(inbox, "DSC_0001.JPG")
        fun arrive(n: Int) { here.writeBytes(RealServer.photo(n)); ledger.arrived(here, Backup.fingerprint(here), here.length()) }
        arrive(1)
        Backup.send(nas.api, into.path, place, Backup.scan(listOf(inbox), listOf(inbox), System.currentTimeMillis() + 60_000), ledger)
        here.delete(); ledger.forget(place, here.path)
        arrive(2)
        put("DCIM/100MSDCF/DSC_0001.JPG", 2)
        assertEquals("the second one was never sent", 1, look(ask = false).new.size)
    }

    @Test fun aRawIsNumberedWithItsPhotoEvenAPassLater() {
        File(into, "100MSDCF/DSC_0001.JPG").apply { parentFile!!.mkdirs(); writeBytes(RealServer.photo(3)) }
        put("DCIM/100MSDCF/DSC_0001.JPG", 1)
        send()
        put("DCIM/100MSDCF/DSC_0001.ARW", 1)
        send()
        assertEquals(listOf("100MSDCF/DSC_0001.JPG", "100MSDCF/DSC_0001_1.ARW", "100MSDCF/DSC_0001_1.JPG"), held())
    }

    @Test fun aCardPulledOutGoesOnWhereItStopped() {
        put("DCIM/100MSDCF/DSC_0001.JPG", 1); put("DCIM/100MSDCF/DSC_0002.JPG", 2)
        var gone = false
        val real = files().sortedBy { it.name }
        val second = object : CardFile(real[1].rel, real[1].size, real[1].modified) {
            override fun open(): InputStream { gone = true; throw IOException("gone") }
            override fun there() = !gone
        }
        val r = send(Look(real, listOf(real[0], second)))
        assertEquals(1, r.sent); assertEquals(Card.PULLED, r.stopped)
        assertEquals(listOf("DSC_0002.JPG"), look().new.map { it.name })
    }

    @Test fun halfReadOnTheWayIsNotKept() {
        put("DCIM/100MSDCF/DSC_0001.JPG", 1)
        val real = files().single(); var times = 0
        val torn = object : CardFile(real.rel, real.size, real.modified) {
            override fun open(): InputStream = if (times++ == 0) real.open() else real.open().readBytes().copyOf(100).inputStream()
            override fun there() = times < 2
        }
        val r = send(Look(listOf(torn), listOf(torn)))
        assertEquals(0, r.sent); assertEquals(Card.PULLED, r.stopped)
        assertTrue(held().isEmpty())
        assertEquals(1, look().new.size)
    }

    @Test fun theQuickPrintIsOneHoweverTheFileIsRead() {
        for (size in listOf(10, 1 shl 20, (1 shl 20) + 5, 5 * (1 shl 20) + 3)) {
            val f = File(card, "C.MP4").apply { writeBytes(ByteArray(size) { (it * 31 + it / 977).toByte() }) }
            val whole = Cards.OnDisk(card, f)
            val stream = object : CardFile("C.MP4", f.length(), 0) {
                override fun open() = f.inputStream(); override fun there() = true }
            assertEquals(whole.quick(), stream.quick())
            File(into, "clip.mp4").apply { parentFile!!.mkdirs(); writeBytes(f.readBytes()) }
            val seen = runBlocking { nas.api.uploadKnown(into.path, listOf(Asked("X.MP4", f.length())), fresh = true) }
            assertEquals("and the server makes the same", setOf(whole.quick()), seen.single().prints.keys)
        }
    }

    @Test fun sortedOnTheServerAMomentAgo() {
        put("DCIM/100MSDCF/DSC_0001.JPG", 1); send(); forgets()
        assertEquals(0, look().new.size)
        forgets()
        val to = File(nas.top, "DCIM/2026/Trip 7.jpg").apply { parentFile!!.mkdirs() }
        assertTrue(File(into, "100MSDCF/DSC_0001.JPG").renameTo(to))
        assertEquals(0, look().new.size)
    }

    @Test fun whatIsNotAPhotoStaysOnTheCard() {
        assertTrue(!Card.enters("THMBNL") && !Card.enters("MISC") && !Card.enters(".Trashes") && Card.enters("100MSDCF"))
        assertEquals("PRIVATE/M4ROOT/CLIP/C0001.MP4", Card.place("PRIVATE/M4ROOT/CLIP/C0001.MP4"))
    }
}
