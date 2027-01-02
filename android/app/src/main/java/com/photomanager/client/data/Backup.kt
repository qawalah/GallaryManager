package com.photomanager.client.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import java.io.File
import java.security.MessageDigest

/** One file on the phone that belongs in a backup, and where it goes under the destination. */
data class LocalFile(val file: File, val rel: String, val size: Long, val modified: Long,
                     /** When Android last saw it written to, which nothing can set back. */
                     val changed: Long = 0)

/** What the server confirmed it holds: the file as it was then, and its fingerprint. */
@Serializable
data class Sent(val place: String, val path: String, val size: Long, val modified: Long,
                val sha: String, val rel: String, val changed: Long = 0,
                /** Removed from the phone since. The server still has it. */
                val gone: Boolean = false,
                /** The server was asked, and no longer has it. To be sent again. */
                val lost: Boolean = false)

/** One question about a sent file. `picture` and `text` only where the file itself was not found. */
data class StillAsk(val rel: String, val size: Long, val sha: String,
                    val picture: String = "", val text: String = "")

/** What the server says of what was sent to it. */
data class Checked(val here: List<LocalFile>, val aside: List<LocalFile>, val missing: List<LocalFile>,
                   /** Found by its size and its ends only: safe to call there, not enough to delete by. */
                   val elsewhere: List<LocalFile> = emptyList())

/**
 * What has been sent, one line of JSON for each, added to the end.
 *
 * Kept against the server's id AND the folder, so pointing the backup somewhere
 * new sends everything there. The server is asked as well before the first
 * send, so losing this file costs time and never a second copy.
 *
 * Not asked of the server every time instead, because photos are meant to leave
 * the folder they arrive in: sorting them by date on the NAS must not make the
 * phone send them all again.
 */
class Ledger(private val file: File) {
    private val json = Json { ignoreUnknownKeys = true }
    private val held = HashMap<String, Sent>()
    private val bySha = HashMap<String, Sent>()
    private val byShot = HashMap<String, Sent>()
    private val byName = HashMap<String, ArrayList<Sent>>()

    init {
        if (file.isFile) file.forEachLine { line ->
            // The last line can be half there: the phone stopped while writing it.
            try { json.decodeFromString<Sent>(line).let(::keep) }
            catch (e: Exception) { }
        }
    }

    private fun key(place: String, path: String) = "$place\n$path"

    /** By server and not by folder: a photo is on it wherever it was sent. */
    private fun named(place: String, name: String, size: Long) =
        "${place.substringBefore('|')}\n${name.lowercase()}\n$size"

    private fun keep(s: Sent) {
        val shot = key(s.place, Backup.shot(s.path))
        if (s.lost) {
            held.remove(key(s.place, s.path)); bySha.remove(key(s.place, s.sha))
            if (byShot[shot]?.path == s.path) byShot.remove(shot)
            byName[named(s.place, s.path.substringAfterLast('/'), s.size)]?.removeAll { it.path == s.path }
            return
        }
        if (s.sha.isNotBlank()) bySha[key(s.place, s.sha)] = s
        if (s.place != ARRIVED)
            byName.getOrPut(named(s.place, s.path.substringAfterLast('/'), s.size)) { ArrayList(1) } += s
        if (s.gone) {
            held.remove(key(s.place, s.path))
            if (byShot[shot]?.path == s.path) byShot.remove(shot)
        } else { held[key(s.place, s.path)] = s; byShot[shot] = s }
    }

    @Synchronized fun of(place: String, path: String): Sent? = held[key(place, path)]

    /** The name the server gave another file of the same shot, without its ending. */
    @Synchronized fun shotName(place: String, path: String): String? =
        byShot[key(place, Backup.shot(path))]?.takeIf { it.path != path }?.let { Backup.shot(it.rel) }

    /**
     * Removed from the phone, because the server has it. Its name is free again:
     * a camera that starts its numbers over sends another photo under it, and
     * that one is not an edit of this one.
     */
    @Synchronized fun forget(place: String, path: String) { of(place, path)?.let { add(it.copy(gone = true)) } }

