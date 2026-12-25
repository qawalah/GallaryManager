package com.photomanager.client

import com.photomanager.client.data.Bucket
import com.photomanager.client.data.Chart
import com.photomanager.client.data.Meter
import com.photomanager.client.ui.gist
import com.photomanager.client.ui.largest
import com.photomanager.client.ui.share
import org.junit.Assert.assertEquals
import org.junit.Test

/** What a section of Home says while it is shut, and which few it shows first. */
class HomeTest {
    private fun rows(vararg r: Pair<String, Int>) = r.map { (l, n) -> Bucket(l, n, emptyMap()) }
    private fun chart(dim: String, vararg r: Pair<String, Int>) = Chart("bars", dim, dim, "", rows(*r), 0)

    @Test fun theCommonestIsNamedAndNotTheOnesThatDoNotSay() {
        assertEquals("Most often under 24mm", gist(chart("focal", "under 24mm" to 90, "24-35mm" to 7, "not said" to 500)))
        assertEquals("", gist(chart("focal", "not said" to 5)))
        assertEquals("", gist(chart("focal")))
    }

    @Test fun locationSaysHowMany() = assertEquals("1,247 of 1,321 have one",
        gist(chart("located", "has one" to 1247, "has none" to 74)))

    @Test fun aShareIsRoundedLikeTheFigures() {
        assertEquals(72, share(Meter("Rated", 231, 321)))
        assertEquals(0, share(Meter("Rated", 0, 0)))
    }

    @Test fun yearsSayHowFarTheyRun() {
        assertEquals("2019 to 2026", gist(chart("year", "2019" to 1, "2023" to 9, "2026" to 2, "not said" to 3)))
        assertEquals("2026", gist(chart("year", "2026" to 2)))
    }

    @Test fun theFirstFewAreTheLargestInTheirOwnOrder() {
        val all = rows("f/1.8" to 5, "f/2.8" to 1, "f/4" to 9, "f/8" to 7)
        assertEquals(listOf("f/1.8", "f/4", "f/8"), largest(all, 3).map { it.label })
        assertEquals(all, largest(all, 4))
    }
}
