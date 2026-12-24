package com.photomanager.client.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime

class PositionsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val file by lazy { File(tmp.root, "track.tsv") }
    private val noon = LocalDateTime.of(2026, 12, 20, 12, 0, 0)
    private fun Positions.at(t: LocalDateTime, lat: Double = 24.467) = note(t, 180, lat, 39.611, 8f)

    @Test fun onlyTheDaysAskedForAreHandedOver() {
        val p = Positions(file)
        for (d in -5L..5L) p.at(noon.plusDays(d))
        val got = p.around(setOf(noon.toLocalDate()))
        assertEquals(listOf("2026-12-19", "2026-12-20", "2026-12-21"), got.map { it.substring(0, 10) })
        assertEquals("the phone keeps its own", 11, p.kept().first)
        assertEquals(LocalDate.of(2026, 12, 15), p.kept().second)
        assertTrue(p.around(emptySet()).isEmpty())
    }

    @Test fun noMoreThanOneAMinute() {
        val p = Positions(file)
        for (s in 0L..119L step 15) p.at(noon.plusSeconds(s))
        assertEquals(2, p.around(setOf(noon.toLocalDate())).size)
    }

    @Test fun aLineCutShortDoesNotTakeTheRestWithIt() {
        val p = Positions(file)
        p.at(noon); file.appendText("2026-12-20T12:0"); file.appendText("\n"); p.at(noon.plusMinutes(5))
        assertEquals(2, p.kept().first)
        assertEquals(noon.plusMinutes(5), p.last())
    }

    @Test fun aYearIsKeptAndThenForgotten() {
        val p = Positions(file)
        p.at(noon.minusDays(400)); p.at(noon)
        p.prune(noon.toLocalDate())
        assertEquals(1 to noon.toLocalDate(), p.kept())
        p.forget()
        assertFalse(file.exists()); assertNull(p.last()); assertEquals(0, p.kept().first)
    }

    @Test fun theFoldersOfWhatWasSent() {
        assertEquals(listOf("/v/In/100A", "/v/In/101A"), Placing.folders("/v/In", listOf("100A/1.JPG", "101A/2.JPG", "100A/3.JPG", "100A/sub/4.JPG")))
        assertEquals(listOf("/v/In"), Placing.folders("/v/In", listOf("1.JPG", "100A/1.JPG")))
        assertEquals(listOf("N:\\In\\100A"), Placing.folders("N:\\In", listOf("100A/1.JPG")))
        assertEquals("a name that only begins alike is another folder", 2, Placing.folders("/v", listOf("100/1.JPG", "1000/1.JPG")).size)
    }

    /** From the card to the server, and the location from the phone after it. */
    @Test fun photosSentStraightFromACardGetTheirLocationOnTheServer() = runBlocking {
        RealServer(tmp.newFolder("nas")).use { nas ->
            nas.link.again()
            val into = File(nas.top, "DCIM/Camera inbox").path
            val sent = File(into, "100A/1.JPG").apply { parentFile!!.mkdirs(); writeBytes(RealServer.photo()) }
            val other = File(into, "099A/9.JPG").apply { parentFile!!.mkdirs(); writeBytes(RealServer.photo()) }
            val p = Positions(file)
            p.at(TAKEN.minusMinutes(5)); p.at(TAKEN.plusMinutes(5))
            val got = Placing.onServer(nas.api, p.around(setOf(TAKEN.toLocalDate())), Placing.folders(into, listOf("100A/1.JPG")))
            assertEquals(1, got)
            assertFalse(sent.readBytes().contentEquals(RealServer.photo()))
            assertTrue("only what was sent", other.readBytes().contentEquals(RealServer.photo()))
            assertEquals("a second time there is nothing to do", 0,
                Placing.onServer(nas.api, p.around(setOf(TAKEN.toLocalDate())), Placing.folders(into, listOf("100A/1.JPG"))))
            assertNull(Placing.onServer(nas.api, emptyList(), listOf(into)))
        }
    }

    private companion object { val TAKEN: LocalDateTime = LocalDateTime.parse("2022-07-14T18:03:22") }

    /** Arrivals with no location said nothing for a week: now it says how many, and why not. */
    @Test fun whatWasNotPlacedIsSaidAndWhy() = runBlocking {
        RealServer(tmp.newFolder("phone")).use { p ->
            p.link.again()
            val load = File(p.top, "DCIM/Inbox/2026-12-23 14.05").apply { mkdirs() }
            File(load, "A.JPG").writeBytes(RealServer.photo(1))
            val none = Placing.here(p.api, listOf(load.path))
            assertEquals(0 to 1, none.done to none.left)
            assertTrue(none.words, "no positions yet" in none.words)
            p.api.positions(listOf("2022-07-14T11:03:22\t180\t24.5\t39.6\t8.0"))      // seven hours off
            val far = Placing.here(p.api, listOf(load.path))
            assertEquals(0 to 1, far.done to far.left)
            assertTrue(far.words, "time zone" in far.words)
            p.api.positions(listOf("2022-07-14T18:03:22\t180\t24.5\t39.6\t8.0"))
            assertEquals("1 got a location.", Placing.here(p.api, listOf(load.path)).words)
            assertEquals("already there is not a failure", "", Placing.here(p.api, listOf(load.path)).words)
        }
    }

    @Test fun theTimelineIsReadADayAtATime() {
        val t = PhoneTimeline.read(kotlinx.serialization.json.Json.parseToJsonElement(
            """{"photos":3,"written":2,"first":"2026-01-02","total":9,"days":[{"day":"2026-12-23","photos":3,"written":2,
               "from":"09:10","to":"18:00","km":11.4,"path":[[24.5,39.6],[24.6,39.7]]},{"day":"not a day"}]}""") as kotlinx.serialization.json.JsonObject)
        assertEquals(9 to 1, t.total to t.days.size)
        assertEquals(listOf(24.5 to 39.6, 24.6 to 39.7), t.days[0].path)
        assertEquals(11.4, t.days[0].km, 0.0)
    }

    private val way = DayWay.read(kotlinx.serialization.json.Json.parseToJsonElement(
        """{"day":"2026-12-20","photos":2,"parts":[[[1000,24.0,39.0],[2000,24.1,39.2]],[[9000,25.0,40.0]],[]]}""") as kotlinx.serialization.json.JsonObject)!!

    @Test fun theScrubberGoesAlongTheWayAndNeverThroughAGap() {
        assertEquals(1000 to 9000, way.from to way.to)
        assertEquals(24.05, way.at(1500)!!.lat, 1e-9)
        assertEquals("nearer the one before", 24.1, way.at(5000)!!.lat, 0.0)
        assertEquals("nearer the one after", 25.0, way.at(6000)!!.lat, 0.0)
        assertEquals(24.0, way.at(0)!!.lat, 0.0)
        assertEquals(25.0, way.at(80_000)!!.lat, 0.0)
        assertEquals("02:30", DayWay.clock(9000))
    }

    @Test fun whatHasBeenGoneEndsWhereThePhoneWas() {
        assertEquals(listOf(1000, 1500), way.until(1500).single().map { it.at })
        assertEquals(listOf(2), way.until(5000).map { it.size })
        assertEquals(way.parts, way.until(9000))
        assertEquals(0, way.until(10).size)
    }

    @Test fun theWholeDayFitsAndTheFingersKeepWhatTheyHold() {
        val v = MapView.around(way.spots, 1000f, 600f, 50f)!!
        for (s in way.spots) {
            assertEquals(500f, v.left(s.lon, 1000f), 450.5f); assertEquals(300f, v.top(s.lat, 600f), 250.5f)
        }
        // Twice as close around a place: it stays under the fingers.
        val s = way.spots[1]; val x = v.left(s.lon, 1000f) - 500; val y = v.top(s.lat, 600f) - 300
        val near = v.moved(0f, 0f, 2f, x, y)
        assertEquals(x, near.left(s.lon, 1000f) - 500, 0.5f); assertEquals(y, near.top(s.lat, 600f) - 300, 0.5f)
        assertEquals(24.1, MapView.north(MapView.south(24.1)), 1e-9)
        assertEquals("one place is shown with its surroundings", 0.006 / 360 * MapView.around(way.spots.take(1), 1000f, 600f, 50f)!!.scale, 500.0, 0.5)
    }
}
