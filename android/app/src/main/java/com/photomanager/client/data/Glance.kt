package com.photomanager.client.data

/** A folder a plan reads or fills, and everything the server calls it: one folder is said once, with all its names. */
data class PlanPlace(val names: List<String>, val path: String)

/** Rows that belong together: a folder and what lands in it, or a heading of the server's own. */
data class PlanGroup(val key: String, val label: String, val says: String, val isNew: Boolean, val isFolder: Boolean,
                     val note: String, val rows: List<PlanRow>, /** A photo out of it, to know it by. */ val cover: String)

/** Everything left alone for one and the same reason. */
data class LeftAlone(val why: String, val what: List<String>)

/**
 * A plan as a person reads it: what is said at once, and what waits under Details.
 *
 * The server sends the same few things for every tool, and none of them says which matters. This decides, from what
 * is sent and never from which tool it is. The rule it may not break: whatever is taken off the page here is in
 * [figures], [zeros], [quiet] or [idle], and those are all drawn under Details.
 */
data class Glance(
    /** What the headline's number is made of: "205 photos, 204 RAW files and 13 sidecars". */
    val madeOf: String,
    /** Where it comes from and goes to, and the folders named that nothing in this list touches. */
    val places: List<PlanPlace>, val idle: List<PlanPlace>,
    /** The figures worth a look now, then every one that is not a nought, then the noughts. */
    val first: List<Pair<String, String>>, val figures: List<Pair<String, String>>, val zeros: List<String>,
    /** Notes that ask for something or say what will not happen, and the ones that explain. */
    val loud: List<String>, val quiet: List<String>,
    val groups: List<PlanGroup>, val loose: List<PlanRow>,
    val left: List<LeftAlone>,
    /** The one folder the photos of every group are under, when it is one. */
    val base: String = "",
) {
    /** Whether Details holds anything the page above it does not already show. */
    val hasMore get() = zeros.isNotEmpty() || quiet.isNotEmpty() || idle.isNotEmpty() || figures.size > first.size

    companion object {
        private const val FEW = 3

        fun of(p: PlanView): Glance {
            val idleHands = p.rows.isEmpty()
            val paths = p.stats.filter { isPath(it.second) }
            val numbers = p.stats - paths.toSet()
            val (places, idle) = if (p.writes) places(p, paths) else Pair(emptyList(), emptyList())
            val (none, some) = numbers.partition { isNought(it.second) }
            val madeOf = if (p.writes) madeOf(p) else ""
            val groups = groups(p)
            val (loud, quiet) = p.notes.partition { (p.rows.isEmpty() && !p.moreOnPage) || isLoud(it) }
            // A report's numbers are its answer, a nought among them too. So are they all when there is nothing to do.
            val all = !p.writes
            val figures = if (all) p.stats else some
            return Glance(madeOf, places, idle,
                first = if (all || idleHands) figures else worthALook(p, some, madeOf, groups),
                figures = figures, zeros = if (all) emptyList() else none.map { it.first.trim() },
                loud = loud, quiet = quiet, groups = groups,
                loose = groups.flatMapTo(HashSet()) { g -> g.rows.map { System.identityHashCode(it) } }
                    .let { held -> p.rows.filter { System.identityHashCode(it) !in held } },
                left = leftAlone(p.skipped), base = base(groups))
        }

        fun isPath(s: String) = Regex("^(/[^/ ]|[A-Za-z]:[\\\\/]|\\\\\\\\)[^\\n]*").matches(s)

        /** "0", "0 B", "0  (0%)" and a dash. Not "0 read, 318 already known", which says something. */
        fun isNought(s: String) = Regex("(0([.,]0+)?\\s*([KMGT]?B|bytes)?\\s*(\\(0%\\))?|-|)").matches(s.trim())

        /**
         * A note that wants to be read before the key is pressed. In the server's answer it looks like any other, so it is
         * told by what it says: something is missing, not done, not as usual, or cannot be had back.
         */
        fun isLoud(note: String) = LOUD.containsMatchIn(note)
        private val LOUD = Regex("\\b(is blank|not used|not there|there is no\\b(?! kernel)|there is already|cannot be (applied|undone|put back)|could not|" +
            "will not (follow|be able)|nothing will|nothing carried|none of|no (raw tree|timeline|place table|folder|#recycle)|older version|get a number|" +
            "(only )?probable:|passed over|deleted outright|are being moved|are moved into|moved into the share|stopped at|matched nothing|" +
            "no jpeg|by hand first|are waiting|held back|already carry|this pass will|have no|had no|nothing has come|not reachable from (here|in here|inside)|it is (on|off)\\.)", RegexOption.IGNORE_CASE)

        /** What a figure's name has in it when the figure is something that was not done. */
        private val AMISS = Regex("unreadable|left alone|left where|left,|held back|could not|cannot|no photo found|no original|ambiguous|failed|" +
            "without|no capture|no location|waiting on you|orphaned", RegexOption.IGNORE_CASE)

        private val UNREAD = Regex("unreadable|failed|waiting on you", RegexOption.IGNORE_CASE)

        /** What was not done comes first, then the few that say something the headline and the folders have not. */
        private fun worthALook(p: PlanView, some: List<Pair<String, String>>, madeOf: String,
                               groups: List<PlanGroup>): List<Pair<String, String>> {
            val said = Regex("[\\d,]*\\d").findAll(p.headline + " " + madeOf).map { it.value }.toSet() + "%,d".format(groups.size)
            // What was left alone has its own line, with the reasons. A folder that could not be read has not.
            val amiss = some.filter { AMISS.containsMatchIn(it.first) && (p.skipped.isEmpty() || UNREAD.containsMatchIn(it.first)) }
            val fresh = some.filter { it !in amiss && !AMISS.containsMatchIn(it.first) &&
                it.second.substringBefore(" (") !in said && !it.first.startsWith("Files opened") }
            // Folders stand below with what goes into each, which says it all. Without them a few figures have to.
            return amiss + if (groups.any { it.isFolder } && madeOf.isNotEmpty()) emptyList() else fresh.take(FEW)
        }

        private fun places(p: PlanView, paths: List<Pair<String, String>>): Pair<List<PlanPlace>, List<PlanPlace>> {
            val named = listOf("From" to p.from).filter { it.second.isNotBlank() } + p.into + paths.map { it.first.trim() to it.second }
            val all = named.groupBy { it.second.trimEnd('/', '\\') }.map { (_, same) -> PlanPlace(same.map { it.first }.filter { it.isNotBlank() }.distinct(), same[0].second) }
            val ends = p.rows.flatMap { listOf(it.source, it.target) }.filter(::isPath)
            // A tool that names no file of its rows says nothing about which folders it touches.
            return all.partition { it.names.firstOrNull() == "From" || p.rows.isNotEmpty() && ends.isEmpty() || ends.any { e -> isUnder(e, it.path) } }
        }

        private fun isUnder(file: String, folder: String): Boolean {
            val top = folder.trimEnd('/', '\\')
            return file.startsWith(top) && (file.length == top.length || file[top.length] == '/' || file[top.length] == '\\')
        }

        private val KINDS = listOf("photo" to "photos", "RAW file" to "RAW files", "video" to "videos", "sidecar" to "sidecars", "other file" to "other files")
        private fun kind(path: String): Int = when {
            path.endsWith(".xmp", true) -> 3
            !Backup.isShot(Words.leafOf(path)) -> 4
            else -> when (Backup.kindOf(path)) { "raw" -> 1; "video" -> 2; else -> 0 }
        }

        /** "205 photos, 204 RAW files and 13 sidecars", or nothing when the rows are not files. */
        fun kinds(rows: List<PlanRow>): String {
            val n = IntArray(KINDS.size)
            rows.forEach { if (it.source.isBlank()) return ""; n[kind(it.source)]++ }
            if (n[4] == rows.size) return ""
            val said = n.indices.filter { n[it] > 0 }.map { "${"%,d".format(n[it])} ${if (n[it] == 1) KINDS[it].first else KINDS[it].second}" }
            return if (said.size < 2) said.joinToString() else said.dropLast(1).joinToString(", ") + " and " + said.last()
        }

        /** A very long list arrives cut, while its headline counts all of it. */
        private fun isWhole(p: PlanView) = "%,d".format(p.rows.size) in p.headline.split(' ')

        /** Only when the rows are all there and are what the headline counts, and when it says more than the headline did. */
        private fun madeOf(p: PlanView): String {
            if (p.rows.isEmpty() || !isWhole(p)) return ""
            return kinds(p.rows).takeIf { it.contains(" and ") || p.headline.endsWith("files") }.orEmpty()
        }

        private val NEW = Regex("\\s*\\(new\\)\\s*$")

        private fun groups(p: PlanView): List<PlanGroup> {
            fun cover(rows: List<PlanRow>) = (rows.firstOrNull { it.source.isNotBlank() && kind(it.source) == 0 }
                ?: rows.firstOrNull { it.source.isNotBlank() && kind(it.source) in 1..2 })?.source.orEmpty()
            if (p.groups.isNotEmpty()) {
                val by = p.rows.groupBy { it.group }
                return p.groups.mapNotNull { g ->
                    val rows = by[g.key].orEmpty()
                    val folder = g.key.startsWith("to:")
                    if (rows.isEmpty() && folder) null
                    // Counted here when every row came: the server calls each file that lands in the library a photo, a RAW
                    // file too, and the folders then came to more photos than the headline.
                    else PlanGroup(g.key, g.label.replace(NEW, ""), if (folder && isWhole(p)) kinds(rows).ifBlank { g.says } else g.says, NEW.containsMatchIn(g.label), folder, g.note, rows, if (folder) cover(rows) else "")
                }
            }
            // A server that gathers nothing for this tool still says where every file is and goes: that is enough.
            if (!p.writes || p.rows.isEmpty() || p.rows.any { it.act != null || !isPath(it.source) || kind(it.source) == 4 }) return emptyList()
            val tops = (p.into.map { it.second } + p.from + p.stats.map { it.second }).filter(::isPath).map { it.trimEnd('/', '\\') }.sortedByDescending { it.length }
            return p.rows.groupBy { r ->
                val at = Words.folderOf(r.target.ifBlank { r.source })
                val top = tops.firstOrNull { isUnder(at, it) }
                when { top == null -> at; at.length <= top.length -> Words.leafOf(top)
                       else -> at.substring(top.length + 1).replace('\\', '/') }
            }.toSortedMap().map { (where, rows) -> PlanGroup("in:$where", where, kinds(rows), false, true, "", rows, cover(rows)) }
        }

        private fun base(groups: List<PlanGroup>): String = groups.map { g ->
            val row = g.rows.firstOrNull { it.source == g.cover }
            val at = row?.let { Words.folderOf(it.target.ifBlank { it.source }) }.orEmpty()
            if (g.isFolder && at.replace('\\', '/').endsWith("/" + g.label)) at.dropLast(g.label.length + 1) else ""
        }.distinct().singleOrNull().orEmpty()

        /** "From, and new folders built in": the server's names, each of them written to stand alone. */
        fun said(names: List<String>): String = names.mapIndexed { i, n ->
            if (i == 0 || n.getOrNull(1)?.isLowerCase() != true) n else n.replaceFirstChar { it.lowercase() } }.let { all ->
            if (all.size < 2) all.joinToString() else all.dropLast(1).joinToString(", ") + ", and " + all.last() }

        /** The commonest reason first. What each photo is refused for is mostly the same sentence two hundred times. */
        fun leftAlone(skipped: List<Pair<String, String>>): List<LeftAlone> =
            skipped.groupBy({ it.second }, { it.first }).map { (why, what) -> LeftAlone(why, what) }.sortedByDescending { it.what.size }
    }
}