    /** Its copy on the server is gone, so what was written down about it is no longer true. */
    @Synchronized fun lose(place: String, path: String) { of(place, path)?.let { add(it.copy(lost = true)) } }

    @Synchronized fun add(s: Sent) {
        // Stars or a place were written into it between the camera and here. The
        // camera's own file is then on the server too, as this one.
        val came = if (s.gone) null else held[key(ARRIVED, s.path)]
        if (came != null && came.sha != s.sha && bySha[key(s.place, came.sha)] == null)
            write(listOf(came.copy(place = s.place, rel = s.rel, gone = true)))
        write(listOf(s))
    }

    @Synchronized fun addAll(some: List<Sent>) { if (some.isNotEmpty()) write(some) }

    private fun write(some: List<Sent>) {
        some.forEach(::keep)
        file.parentFile?.mkdirs()
        // Starts on a line of its own, whatever the last one was cut down to.
        file.appendText(some.joinToString("") { "\n" + json.encodeToString(it) })
    }

    /** Where these bytes from the camera are now, if they still are. A name of its own is another photo to the camera. */
    @Synchronized fun here(name: String, sha: String): File? =
        bySha[key(ARRIVED, sha)]?.takeIf { !it.gone }?.let { File(it.path) }
            ?.takeIf { it.isFile && sameName(it.name, name) }

    /** Or the name with a number after it, given here because another photo had it. */
    private fun sameName(here: String, sent: String): Boolean {
        if (here.equals(sent, true)) return true
        val stem = sent.substringBeforeLast('.'); val end = sent.removePrefix(stem)
        return here.startsWith(stem + "_", true) && here.endsWith(end, true) && here.length > stem.length + 1 + end.length &&
               here.substring(stem.length + 1, here.length - end.length).all { it.isDigit() }
    }

    /** What came from the camera, as it came: its card holds the same bytes. */
    fun arrived(f: File, sha: String, size: Long) = add(Sent(ARRIVED, f.path, size, 0, sha, ""))

    /** The camera gave it another name a moment later. */
    @Synchronized fun renamed(from: File, to: File) {
        of(ARRIVED, from.path)?.let { addAll(listOf(it.copy(gone = true), it.copy(path = to.path))) }
    }

    /** Everything that server was sent with this name and size, from anywhere. */
    @Synchronized fun like(place: String, name: String, size: Long): List<Sent> =
        byName[named(place, name, size)]?.toList().orEmpty()

    /**
     * Is the file, exactly as it is now, on the server? Asked of every photo each time, so it is not read.
     *
     * The size and the date are not enough: the tools put the date back after
     * writing into a photo, and four stars take as much room as three.
     */
    fun holds(place: String, f: LocalFile): Boolean =
        of(place, f.file.path)?.let {
            it.size == f.size && it.modified == f.modified && it.changed == f.changed
        } == true

    /** The same, by reading all of it. For the moment before the phone's copy is removed. */
    fun sentWhole(place: String, f: LocalFile): Boolean =
        holds(place, f) && of(place, f.file.path)?.sha == Backup.fingerprint(f.file)

    /**
     * A photo that was sent from somewhere it no longer is: sorted into a
     * folder on this phone, or renamed. Its copy on the server is still its copy.
     */
    @Synchronized fun movedFrom(place: String, sha: String): Sent? =
        bySha[key(place, sha)]?.takeIf { it.gone || !File(it.path).exists() }

    /** Is that copy on the server the one of another file still on this phone? Two files here keep a copy each. */
    @Synchronized fun twin(place: String, path: String, sha: String): Boolean =
        bySha[key(place, sha)]?.let { !it.gone && it.path != path && File(it.path).exists() } == true

    private companion object { const val ARRIVED = "arrived" }
}

data class BackupProgress(val done: Int = 0, val total: Int = 0, val now: String = "",
                          val bytes: Long = 0, val allBytes: Long = 0)

