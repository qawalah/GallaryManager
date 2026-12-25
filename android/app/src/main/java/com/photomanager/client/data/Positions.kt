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

    /** All of it, no more than one a minute: for the library on this phone, never for a server. */
    @Synchronized fun everything(): List<String> = lines().sorted().distinctBy { it.substring(0, 16) }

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

/** One day of the phone's Timeline: how much is known of it, and the way it went. */
data class PlaceDay(val day: LocalDate, val photos: Int, val written: Int, val from: String, val to: String,
                    val km: Double, val path: List<Pair<Double, Double>>)

/** Where the phone was, from the photos it took and from what it wrote down (`pm_phone.days`). */
data class PhoneTimeline(val photos: Int = 0, val written: Int = 0, val first: LocalDate? = null, val total: Int = 0,
                         val days: List<PlaceDay> = emptyList(),
                         /** Every day there is, oldest first; [days] describes only the newest. */
                         val all: List<LocalDate> = emptyList(),
                         /** How many positions each of [all] has. */
                         val counts: List<Int> = emptyList()) {
    companion object {
        fun read(o: kotlinx.serialization.json.JsonObject): PhoneTimeline {
            fun day(s: String) = try { LocalDate.parse(s) } catch (e: Exception) { null }
            fun num(e: Any?) = (e as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull()
            return PhoneTimeline(o.int("photos"), o.int("written"), day(o.str("first")), o.int("total"),
                o.list("days").mapNotNull { d ->
                    PlaceDay(day(d.str("day")) ?: return@mapNotNull null, d.int("photos"), d.int("written"),
                             d.str("from"), d.str("to"), num(d["km"]) ?: 0.0,
                             (d["path"] as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { p ->
                                 val at = p as? kotlinx.serialization.json.JsonArray ?: return@mapNotNull null
                                 (num(at.getOrNull(0)) ?: return@mapNotNull null) to (num(at.getOrNull(1)) ?: return@mapNotNull null)
                             })
                }, (o["all"] as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { e ->
                    (e as? kotlinx.serialization.json.JsonPrimitive)?.content?.let(::day) },
                (o["counts"] as? kotlinx.serialization.json.JsonArray).orEmpty().map { num(it)?.toInt() ?: 0 })
        }
    }
}

/** What came of adding locations to photos that just arrived. */
data class Placed(val done: Int, val left: Int, val why: String) {
    val words get() = when {
        done == 0 && left == 0 -> ""
        left == 0 -> "$done got a location."
        else -> (if (done > 0) "$done got a location, $left did not. " else "None of $left got a location. ") + why
    }
}

/** Putting locations into photos that are on a server already, with that server's own Geotag. */
object Placing {
    /**
     * Into photos on this phone, folder by folder, from what the phone wrote
     * down and then from its own photos. It says what it could not do: this
     * step ran for a week without a word on phones where it had nothing to go by.
     */
    suspend fun here(api: Api, folders: List<String>): Placed {
        var done = 0; var left = 0; val why = LinkedHashSet<String>()
        for (f in folders) {
            var seen: PlanView? = null
            val got = try { Tools.runNow(api, "geotag", mapOf("folder" to f, "order" to "timeline")) { seen = it } }
                catch (e: ApiError) {
                    if (seen?.blocked.isNullOrBlank()) throw e
                    why += "This phone has no positions yet: none written down, and no photo of its own with a location."
                    left += Backup.scan(listOf(java.io.File(f)), listOf(java.io.File(f)), 0).count { Backup.isShot(it.file.name) }
                    continue
                }
            done += got.done
            val missed = seen?.skipped.orEmpty().map { it.second }.filterNot { it.startsWith("already has") || it.startsWith("its own location") }
            left += missed.size + got.failed
            if (missed.any { it.startsWith("nothing within") })
                why += seen?.notes?.filter { it.startsWith("The closest position") || it.startsWith("There is no position") || it.startsWith("A camera clock") }
                    ?.joinToString(" ")?.ifBlank { null } ?: "No position within an hour of them."
            if (missed.any { it.startsWith("no capture time") }) why += "Some have no date in them."
            if (got.failed > 0) why += got.details.firstOrNull() ?: "Some could not be written."
        }
        return Placed(done, left, why.joinToString(" "))
    }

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
