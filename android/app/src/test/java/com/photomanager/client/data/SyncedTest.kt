package com.photomanager.client.data

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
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

/** Two real servers: one is the NAS, the other the library on the phone. */
class SyncedTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var nas: RealServer
    private lateinit var phone: RealServer
    private lateinit var previews: File
    private val here get() = File(phone.top, "Pictures/Previews")
    private val binned = ArrayList<File>()
    private lateinit var book: SyncBook

    @Before fun up() = runBlocking {
        nas = RealServer(tmp.newFolder("nas")); phone = RealServer(tmp.newFolder("phone"))
        nas.link.again(); phone.link.again()
        previews = File(nas.top, "Previews").apply { mkdirs() }
        val said = nas.api.save("setup", mapOf("library" to File(nas.top, "DCIM").path, "previews" to previews.path))
        assertEquals(said.toString(), previews.path, Synced.folders(Synced.ask(nas.api, "hello", "id" to JsonPrimitive("t"), "name" to JsonPrimitive("Tablet"))).first { it.key == "previews" }.path)
        book = SyncBook(File(tmp.root, "synced.json"))
    }
    @After fun down() { nas.close(); phone.close() }

    private fun put(rel: String, n: Int = 1) = File(previews, rel).apply { parentFile!!.mkdirs(); writeBytes(RealServer.photo(n)) }
    private fun sync(room: Long = 1L shl 40, marks: Boolean = true) = runBlocking {
        Synced(nas.api, phone.api, book, { binned += File(it.path); it.delete() }, { room }).down("previews", here, "t", marks) }
    private fun stars(s: RealServer, f: File) = runBlocking { Reading.marks(s.api.photo(f.path)) }

    @Test fun copiesWhatTheServerHasAndThenNothing() = runBlocking {
        val a = put("2022/a.jpg"); put("2022/b.jpg", 2)
        val r = sync()
        assertEquals(2 to 0, r.got to r.left)
        assertArrayEquals(a.readBytes(), File(here, "2022/a.jpg").readBytes())
        assertEquals(0, sync().got)
        // As the server sees it, in step until something changes.
        Synced.ask(nas.api, "want", "id" to JsonPrimitive("t"), "wants" to JsonObject(mapOf("previews" to JsonPrimitive(true))))
        Synced.ask(nas.api, "hello", "id" to JsonPrimitive("t"), "name" to JsonPrimitive("Tablet"), "has" to JsonObject(mapOf("previews" to Synced.has(r))))
        assertEquals("same", nas.api.get("/api/sync", emptyList()).list("devices").map(Synced::device).single().state["previews"])
    }

    @Test fun aRatingGoesEachWayWithoutTheFileTravelling() = runBlocking {
        val a = put("a.jpg"); val b = put("b.jpg", 2)
        sync()
        nas.api.stars(a.path, 4); phone.api.stars(File(here, "b.jpg").path, 2); phone.api.tag(File(here, "b.jpg").path, "Spain")
        val r = sync()
        assertEquals("files came again", 0, r.got)
        assertEquals(2, r.marked)
        assertEquals(4, stars(phone, File(here, "a.jpg")).stars)
        assertEquals(2, stars(nas, b).stars); assertEquals(listOf("Spain"), stars(nas, b).tags)
        assertEquals(0, sync().marked)
        // Taken off again is a change like any other, not a blank to fill in.
        phone.api.stars(File(here, "b.jpg").path, 0)
        sync()
        assertEquals(0, stars(nas, b).stars)
    }

    @Test fun ratedOnBothTheNewerWinsAndTagsAddUp() = runBlocking {
        val a = put("a.jpg"); val mine = File(here, "a.jpg")
        sync()
        nas.api.stars(a.path, 5); nas.api.tag(a.path, "Sea"); Thread.sleep(30)
        phone.api.stars(mine.path, 1); phone.api.tag(mine.path, "Boat")
        sync()
        for (m in listOf(stars(nas, a), stars(phone, mine))) { assertEquals(1, m.stars); assertEquals(setOf("Sea", "Boat"), m.tags.toSet()) }
    }

    @Test fun aNewPreviewOfTheSameNameKeepsTheRatingGivenHere() = runBlocking {
        val a = put("a.jpg"); val mine = File(here, "a.jpg")
        sync()
        phone.api.stars(mine.path, 3)
        a.writeBytes(RealServer.later()); a.setLastModified(System.currentTimeMillis() + 5000)
        assertEquals(1, sync().got)
        assertEquals(3, stars(nas, a).stars); assertEquals(3, stars(phone, mine).stars)
        assertArrayEquals(a.readBytes(), mine.readBytes())
        assertTrue("a copy of ours is not for the bin", binned.isEmpty())
    }

    @Test fun whatTheServerRemovedGoesAndWhatWasTouchedHereStays() = runBlocking {
        val a = put("x/a.jpg"); val b = put("b.jpg", 2); put("c.jpg", 3)
        sync()
        phone.api.stars(File(here, "b.jpg").path, 5)
        File(here, "mine.jpg").writeBytes(RealServer.photo())
        a.delete(); b.delete()
        assertEquals(1, sync().removed)
        assertFalse(File(here, "x").exists())
        assertEquals(setOf("b.jpg", "c.jpg", "mine.jpg"), here.list()!!.toSet())
    }

    @Test fun aServerWithoutTheFolderRemovesNothingHere() = runBlocking {
        put("a.jpg"); sync()
        previews.deleteRecursively()
        try { sync(); fail() } catch (e: ApiError) { assertEquals(409, e.code) }
        assertTrue(File(here, "a.jpg").isFile)
    }

    @Test fun aCopyDeletedHereComesBackAndAnotherFileInTheWayIsBinned() = runBlocking {
        val a = put("a.jpg"); put("b.jpg", 2)
        here.mkdirs(); File(here, "b.jpg").writeBytes(RealServer.later())
        assertEquals(2, sync().got)
        assertEquals(listOf("b.jpg"), binned.map { it.name })
        File(here, "a.jpg").delete()
        assertEquals(1, sync().got)
        assertArrayEquals(a.readBytes(), File(here, "a.jpg").readBytes())
    }

    @Test fun aLostBookCopiesNothingTwice() = runBlocking {
        val a = put("a.jpg"); sync(); nas.api.stars(a.path, 4); sync()
        book = SyncBook(File(tmp.root, "other.json"))
        put("b.jpg", 2)
        assertEquals(1, sync().got)
        assertEquals(4, stars(phone, File(here, "a.jpg")).stars)
        assertTrue(binned.isEmpty())
    }

    @Test fun aFullPhoneStopsAndSaysSo() {
        put("a.jpg")
        val r = sync(room = 10)
        assertEquals(1, r.left); assertEquals("", r.digest); assertTrue(r.why, "nearly full" in r.why)
        assertEquals(0, here.walkTopDown().count { it.isFile })
    }

    @Test fun theBookIsReadBack() {
        put("a.jpg"); sync()
        book = SyncBook(File(tmp.root, "synced.json"))
        assertEquals(0, sync().got)
        assertEquals(1, runBlocking { Synced.drop(book, "previews", here) })
        assertFalse(File(here, "a.jpg").exists())
    }

    @Test fun aPhonesOwnPhotoAndItsCopyInTheLibraryAreOneShot() = runBlocking {
        val mine = File(phone.top, "DCIM/Camera/IMG_1.jpg").apply { parentFile!!.mkdirs(); writeBytes(RealServer.photo()) }
        val theirs = File(nas.top, "DCIM/2022/2022-05/IMG_1.jpg").apply { parentFile!!.mkdirs(); writeBytes(RealServer.photo()) }
        for (s in listOf(nas, phone)) { s.api.post("/api/index", JsonObject(emptyMap())); read(s) }
        phone.api.stars(mine.path, 4); nas.api.tag(theirs.path, "Home")
        val sync = Synced(nas.api, phone.api, book)
        assertEquals(1, sync.shots())
        assertEquals(4, stars(nas, theirs).stars); assertEquals(listOf("Home"), stars(phone, mine).tags)
        nas.api.stars(theirs.path, 0)
        assertEquals(1, sync.shots()); assertEquals(0, stars(phone, mine).stars)
        assertEquals(0, sync.shots())
    }

    /** Until the index has the photo. */
    private suspend fun read(s: RealServer) {
        repeat(100) {
            if ((Synced.ask(s.api, "shots")["shots"] as JsonArray).isNotEmpty()) return
            kotlinx.coroutines.delay(200)
        }
        fail("the index did not find the photo")
    }

    @Test fun whoChangedWins() {
        val was = Marked(3, "Red", listOf("a", "b"))
        assertTrue(Marked.agree(was, was, was.copy(stars = 0)).same(was.copy(stars = 0)))
        val got = Marked.agree(was, Marked(5, "Red", listOf("A", "c"), at = 9), Marked(1, "Blue", listOf("a", "b"), at = 4))
        assertEquals(Marked(5, "Blue", listOf("a", "c")), got)
    }
}
