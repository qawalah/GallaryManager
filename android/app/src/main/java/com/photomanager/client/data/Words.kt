package com.photomanager.client.data

/**
 * The string handling, kept apart from everything Android.
 *
 * Not for tidiness: this file depends on nothing but Kotlin itself, so it is
 * the one part of this app that can actually be RUN and checked without an
 * Android SDK. Everything here is a rule that was wrong at least once in the
 * web app first, and each one has a case in `WordsTest`.
 */
object Words {

    /** How an address reaches a server. Adding a kind is one value and one line in [howToReach]. */
    enum class Reach(val words: String, val rank: Int) {
        LOCAL("on this network", 0),
        TAILNET("over Tailscale", 1),
        ELSEWHERE("from anywhere", 2),
    }

    /**
     * What kind of address this is, so a local one can be preferred.
     *
     * Not about milliseconds: when both answer, the tailnet route pushes a
     * library's worth of thumbnails through a relay. A bare name with no dot
     * (`nas:8842`) and `.lan` / `.internal` / `.home.arpa` are names people use
     * at home, and sorting them behind a tailnet address is exactly the outcome
     * this ordering exists to prevent.
     */
    fun howToReach(url: String): Reach {
        val host = hostOf(url).lowercase()
        if (host.isEmpty()) return Reach.ELSEWHERE
        if (host.endsWith(".ts.net")) return Reach.TAILNET
        val v4 = host.split('.').mapNotNull { it.toIntOrNull() }
        if (v4.size == 4 && host.count { it == '.' } == 3) {
            val (a, b) = v4[0] to v4[1]
            return when {
                a == 10 || a == 127 -> Reach.LOCAL
                a == 192 && b == 168 -> Reach.LOCAL
                a == 172 && b in 16..31 -> Reach.LOCAL
                a == 169 && b == 254 -> Reach.LOCAL
                a == 100 && b in 64..127 -> Reach.TAILNET
                else -> Reach.ELSEWHERE
            }
        }
        if (host.startsWith("[")) {
            val inner = host.trim('[', ']')
            return when {
                inner.startsWith("fd7a:115c:a1e0") -> Reach.TAILNET
                inner.startsWith("fd") || inner.startsWith("fc") ||
                    inner.startsWith("fe80") || inner == "::1" -> Reach.LOCAL
                else -> Reach.ELSEWHERE
            }
        }
        if (!host.contains('.')) return Reach.LOCAL
        if (listOf(".local", ".lan", ".internal", ".home.arpa", ".localdomain")
                .any { host.endsWith(it) }) return Reach.LOCAL
        return Reach.ELSEWHERE
    }

    /**
     * The host of an address, IPv6 brackets kept. `[fd00::1]:8842` is a host
     * and a port, not a host cut at its first colon.
     */
    fun hostOf(url: String): String {
        val rest = url.substringAfter("://", url).substringBefore('/')
            .substringBefore('?').substringBefore('#')
        val noUser = rest.substringAfterLast('@')
        if (noUser.startsWith("[")) {
            val end = noUser.indexOf(']')
            return if (end < 0) noUser else noUser.substring(0, end + 1)
        }
        return noUser.substringBefore(':')
    }

    /**
     * One spelling per address, so a duplicate check can be a string compare.
     * `NAS.local` and `nas.local` are one machine; the scheme and host are
     * lowered, the path dropped. Returns "" for something that is not an
     * address at all - a stray space from a paste must not become a saved
     * server that crashes the grid when a thumbnail URL is built from it.
     */
    fun normalAddress(typed: String): String {
        val given = typed.trim().substringBefore("://", "")
        if (given.isNotEmpty() && !given.equals("http", true) && !given.equals("https", true)) return ""
        val tidy = tidyAddress(typed)
        if (tidy.isEmpty()) return ""
        val scheme = tidy.substringBefore("://").lowercase()
        if (scheme != "http" && scheme != "https") return ""
        val rest = tidy.substringAfter("://").substringBefore('/')
            .substringBefore('?')
        if (rest.isEmpty() || rest.any { it.isWhitespace() }) return ""
        val host = hostOf(tidy)
        if (host.isEmpty()) return ""
        if (!host.startsWith("[") &&
            !host.all { it.isLetterOrDigit() || it == '.' || it == '-' || it == '_' })
            return ""
        val after = rest.substring(rest.indexOf(host).coerceAtLeast(0) + host.length)
        val port = if (after.startsWith(":")) after.substring(1) else ""
        if (port.isNotEmpty() && (port.toIntOrNull() ?: 0) !in 1..65535) return ""
        return "$scheme://${host.lowercase()}" + (if (port.isNotEmpty()) ":$port" else "")
    }