data class BackupResult(val sent: Int, val already: Int, val failed: List<Pair<String, String>>,
                        /** Set when it had to give up before the end: the reason, in words. */
                        val stopped: String = "", val offline: Boolean = false,
                        /** Where on the server the new ones went. */
                        val rels: List<String> = emptyList(),
                        /** What became of their locations, in words. */
                        val placed: String = "",
                        /** It had begun when the server went out of reach. */
                        val cut: Boolean = false)

object Backup {
    // The server's own lists (core/photo.py): it refuses anything else.
    private val PHOTOS = setOf("jpg", "jpeg", "jpe", "heic", "heif", "hif", "png", "tif", "tiff", "webp")
    private val RAWS = setOf("arw", "cr2", "cr3", "crw", "nef", "nrw", "raf", "orf", "rw2", "dng", "pef",
                             "srw", "sr2", "srf", "erf", "mrw", "kdc", "dcr", "x3f", "3fr")
    private val VIDEOS = setOf("mp4", "mov", "m4v", "mts", "m2ts", "avi", "mkv", "mpg", "mpeg", "3gp",
                               "webm", "insv", "wmv")
    private val BESIDE = setOf("xmp", "lrv", "thm", "srt", "xml")
    /** Pictures the server does not take. Counted and said, never passed over in silence. */
    private val NOT_TAKEN = setOf("gif", "bmp", "avif", "jxl", "heics", "avifs", "jfif", "gpr", "iiq", "rwl",
                                  "insp", "psd", "3g2", "ts", "vob", "flv")
    /** Larger than this waits until everything else has gone. */
    private const val LARGE = 300_000_000L
    val KINDS get() = PHOTOS + RAWS + VIDEOS + BESIDE

    /** Piles this app put aside, and the bin: decided against, so not backed up. */
    private val LEFT_OUT = setOf("#recycle", "_culled", "_duplicates", "_beforeretime")

    fun wanted(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return !name.startsWith(".") && (ext in PHOTOS || ext in RAWS || ext in VIDEOS || ext in BESIDE)
    }

    /** A photo's kind by its name, as the server's own words for it. */
    fun kindOf(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        in RAWS -> "raw"; in VIDEOS -> "video"; else -> "jpeg"
    }

    /**
     * The path without its ending, which a photo, its RAW, its video and its
     * sidecar share: a.JPG, a.RW2, a.xmp and a.JPG.xmp are all one shot.
     */
    fun shot(path: String): String {
        val dot = path.lastIndexOf('.')
        if (dot <= path.lastIndexOf('/') + 1) return path
        val stem = path.substring(0, dot)
        val beside = path.substring(dot + 1).lowercase() in BESIDE
        return if (beside && wanted(stem.substringAfterLast('/'))) stem.substringBeforeLast('.') else stem
    }

    /**
     * The files of one shot one after another, the photo first. A photo whose
     * name was taken gets a number from the server, and what belongs to it has
     * to be sent under that number.
     */
    fun together(files: List<LocalFile>): List<LocalFile> =
        files.groupBy { shot(it.file.path).lowercase() }.values.flatMap { one -> one.sortedBy {
            when (it.file.extension.lowercase()) { in PHOTOS -> 0; in RAWS -> 1; in VIDEOS -> 2; else -> 3 } } }

    /**
     * The order to send in: oldest first, and the long videos after everything
     * else, the smallest of them first. Android may stop a run after ten
     * minutes, and a video that needs longer takes several runs; at the front
     * it kept every photo behind it on the phone.
     */
    fun order(files: List<LocalFile>): List<LocalFile> {
        val (large, rest) = files.groupBy { shot(it.file.path).lowercase() }.values
            .partition { one -> one.sumOf { it.size } > LARGE }
        return together(rest.flatten()) + together(large.sortedBy { one -> one.sumOf { it.size } }.flatten())
    }

    /** Folders that were chosen and cannot be read now: a card taken out, a folder renamed. */
    fun missing(folders: List<File>): List<File> = folders.filter { !it.isDirectory || it.listFiles() == null }

