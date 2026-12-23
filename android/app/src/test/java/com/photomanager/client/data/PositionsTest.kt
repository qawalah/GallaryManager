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
}
