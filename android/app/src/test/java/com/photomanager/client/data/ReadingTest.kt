package com.photomanager.client.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The client read against answers DUMPED FROM A RUNNING 3.7.0 SERVER over its
 * own sample library (`tools/fixtures.sh`), not written by hand. The last real
 * bug of this kind was a field that simply was not there.
 */
class ReadingTest {

    private fun load(name: String): JsonObject {
        val text = javaClass.classLoader!!.getResource("fixtures/$name.json")!!.readText()
        return Json.parseToJsonElement(text) as JsonObject
    }

    @Test fun timelineReadsItemsGroupsAndTotal() {
        val p = Reading.page(load("timeline"))
        assertTrue(p.items.isNotEmpty())
        assertTrue(p.total >= p.items.size)
        assertTrue(p.items.all { it.path.isNotBlank() && it.name.isNotBlank() })
        assertTrue("every item's group has a heading",
                   p.items.all { i -> p.groups.any { it.key == i.group } })
        assertTrue(p.groups.all { it.label.isNotBlank() && it.count > 0 })
    }

    @Test fun byFolderGroupsAreFolders() {
        val p = Reading.page(load("timeline-folder"))
        assertTrue(p.items.all { Words.folderOf(it.path) == it.group })
    }

    @Test fun unratedReallyIsUnrated() {
        val p = Reading.page(load("timeline-unrated"))
        assertTrue(p.items.all { it.stars == 0 })
    }

    @Test fun dashboardHasTilesMetersAndAskableBars() {
        val d = Reading.dashboard(load("dashboard"))
        assertTrue(d.tiles.isNotEmpty())
        assertTrue(d.meters.isNotEmpty())
        assertTrue(d.meters.all { it.of >= it.have })
        val bars = d.charts.flatMap { it.rows }
        assertTrue(bars.isNotEmpty())
        assertTrue("a bar on Home must be a question the grid can ask",
                   bars.any { it.ask.isNotEmpty() })
        assertTrue(d.ready)
    }

    @Test fun albumsHaveKeysAndCovers() {
        val a = Reading.albums(load("albums"))
        assertTrue(a.isNotEmpty())
        assertTrue(a.all { it.key.isNotBlank() && it.title.isNotBlank() })
    }

    @Test fun insideTopAndDeep() {
        val top = Reading.inside(load("inside-top"))
        assertTrue(top.atTop)
        assertEquals("", top.up)
        assertTrue(top.folders.isNotEmpty())
        assertTrue(top.folders.all { it.photos >= 0 && it.name.isNotBlank() })
        assertEquals(1, top.roots)
        val deep = Reading.inside(load("inside-deep"))
        assertTrue(deep.items.isNotEmpty())
    }

    @Test fun choicesOfferCamerasWithLabelsAndTagsWithCounts() {
        val c = Reading.choices(load("choices"))
        val cams = c["camera"].orEmpty()
        assertTrue(cams.isNotEmpty())
        assertTrue(cams.all { it.count > 0 })
        // The label names the body; the name is what the search matches.
        assertTrue(cams.any { it.label != it.name })
        assertTrue(c["tags"].orEmpty().isNotEmpty())
        assertTrue(c["years"].orEmpty().all { it.name.length == 4 })
    }

    @Test fun itemDetailHasExposureAndFiles() {
        val d = Reading.detail(load("item"))
        val rows = d.rows.toMap()
        assertTrue(rows.containsKey("Camera"))
        assertTrue(rows["Exposure"]!!.contains("ISO"))
        assertFalse("no f/0 for a photograph that has an aperture", rows["Exposure"]!!.contains("f/0"))
        assertTrue(d.files.isNotEmpty())
        assertTrue(d.lat != null && d.lon != null)
    }

    @Test fun photoGetCarriesVocabAndColourNames() {
        val m = Reading.marks(load("photo"))
        assertTrue(m.loaded)
        assertTrue(m.vocab.isNotEmpty())
        assertTrue(m.colourNames.isNotEmpty())
        assertTrue(m.shot.isNotBlank())
    }

    /** The answer to a POST has no vocab; the suggestions must survive an edit. */
    @Test fun anEditKeepsTheSuggestions() {
        val before = Reading.marks(load("photo"))
        val after = Reading.marks(load("photo-post"), before)
        assertEquals(3, after.stars)
        assertEquals(before.vocab, after.vocab)
        assertEquals(before.colourNames, after.colourNames)
    }

    @Test fun quickTagsAreTheServersFive() {
        assertEquals(listOf("family", "doha", "print"), Reading.quickTags(load("tasks")))
    }

    @Test fun aDeleteHandsBackItsMoves() {
        val m = Reading.moves(load("photo-delete"))
        assertTrue(m.isNotEmpty())
        assertTrue(m.all { it.first.isNotBlank() && it.second.contains("#recycle") })
    }

    @Test fun clientSaysWhatItIs() {
        val c = load("client")
        assertEquals("photo-manager", c.str("app"))
        assertTrue(c.str("id").length >= 16)
        assertTrue("search" in c.words("can"))
    }
}
