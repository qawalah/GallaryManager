package com.photomanager.client.data

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.ceil

/**
 * The arithmetic behind rating with a thumb, and behind marking many at once.
 *
 * Here rather than in the screen so it can be RUN: gesture conflicts are the
 * one class of bug that reading cannot settle, and the next best thing to a
 * finger is a test of the numbers the finger is turned into.
 *
 * The two numbers most likely to need changing once a real thumb has tried it
 * are [DEADZONE] and [REACH]. Both are one line.
 */
object Marking {

    /** Pixels of travel before a drag means anything at all. */
    const val DEADZONE = 28f

    /** Fraction of the picture's height a drag must climb for five stars. */
    const val REACH = 0.45f

    /** Fraction of the width a sideways swipe must travel to judge in cull mode. */
    const val SIDEWAYS = 0.18f

    /** What reject writes. Its own word - never one of the quick tags. */
    const val REJECT_WORD = "rejected"

    enum class Axis { UNDECIDED, VERTICAL, HORIZONTAL }

    /**
     * Which way a gesture has committed, once it has travelled far enough.
     * Whichever axis travelled further wins - a thumb swipe arcs, and a page
     * turn that drifts upwards must stay a page turn.
     */
    fun axis(dx: Float, dy: Float, slop: Float = DEADZONE): Axis = when {
        maxOf(abs(dx), abs(dy)) < slop -> Axis.UNDECIDED
        abs(dy) > abs(dx) -> Axis.VERTICAL
        else -> Axis.HORIZONTAL
    }

    /**
     * Stars for a drag UP of [up] pixels on a picture [height] pixels tall.
     * Null inside the dead zone. Measured as a fraction of the height, so the
     * same fraction of a phone and of a tablet is the same rating, and five
     * arrives at [REACH] - well before the edge of the screen.
     */
    fun starsFor(up: Float, height: Float): Int? {
        if (up < DEADZONE || height <= 0f) return null
        val fraction = up / height
        return ceil(fraction / REACH * 5f).toInt().coerceIn(1, 5)
    }

    sealed interface Judgement {
        data class Rate(val stars: Int) : Judgement
        data object Clear : Judgement
        data object Reject : Judgement
        data object Keep : Judgement
    }

    /**
     * What a finished gesture means. In cull mode left is reject and right is
     * keep; in the ordinary viewer sideways belongs to the pager and means
     * nothing here.
     */
    fun judge(dx: Float, dy: Float, width: Float, height: Float, culling: Boolean): Judgement? =
        when (axis(dx, dy)) {
            Axis.UNDECIDED -> null
            Axis.VERTICAL ->
                if (dy < 0) starsFor(-dy, height)?.let { Judgement.Rate(it) }
                else if (dy >= DEADZONE) Judgement.Clear else null
            Axis.HORIZONTAL ->
                if (!culling || width <= 0f || abs(dx) < width * SIDEWAYS) null
                else if (dx < 0) Judgement.Reject else Judgement.Keep
        }

    /** What a photograph was before a judgement, so Undo can put exactly that back. */
    data class Before(val path: String, val stars: Int, val colour: String,
                      val tags: List<String>, val did: Judgement)

    /** What undoing [b] has to send - nothing for a keep, which changed nothing. */
    sealed interface Undo {
        data class Stars(val path: String, val stars: Int) : Undo
        data class Untag(val path: String, val word: String) : Undo
    }

    fun undoFor(b: Before): List<Undo> = when (b.did) {
        is Judgement.Rate, Judgement.Clear -> listOf(Undo.Stars(b.path, b.stars))
        // Only take the word off if this judgement put it on.
        Judgement.Reject ->
            if (b.tags.any { it.equals(REJECT_WORD, true) }) emptyList()
            else listOf(Undo.Untag(b.path, REJECT_WORD))
        Judgement.Keep -> emptyList()
    }

    // ------------------------------------------------------------ many at once

    data class Outcome<T>(val done: List<T>, val failed: List<Pair<T, String>>)

    /**
     * Apply [each] to every item, [parallel] at a time, reporting as it goes.
     *
     * The server takes one path per call on purpose, so a selection is many
     * requests rather than one batch; four in the air is enough to be quick and
     * few enough not to queue a NAS. One failure does not stop the rest. A
     * stopped batch ([stopped]) still returns what it got through, so the caller
     * can offer to undo exactly that.
     */
    suspend fun <T> applyAll(
        items: List<T>,
        parallel: Int = 4,
        progress: (done: Int, failed: Int, total: Int) -> Unit = { _, _, _ -> },
        stopped: () -> Boolean = { false },
        each: suspend (T) -> Unit,
    ): Outcome<T> {
        val gate = Semaphore(parallel.coerceAtLeast(1))
        val done = java.util.Collections.synchronizedList(ArrayList<T>())
        val failed = java.util.Collections.synchronizedList(ArrayList<Pair<T, String>>())
        val count = AtomicInteger(0)
        coroutineScope {
                items.map { item ->
                    async {
                        gate.withPermit {
                            ensureActive()
                            if (stopped()) return@withPermit
                            try {
                                each(item)
                                done += item
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                failed += item to (e.message ?: "failed")
                            }
                            count.incrementAndGet()
                            progress(done.size, failed.size, items.size)
                        }
                    }
                }.awaitAll()
        }
        return Outcome(done.toList(), failed.toList())
    }
}
