package com.photomanager.client.data

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** What the native editors ask, asked of the real server: the tools that were the web page inside the app. */
class EditorsTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var real: RealServer
    private val api get() = real.api
    private lateinit var shoot: File

    @Before fun open() {
        real = RealServer(tmp.newFolder())
        runBlocking { real.link.again() }
        shoot = File(real.top, "DCIM/Trips").apply { mkdirs() }
        for ((n, name) in listOf("old_town", "beach day").withIndex())
            File(shoot, name).apply { mkdirs() }.let { File(it, "P$n.jpg").writeBytes(RealServer.photo(n + 1)) }
    }
    @After fun shut() = real.close()

    /** An editor added to the server and unknown here still opens, as the full page. This says which those are. */
    @Test fun everyEditorTheServerHasIsKnownHere() = runBlocking {
        val o = api.tasks()
        val shown = (Tools.families(o) + Tools.settings(o)).flatMap { it.tools }
            .map { it.editor }.filter { it.isNotBlank() }.toSet()
        assertEquals(emptySet<String>(), shown - Editors.here - setOf("files", "wording"))
    }

    @Test fun bandsAreNamedOrderedSavedAndPutBack() = runBlocking {
        val sets = Editors.bands(api)
        val iso = sets.first { it.set == "iso" }
        assertFalse(iso.mine)
        assertEquals("the last one takes the rest", "", iso.rows.last().edge)
        Editors.keepBands(api, "iso", listOf(Band("High", "6400"), Band("", "400"), Band("", "")))
        val mine = Editors.bands(api).first { it.set == "iso" }
        assertTrue(mine.mine)
        assertEquals(listOf("under 400" to "400", "High" to "6400", "6400 and over" to ""), mine.rows.map { it.name to it.edge })
        Editors.resetBands(api, "iso")
        assertEquals(iso.rows, Editors.bands(api).first { it.set == "iso" }.rows)
        assertEquals(0.002, Editors.number("1/500")!!, 1e-9)
        assertEquals(2.8, Editors.number("2,8")!!, 1e-9)
        assertEquals(null, Editors.number("1/0"))
    }

    @Test fun aCameraIsNamedAndGoesBackToItsOwnName() = runBlocking {
        repeat(100) { if (Editors.cameras(api).isEmpty()) delay(100) }       // read by the index first
        val one = Editors.cameras(api).first()
        assertTrue(one.model.isNotBlank() && one.photos.toInt() > 0)
        Editors.nameCamera(api, one.model, "The old one")
        assertEquals("The old one", Editors.cameras(api).first { it.model == one.model }.name)
        Editors.nameCamera(api, one.model, "")
        assertEquals(one.name, Editors.cameras(api).first { it.model == one.model }.name)
    }

    @Test fun foldersAreCheckedRenamedAndPutBack() = runBlocking {
        val rows = Editors.names(api, shoot.path, mapOf("depth" to "1")).rows
        assertEquals(setOf("old_town", "beach day"), rows.map { it.was }.toSet())
        val clash = Editors.check(api, rows.map { it.copy(name = "same") })
        assertTrue(clash.any { it.problem.isNotBlank() })
        val new = Editors.tidied(rows).filter { it.name != it.was }
        assertEquals(listOf("old town"), new.map { it.name })
        assertEquals("", Editors.check(api, new).single().problem)
        val (n, moves, bad) = Editors.rename(api, new)
        assertEquals(1 to emptyList<String>(), n to bad)
        assertTrue(File(shoot, "old town/P0.jpg").isFile)
        assertEquals(emptyList<String>(), Editors.putNamesBack(api, moves))
        assertTrue(File(shoot, "old_town/P0.jpg").isFile)
        assertEquals(rows.size, Editors.byPattern(api, rows, "{year}").size)
        assertEquals(listOf("01 a", "02 b"), Editors.numbered(listOf("a", "b").map { NameRow("/$it", it, it, 0, true) }).map { it.name })
    }

    @Test fun aReadyMadeFlowIsAddedSwitchedAndLeftAsItCame() = runBlocking {
        val book = Editors.flows(api)
        val one = book.recipes.first()
        Editors.keepFlows(api, book, book.flows + Editors.from(one))
        val now = Editors.flows(api)
        val f = now.flows.first { it.name == one.name }
        assertFalse("added switched off", f.on)
        assertTrue(f.steps.isNotEmpty())
        Editors.keepFlows(api, now, now.flows.map { it.copy(every = 60) })
        val after = Editors.flows(api).flows.first { it.id == f.id }
        assertEquals(60, after.every)
        assertEquals("its steps are not this app's to change", f.raw["steps"], after.raw["steps"])
        // Somebody else changed it meanwhile: refused, not overwritten.
        assertTrue(runCatching { Editors.keepFlows(api, now, now.flows) }.exceptionOrNull() is ApiError)
    }

    @Test fun filesAreCopiedMovedRenamedDeletedAndPutBack() = runBlocking {
        val from = File(shoot, "old_town/P0.jpg"); val to = File(shoot, "beach day")
        suspend fun carried(move: Boolean): kotlinx.serialization.json.JsonObject {
            val id = api.carry(listOf(from.path), to.path, move).str("id")
            repeat(100) { api.carried(id).let { if (it.bool("finished")) { assertEquals("", it.str("error")); return it["result"] as kotlinx.serialization.json.JsonObject } }; delay(50) }
            error("never finished")
        }
        assertEquals(1, carried(false).int("done"))
        assertTrue(from.isFile && File(to, "P0.jpg").isFile)
        val gone = Reading.moves(api.deleteFiles(listOf(File(to, "P0.jpg").path)))
        assertFalse(File(to, "P0.jpg").exists())
        assertEquals(emptyList<String>(), Reading.left(api.undoFiles(gone)))
        assertTrue(File(to, "P0.jpg").isFile)
        File(to, "P0.jpg").delete()
        val moves = Reading.moves(carried(true))
        assertFalse(from.exists())
        api.undoFiles(moves); assertTrue(from.isFile)
        val named = Reading.moves(api.renameFile(from.path, "Town.jpg"))
        assertTrue(File(from.parentFile, "Town.jpg").isFile)
        api.undoFiles(named); assertTrue(from.isFile)
    }
}
