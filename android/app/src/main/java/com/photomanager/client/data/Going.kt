package com.photomanager.client.data

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject

/**
 * Says to the server how far a batch is, so that its own page shows it too.
 *
 * A courtesy: nothing waits for it, and a server too old to listen, or one that
 * will not, is told nothing more. The photos go either way.
 */
class Telling(private val api: Api, private val into: String, private val what: String,
              private val clock: () -> Long = System::currentTimeMillis) {
    private var deaf = false
    private var last = 0L

    init { api.batch = java.util.UUID.randomUUID().toString() }

    /** Once a second is as often as anybody can read it. */
    suspend fun at(p: BackupProgress) {
        if (clock() - last < 1000) return
        last = clock()
        say { api.sending(into, what, p) }
    }

    suspend fun end(p: BackupProgress, r: BackupResult) { if (!r.offline) say { api.sending(into, what, p, r) } }

    private suspend fun say(it: suspend () -> Unit) {
        if (deaf) return
        try { it() } catch (e: CancellationException) { throw e }
        // Out of reach for a moment is not a no: it is told again with the next file.
        catch (e: ApiError) { deaf = e.code != 0 } catch (e: Exception) { deaf = true }
    }
}

/** One thing the server is doing. [stops] is whether Stop works on it from here. */
data class Job(val title: String, val note: String, val id: String, val running: Boolean,
               val done: Int = 0, val total: Int = 0, val stops: Boolean = false)

/** What `/api/jobs` says, in the words of the Runs page. */
object Going {
    private fun line(vararg bits: String) = bits.filter { it.isNotBlank() }.joinToString("  ·  ")
    private fun count(o: JsonObject): String {
        val n = o.long("done"); val all = o.long("total")
        return if (all > 0) "$n of $all" else if (n > 0) "$n ${if (n == 1L) "file" else "files"}" else ""
    }
    private fun from(o: JsonObject) = o.str("device").let { if (it.isBlank()) "" else "from $it" }
    fun speed(n: Long) = Words.readableSize(n).ifBlank { "0 KB" } + "/s"

    fun jobs(got: JsonObject): List<Job> =
        got.list("running").map {
            Job(it.str("title"), line(from(it), count(it), it.str("cost").ifBlank { "running" }), it.str("id"), true,
                it.long("done").toInt(), it.long("total").toInt(), stops = true)
        } + got.list("doing").map {
            val title = when (it.str("kind")) {
                "sending" -> "Receiving: " + it.str("what").ifBlank { "Photos" }
                "files" -> if (it.bool("move")) "Moving files" else "Copying files"
                "index" -> if (it.long("reading") > 0) "Reading the library" else "Looking for changes in the library"
                else -> it.str("title")
            }
            val pace = it.long("speed").let { s -> if (s > 0) speed(s) else "" }
            Job(title, line(from(it), count(it), it.str("now"), pace), it.str("id"), true,
                it.long("done").toInt(), it.long("total").toInt())
        } + got.list("sent").map {
            fun n(key: String, words: String) = it.long(key).let { n -> if (n > 0) "$n $words" else "" }
            Job("Received: " + it.str("what").ifBlank { "Photos" },
                line(from(it), n("saved", "new"), n("same", "here already"), n("failed", "not sent"),
                     if (it.str("why") == "lost") "The phone stopped answering" else it.str("why")), it.str("id"), false)
        } + got.list("ended").map {
            Job(it.str("title"), it.str("says").ifBlank { "finished" }, it.str("id"), false)
        }

    /** The disk now, and whose work it is. Empty where the server does not know. */
    fun disk(got: JsonObject): List<String> {
        val d = got["disk"] as? JsonObject ?: return emptyList()
        fun of(key: String): Long? = (d[key] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull()
        val read = of("read"); val write = of("write")
        if (read == null || write == null) return emptyList()
        val mine = (of("app_read") ?: return listOf("Disk: reading ${speed(read)}, writing ${speed(write)}")) + (of("app_write") ?: 0)
        return listOf("Disk: reading ${speed(read)}, writing ${speed(write)}",
                      "Gallery Manager ${speed(mine)}, other programs ${speed((read + write - mine).coerceAtLeast(0))}")
    }
}
