package com.photomanager.client.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.util.TreeSet

/** A file the camera began to send and that did not all arrive. [before]: one of its name had come earlier. */
data class Failed(val name: String, val why: String, val at: Long, val before: Boolean = false)

/** Numbers nobody saw, between two that came: the first and the last of them, as file names without an ending. */
data class Gap(val from: String, val to: String, val many: Int)

/** What is known not to have arrived, and, apart from it, what is only assumed. */
data class Missing(val failed: List<Failed> = emptyList(), val gaps: List<Gap> = emptyList())

/**
 * What came from the camera over Wi-Fi, by name, to say what did not.
 *
 * FTP only goes one way: the camera sends, and cannot be asked what it has. So
 * there are two lists, and they are never mixed. A file that began and was cut
 * off is a fact. A number left out between two that came is a guess: the photo
 * may have been deleted in the camera, or not chosen, and leaves the same gap.
 *
 * Written to a file line by line, since a failed photo matters most after the
 * app was closed. A file that had begun when Android ended the app is found
 * there without its end, and is listed too.
 */
class Roll(private val file: File, private val clock: () -> Long = System::currentTimeMillis) {
    @Serializable private data class Note(val k: String, val n: String, val at: Long = 0, val why: String = "", val to: String = "")
    /** A file name as a camera counts: what stays the same, and the four digits that go up. */
    private data class Numbered(val series: String, val number: Int)

    private val json = Json { ignoreUnknownKeys = true }
    private val began = LinkedHashMap<String, Note>()
    private val failed = LinkedHashMap<String, Failed>()
    private val came = LinkedHashMap<String, Note>()
    /** Accounted for in another way: on the server from a card, or hidden by hand. Makes no gap and fills one. */
    private val settled = LinkedHashMap<String, HashSet<Int>>()
    private val skips = ArrayList<Note>()

    private val _now = MutableStateFlow(Missing())
    val now: StateFlow<Missing> = _now.asStateFlow()

    init {
        val old = clock() - KEPT
        if (file.isFile) {
            file.forEachLine { line ->
                // The last line can be half there: the phone stopped while writing it.
                try { take(json.decodeFromString<Note>(line)) } catch (e: Exception) { }
            }
            came.values.removeAll { it.at < old }
            skips.removeAll { it.at < old }
            settled.clear(); skips.forEach(::settle)
            for (b in began.values.toList()) take(Note("failed", b.n, b.at, "the app was closed meanwhile"))
            tidy()
        }
        publish()
    }

    @Synchronized fun began(name: String) = note(Note("began", name, clock()))
    @Synchronized fun failed(name: String, why: String) = note(Note("failed", name, clock(), why))
    @Synchronized fun came(name: String) = note(Note("came", name, clock()))

    /** These are on the server, found there or sent there from the camera's card. */
    @Synchronized fun elsewhere(names: Collection<String>) {
        // A whole card is thousands of names. Only those that answer something are worth a line.
        val open = _now.value.gaps.mapNotNull { g -> numbered(g.from)?.let { it.series to (it.number until it.number + g.many) } }
        names.distinct().filter { n ->
            n.lowercase() in failed || numbered(stem(n))?.let { x -> open.any { it.first == x.series && x.number in it.second } } == true
        }.map { Note("there", it, clock()) }.let { if (it.isNotEmpty()) note(*it.toTypedArray()) }
    }

    /** The person knows about these. A photo that fails again is listed again. */
    @Synchronized fun clearFailed() =
        failed.values.map { Note("seen", it.name, clock()) }.let { if (it.isNotEmpty()) note(*it.toTypedArray()) }

    @Synchronized fun hideGaps() =
        _now.value.gaps.map { Note("skip", it.from, clock(), to = it.to) }.let { if (it.isNotEmpty()) note(*it.toTypedArray()) }

    private fun note(vararg some: Note) {
        some.forEach(::take)
        // No room to write it down is no reason to refuse the photo.
        try {
            file.parentFile?.mkdirs()
            file.appendText(some.joinToString("") { "\n" + json.encodeToString(it) })
        } catch (e: IOException) { }
        publish()
    }

    private fun take(x: Note) {
        val key = x.n.lowercase()
        when (x.k) {
            "began" -> began[key] = x
            "failed" -> { began -= key; failed[key] = Failed(x.n, x.why, x.at, key in came) }
            "came" -> { began -= key; failed -= key; came[key] = x }
            "seen" -> failed -= key
            "there" -> { failed -= key; stem(x.n).let { s -> Note("skip", s, x.at, to = s) }.let { skips += it; settle(it) } }
            "skip" -> { skips += x; settle(x) }
        }
    }

    private fun settle(x: Note) {
        val a = numbered(x.n) ?: return
        val b = numbered(x.to)?.takeIf { it.series == a.series } ?: return
        settled.getOrPut(a.series) { HashSet() } += a.number..b.number
    }

    /** One line for each thing that still holds, in the place of all that led to it. */
    private fun tidy() {
        val lines = came.values + failed.values.map { Note("failed", it.name, it.at, it.why) } + skips
        val to = File(file.path + ".new")
        try {
            to.writeText(lines.joinToString("\n") { json.encodeToString(it) })
            if (!to.renameTo(file)) to.delete()
        } catch (e: IOException) { to.delete() }
    }

    private fun publish() { _now.value = Missing(failed.values.sortedByDescending { it.at }, gaps()) }

    private fun gaps(): List<Gap> {
        val seen = java.util.TreeMap<String, TreeSet<Int>>()
        for (x in came.values) if (Backup.isShot(x.n))
            numbered(stem(x.n))?.let { seen.getOrPut(it.series) { TreeSet() } += it.number }
        // Those are on the other list, where it is known.
        val certain = failed.values.mapNotNullTo(HashSet()) { numbered(stem(it.name)) }
        val out = ArrayList<Gap>()
        for ((series, numbers) in seen) {
            val done = settled[series].orEmpty()
            fun name(n: Int) = series + "%04d".format(java.util.Locale.US, n)
            for ((a, b) in numbers.zipWithNext()) {
                // So far apart it is another shoot, another card, or the count beginning again after 9999.
                if (b - a - 1 !in 1..FAR) continue
                var from = 0
                for (n in a + 1..b) {
                    val open = n < b && n !in done && Numbered(series, n) !in certain
                    if (open && from == 0) from = n
                    if (!open && from != 0) { out += Gap(name(from), name(n - 1), n - from); from = 0 }
                }
            }
        }
        return out
    }

    companion object {
        /** Further apart than this, two numbers say nothing about what is between them. */
        const val FAR = 999
        /** What came longer ago than this is not counted from. What failed stays until it is settled. */
        const val KEPT = 30L * 24 * 3600 * 1000

        private fun stem(name: String) = name.substringBeforeLast('.')

        /**
         * DSC04571, IMG_4571 and P1004571 count in their last four digits. Six
         * or eight digits together are a time or a date, which count nothing.
         */
        private fun numbered(stem: String): Numbered? =
            if (stem.takeLastWhile { it in '0'..'9' }.length !in setOf(4, 5, 7)) null
            else Numbered(stem.dropLast(4), stem.takeLast(4).toInt())
    }
}
