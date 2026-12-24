package com.photomanager.client.data

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/** When a photo was taken, "2026-12-20 14:03:07", and by which camera. */
data class Shot(val taken: String, val camera: String)

data class Asked(val name: String, val size: Long, val shot: Shot? = null)
/** `prints`: each fingerprint found, and the path it was found at. */
data class Seen(val prints: Map<String, String>, val named: Boolean, val shot: String)

/**
 * A photo on something plugged into the phone: a card in a reader, a drive, or
 * the camera itself over its cable. Read where it is; nothing is copied to the
 * phone first and nothing is ever written to the card.
 */
abstract class CardFile(val rel: String, val size: Long, val modified: Long) {
    val name get() = rel.substringAfterLast('/')

    @Throws(IOException::class) abstract fun open(): InputStream

    /** A piece of it, or null when it can only be read from the beginning. */
    open fun piece(from: Long, many: Int): ByteArray? = null

    /** When it was taken, by its own word. */
    open fun shot(): Shot? = null

    /** Is the card still there? */
    abstract fun there(): Boolean

    /** Done with it: whatever had to be fetched to read it can go. */
    open fun close() {}

    /** As core/whereis.py makes it: the size, the first megabyte and the last. */
    fun quick(): String {
        val d = MessageDigest.getInstance("SHA-256")
        d.update(size.toString().toByteArray())
        val tail = maxOf(EDGE, size - EDGE)
        val head = piece(0, minOf(size, EDGE).toInt())
        val end = if (head == null || size <= EDGE) null else piece(tail, (size - tail).toInt())
        if (head != null && (size <= EDGE || end != null)) { d.update(head); end?.let(d::update) }
        else open().use { s ->
            val block = ByteArray(1 shl 16); var at = 0L
            while (true) {
                val n = s.read(block); if (n < 0) break
                for ((a, b) in listOf(0L to minOf(size, EDGE), tail to size)) {
                    val lo = maxOf(a, at); val hi = minOf(b, at + n)
                    if (lo < hi) d.update(block, (lo - at).toInt(), (hi - lo).toInt())
                }
                at += n
            }
        }
        return d.digest().joinToString("") { "%02x".format(it) }
    }

    companion object { const val EDGE = 1024L * 1024 }
}

/** What a card holds that the server does not. */
data class Look(val all: List<CardFile> = emptyList(), val new: List<CardFile> = emptyList(),
                /** For a shot sent in part before: the name the server gave it. */
                val stems: Map<String, String> = emptyMap(),
                /** False when the server is too old to be asked: only this phone's record was. */
                val asked: Boolean = true,
                /** Sent once, and not found on the server now. Deleted there on purpose, or not: a person says. */
                val gone: List<CardFile> = emptyList()) {
    /** Those too, then. */
    fun again() = copy(new = new + gone, gone = emptyList())
}

/**
 * Backing up a camera's card straight to the server, and only what is not there.
 *
 * A card has no places to go by: it is formatted, its folders and its numbers
 * start again, and half of it may have come over Wi-Fi already. So a photo is
 * looked for by what it is, on the server, which knows what came from a
 * computer or another phone, sorted, renamed or rated since. The phone's own
 * record says what was sent once, which is not the same as being there: a card
 * is formatted on the strength of this answer.
 *
 * In doubt it is new. A photo sent twice is a nuisance; one wrongly said to be
 * safe is lost when the card is formatted.
 */
object Card {
    /** Small pictures a camera keeps for its own screen, and folders that are not photos. */
    private val NOT_PHOTOS = setOf("thmbnl", "lost.dir", "android", "misc", "system volume information",
                                   "\$recycle.bin", "#recycle")

    fun enters(folder: String) = !folder.startsWith(".") && folder.lowercase() !in NOT_PHOTOS

    /** Where it goes under the destination: as on the card, without the DCIM they all start with. */
    fun place(path: String): String =
        path.trimStart('/').let { if (it.startsWith("DCIM/", ignoreCase = true)) it.substring(5) else it }

    /** Read once while the app runs: the same card is looked at after every sending. */
    private val prints = java.util.concurrent.ConcurrentHashMap<String, String>()
    private fun quick(f: CardFile) = prints.getOrPut("${f.rel}|${f.size}|${f.modified}") { f.quick() }

    private fun shotOf(f: CardFile) = Backup.shot(f.rel).lowercase()

    /** Cards keep time to two seconds. */
    private fun sameTime(a: Long, b: Long) = a != 0L && kotlin.math.abs(a - b) <= 2000

    private fun written(place: String, f: CardFile, sha: String, rel: String) =
        Sent(place, "card/${f.rel}", f.size, f.modified, sha, rel)