    /** Local first, then Tailscale, then the rest - each group in the order given. */
    fun inOrder(addresses: List<String>): List<String> =
        addresses.withIndex().sortedWith(compareBy({ howToReach(it.value).rank }, { it.index }))
            .map { it.value }

    /**
     * What somebody typed, turned into an address.
     *
     * People paste `192.168.0.24`, `192.168.0.24:8842/`,
     * `http://nas.local:8842/#library` and ` nas:8842 `, and all four mean the
     * same thing. Refusing three of them is a connect screen that looks broken.
     */
    fun tidyAddress(typed: String): String {
        var text = typed.trim()
        if (text.isEmpty()) return ""
        text = text.substringBefore('#')
        if (!text.startsWith("http://", true) && !text.startsWith("https://", true))
            text = "http://$text"
        return text.trimEnd('/')
    }

    private val BRACKETED = Regex("\\s*\\([^()]*\\)\\s*$")

    /**
     * The name out of a picker label.
     *
     * The list says "Lumix GH5 (DC-GH5)" so you can see which body it is. The
     * search box gets "Lumix GH5", because the whole label is neither the code
     * in the file nor the name the server knows, and matches nothing at all.
     */
    fun nameFromLabel(label: String): String =
        label.replace(BRACKETED, "").trim().ifBlank { label }

    /**
     * The last part of a path, whichever kind of slash that server uses.
     *
     * A client never builds a path - it only ever shows one the server gave it -
     * and the server may be Windows. Splitting on the wrong slash is how a
     * whole `N:\Photos\2022` ends up as the name of a folder.
     */
    fun leafOf(path: String): String {
        val trimmed = path.trimEnd('/', '\\')
        if (trimmed.isEmpty()) return path
        return trimmed.substringAfterLast('/').substringAfterLast('\\')
            .ifBlank { trimmed }
    }

    /**
     * A path cut to what there is room for, out of its middle: `/volume1/…/Inbox/2027-01-01 23.56`. Where it begins says
     * which disk, where it ends says which folder, and the end goes last. `fits` measures.
     */
    fun shorter(path: String, fits: (String) -> Boolean): String {
        if (fits(path)) return path
        // Each part keeps the slash before it, whichever kind this machine writes.
        val parts = Regex("[/\\\\]*[^/\\\\]+").findAll(path.trimEnd('/', '\\')).map { it.value }.toList()
        for (first in listOf(parts.take(1).joinToString(""), ""))
            for (from in 2 until parts.size) (first + (if (first.isEmpty()) "" else parts[1].take(1)) + "…" + parts.drop(from).joinToString(""))
                .let { if (fits(it)) return it }
        return if (parts.size > 1) "…" + parts.last() else path
    }

    /** The folder a file is in, again for either kind of slash. */
    fun folderOf(path: String): String {
        val cut = maxOf(path.lastIndexOf('/'), path.lastIndexOf('\\'))
        return if (cut <= 0) path else path.substring(0, cut)
    }

