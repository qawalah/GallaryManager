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
                val sha: String, val rel: String, val changed: Long = 0)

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

    init {
        if (file.isFile) file.forEachLine { line ->
            // The last line can be half there: the phone stopped while writing it.
            try { json.decodeFromString<Sent>(line).let(::keep) }
            catch (e: Exception) { }
        }
    }

    private fun key(place: String, path: String) = "$place\n$path"

    private fun keep(s: Sent) { held[key(s.place, s.path)] = s; bySha[key(s.place, s.sha)] = s }

    @Synchronized fun of(place: String, path: String): Sent? = held[key(place, path)]

    @Synchronized fun add(s: Sent) {
        keep(s)
        file.parentFile?.mkdirs()
        // Starts on a line of its own, whatever the last one was cut down to.
        file.appendText("\n" + json.encodeToString(s))
    }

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
        bySha[key(place, sha)]?.takeIf { !File(it.path).exists() }
}

data class BackupProgress(val done: Int = 0, val total: Int = 0, val now: String = "",
                          val bytes: Long = 0, val allBytes: Long = 0)

data class BackupResult(val sent: Int, val already: Int, val failed: List<Pair<String, String>>,
                        /** Set when it had to give up before the end: the reason, in words. */
                        val stopped: String = "", val offline: Boolean = false)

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

    fun fingerprint(f: File): String {
        val d = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { s ->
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
            val there = HashMap<String, String>()
            for (part in pieces(new)) {
                if (stopped()) return BackupResult(0, 0, failed, "Stopped.")
                there += api.uploadHave(into, part)
            }
            for ((i, f) in files.withIndex()) {
                if (stopped()) return BackupResult(sent, already, failed, "Stopped.")
                tell(BackupProgress(i, files.size, f.file.name, bytes, all))
                try {
                    val sha = fingerprint(f.file)
                    val before = ledger.of(place, f.file.path)
                    val moved = if (before == null) ledger.movedFrom(place, sha) else null
                    val rel = when {
                        // Only its date moved, or the server has it already.
                        before?.sha == sha -> { already++; before.rel }
                        there[f.rel] == sha -> { already++; f.rel }
                        moved != null -> { already++; moved.rel }
                        else -> {
                            val got = api.upload(into, before?.rel ?: f.rel, f, sha, before?.sha.orEmpty())
                            if (got.str("sha256") != sha)
                                throw ApiError("the server did not confirm it")
                            sent++
                            got.str("rel").ifBlank { f.rel }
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
