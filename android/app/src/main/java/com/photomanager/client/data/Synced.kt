package com.photomanager.client.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.File
import java.io.IOException

/** Stars, colour and tags, and when they were last written. */
@Serializable
data class Marked(val stars: Int = 0, val colour: String = "", val tags: List<String> = emptyList(), val at: Long = 0) {
    private val words get() = tags.mapTo(HashSet()) { it.lowercase() }
    fun same(o: Marked) = stars == o.stars && colour == o.colour && words == o.words
    val blank get() = stars == 0 && colour.isBlank() && tags.isEmpty()

    fun json(what: Map<String, JsonElement>) = JsonObject(what + mapOf("stars" to JsonPrimitive(stars),
        "colour" to JsonPrimitive(colour), "tags" to JsonArray(tags.map { JsonPrimitive(it) })))

    companion object {
        fun read(o: JsonObject) = Marked(o.int("stars"), o.str("colour"), o.words("tags"), o.long("at"))

        /**
         * What both sides should say, given what they agreed on last. A side that did not change gives way to
         * the one that did. Where both did, the newer writing wins, except for tags: a word added on either side
         * is there, and a word taken off on either side is gone.
         */
        fun agree(last: Marked, mine: Marked, theirs: Marked): Marked {
            fun <T> one(of: (Marked) -> T): T = when {
                of(mine) == of(last) -> of(theirs)
                of(theirs) == of(last) -> of(mine)
                mine.at > theirs.at -> of(mine)
                else -> of(theirs)
            }
            val was = last.words; val here = mine.words; val there = theirs.words
            return Marked(one { it.stars }, one { it.colour }, (theirs.tags + mine.tags).distinctBy { it.lowercase() }
                .filter { val w = it.lowercase(); if (w in was) w in here && w in there else true })
        }
    }
}

/** One file of a synced folder as both sides had it when they last agreed. */
@Serializable
data class Held(
    /** The server's file. A size under nothing means that the whole file has to come again. */
    val size: Long = -1, val modified: Long = 0,
    /** Both files as they were, each with the sidecar beside it. Anything written into one shows here. */
    val server: String = "", val mine: String = "",
    val marks: Marked = Marked(),
    /** It was here before, and is not what the server has. */
    val other: Boolean = false)

/** What is written down between two syncs. Lost, it costs time: copies here are recognised, and blank gives way to marked. */
class SyncBook(private val file: File) {
    @Serializable
    private data class Kept(val trees: Map<String, Map<String, Held>> = emptyMap(), val shots: Map<String, Marked> = emptyMap())

    private val json = Json { ignoreUnknownKeys = true }
    private val trees = HashMap<String, HashMap<String, Held>>()
    val shots = HashMap<String, Marked>()

    init {
        try {
            val got = json.decodeFromString<Kept>(file.readText())
            got.trees.forEach { (k, v) -> trees[k] = HashMap(v) }
            shots.putAll(got.shots)
        } catch (e: Exception) { }
    }

    /** The files of one folder, here and there. Another folder on either side starts a new list. */
    fun tree(name: String, folder: File, root: String): HashMap<String, Held> {
        val key = "$name\n${folder.path}\n$root"
        trees.keys.filter { it.startsWith("$name\n") && it != key }.forEach { trees.remove(it) }
        return trees.getOrPut(key) { HashMap() }
    }

    fun holds(name: String, folder: File): HashMap<String, Held>? =
        trees.entries.firstOrNull { it.key.startsWith("$name\n${folder.path}\n") }?.value

    fun save() {
        file.parentFile?.mkdirs()
        val part = File(file.path + ".part")
        part.writeText(json.encodeToString(Kept(trees, shots)))
        if (!part.renameTo(file)) throw IOException("It could not be written down what was synced.")
    }
}

/** A folder as the server lists it. */
data class Listed(val root: String, val files: List<Far>, val digest: String, val over: Int)
data class Far(val rel: String, val size: Long, val modified: Long, val changed: Long)

/** How one folder stands after a sync. */
data class TreeDone(val files: Int = 0, val bytes: Long = 0, val left: Int = 0, val digest: String = "",
                    val got: Int = 0, val removed: Int = 0, val marked: Int = 0, val over: Int = 0, val why: String = "")

