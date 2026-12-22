package com.photomanager.client.data

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class MarkingTest {

    private val h = 2000f
    private val w = 1080f

    @Test fun insideTheDeadZoneIsNothing() {
        assertNull(Marking.starsFor(Marking.DEADZONE - 1, h))
    }

    @Test fun ratingRisesAndNeverFalls() {
        var last = 0
        var up = Marking.DEADZONE
        while (up < h) {
            val s = Marking.starsFor(up, h)!!
            assertTrue("at $up got $s after $last", s >= last)
            last = s
            up += 3f
        }
    }

    @Test fun allFiveAreReachable() {
        val seen = (Marking.DEADZONE.toInt()..h.toInt()).mapNotNull { Marking.starsFor(it.toFloat(), h) }.toSet()
        assertEquals(setOf(1, 2, 3, 4, 5), seen)
    }

    @Test fun fiveArrivesBeforeTheEdge() {
        assertEquals(5, Marking.starsFor(h * Marking.REACH, h))
        assertTrue(h * Marking.REACH < h * 0.6f)
    }

    @Test fun theSameFractionOfAPhoneAndATabletIsTheSameRating() {
        for (f in listOf(0.05f, 0.12f, 0.2f, 0.3f, 0.44f)) {
            assertEquals(Marking.starsFor(2340f * f, 2340f), Marking.starsFor(1600f * f, 1600f))
        }
    }

    @Test fun theAxisThatTravelledFurtherWins() {
        assertEquals(Marking.Axis.HORIZONTAL, Marking.axis(60f, -50f))
        assertEquals(Marking.Axis.VERTICAL, Marking.axis(40f, -90f))
        assertEquals(Marking.Axis.UNDECIDED, Marking.axis(10f, -12f))
    }

    @Test fun aSmallSidewaysNudgeIsNotAJudgement() {
        assertNull(Marking.judge(w * Marking.SIDEWAYS * 0.5f, 5f, w, h, culling = true))
    }

    @Test fun sidewaysMeansNothingInTheViewer() {
        assertNull(Marking.judge(-w * 0.5f, 10f, w, h, culling = false))
        assertNull(Marking.judge(w * 0.5f, 10f, w, h, culling = false))
    }

    @Test fun cullDirections() {
        assertEquals(Marking.Judgement.Reject, Marking.judge(-w * 0.4f, 10f, w, h, true))
        assertEquals(Marking.Judgement.Keep, Marking.judge(w * 0.4f, 10f, w, h, true))
        assertEquals(Marking.Judgement.Clear, Marking.judge(0f, 120f, w, h, true))
        assertTrue(Marking.judge(0f, -h * 0.3f, w, h, true) is Marking.Judgement.Rate)
    }

    @Test fun undoingAKeepSendsNothing() {
        assertTrue(Marking.undoFor(Marking.Before("p", 3, "red", listOf("a"), Marking.Judgement.Keep)).isEmpty())
    }

    @Test fun undoingARejectOnlyRemovesTheWordItAdded() {
        assertEquals(listOf(Marking.Undo.Untag("p", Marking.REJECT_WORD)),
                     Marking.undoFor(Marking.Before("p", 0, "", emptyList(), Marking.Judgement.Reject)))
        assertTrue(Marking.undoFor(Marking.Before("p", 0, "", listOf("Rejected"), Marking.Judgement.Reject)).isEmpty())
    }

    @Test fun undoingARatingPutsTheOldStarsBack() {
        assertEquals(listOf(Marking.Undo.Stars("p", 2)),
                     Marking.undoFor(Marking.Before("p", 2, "", emptyList(), Marking.Judgement.Rate(5))))
    }

    @Test fun rejectIsItsOwnWord() {
        assertEquals("rejected", Marking.REJECT_WORD)
    }

    @Test fun everyPhotographIsMarkedAndProgressIsReported() = runBlocking {
        val seen = ArrayList<Int>()
        val out = Marking.applyAll((1..20).toList(), progress = { d, f, _ -> synchronized(seen) { seen += d + f } }) {
            delay(2)
        }
        assertEquals(20, out.done.size)
        assertEquals(20, seen.size)
        assertEquals(20, seen.max())
    }

    @Test fun oneFailureDoesNotStopTheRest() = runBlocking {
        val out = Marking.applyAll((1..10).toList()) { if (it == 4) error("no") }
        assertEquals(9, out.done.size)
        assertEquals(1, out.failed.size)
        assertEquals(4, out.failed.single().first)
    }

    @Test fun neverMoreThanFourInTheAir() = runBlocking {
        val now = AtomicInteger(0)
        val most = AtomicInteger(0)
        Marking.applyAll((1..30).toList(), parallel = 4) {
            val n = now.incrementAndGet()
            most.accumulateAndGet(n) { a, b -> maxOf(a, b) }
            delay(5)
            now.decrementAndGet()
        }
        assertTrue("most in the air was ${most.get()}", most.get() <= 4)
    }

    @Test fun stoppingKeepsWhatWasDone() = runBlocking {
        var stop = false
        val out = Marking.applyAll((1..40).toList(), parallel = 2, stopped = { stop }) {
            delay(3)
            if (it == 6) stop = true
        }
        assertTrue(out.done.size in 6..12)
    }
}