    /** How many pictures of each kind the server does not take are in these folders. */
    fun passedOver(folders: List<File>): Map<String, Int> = inside(folders)
        .map { it.path }.distinct().map { it.substringAfterLast('.', "").lowercase() }
        .filter { it in NOT_TAKEN }.groupingBy { it }.eachCount()

    private fun inside(folders: List<File>): Sequence<File> = folders.asSequence().flatMap { folder ->
        folder.walkTopDown()
            .onEnter { it == folder || (!it.name.startsWith(".") && it.name.lowercase() !in LEFT_OUT) }
            .filter { it.isFile && !it.name.startsWith(".") } }

    fun isShot(name: String): Boolean = wanted(name) && name.substringAfterLast('.').lowercase() !in BESIDE

    /**
     * Everything to back up under [folders], placed as it is under the first of
     * [tops], the phone's own storage. A card is placed in a folder of its own,
     * because both have a DCIM/Camera.
     * A file touched in the last few seconds is still being written; next time.
     */
    fun scan(folders: List<File>, tops: List<File>, now: Long = System.currentTimeMillis()): List<LocalFile> {
        val seen = HashSet<String>()
        return folders.flatMap { folder ->
            inside(listOf(folder))
                .filter { wanted(it.name) && seen.add(it.path) }
                .map { LocalFile(it, placed(it, folder, tops), it.length(), it.lastModified(), changed(it)) }
                .filter { it.size > 0 && now - it.modified !in 0..4000 }
                .toList()
        }.sortedBy { it.modified }
    }

    private fun placed(f: File, folder: File, tops: List<File>): String {
        val n = tops.indexOfFirst { f.startsWith(it) }
        val rel = f.relativeTo(if (n < 0) folder else tops[n]).invariantSeparatorsPath
        return when { n <= 0 -> rel; n == 1 -> "SD card/$rel"; else -> "SD card $n/$rel" }
    }

    internal fun changed(f: File): Long = try {
        (java.nio.file.Files.getAttribute(f.toPath(), "unix:ctime") as java.nio.file.attribute.FileTime).toMillis()
    } catch (e: Exception) { 0 }              // not every storage keeps one

    fun due(all: List<LocalFile>, ledger: Ledger, place: String) = all.filterNot { ledger.holds(place, it) }

    fun fingerprint(f: File): String = fingerprint(f.inputStream())

    fun fingerprint(from: java.io.InputStream): String {
        val d = MessageDigest.getInstance("SHA-256")
        from.use { s ->
            val block = ByteArray(1 shl 18)
            while (true) { val n = s.read(block); if (n < 0) break; d.update(block, 0, n) }
        }
        return hex(d.digest())
    }

