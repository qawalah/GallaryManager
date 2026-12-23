package com.photomanager.client.data

import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Where the phone was, in a file on the phone and nowhere else.
 *
 * One line for each: local time, minutes from UTC, latitude, longitude, metres
 * of accuracy. Local time because that is what a camera writes into a photo.
 * It leaves the phone only as the days of the photos that were just sent, to
 * the server they were sent to.
 */
class Positions(private val file: File) {

    @Synchronized fun note(at: LocalDateTime, offset: Int, lat: Double, lon: Double, metres: Float) {
        file.parentFile?.mkdirs()
        file.appendText("%s\t%d\t%.7f\t%.7f\t%.1f\n".format(Locale.US, FORM.format(at), offset, lat, lon, metres))
    }

    /** The time of the last one, or null. */
    @Synchronized fun last(): LocalDateTime? = lines().lastOrNull()?.let { LocalDateTime.parse(it.substring(0, 19)) }

    /** How many are kept, and since when. */
    @Synchronized fun kept(): Pair<Int, LocalDate?> = lines().let { l -> l.size to l.minOrNull()?.let { LocalDate.parse(it.substring(0, 10)) } }

    /**
     * Those of [days] and the day on either side: a card's clock and a photo's
     * may be in different time zones. No more than one a minute, which is as
     * near as a photo needs.
     */
    @Synchronized fun around(days: Set<LocalDate>): List<String> {
        val near = days.flatMap { listOf(it.minusDays(1), it, it.plusDays(1)) }.mapTo(HashSet()) { it.toString() }
        return lines().filter { it.substring(0, 10) in near }.sorted().distinctBy { it.substring(0, 16) }
    }

    /** A year is kept. Rewritten whole, beside the old one first. */
    @Synchronized fun prune(today: LocalDate = LocalDate.now()) {
        val from = today.minusDays(KEEP).toString()
        val all = lines(); val left = all.filter { it.substring(0, 10) >= from }
        if (left.size == all.size) return
        val new = File(file.path + ".new")
        new.writeText(left.joinToString("") { "$it\n" })
        if (!new.renameTo(file)) new.delete()
    }

    @Synchronized fun forget() { file.delete() }

    /** A line cut short by a dead battery is not one. */
    private fun lines(): List<String> =
        if (file.isFile) file.readLines().filter { LINE.matches(it) } else emptyList()

    companion object {
        const val KEEP = 365L
        private val FORM = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
        private val LINE = Regex("""\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d\t-?\d+\t-?\d+\.\d+\t-?\d+\.\d+\t\d+\.\d""")
    }
}

/** Putting locations into photos that are on a server already, with that server's own Geotag. */
object Placing {
    /**
     * [folders] are where the photos went. Returns how many got a location, or
     * null when there was nothing written down for those days.
     */
    suspend fun onServer(api: Api, positions: List<String>, folders: List<String>): Int? {
        if (positions.isEmpty()) return null
        for (part in positions.chunked(5000)) api.positions(part)
        return folders.sumOf { Tools.runNow(api, "geotag", mapOf("folder" to it, "order" to "timeline_only")).done }
    }

    /** The folders of what was sent, without those inside another of them. */
    fun folders(into: String, rels: List<String>): List<String> {
        val all = rels.map { it.substringBeforeLast('/', "") }.distinct().sorted()
        return all.filter { one -> all.none { it != one && (it.isEmpty() || one.startsWith("$it/")) } }
            .map { if (it.isEmpty()) into else it.split('/').fold(into, Backup::join) }
    }
}