    /** "2026-04-12 19:15:01" as "12 Apr 2026", or nothing when a photo has no date. */
    fun day(taken: String): String = try {
        java.time.LocalDate.parse(taken.take(10))
            .format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.ENGLISH))
    } catch (e: java.time.DateTimeException) { "" }

    /**
     * "161 photos  ·  30 videos  ·  newest 5 Apr 2025". The server gives a photo
     * with no date the day "0000-00 20", which is said by saying nothing. A line
     * too long for the screen breaks between its parts, never inside a date.
     */
    fun inFolder(photos: Int, videos: Int, newest: String): String = listOfNotNull(
        if (photos == 1) "1 photo" else "$photos photos",
        videos.takeIf { it > 0 }?.let { if (it == 1) "1 video" else "$it videos" },
        day(newest).takeIf { it.isNotEmpty() }?.let { "newest $it" },
    ).joinToString("  ·  ") { it.replace(' ', '\u00A0') }

    /** Sizes the way a disk is talked about, not in bytes. */
    fun readableSize(bytes: Long): String {
        if (bytes <= 0) return ""
        val units = listOf("B", "KB", "MB", "GB", "TB")
        var n = bytes.toDouble()
        var at = 0
        while (n >= 1024 && at < units.lastIndex) { n /= 1024; at++ }
        return if (at <= 1) "${n.toInt()} ${units[at]}"
               else String.format(java.util.Locale.ROOT, "%.1f %s", n, units[at])
    }

    /** `f/2.8`, `1/125 s`, `ISO 800`, `35 mm (70 mm FF)` - and blank, never `f/0`, for what is missing. */
    fun exposure(fnumber: Double?, shutter: String, iso: Int?): String =
        listOfNotNull(
            fnumber?.takeIf { it > 0 }?.let { "f/" + trimNumber(it) },
            shutter.takeIf { it.isNotBlank() }?.let { "$it s" },
            iso?.takeIf { it > 0 }?.let { "ISO $it" },
        ).joinToString("  ·  ")

    fun focal(mm: Double?, ff: Double?): String {
        val m = mm?.takeIf { it > 0 } ?: return ""
        val f = ff?.takeIf { it > 0 && kotlin.math.abs(it - m) > 0.5 }
        return trimNumber(m) + " mm" + (if (f != null) " (${trimNumber(f)} mm full frame)" else "")
    }

    fun trimNumber(v: Double): String =
        if (v == kotlin.math.floor(v)) v.toLong().toString()
        else String.format(java.util.Locale.ROOT, "%.1f", v).trimEnd('0').trimEnd('.')

    /**
     * Tag suggestions for what has been typed so far: words that START with it
     * first, then words that contain it, each by how often the library uses
     * them - so a word used once is visibly a typo of one used four hundred
     * times. Case is ignored for matching and for duplicates, because "Doha",
     * "doha" and "Doha " as three tags is the mess the sheet exists to prevent.
     */
    fun suggest(typed: String, words: List<Pair<String, Int>>, have: Collection<String>,
                max: Int = 30): List<Pair<String, Int>> {
        val q = typed.trim().lowercase()
        val taken = have.map { it.trim().lowercase() }.toSet()
        val seen = HashSet<String>()
        val pool = words.filter { (w, _) ->
            val k = w.trim().lowercase()
            k.isNotEmpty() && k !in taken && seen.add(k)
        }
        if (q.isEmpty()) return pool.sortedByDescending { it.second }.take(max)
        val starts = pool.filter { it.first.trim().lowercase().startsWith(q) }
            .sortedByDescending { it.second }
        val inside = pool.filter {
            val k = it.first.trim().lowercase()
            !k.startsWith(q) && k.contains(q)
        }.sortedByDescending { it.second }
        return (starts + inside).take(max)
    }

    /** Whether the typed word already exists, ignoring case and stray spaces. */
    fun known(typed: String, words: List<Pair<String, Int>>, have: Collection<String>): Boolean {
        val q = typed.trim().lowercase()
        return words.any { it.first.trim().lowercase() == q } ||
               have.any { it.trim().lowercase() == q }
    }

    /** The spelling the library already uses, if there is one. */
    fun spelledAs(typed: String, words: List<Pair<String, Int>>): String {
        val q = typed.trim()
        return words.firstOrNull { it.first.trim().equals(q, ignoreCase = true) }?.first?.trim() ?: q
    }
}