    /**
     * The fingerprint of a JPEG's picture, without the header the tools write
     * stars and places into; the server finds the same place in `scan_start`
     * (core/jpegseg.py). "" for anything that is not a JPEG it can walk.
     */
    fun picture(f: File): String {
        java.io.RandomAccessFile(f, "r").use { r ->
            val size = r.length()
            if (size < 4 || r.readUnsignedShort() != 0xFFD8) return ""
            var at = 2L
            while (at + 3 < size) {
                r.seek(at)
                if (r.readUnsignedByte() != 0xFF) return ""
                val marker = r.readUnsignedByte()
                if (marker == 0x01 || marker in 0xD0..0xD8) { at += 2; continue }
                if (marker == 0xD9) return ""
                if (marker == 0xDA) {
                    r.seek(at)
                    val d = MessageDigest.getInstance("SHA-256")
                    val block = ByteArray(1 shl 18)
                    while (true) { val n = r.read(block); if (n < 0) break; d.update(block, 0, n) }
                    return hex(d.digest())
                }
                val length = r.readUnsignedShort()
                if (length < 2 || at + 2 + length > size) return ""
                at += 2 + length
            }
        }
        return ""
    }

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    /**
     * Ask the server about files the ledger calls sent. Null from a server that
     * cannot answer. Nothing is written down here: what is missing is for a
     * person to decide about, who may have deleted it there on purpose.
     */
    suspend fun check(api: Api, into: String, place: String, files: List<LocalFile>, ledger: Ledger,
                      tell: (Int) -> Unit = {}): Checked? {
        val here = ArrayList<LocalFile>(); val aside = ArrayList<LocalFile>(); val missing = ArrayList<LocalFile>()
        var done = 0
        for (part in pieces(files.filter { ledger.holds(place, it) })) {
            val asks = part.map { f -> ledger.of(place, f.file.path).let { StillAsk(it?.rel ?: f.rel, f.size, it?.sha.orEmpty()) } }
            val said = still(api, into, part, asks) ?: return null
            part.forEachIndexed { i, f ->
                when (said[i]) { "here" -> here += f; "aside" -> aside += f; else -> missing += f } }
            done += part.size; tell(done)
        }
        // Sorted into another tree or renamed by hand: the same question a card asks.
        val found = missing.chunked(ASKED).flatMap { (elsewhere(api, into, it) ?: emptyMap()).keys }.toSet()
        return Checked(here, aside, missing - found, missing.filter { it in found })
    }

    /** A file here, read the way a card's are. */
    private class Here(private val f: LocalFile) : CardFile(f.rel, f.size, f.modified) {
        override fun open() = f.file.inputStream()
        override fun piece(from: Long, many: Int) = java.io.RandomAccessFile(f.file, "r").use { r ->
            r.seek(from); ByteArray(many).also { r.readFully(it) } }
        override fun there() = f.file.exists()
    }

    /**
     * Where on the server these are already, whatever folder and name they have
     * there: its library, RAW, video and inbox trees, and what was culled.
     *
     * Cheap on both sides. The server lists its trees and compares sizes, and
     * only for a file of the same size do both read its first and last
     * megabyte. Null from a server before 4.4.0, which cannot say.
     */
    private suspend fun elsewhere(api: Api, into: String, files: List<LocalFile>): Map<LocalFile, String>? {
        val shots = files.filter { isShot(it.file.name) }
        if (shots.isEmpty()) return emptyMap()
        val seen = try { api.uploadKnown(into, shots.map { Asked(it.file.name, it.size) }) }
            catch (e: ApiError) { if (e.code == 404) return null; throw e }
        val out = HashMap<LocalFile, String>()
        shots.forEachIndexed { i, f ->
            val prints = seen.getOrNull(i)?.prints.orEmpty()
            if (prints.isNotEmpty()) try { prints[Here(f).quick()]?.let { out[f] = it } }
                catch (e: java.io.IOException) { }       // said when it is sent
        }
        return out
    }

    /** A path under [into] as the server writes it, or null for one that is somewhere else. */
    private fun under(into: String, path: String): String? {
        val top = into.replace('\\', '/').trimEnd('/') + "/"
        return path.replace('\\', '/').takeIf { it.startsWith(top) }?.removePrefix(top)
    }

    /**
     * What to call a copy found at [path]. Outside the folder for backups it
     * keeps the name it has there, which is what `still` looks for in the library.
     */
    private fun called(into: String, f: LocalFile, path: String): String = under(into, path)
        ?: (f.rel.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" } +
            path.replace('\\', '/').substringAfterLast('/'))

    private const val ASKED = 200

    private suspend fun still(api: Api, into: String, files: List<LocalFile>, asks: List<StillAsk>): List<String>? {
        val said = api.uploadStill(into, asks)?.toMutableList() ?: return null
        // Not there as it was sent. It may have been rated there since, which
        // takes reading the phone's own copy to say, so only these are read.
        val again = files.indices.filter { said[it].isEmpty() }.mapNotNull { i ->
            val f = files[i].file
            try {
                when (f.extension.lowercase()) {
                    "jpg", "jpeg", "jpe" -> picture(f).takeIf { it.isNotEmpty() }?.let { i to asks[i].copy(picture = it) }
                    "xmp" -> if (f.length() > 1_000_000) null else i to asks[i].copy(text = f.readText())
                    else -> null
                }
            } catch (e: java.io.IOException) { null }
        }
        if (again.isNotEmpty())
            api.uploadStill(into, again.map { it.second })?.forEachIndexed { n, word -> said[again[n].first] = word }
        return said
    }

