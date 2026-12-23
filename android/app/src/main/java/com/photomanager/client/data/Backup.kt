package com.photomanager.client.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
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
                val gone: Boolean = false)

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
                        val placed: String = "")

object Backup {
    // The server's own lists (core/photo.py): it refuses anything else.
    private val PHOTOS = setOf("jpg", "jpeg", "jpe", "heic", "heif", "png", "tif", "tiff", "webp")
    private val RAWS = setOf("arw", "cr2", "cr3", "crw", "nef", "nrw", "raf", "orf", "rw2", "dng", "pef",
                             "srw", "sr2", "srf", "erf", "mrw", "kdc", "dcr", "x3f", "3fr")
    private val VIDEOS = setOf("mp4", "mov", "m4v", "mts", "m2ts", "avi", "mkv", "mpg", "mpeg", "3gp",
                               "webm", "insv", "wmv")
    private val BESIDE = setOf("xmp", "lrv", "thm", "srt", "xml")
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
            folder.walkTopDown()
                .onEnter { it == folder || (!it.name.startsWith(".") && it.name.lowercase() !in LEFT_OUT) }
                .filter { it.isFile && wanted(it.name) && seen.add(it.path) }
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

    private fun changed(f: File): Long = try {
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
        return d.digest().joinToString("") { "%02x".format(it) }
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

    /**
     * Send what is due, oldest first. Each file is written down the moment the
     * server confirms it, so stopping anywhere costs at most the file in hand.
     */
    suspend fun send(
        api: Api, into: String, place: String, files: List<LocalFile>, ledger: Ledger,
        stopped: () -> Boolean = { false }, tell: suspend (BackupProgress) -> Unit = {},
    ): BackupResult {
        var sent = 0; var already = 0; var bytes = 0L; var inARow = 0
        val failed = ArrayList<Pair<String, String>>()
        val all = files.sumOf { it.size }
        try {
            val new = files.filter { ledger.of(place, it.file.path) == null }
            val there = HashMap<String, Map<String, String>>()
            for (part in pieces(new)) {
                if (stopped()) return BackupResult(0, 0, failed, "Stopped.")
                there += api.uploadHave(into, part)
            }
            for ((i, f) in together(files).withIndex()) {
                if (stopped()) return BackupResult(sent, already, failed, "Stopped.")
                tell(BackupProgress(i, files.size, f.file.name, bytes, all))
                try {
                    val sha = fingerprint(f.file)
                    val before = ledger.of(place, f.file.path)
                    val moved = if (before == null) ledger.movedFrom(place, sha) else null
                    val rel = when {
                        // Only its date moved, or the server has it already.
                        before?.sha == sha -> { already++; before.rel }
                        there[f.rel]?.get(sha) != null -> { already++; there.getValue(f.rel).getValue(sha) }
                        moved != null -> { already++; moved.rel }
                        else -> {
                            val shot = ledger.shotName(place, f.file.path)
                            val rel = before?.rel ?: if (shot == null) f.rel else
                                shot + f.file.path.removePrefix(shot(f.file.path))
                            val got = api.upload(into, rel, f, sha, before?.sha.orEmpty())
                            if (got.str("sha256") != sha)
                                throw ApiError("the server did not confirm it")
                            sent++
                            got.str("rel").ifBlank { rel }
                        }
                    }
                    ledger.add(Sent(place, f.file.path, f.size, f.modified, sha, rel, f.changed))
                    inARow = 0
                } catch (e: ApiError) {
                    if (e.code == 0 || e.needsPassword) throw e
                    failed += f.file.name to (e.message ?: "not sent")
                    // One odd file is skipped. Five one after another is a
                    // server with a problem, and it has said which.
                    if (++inARow >= 5) return BackupResult(sent, already, failed, e.message.orEmpty())
                } catch (e: java.io.IOException) {
                    failed += f.file.name to "it changed or was removed while it was being sent"
                }
                bytes += f.size
            }
            tell(BackupProgress(files.size, files.size, "", all, all))
            return BackupResult(sent, already, failed)
        } catch (e: ApiError) {
            return BackupResult(sent, already, failed, e.message.orEmpty(), offline = e.code == 0)
        }
    }
}