    suspend fun look(api: Api, into: String, place: String, files: List<CardFile>, ledger: Ledger,
                     canAsk: Boolean, stopped: () -> Boolean = { false },
                     tell: suspend (Int, Int) -> Unit = { _, _ -> }): Look {
        val shots = files.filter { Backup.isShot(it.name) && it.size > 0 }
        val known = HashMap<CardFile, String>()          // and its name there, if this phone gave it one
        val here = HashSet<CardFile>()                   // found on the server just now
        for (f in shots) {
            val was = ledger.like(place, f.name, f.size).lastOrNull { sameTime(it.modified, f.modified) }
            if (was != null) known[f] = was.rel.takeIf { was.place == place }.orEmpty()
        }
        val ask = if (canAsk) shots else shots.filter { it !in known }
        var done = shots.size - ask.size
        tell(done, shots.size)
        for ((nth, part) in ask.chunked(100).withIndex()) {
            if (stopped()) throw IOException("Stopped.")
            val found = ArrayList<Sent>()
            val seen = if (canAsk) api.uploadKnown(into, part.map { Asked(it.name, it.size) }, fresh = nth == 0) else emptyList()
            val again = ArrayList<Pair<CardFile, Shot>>()
            for ((i, f) in part.withIndex()) {
                val s = seen.getOrNull(i)
                fun found() { here += f; if (f !in known) { found += written(place, f, "", ""); known[f] = "" } }
                try {
                    when {
                        s != null && s.prints.isNotEmpty() && quick(f) in s.prints -> found()
                        s != null && s.named -> f.shot()?.let { again += f to it }
                    }
                    // The same name and size as something sent before, at another
                    // time by the card's clock: over Wi-Fi, or a card that is read
                    // another way today. Only then is all of it worth reading.
                    if (f !in known) {
                        val like = ledger.like(place, f.name, f.size).filter { it.sha.isNotBlank() }
                        if (like.isNotEmpty()) {
                            val sha = Backup.fingerprint(f.open())
                            like.firstOrNull { it.sha == sha }?.let { was ->
                                val rel = was.rel.takeIf { was.place == place }.orEmpty()
                                found += written(place, f, sha, rel); known[f] = rel
                            }
                        }
                    }
                } catch (e: IOException) {
                    if (!f.there()) throw IOException(PULLED)
                    // One photo that cannot be read is said when it is sent.
                } finally { f.close() }
            }
            val asked = again.filter { it.first !in here }
            if (asked.isNotEmpty())
                api.uploadKnown(into, asked.map { (f, s) -> Asked(f.name, f.size, s) }).forEachIndexed { i, s ->
                    val f = asked.getOrNull(i)?.first
                    if (f != null && s.shot.isNotBlank()) {
                        here += f
                        if (f !in known) { found += written(place, f, "", ""); known[f] = "" }
                    }
                }
            // Written down, so that the next look at this card reads none of it.
            ledger.addAll(found)
            done += part.size
            tell(done, shots.size)
        }
        val new = shots.filter { it !in known }
        // What a camera puts beside a photo goes with it, and is not counted.
        val beside = files.filterNot { Backup.isShot(it.name) }.groupBy(::shotOf)
        fun whole(some: List<CardFile>) = some + some.map(::shotOf).toSet().flatMap { beside[it].orEmpty() }
        return Look(shots, whole(new),
                    known.filter { it.value.isNotBlank() }.entries.associate { (f, rel) -> shotOf(f) to Backup.shot(rel) },
                    asked = canAsk, gone = if (canAsk) whole(shots.filter { it in known && it !in here }) else emptyList())
    }

    const val PULLED = "The card or camera was disconnected. Connect it and check again: it goes on where it stopped."

    /** Oldest first, the files of a shot together and under one name. */
    suspend fun send(api: Api, into: String, place: String, look: Look, ledger: Ledger,
                     stopped: () -> Boolean = { false }, tell: suspend (BackupProgress) -> Unit = {}): BackupResult {
        var sent = 0; var already = 0; var bytes = 0L; var inARow = 0
        val failed = ArrayList<Pair<String, String>>()
        val all = look.new.sumOf { it.size }
        val stems = HashMap(look.stems); val rels = ArrayList<String>()
        val order = look.new.sortedBy { it.modified }.groupBy(::shotOf).values.flatMap { one ->
            one.sortedBy { f -> when { !Backup.isShot(f.name) -> 3; Backup.kindOf(f.name) == "jpeg" -> 0
                                       Backup.kindOf(f.name) == "raw" -> 1; else -> 2 } } }
        fun end(why: String = "", offline: Boolean = false) = BackupResult(sent, already, failed, why, offline, rels)
        for ((i, f) in order.withIndex()) {
            if (stopped()) return end("Stopped.")
            tell(BackupProgress(i, order.size, f.name, bytes, all))
            try {
                val sha = Backup.fingerprint(f.open())
                val rel = stems[shotOf(f)]?.let { it + f.rel.removePrefix(Backup.shot(f.rel)) } ?: f.rel
                val got = api.upload(into, rel, f.modified, body(f), sha) { !f.there() }
                if (got.str("sha256") != sha) throw ApiError("the server did not confirm it")
                val named = got.str("rel").ifBlank { rel }
                if (got.str("status") == "same") already++ else { sent++; rels += named }
                stems[shotOf(f)] = Backup.shot(named)
                ledger.add(written(place, f, sha, named))
                inARow = 0
            } catch (e: ApiError) {
                if (e.code == 0 || e.needsPassword) return end(e.message.orEmpty(), offline = e.code == 0)
                failed += f.name to (e.message ?: "not sent")
                if (++inARow >= 5) return end(e.message.orEmpty())
            } catch (e: IOException) {
                if (!f.there()) return end(PULLED)
                failed += f.name to (e.message ?: "it could not be read")
                if (++inARow >= 5) return end("The card could not be read.")
            } finally { f.close() }
            bytes += f.size
        }
        tell(BackupProgress(order.size, order.size, "", all, all))
        return end()
    }

    private fun body(f: CardFile) = object : RequestBody() {
        override fun contentType() = "application/octet-stream".toMediaType()
        override fun contentLength() = f.size
        override fun writeTo(sink: BufferedSink) {
            f.open().use { s ->
                val block = ByteArray(1 shl 18)
                while (true) { val n = s.read(block); if (n < 0) break; sink.write(block, 0, n) }
            }
        }
    }
}