    /**
     * Which of the sent files may leave the phone: those the server has now, in
     * shots it has all of. A sidecar left behind would belong to nothing, and a
     * photo gone while its RAW stays is half a shot.
     */
    fun removable(all: List<LocalFile>, here: List<LocalFile>): List<LocalFile> {
        val sure = here.map { it.file.path }.toSet()
        return all.groupBy { shot(it.file.path).lowercase() }.values
            .filter { one -> one.all { it.file.path in sure } }.flatten()
    }

    /** In pieces the server can read through in the time a request may take. */
    fun pieces(files: List<LocalFile>, many: Int = 200, bytes: Long = 1_000_000_000): List<List<LocalFile>> {
        val out = ArrayList<List<LocalFile>>()
        var now = ArrayList<LocalFile>(); var held = 0L
        for (f in files) {
            if (now.isNotEmpty() && (now.size >= many || held + f.size > bytes)) {
                out += now; now = ArrayList(); held = 0
            }
            now += f; held += f.size
        }
        if (now.isNotEmpty()) out += now
        return out
    }

    /** A folder and a name, spelled the way that server spells paths. */
    fun join(base: String, name: String): String {
        val sep = if ('\\' in base && '/' !in base) "\\" else "/"
        return base.trimEnd('/', '\\') + sep + name
    }

    /** Shorter than this is sent again quicker than it is asked about. */
    const val LONG = 16L * 1024 * 1024

    /**
     * One file to the server. A long one goes on from what the server kept of
     * it when it was cut off; the fingerprint is of the whole file either way,
     * so parts that do not fit are refused there and it goes from the start.
     */
    suspend fun deliver(api: Api, into: String, rel: String, modified: Long, size: Long, sha: String, replaces: String,
                        open: () -> java.io.InputStream, broken: () -> Boolean): kotlinx.serialization.json.JsonObject {
        val from = if (size < LONG) null else api.uploadHeld(into, rel, size, sha)
        suspend fun send(at: Long?) = api.upload(into, rel, modified, From(open, size, at ?: 0), sha, replaces, at, broken)
        return try { send(from) } catch (e: ApiError) {
            if (e.code == 409 && (from ?: 0) > 0) send(0) else throw e
        }
    }

    /** A file from one byte of it to its end. */
    class From(private val open: () -> java.io.InputStream, private val size: Long, private val at: Long) : okhttp3.RequestBody() {
        override fun contentType() = "application/octet-stream".toMediaType()
        override fun contentLength() = size - at
        override fun writeTo(sink: okio.BufferedSink) {
            open().use { s ->
                var skip = at
                while (skip > 0) {
                    val n = s.skip(skip)
                    if (n > 0) skip -= n
                    else if (s.read() < 0) throw java.io.IOException("it is shorter than it was")
                    else skip--
                }
                val block = ByteArray(1 shl 18)
                while (true) { val n = s.read(block); if (n < 0) break; sink.write(block, 0, n) }
            }
        }
    }