/** A device as the server knows it. */
data class SyncDevice(val id: String, val name: String, val seen: Long, val wants: Map<String, Boolean>,
                      val state: Map<String, String>, val room: Int)

data class SyncFolder(val key: String, val path: String, val there: Boolean)

/**
 * Keeps the folders of a server on this phone, and the marks on both the same.
 *
 * [near] is the library on this phone: it reads and writes marks with the same code the server uses, so there is
 * one opinion of where a star is written. Without it files are still copied. What this phone holds is only ever a
 * copy, and what is removed here is only what was copied and not touched since.
 */
class Synced(private val far: Api, private val near: Api?, private val book: SyncBook,
             /** A file here that is in the way and was not copied by this: put in the bin, never written over. */
             private val aside: (File) -> Unit = {},
             private val room: (File) -> Long = { it.usableSpace },
             private val arrived: suspend (List<File>) -> Unit = {},
             private val stopped: () -> Boolean = { false },
             private val tell: suspend (String, Int, Int) -> Unit = { _, _, _ -> }) {

    suspend fun listing(name: String, device: String): Listed {
        val o = ask(far, "list", "tree" to JsonPrimitive(name), "id" to JsonPrimitive(device))
        val files = (o["files"] as? JsonArray ?: throw ApiError("The server did not say what the folder holds.")).mapNotNull { f ->
            val a = f as? JsonArray ?: return@mapNotNull null
            fun n(i: Int) = (a.getOrNull(i) as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.toLong() ?: 0
            val rel = (a.getOrNull(0) as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            // The place is another machine's word. Nothing of it may lead out of the folder.
            if (rel.isBlank() || rel.startsWith("/") || '\\' in rel || rel.split('/').any { it == ".." || it == "." || it.isBlank() }) null
            else Far(rel, n(1), n(2), n(3))
        }
        return Listed(o.str("path"), files, o.str("digest"), o.int("over"))
    }

    /** A folder of the server onto this phone. Marks go first, in both directions, so that no copy brings back an old rating. */
    suspend fun down(name: String, folder: File, device: String, marks: Boolean): TreeDone {
        var list = listing(name, device)
        val held = book.tree(name, folder, list.root)
        for (f in list.files) if (f.rel !in held) {
            val here = File(folder, f.rel)
            if (here.isFile && !side(f.rel)) held[f.rel] = (here.length() == f.size).let { Held(if (it) f.size else -1, f.modified, other = !it) }
            else if (here.isFile && here.length() == f.size) held[f.rel] = Held(f.size, f.modified, mine = own(here))
        }
        var marked = 0
        if (marks && near != null) {
            val sent = agree(name, folder, list, held) { marked += it }
            if (sent.isNotEmpty()) {
                list = listing(name, device)
                // Known already: what this phone itself has just written there.
                val beside = besides(list)
                for (f in list.files) sent[f.rel]?.let { now ->
                    if (now == f.copy(rel = "")) held[f.rel]?.let { held[f.rel] = it.copy(size = if (it.size < 0) -1 else f.size, server = sig(f, beside)) } }
            }
            book.save()
        }

        val want = list.files.filter { needs(folder, it, held[it.rel], marks && near != null) }
        val fresh = ArrayList<Far>(); var got = 0; var failed = 0; var why = ""; var i = 0
        val beside = besides(list)
        while (i < want.size) {
            if (stopped()) { why = "Stopped."; break }
            val f = want[i]
            if (room(folder.existing()) < f.size + SPARE) { why = "This phone is nearly full."; break }
            tell(f.rel.substringAfterLast('/'), i, want.size)
            i++
            try { fetch(list.root, folder, f, held[f.rel]); fresh += f; got++ }
            catch (e: ApiError) {
                if (e.code == 0 || e.code == 401 || e.code == 403) { settle(folder, fresh, held, beside, marks); throw e }
                failed++; why = "${f.rel.substringAfterLast('/')}: ${e.message}"
            } catch (e: IOException) { failed++; why = "${f.rel.substringAfterLast('/')} could not be written here." }
            if (fresh.size >= AT_ONCE) { settle(folder, fresh, held, beside, marks); fresh.clear() }
        }
        settle(folder, fresh, held, beside, marks)

        val there = list.files.mapTo(HashSet()) { it.rel }
        val gone = held.keys.filter { it !in there }
        // A drive that did not come up is an empty folder too. Develop does become empty, each time all is edited.
        val removed = if (list.files.isEmpty() && name == "previews" && gone.size > 20) {
            why = "The folder on the server is empty, so the copies here were kept."; 0
        } else remove(folder, gone, held, arrived)
        book.save()
        val here = list.files.filter { File(folder, it.rel).isFile }
        val left = want.size - got
        return TreeDone(here.size, here.sumOf { it.size }, left, if (left == 0) list.digest else "", got, removed, marked, list.over, why)
    }

    private fun needs(folder: File, f: Far, h: Held?, marks: Boolean): Boolean {
        val here = File(folder, f.rel)
        if (!here.isFile || h == null) return !here.isFile || !side(f.rel)
        if (side(f.rel)) return (h.modified != f.modified || h.size != f.size) && own(here) == h.mine
        return h.size < 0 || h.modified != f.modified || (!marks && h.size != f.size)
    }

    private suspend fun fetch(root: String, folder: File, f: Far, h: Held?) {
        val to = File(folder, f.rel)
        to.parentFile?.mkdirs()
        val part = File(to.parentFile, ".${to.name}.part")
        try {
            far.download(Backup.join(root, f.rel), part)
            if (part.length() != f.size) throw ApiError("It changed while it was copied.", 409)
            if (to.exists() && (h == null || h.other || (h.mine != sig(to) && h.mine != own(to)))) aside(to)
            if (!part.renameTo(to)) throw IOException("rename")
            to.setLastModified(f.modified)            // refused by most phones, and nothing rests on it
        } finally { part.delete() }
    }

    /** Write down what has just been copied, with the marks it came with. */
    private suspend fun settle(folder: File, fresh: List<Far>, held: HashMap<String, Held>, beside: Map<String, Far>, marks: Boolean) {
        if (fresh.isEmpty()) return
        val photos = fresh.filter { !side(it.rel) }
        val said = if (marks && near != null) try { marksOf(near, "", photos.map { File(folder, it.rel).path }).first } catch (e: ApiError) { emptyList() } else emptyList()
        photos.forEachIndexed { i, f ->
            held[f.rel] = Held(f.size, f.modified, sig(f, beside), sig(File(folder, f.rel)), said.getOrNull(i) ?: Marked()) }
        for (f in fresh) if (side(f.rel)) {
            held[f.rel] = Held(f.size, f.modified, mine = own(File(folder, f.rel)))
            // Its photo has another sidecar beside it now, which is not news the next time.
            held.keys.filter { !side(it) && Backup.shot(it) == Backup.shot(f.rel) }.forEach { p ->
                held[p] = held.getValue(p).copy(mine = sig(File(folder, p))) }
        }
        book.save()
        arrived(fresh.map { File(folder, it.rel) })
    }

    /** Marks of the photos that changed on either side. Answers the server's files that were written to, as they are now. */
    private suspend fun agree(name: String, folder: File, list: Listed, held: HashMap<String, Held>, count: (Int) -> Unit): Map<String, Far> {
        val near = near ?: return emptyMap()
        val beside = besides(list)
        val sent = HashMap<String, Far>()
        val look = list.files.filter { f -> !side(f.rel) && held[f.rel]?.let { h ->
            val here = File(folder, f.rel)
            here.isFile && (h.server != sig(f, beside) || h.mine != sig(here)) } == true }
        for (part in look.chunked(AT_ONCE)) {
            if (stopped()) break
            val (theirs, thereNow) = marksOf(far, name, part.map { it.rel })
            val (mine, hereNow) = marksOf(near, "", part.map { File(folder, it.rel).path })
            val up = ArrayList<Pair<Far, Marked>>(); val down = ArrayList<Pair<Far, Marked>>(); val to = HashMap<String, Marked>()
            part.forEachIndexed { i, f ->
                val t = theirs[i]; val m = mine[i]
                if (t == null || m == null) return@forEachIndexed
                val h = held.getValue(f.rel)
                val all = Marked.agree(h.marks, m.copy(at = m.at - hereNow + thereNow), t)
                to[f.rel] = all
                if (!all.same(t)) up += f to all
                if (!all.same(m)) down += f to all
                // Something else was written into the server's copy, a place for instance.
                if (all.same(t) && all.same(h.marks) && h.size >= 0 && h.size != f.size) held[f.rel] = h.copy(size = -1)
            }
            val no = HashSet<String>()
            if (up.isNotEmpty()) tells(far, up.map { (f, m) -> m.json(mapOf("tree" to JsonPrimitive(name), "rel" to JsonPrimitive(f.rel))) })
                .forEachIndexed { i, o ->
                    val now = (o["file"] as? JsonArray)?.map { (it as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.toLong() ?: 0 }
                    if (o.str("error").isNotBlank() || now?.size != 3) no += up[i].first.rel
                    else sent[up[i].first.rel] = Far("", now[0], now[1], now[2])
                }
            if (down.isNotEmpty()) tells(near, down.map { (f, m) -> m.json(mapOf("rel" to JsonPrimitive(File(folder, f.rel).path))) })
                .forEachIndexed { i, o -> if (o.str("error").isNotBlank()) no += down[i].first.rel }
            for (f in part) if (f.rel !in no) to[f.rel]?.let { m ->
                val h = held.getValue(f.rel)
                held[f.rel] = h.copy(size = if (h.size < 0) -1 else f.size, server = sig(f, beside), mine = sig(File(folder, f.rel)), marks = m.copy(at = 0))
            }
            count((up.map { it.first.rel } + down.map { it.first.rel }).distinct().count { it !in no })
        }
        return sent
    }

    /**
     * The phone's own photos, and the same shots on the server. Found by name and the second they were taken, out of
     * both indexes: sorting has moved them on one side or both. Answers how many were written to.
     */
    suspend fun shots(): Int {
        val near = near ?: return 0
        val all = (ask(near, "shots")["shots"] as? JsonArray).orEmpty().mapNotNull { it as? JsonArray }.filter { it.size == 2 }
        var n = 0
        for (part in all.chunked(MOST)) {
            if (stopped()) break
            suspend fun both(some: List<JsonArray>, whenToo: Boolean): List<Triple<JsonArray, Marked, Marked>> {
                val asks = arrayOf("shots" to JsonArray(some), "when" to JsonPrimitive(whenToo))
                val t = ask(far, "match", *asks); val m = ask(near, "match", *asks)
                val theirs = marks(t, some.size); val mine = marks(m, some.size); val skew = t.long("now") - m.long("now")
                return some.indices.mapNotNull { i -> val a = mine[i] ?: return@mapNotNull null; val b = theirs[i] ?: return@mapNotNull null
                    Triple(some[i], a.copy(at = a.at + skew), b) }
            }
            val found = both(part, false)
            val differ = found.filter { (_, m, t) -> !m.same(t) }.map { it.first }.toSet()
            for ((shot, m, _) in found) if (shot !in differ) keep(key(shot), m)
            if (differ.isEmpty()) continue
            val to = both(differ.toList(), true).map { (shot, m, t) -> Triple(shot, Marked.agree(book.shots[key(shot)] ?: Marked(), m, t), m to t) }
            val no = HashSet<JsonArray>()
            for ((api, some) in listOf(far to to.filter { !it.second.same(it.third.second) }, near to to.filter { !it.second.same(it.third.first) }))
                if (some.isNotEmpty()) tells(api, some.map { it.second.json(mapOf("shot" to it.first)) })
                    .forEachIndexed { i, o -> if (o.str("error").isNotBlank()) no += some[i].first }
            for ((shot, m, _) in to) if (shot !in no) { keep(key(shot), m); n++ }
            book.save()
        }
        book.save()
        return n
    }

    private fun key(shot: JsonArray) = shot.joinToString("|") { (it as? JsonPrimitive)?.contentOrNull.orEmpty() }
    private fun keep(key: String, m: Marked) { if (m.blank) book.shots.remove(key) else book.shots[key] = m.copy(at = 0) }

    private suspend fun marksOf(api: Api, tree: String, files: List<String>): Pair<List<Marked?>, Long> {
        if (files.isEmpty()) return emptyList<Marked?>() to 0L
        val o = ask(api, "marks", "tree" to JsonPrimitive(tree), "files" to JsonArray(files.map { JsonPrimitive(it) }))
        return marks(o, files.size) to o.long("now")
    }

    private fun marks(o: JsonObject, n: Int): List<Marked?> {
        val got = (o["marks"] as? JsonArray).orEmpty()
        // An answer that does not match the question is no answer.
        if (got.size != n) throw ApiError("The marks did not come as they were asked for.", 500)
        return got.map { if (it is JsonNull) null else (it as? JsonObject)?.let(Marked::read) }
    }

    private suspend fun tells(api: Api, items: List<JsonObject>): List<JsonObject> {
        val got = (ask(api, "mark", "items" to JsonArray(items))["marks"] as? JsonArray).orEmpty().map { it as? JsonObject ?: JsonObject(emptyMap()) }
        if (got.size != items.size) throw ApiError("The marks were not confirmed.", 500)
        return got
    }

    companion object {
        private const val AT_ONCE = 50
        private const val MOST = 500
        /** Left free on the phone, whatever is switched on. */
        private const val SPARE = 1_000_000_000L

        suspend fun ask(api: Api, what: String, vararg more: Pair<String, JsonElement>): JsonObject =
            api.post("/api/sync", JsonObject(mapOf<String, JsonElement>("do" to JsonPrimitive(what)) + more), slow = true)

        /** Only what was copied here, and only as it was copied: a file somebody wrote into since stays. */
        private suspend fun remove(folder: File, rels: List<String>, held: HashMap<String, Held>, arrived: suspend (List<File>) -> Unit): Int {
            val out = rels.filter { r -> val f = File(folder, r); val h = held.getValue(r)
                f.isFile && h.mine.isNotBlank() && h.mine == (if (side(r)) own(f) else sig(f)) }
                .map { File(folder, it) }.filter { it.delete() }
            rels.forEach { held.remove(it) }
            out.mapNotNull { it.parentFile }.distinct().forEach { d ->
                var at: File? = d
                while (at != null && at != folder && at.startsWith(folder) && at.list()?.isEmpty() == true) { at.delete(); at = at.parentFile }
            }
            arrived(out)
            return out.size
        }

        /** Take the copies of one folder off this phone again. */
        suspend fun drop(book: SyncBook, name: String, folder: File, arrived: suspend (List<File>) -> Unit = {}): Int {
            val held = book.holds(name, folder) ?: return 0
            return remove(folder, held.keys.toList(), held, arrived).also { book.save() }
        }

        private fun side(rel: String) = rel.endsWith(".xmp", true)
        private fun besides(list: Listed) = list.files.filter { side(it.rel) }.associateBy { Backup.shot(it.rel) }
        private fun sig(f: Far, beside: Map<String, Far>) = "${f.size}/${f.modified}/${f.changed}" +
            beside[Backup.shot(f.rel)]?.let { "+${it.size}/${it.modified}/${it.changed}" }.orEmpty()
        private fun own(f: File) = "${f.length()}/${f.lastModified()}"
        private fun sig(f: File): String {
            val x = listOf(File(f.parentFile, f.nameWithoutExtension + ".xmp"), File(f.path + ".xmp")).firstOrNull { it.isFile }
            return "${own(f)}/${Backup.changed(f)}" + x?.let { "+${own(it)}" }.orEmpty()
        }
        private fun File.existing(): File = generateSequence(this) { it.parentFile }.firstOrNull { it.isDirectory } ?: this

        fun folders(o: JsonObject) = o.list("folders").map { SyncFolder(it.str("key"), it.str("path"), it.bool("there")) }

        fun device(o: JsonObject): SyncDevice {
            fun of(k: String) = (o[k] as? JsonObject).orEmpty()
            return SyncDevice(o.str("id"), o.str("name"), o.long("seen") * 1000,
                of("wants").mapValues { (it.value as? JsonPrimitive)?.contentOrNull == "true" },
                of("state").mapValues { (it.value as? JsonPrimitive)?.contentOrNull.orEmpty() }, o.int("room"))
        }

        fun has(d: TreeDone) = JsonObject(mapOf("files" to JsonPrimitive(d.files), "bytes" to JsonPrimitive(d.bytes),
            "left" to JsonPrimitive(d.left), "digest" to JsonPrimitive(d.digest)))
    }
}
