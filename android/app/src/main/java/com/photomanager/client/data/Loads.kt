package com.photomanager.client.data

import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** When photos from the camera get a folder of their own in the inbox. */
enum class Every(val words: String) {
    TIME("New folder each time"), DAY("One folder a day"), NONE("All together")
}

/** One receiving's photos: a folder in the inbox, or what lies in the inbox itself. */
data class Load(val path: String, val name: String, val shots: Int, val waiting: Int, val newest: Long)

/**
 * Two shoots in one evening are two loads, and the inbox kept them in one heap.
 * A load is a folder, so it goes to the server as that folder and every tool
 * that takes a folder works on one load.
 */
object Loads {
    private val DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)
    // A dot, because a card and Windows both refuse a colon in a name.
    private val TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm", Locale.US)

    fun folder(inbox: File, every: Every, named: String = "", now: LocalDateTime = LocalDateTime.now()): File {
        val when_ = when (every) { Every.NONE -> return inbox; Every.DAY -> DAY.format(now); Every.TIME -> TIME.format(now) }
        val called = named.map { if (it in "<>:\"|?*/\\" || it.code < 32) ' ' else it }.joinToString("")
            .replace(Regex("\\s+"), " ").trim(' ', '.').take(60).trimEnd(' ', '.')
        return File(inbox, if (called.isEmpty()) when_ else "$when_ $called")
    }

    /** The load a file belongs to: the first folder on its way down from the inbox. */
    fun of(inbox: File, file: File): File {
        val rel = file.path.removePrefix(inbox.path + "/")
        return if (rel != file.path && '/' in rel) File(inbox, rel.substringBefore('/')) else inbox
    }

    /** Newest first. [waiting] are the paths a server does not have yet. */
    fun list(inbox: File, files: List<LocalFile>, waiting: Set<String>): List<Load> =
        files.filter { Backup.isShot(it.file.name) }.groupBy { of(inbox, it.file) }.map { (at, here) ->
            Load(at.path, if (at == inbox) "Not in a folder" else at.name, here.size,
                 here.count { it.file.path in waiting }, here.maxOf { it.modified })
        }.sortedWith(compareByDescending<Load> { it.path != inbox.path }.thenByDescending { it.name })
}
