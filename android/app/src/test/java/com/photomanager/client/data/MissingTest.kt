package com.photomanager.client.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** What did not arrive: the files known to have failed, and the numbers only assumed to be missing. */
class MissingTest {
    @get:Rule val tmp = TemporaryFolder()
    private var time = 1_800_000_000_000L
    private val file by lazy { File(tmp.root, "camera.jsonl") }
    private fun roll() = Roll(file) { time }
    private fun Roll.names() = now.value.failed.map { it.name }
    private fun Roll.gaps() = now.value.gaps.map { Triple(it.from, it.to, it.many) }
    private fun dsc(n: Int, end: String = "JPG") = "DSC%05d.%s".format(n, end)

    @Test fun aFailedPhotoStaysListedUntilItArrives() {
        val r = roll()
        for (n in listOf(1, 2)) { r.began(dsc(n)); r.failed(dsc(n), "the connection was lost"); time += 1000 }
        assertEquals("newest first", listOf(dsc(2), dsc(1)), r.names())
        time += 90L * 24 * 3600 * 1000
        val later = roll()
        assertEquals("after a restart, however long after", listOf(dsc(2), dsc(1)), later.names())
        assertEquals("the connection was lost", later.now.value.failed[0].why)
        later.came(dsc(1))
        assertEquals(listOf(dsc(2)), later.names())
        assertEquals(listOf(dsc(2)), roll().names())
    }

    @Test fun whatHadBegunWhenTheAppEndedIsListedToo() {
        roll().apply { began(dsc(1)); came(dsc(1)); began(dsc(2)) }
        assertEquals(listOf(dsc(2)), roll().names())
        file.appendText("\n{\"k\":\"ca")                // the phone stopped while writing
        assertEquals(listOf(dsc(2)), roll().names())
    }

    @Test fun aRawThatFailedIsNotSettledByItsJpeg() {
        val r = roll()
        r.failed(dsc(5, "ARW"), "x"); r.came(dsc(5))
        assertEquals(listOf(dsc(5, "ARW")), r.names())
    }

    @Test fun oneOfItsNameThatCameEarlierIsSaid() {
        val r = roll()
        r.came(dsc(1)); r.failed(dsc(1), "x"); r.failed(dsc(2), "x")
        assertEquals(mapOf(dsc(1) to true, dsc(2) to false), r.now.value.failed.associate { it.name to it.before })
        assertEquals(true, roll().now.value.failed.first { it.name == dsc(1) }.before)
    }

    @Test fun numbersLeftOutBetweenTwoThatCameAreGaps() {
        val r = roll()
        for (n in listOf(4580, 4570, 4574, 4575, 4577)) r.came(dsc(n))        // in any order
        assertEquals(listOf(Triple("DSC04571", "DSC04573", 3), Triple("DSC04576", "DSC04576", 1),
                            Triple("DSC04578", "DSC04579", 2)), r.gaps())
        r.came(dsc(4572, "ARW"))
        assertEquals(listOf(Triple("DSC04571", "DSC04571", 1), Triple("DSC04573", "DSC04573", 1)), r.gaps().take(2))
        assertTrue("a guess is never on the list of what failed", r.names().isEmpty())
    }

    @Test fun whatIsKnownToHaveFailedIsNotGuessedAsWell() {
        val r = roll()
        r.came(dsc(1)); r.failed(dsc(3), "x"); r.came(dsc(5))
        assertEquals(listOf(Triple("DSC00002", "DSC00002", 1), Triple("DSC00004", "DSC00004", 1)), r.gaps())
    }

    @Test fun namesThatDoNotCountAndNumbersFarApartMakeNoGap() {
        val r = roll()
        for (n in listOf("IMG_20261224_140300.JPG", "IMG_20261224_140305.JPG", "PXL_20261224.JPG", "PXL_20261226.JPG",
                         "a.JPG", "C0001M01.XML", "C0005M01.XML")) r.came(n)
        for (n in listOf(9998, 9999, 1, 2)) r.came(dsc(n))                      // the count began again
        for (n in listOf("IMG_0003.JPG", "P1000005.JPG")) r.came(n)             // each series by itself
        assertEquals(emptyList<Any>(), r.gaps())
        r.came("P1000007.RW2")
        assertEquals(listOf(Triple("P1000006", "P1000006", 1)), r.gaps())
    }

    @Test fun photosFoundOnTheServerFromTheCardAreNotMissing() {
        val r = roll()
        r.came(dsc(10)); r.came(dsc(15)); r.failed(dsc(20), "x")
        r.elsewhere(listOf(dsc(11), dsc(12), dsc(20), dsc(900)))
        assertEquals(listOf(Triple("DSC00013", "DSC00014", 2)), r.gaps())
        assertTrue(r.names().isEmpty())
        assertFalse("what answers nothing is not written down", "DSC00900" in file.readText())
        assertEquals(r.now.value, roll().now.value)
    }

    @Test fun hiddenGapsStayHiddenAndNewOnesShow() {
        val r = roll()
        r.came(dsc(1)); r.came(dsc(4)); r.hideGaps()
        assertTrue(r.gaps().isEmpty())
        val again = roll()
        assertTrue(again.gaps().isEmpty())
        again.came(dsc(6))
        assertEquals(listOf(Triple("DSC00005", "DSC00005", 1)), again.gaps())
    }

    @Test fun clearingForgetsTheFailedAndNotTheGaps() {
        val r = roll()
        r.came(dsc(1)); r.came(dsc(3)); r.failed(dsc(9), "x"); r.clearFailed()
        assertTrue(r.names().isEmpty()); assertTrue(roll().names().isEmpty())
        assertEquals(1, r.gaps().size)
        r.failed(dsc(9), "x")
        assertEquals("fails again, listed again", listOf(dsc(9)), r.names())
    }

    @Test fun gapsAreCountedFromTheLastMonthOnly() {
        roll().apply { came(dsc(1)); came(dsc(3)) }
        time += Roll.KEPT + 1000
        assertTrue(roll().gaps().isEmpty())
    }
}
