package com.photomanager.client.data

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What is said at once about a plan, what waits under Details, and that nothing is in neither. */
class GlanceTest {
    private fun of(p: JsonObject) = Tools.plan(p).let { it to Glance.of(it) }

    /** "Move 422 files" beside 205 and 204 explained nothing (owner, 2027-01-02). */
    @Test fun theSortSaysWhatItsNumberIsMadeOf() {
        val (p, g) = of(PlansToRead.sort())
        assertEquals("Move 422 files", p.headline)
        assertEquals("205 photos, 204 RAW files and 13 sidecars", g.madeOf)
        assertEquals(listOf("2026/12", "2026/11", "2026/10", "2019/04"), g.groups.map { it.label })
        assertTrue(g.groups.all { it.isNew && it.isFolder && it.cover.endsWith(".JPG") })
        // The server's "92 photos, 92 RAW" counts by the tree a file lands in. These are the rows themselves.
        assertEquals("92 photos, 91 RAW files and 4 sidecars", g.groups[0].says)
        assertEquals(422, g.groups.sumOf { it.rows.size })
        assertTrue("every figure worth a look is said already", g.first.isEmpty())
        assertTrue(g.loose.isEmpty())
    }

    @Test fun onePathIsSaidOnceWithAllItsNames() {
        val (_, g) = of(PlansToRead.sort())
        assertEquals(listOf(PlanPlace(listOf("From", "New folders built in"), PlansToRead.INBOX), PlanPlace(listOf("RAW tree"), PlansToRead.RAW)), g.places)
        assertEquals("From, and new folders built in", Glance.said(g.places[0].names))
        assertEquals("Library, and RAW tree", Glance.said(listOf("Library", "RAW tree")))
        assertEquals(PlansToRead.INBOX, g.base)
        // No preview goes anywhere, so its tree is not on the way.
        assertEquals(listOf("Previews tree"), g.idle.flatMap { it.names })
    }

    @Test fun nothingSentIsLost() {
        for (sent in listOf(PlansToRead.sort(), PlansToRead.sort(false), PlansToRead.report(), PlansToRead.strip(), PlansToRead.strip("No."))) {
            val (p, g) = of(sent)
            val places = g.places + g.idle
            for ((what, says) in p.stats) assertTrue(what,
                what to says in g.figures || what.trim() in g.zeros || places.any { it.path == says && what.trim() in it.names })
            assertTrue(g.figures.containsAll(g.first))
            assertEquals(p.notes.sorted(), (g.loud + g.quiet).sorted())
            assertEquals(p.rows.size, g.loose.size + g.groups.sumOf { it.rows.size })
            assertEquals(p.skipped.sortedBy { it.first }, g.left.flatMap { l -> l.what.map { it to l.why } }.sortedBy { it.first })
            if (p.writes) for ((what, path) in p.into + ("From" to p.from)) assertTrue(path, places.any { it.path == path && what in it.names })
        }
    }

    @Test fun anOlderServerThatGathersNothingIsGatheredHere() {
        val (_, g) = of(PlansToRead.sort(gathered = false))
        // By name, for there is no order of the server's to keep. The RAW files go to another tree, and are named by the way there.
        val days = listOf("2019/04", "2026/10", "2026/11", "2026/12")
        assertEquals(days + days.map { "Inbox/2027-01-01 23.56/$it" }, g.groups.map { it.label })
        assertEquals(422, g.groups.sumOf { it.rows.size })
        assertTrue(g.groups.none { it.isNew })
    }

    @Test fun aReportShowsEveryFigureANoughtToo() {
        val (p, g) = of(PlansToRead.report())
        assertEquals(p.stats, g.first)
        assertTrue(g.zeros.isEmpty() && g.groups.isEmpty())
        assertEquals(1, g.loose.size)
        assertEquals(listOf("20", "737 KB", "1.6 MB"), g.loose[0].cells)
        assertEquals("", g.madeOf)
    }

    @Test fun whatWasNotReadComesBeforeWhatWas() {
        val (_, g) = of(PlansToRead.strip())
        assertEquals("Folders unreadable" to "2", g.first[0])
        assertEquals(listOf("2023/A very long name for a folder that somebody typed with every guest at the party in it", "2024/عيد"), g.groups.map { it.label })
        assertEquals("2 photos", g.groups[1].says)
        assertEquals(listOf(250, 1), g.left.map { it.what.size })
    }

    @Test fun aNoughtIsANoughtAndNothingElseIs() {
        for (s in listOf("0", "0 B", "0 MB", "0.0 MB", "0 bytes", "0  (0%)", "-", "")) assertTrue(s, Glance.isNought(s))
        for (s in listOf("0 read, 318 already known (100%)", "0 (reported only)", "10", "none", "off", "0.5 MB")) assertFalse(s, Glance.isNought(s))
        for (s in listOf("/volume1/Photos", "N:\\Photos\\2022", "\\\\nas\\photos")) assertTrue(s, Glance.isPath(s))
        for (s in listOf("12 / 40", "/", "2024/11", "24 C: yes")) assertFalse(s, Glance.isPath(s))
    }

    /** The server marks no note, so these are told by what they say. In its own words, from `app/tasks`. */
    @Test fun aNoteThatAsksForSomethingIsNotPutAway() {
        for (s in listOf(
            "The Destination folder is blank, so the new folders are built inside the Inbox.",
            "There is no RAW tree at '/volume1/x', so no RAW files can be moved with their photos.",
            "No RAW tree was given. If this folder's RAWs live in one, they will not follow.",
            "12 files get a number because the name is taken where they are going.",
            "No place table has been imported, so only photos that already carry a city can be filed.",
            "These are deleted outright, not moved aside.", "Nothing will happen: this is a list, and the button is not there.",
            "37 photos already carry a different colour and are being left.", "3 videos passed over.",
            "4 of these can currently be put back, and will not be able to be afterwards",
        )) assertTrue(s, Glance.isLoud(s))
        for (s in listOf("The date comes from the photo, never from the file.", "Folders you already had are walked through, not kept.",
            "Nothing is deleted. Every spare frame moves into a _Culled folder.", "Each preview keeps the capture time and camera of its original.",
        )) assertFalse(s, Glance.isLoud(s))
    }

    /** Twenty thousand rows is the most a server sends, and this is worked out before the page is drawn. */
    @Test fun aVeryLongListIsGatheredQuickly() {
        val p = Tools.plan(PlansToRead.sort(false)).let { it.copy(rows = List(20_000) { i -> it.rows[i % 422].copy(name = "$i.JPG") }) }
        Glance.of(p)
        val began = System.nanoTime(); Glance.of(p)
        assertTrue("${(System.nanoTime() - began) / 1_000_000} ms", System.nanoTime() - began < 2_000_000_000)
    }

    @Test fun aWindowsServersFoldersAreFoldersToo() {
        val row = PlanRow("a.JPG", "", "N:\\Photos\\Inbox\\a.JPG", "N:\\Photos\\2024\\11\\a.JPG", null)
        val p = Tools.plan(buildJsonObject { }).copy(writes = true, headline = "Move 1 file", from = "N:\\Photos\\Inbox", into = listOf("Destination folder" to "N:\\Photos"), rows = listOf(row))
        assertEquals(listOf("2024/11"), Glance.of(p).groups.map { it.label })
        assertEquals(2, Glance.of(p).places.size)
    }
}