    /**
     * Send what is due, in [order], and only what the server has nowhere yet:
     * it is asked a batch at a time, just before that batch goes. Each file is
     * written down the moment the server confirms it, so stopping anywhere
     * costs at most the file in hand.
     */
    suspend fun send(
        api: Api, into: String, place: String, files: List<LocalFile>, ledger: Ledger,
        stopped: () -> Boolean = { false }, tell: suspend (BackupProgress) -> Unit = {},
    ): BackupResult {
        var sent = 0; var already = 0; var bytes = 0L; var inARow = 0; var last = ""
        val failed = ArrayList<Pair<String, String>>(); val rels = ArrayList<String>()
        fun end(why: String = "", lost: Boolean = false) = BackupResult(sent, already, failed, why, offline = lost, rels = rels, cut = lost)
        val all = files.sumOf { it.size }
        try {
            val there = HashMap<String, Map<String, String>>()
            val found = HashMap<LocalFile, String>()
            // Stars and develop settings in a sidecar have to land beside their
            // photo, so such a shot is not split between two folders.
            val marked = files.filter { it.file.extension.equals("xmp", true) }.mapTo(HashSet()) { shot(it.file.path).lowercase() }
            val line = order(files)
            for ((i, f) in line.withIndex()) {
                if (i % ASKED == 0) {
                    if (stopped()) return end("Stopped.")
                    val new = line.subList(i, minOf(i + ASKED, line.size)).filter { ledger.of(place, it.file.path) == null }
                    val got = elsewhere(api, into, new)
                    got?.filterTo(found) { (f, at) -> under(into, at) != null || shot(f.file.path).lowercase() !in marked }
                    // What that does not cover: sidecars, and everything on an older server.
                    for (part in pieces(if (got == null) new else new.filterNot { isShot(it.file.name) }))
                        there += api.uploadHave(into, part)
                }
                if (stopped()) return end("Stopped.")
                tell(BackupProgress(i, files.size, f.file.name, bytes, all))
                try {
                    val sha = fingerprint(f.file)
                    val before = ledger.of(place, f.file.path)
                    val at = found[f]?.takeUnless { ledger.twin(place, f.file.path, sha) }
                    // Written down once is not there now. A server that can say is asked.
                    val moved = (if (before == null && at == null) ledger.movedFrom(place, sha) else null)?.takeIf {
                        still(api, into, listOf(f), listOf(StillAsk(it.rel, f.size, sha)))?.first() != "" }
                    val rel = when {
                        // Only its date moved, or the server has it already.
                        before?.sha == sha -> { already++; before.rel }
                        at != null -> { already++; called(into, f, at) }
                        there[f.rel]?.get(sha) != null -> { already++; there.getValue(f.rel).getValue(sha) }
                        moved != null -> { already++; moved.rel }
                        else -> {
                            val shot = ledger.shotName(place, f.file.path)
                            val rel = before?.rel ?: if (shot == null) f.rel else
                                shot + f.file.path.removePrefix(shot(f.file.path))
                            val got = deliver(api, into, rel, f.modified, f.size, sha, before?.sha.orEmpty(), { f.file.inputStream() }) {
                                // A file that grew or went while it was read breaks the request the
                                // same way a lost network does. It is the file that has to wait.
                                f.file.length() != f.size || f.file.lastModified() != f.modified }
                            if (got.str("sha256") != sha)
                                throw ApiError("the server did not confirm it")
                            if (got.str("status") == "same") already++ else { sent++; rels += got.str("rel").ifBlank { rel } }
                            if (got.bool("left_out"))
                                failed += f.file.name to "the server's copy has other edits, so only its marks were joined"
                            got.str("rel").ifBlank { rel }
                        }
                    }
                    ledger.add(Sent(place, f.file.path, f.size, f.modified, sha, rel, f.changed))
                    inARow = 0
                } catch (e: ApiError) {
                    if (e.code == 0 || e.needsPassword) throw e
                    failed += f.file.name to (e.message ?: "not sent")
                    // One odd file is skipped. The same answer five times over is
                    // a server with a problem, and it has said which.
                    inARow = if (e.message == last) inARow + 1 else 1
                    last = e.message.orEmpty()
                    if (inARow >= 5) return end(e.message.orEmpty())
                } catch (e: java.io.IOException) {
                    failed += f.file.name to "it changed or was removed while it was being sent"
                }
                bytes += f.size
            }
            tell(BackupProgress(files.size, files.size, "", all, all))
            return end()
        } catch (e: ApiError) {
            return end(e.message.orEmpty(), lost = e.code == 0)
        }
    }
}
