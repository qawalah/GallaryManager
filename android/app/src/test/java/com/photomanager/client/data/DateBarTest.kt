package com.photomanager.client.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The date bar moves as the one in CrossedPaths does: along for the date, up to zoom in. */
class DateBarTest {
    // Every fifth day over four years, and nothing in all of 2025.
    private val days = generateSequence(LocalDate.of(2023, 1, 1)) { it.plusDays(5) }.takeWhile { it.year < 2027 }.filter { it.year != 2025 }.toList()
    private var clock = 1000L
    private fun bar(sel: LocalDate? = null) = DateBar(days, days.map { 2 }, sel).apply { size(360f) }
    private fun DateBar.run(ms: Int, by: ZoomBy = ZoomBy.PULL) { repeat(ms / 16) { clock += 16; frame(clock, by, 600) } }

    @Test fun itStartsOnTheNewestDayWithEverythingOnShow() {
        val b = bar(); b.run(100)
        assertEquals(days.last(), DateBar.date(b.committed))
        assertTrue(b.shown > 365 * 4)
        assertFalse("nothing moves by itself", b.moving)
        assertEquals(listOf("2023", "2024", "2025", "2026"), b.ticks().map { it.label }.filter { it in listOf("2023", "2024", "2025", "2026") })
    }

    @Test fun pullingUpGoesIntoMonthsAndDaysAndDownComesBack() {
        val b = bar(); b.down(100f, 40f)
        assertTrue(b.move(100f, 40f - 49, ZoomBy.PULL)); assertEquals(1, b.level)
        assertEquals(0f, b.near(ZoomBy.PULL, 600), 0.05f)
        b.run(1000); assertEquals(366.0, b.shown, 1.0)
        assertTrue(b.said == null || b.said!!.second > 0.9f)
        assertTrue(b.move(100f, 40f - 97, ZoomBy.PULL)); assertEquals(2, b.level)
        b.run(1000); assertEquals(31.0, b.shown, 0.2)
        assertFalse("there is nothing past days", b.move(100f, 40f - 400, ZoomBy.PULL))
        assertTrue(b.move(100f, 40f - 60, ZoomBy.PULL)); assertEquals(1, b.level)
        assertTrue(b.move(100f, 40f, ZoomBy.PULL)); assertEquals(0, b.level)
    }

    @Test fun theDayStaysUnderTheFingerWhileItZooms() {
        val b = bar(); b.down(140f, 40f); val day = b.selDay
        b.move(140f, -60f, ZoomBy.PULL); b.run(1500)
        assertFalse("a finger that rests asks for no more pictures", b.moving)
        assertEquals(day, b.selDay); assertEquals(140f, b.xOf(b.sel), 1f)
    }

    @Test fun holdingStillZoomsOnlyWhenAskedTo() {
        val pull = bar(); pull.down(100f, 40f); pull.run(2000); assertEquals(0, pull.level)
        val b = bar(); b.run(16); clock += 60_000                    // an hour nobody touched it is no hold
        b.down(100f, 40f); b.run(500, ZoomBy.HOLD); assertEquals(0, b.level)
        assertTrue(b.near(ZoomBy.HOLD, 600) > 0.5f)
        b.run(200, ZoomBy.HOLD); assertEquals(1, b.level)
        assertFalse(b.move(100f, -100f, ZoomBy.HOLD))
        b.run(700, ZoomBy.HOLD); assertEquals(2, b.level)
    }

    @Test fun anEmptyDayOpensTheNearestOneAndSaysSo() {
        val b = bar(); b.down(b.xOf(LocalDate.of(2025, 11, 20).toEpochDay() + 0.5), 40f)
        val said = b.bubble()!!
        assertEquals("2025", said.big); assertEquals("No data this year", said.small)
        assertTrue(said.opens, said.elsewhere && said.opens.startsWith("No points, opens"))
        val got = DateBar.date(b.up()!!)
        assertEquals(2026, got.year); assertTrue(got in days)
        assertNull("only once", b.up())
    }

    @Test fun atAnEdgeItKeepsGoing() {
        val b = bar(LocalDate.of(2024, 6, 1).let { d -> days.first { it >= d } }); b.zoomTo(2); b.run(1500)
        b.down(355f, 40f); val was = b.sel; b.run(1000)
        assertEquals(1, b.edge); assertTrue(b.sel > was + 8)
    }

    @Test fun aStepGoesToTheNextDayThereIsSomethingForAndGoesInToShowIt() {
        val b = bar(LocalDate.of(2024, 12, 31).let { d -> days.last { it <= d } })
        val got = DateBar.date(b.stepDay(1)!!)
        assertEquals(2026, got.year); assertEquals("a year on is far enough to be seen", 0, b.level)
        b.stepDay(1); assertEquals("five days are not", 2, b.level)
        assertNull(bar().stepDay(1))
        b.run(2000); assertFalse(b.moving)
    }

    @Test fun aSingleDayIsABarToo() {
        val b = DateBar(days.take(1), emptyList(), null); b.size(360f); b.run(100)
        b.down(10f, 10f); b.move(300f, -200f, ZoomBy.PULL); b.run(500)
        assertEquals(days[0], DateBar.date(b.up()!!))
        assertEquals("1 point", DateBar.points(b.countAt(b.committed).toLong()))
    }

    @Test fun pinsAreAsFineAsTheMapIsNearAndOpenWhatTheyStandFor() {
        assertEquals(1, Pins.zoomFor(1080.0, 180f)); assertEquals(4, Pins.zoomFor(150_000.0, 180f)); assertEquals(10, Pins.zoomFor(1e9, 180f))
        val p = Pin(24.5, 39.6, 7, "/a.jpg")
        assertEquals("25.00", Pins.near(p, 4)["within_km"])
        assertEquals("0.17", Pins.near(p, 10)["within_km"])
    }
}
