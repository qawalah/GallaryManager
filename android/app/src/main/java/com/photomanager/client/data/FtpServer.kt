package com.photomanager.client.data

import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/**
 * The FTP server a camera sends its photos to.
 *
 * Cameras speak plain FTP and nothing newer, and what they need of it is small:
 * sign in, walk or make a folder, store a file, passive or active. That is what
 * is here, written out rather than pulled in as a library, because the unusual
 * part is what it REFUSES:
 *
 *  - nothing can be read back. A camera never asks, and this is a door into the
 *    phone that is open while you are out;
 *  - nothing that was here before can be changed, renamed or deleted. A camera
 *    may tidy up a file it sent itself, in the same session, and no other;
 *  - only a machine on the same local network may connect, and data goes only to
 *    the machine that signed in, never to an address it names (an FTP server
 *    that will send to a third machine is an old and real trick).
 *
 * A file is written under a hidden name and takes its own only when all of it
 * arrived, so nothing here ever looks at half a photo. A camera whose counter
 * went round gives two photos one name: both are kept.
 *
 * Plain Kotlin and sockets, no Android, so it is tested by talking FTP to it.
 */
class FtpServer(
    root: File,
    private val user: String,
    private val password: String,
    private val events: Events,
    private val idleMillis: Int = 5 * 60_000,
    private val slowest: Long = 15_000,
    /** Everything the camera ever sent is under here; [root] may be one folder in it. */
    private val top: File = root,
    /** Make the folders the camera names. Otherwise it may walk about in them as it likes, and photos go into [root]. */
    private val folders: Boolean = false,
) {
    /**
     * What each camera sent, by the path it knows it by, when its folders are not
     * made. Two of its folders may hold a DSC00001: asked about one, the answer
     * must not be the other, or it leaves out a photo or takes back the wrong one.
     */
    private val sent = ConcurrentHashMap<String, Sent>()
    private class Sent(val file: File, val size: Long)

    /** Where photos go now. Another folder can take its place between two photos, with the camera connected. */
    @Volatile var root: File = root
    interface Events {
        fun connected(who: String) {}
        fun left(who: String) {}
        /** The camera began to send it, under this name. Ends in [came] or in [failed], unless the app is ended first. */
        fun began(name: String) {}
        /** All of it is here, by the name the camera gave it, whatever it is called here. */
        fun came(name: String) {}
        fun receiving(name: String, bytes: Long) {}
        fun received(file: File) {}
        /** The same moment, with what the camera sent: its fingerprint before anything here writes into it. */
        fun arrived(file: File, sha: String, size: Long) {}
        /** One that had arrived already, under the name the camera meant for it. */
        fun renamed(from: File, to: File) {}
        fun failed(name: String, why: String) {}
        /** The file these bytes are in already, whatever folder it came into and whatever was written into it since. */
        fun already(name: String, sha: String, size: Long): File? = null
        fun again(file: File) {}
    }

    private var door: ServerSocket? = null
    private val open: MutableSet<Socket> = Collections.newSetFromMap(ConcurrentHashMap())
    private val placing = Any()
    private val guesses = java.util.concurrent.atomic.AtomicInteger()

    val port: Int get() = door?.localPort ?: 0

    /** Open the door. Throws when the port is taken, which the caller says out loud. */
    fun start(port: Int) {
        top.mkdirs()
        // A half-file from a phone that died in the middle of one.
        top.walkTopDown().filter { it.isFile && isTemp(it.name) }.forEach { it.delete() }
        val s = ServerSocket()
        s.reuseAddress = true
        s.bind(InetSocketAddress(port))
        door = s
        thread(isDaemon = true, name = "ftp-door") {
            while (!s.isClosed) {
                val c = try { s.accept() } catch (e: IOException) { break }
                if (!isNear(c.inetAddress) || open.size >= MOST) { c.quietly(); continue }
                open += c
                thread(isDaemon = true, name = "ftp-session") {
                    try { Session(c).run() } catch (e: IOException) { } finally {
                        c.quietly(); open -= c
                    }
                }
            }
        }
    }

    fun stop() {
        door?.quietly(); door = null
        open.forEach { it.quietly() }
    }

    // ------------------------------------------------------------- one camera

    private inner class Session(private val c: Socket) {
        private val out = c.getOutputStream()
        private var cwd: List<String> = emptyList()
        private var named = ""
        private var signedIn = false
        private var wrong = 0
        private var passive: ServerSocket? = null
        private var active: InetSocketAddress? = null
        private var moving: File? = null
        private val mine = HashSet<File>()
        /** Sent now, here since an earlier load: asked about under the name it was sent by. */
        private val lengths = HashMap<File, Long>()
        private val before = HashMap<File, File>()
        /** Folders the camera asked for, when they are not made. */
        private val asked = HashSet<List<String>>()
        private var movingAs = ""

        private fun key(at: List<String>) = c.inetAddress.hostAddress.orEmpty() + "/" + at.joinToString("/")

        /** The file the camera means by this path. */
        private fun known(at: List<String>): File? = if (folders) fileAt(at) else sent[key(at)]?.file

        private fun say(line: String) {
            out.write("$line\r\n".toByteArray(Charsets.UTF_8)); out.flush()
        }

        fun run() {
            c.soTimeout = idleMillis
            c.tcpNoDelay = true
            val who = c.inetAddress.hostAddress.orEmpty()
            val lines = BufferedReader(InputStreamReader(c.getInputStream(), Charsets.UTF_8))
            say("220 Gallery Manager")
            try {
                while (true) {
                    val line = lines.readLine() ?: return
                    if (line.length > 4096) return
                    val word = line.substringBefore(' ').uppercase(Locale.ROOT)
                    val rest = line.substringAfter(' ', "").trim()
                    if (word == "QUIT") { say("221 Bye"); return }
                    if (!signedIn) { if (!before(word, rest, who)) return }
                    else after(word, rest)
                }
            } finally {
                passive?.quietly()
                if (signedIn) events.left(who)
            }
        }

        /** Before the password. False ends the session. */
        private fun before(word: String, rest: String, who: String): Boolean {
            when (word) {
                "USER" -> { named = rest; say("331 Password please") }
                "PASS" -> {
                    if (same(named, user) and same(rest, password)) {
                        guesses.set(0)
                        signedIn = true; say("230 Signed in"); events.connected(who)
                    } else {
                        // Slowly, and not many times: the password is short
                        // because it is typed on a camera with four buttons.
                        // Slower each time, whichever connection it comes from.
                        Thread.sleep((1000L * guesses.incrementAndGet()).coerceAtMost(slowest))
                        say("530 That is not the user name and password")
                        if (++wrong >= 3) return false
                    }
                }
                "FEAT" -> features()
                "SYST" -> say("215 UNIX Type: L8")
                "OPTS", "NOOP" -> say("200 OK")
                "AUTH" -> say("502 No encryption here")
                else -> say("530 Sign in first")
            }
            return true
        }

        private fun features() =
            say("211-Features\r\n EPSV\r\n PASV\r\n SIZE\r\n MDTM\r\n MFMT\r\n UTF8\r\n211 End")

        private fun after(word: String, rest: String) {
            if (word != "RNTO") moving = null
            when (word) {
                "USER", "PASS" -> say("230 Signed in already")
                "SYST" -> say("215 UNIX Type: L8")
                "FEAT" -> features()
                "NOOP", "OPTS", "ALLO", "TYPE", "MODE", "STRU" -> say("200 OK")
                "REST" -> if (rest == "0") say("350 From the start") else say("502 Send it from the start")
                "PWD", "XPWD" -> say("257 \"/${cwd.joinToString("/").replace("\"", "\"\"")}\"")
                "CDUP", "XCUP" -> { cwd = cwd.dropLast(1); say("250 OK") }
                "CWD", "XCWD" -> {
                    val to = place(rest)
                    // The folder of a load is made by its first photo, so its top may not be there yet.
                    if (to != null && (to.isEmpty() || (if (folders) fileAt(to).isDirectory else !sent.containsKey(key(to))))) { cwd = to; say("250 OK") }
                    else say("550 No such folder")
                }
                "MKD", "XMKD" -> {
                    val to = place(rest)
                    val f = to?.takeIf { it.isNotEmpty() }?.let { fileAt(it) }
                    if (!folders && f != null) { asked += to; say("257 \"/${to.joinToString("/")}\" made") }
                    else if (f != null && !f.exists() && f.mkdirs())
                        say("257 \"/${to.joinToString("/")}\" made")
                    else say("550 It could not be made")
                }
                "PASV" -> pasv()
                "EPSV" -> if (rest.equals("ALL", true)) say("200 OK") else {
                    listen(); say("229 Entering extended passive mode (|||${passive!!.localPort}|)")
                }
                "PORT" -> toward(portOf(rest))
                "EPRT" -> toward(eprtOf(rest))
                "STOR", "APPE", "STOU" -> store(if (word == "STOU" && rest.isBlank()) "photo.jpg" else rest)
                "LIST", "NLST" -> list(rest, word == "NLST")
                "SIZE" -> {
                    val at = place(rest)
                    val f = at?.let { known(it) }?.let { before[it] ?: it }
                    // As long as what was sent: a location written into it since made it longer.
                    if (f != null && f.isFile) say("213 ${sent[key(at)]?.size ?: lengths[f] ?: f.length()}") else say("550 No such file")
                }
                "MDTM" -> {
                    val f = place(rest)?.let { known(it) }?.let { before[it] ?: it }
                    if (f != null && f.exists()) say("213 " + stamp().format(Date(f.lastModified())))
                    else say("550 No such file")
                }
                "MFMT" -> {
                    val f = place(rest.substringAfter(' ', ""))?.let { known(it) }
                    val at = try { stamp().parse(rest.substringBefore(' ')) } catch (e: Exception) { null }
                    if (f != null && f in mine && at != null && f.setLastModified(at.time)) say("213 OK")
                    else say("550 Not changed")
                }
                "DELE" -> {
                    val at = place(rest)
                    val f = at?.let { known(it) }
                    if (f != null && f in mine && f.delete()) { mine -= f; sent -= key(at); say("250 Gone") }
                    else say("550 Only a file sent just now can be taken back")
                }
                "RNFR" -> {
                    val at = place(rest)
                    val f = at?.let { known(it) }
                    if (f != null && f in mine && f.isFile) { moving = f; movingAs = key(at); say("350 To what?") }
                    else say("550 Only a file sent just now can be renamed")
                }
                "RNTO" -> {
                    val from = moving; moving = null
                    val at = place(rest)?.takeIf { it.isNotEmpty() }
                    val to = at?.let { fileAt(it) }
                    val done = if (from == null || to == null) null else synchronized(placing) {
                        to.parentFile?.mkdirs()
                        free(to).takeIf { from.renameTo(it) }
                    }
                    if (done != null && !folders) sent.remove(movingAs)?.let { sent[key(at!!)] = Sent(done, it.size) }
                    if (done != null) { mine -= from!!; mine += done; events.came(at!!.last()); say("250 Renamed"); events.renamed(from, done) }
                    else say("553 It could not be renamed")
                }
                "RETR" -> say("550 Nothing can be read from here")
                "RMD", "XRMD" -> say("550 Folders stay")
                "ABOR" -> say("226 Nothing to stop")
                "AUTH" -> say("502 No encryption here")
                else -> say("502 Not here")
            }
        }

        // ---------------------------------------------------- the data road

        private fun listen() {
            passive?.quietly(); active = null
            passive = ServerSocket(0, 1, c.localAddress).apply { soTimeout = 20_000 }
        }

        private fun pasv() {
            val me = c.localAddress
            if (me !is Inet4Address) { say("425 Use EPSV"); return }
            listen()
            val p = passive!!.localPort
            say("227 Entering passive mode (${me.hostAddress!!.replace('.', ',')},${p / 256},${p % 256})")
        }

        private fun toward(to: InetSocketAddress?) {
            // Only ever to the camera that signed in, whatever address it wrote.
            if (to == null || to.address != c.inetAddress || to.port < 1024) {
                say("501 Only to the camera itself"); return
            }
            passive?.quietly(); passive = null; active = to
            say("200 OK")
        }

        private fun road(): Socket? {
            val p = passive; val a = active
            passive = null; active = null
            return try {
                when {
                    p != null -> p.use { door ->
                        val s = door.accept()
                        if (s.inetAddress != c.inetAddress) { s.quietly(); null } else s
                    }
                    a != null -> Socket().apply { connect(a, 15_000) }
                    else -> null
                }?.apply { soTimeout = 60_000 }
            } catch (e: IOException) { null }
        }

        private fun store(typed: String) {
            val at = place(typed)
            if (at.isNullOrEmpty()) { say("553 Not a name a file can have"); return }
            val wanted = fileAt(at)
            if (wanted.isDirectory) { say("553 That is a folder"); return }
            say("150 Send it")
            val s = road()
            if (s == null) {
                events.failed(wanted.name, "the connection did not open")
                say("425 The data connection did not open"); return
            }
            events.began(wanted.name)
            wanted.parentFile?.mkdirs()
            val temp = File(wanted.parentFile, "." + UUID.randomUUID() + TEMP)
            var got = 0L
            val print = java.security.MessageDigest.getInstance("SHA-256")
            val sha: String
            var old: File? = null
            val kept = try {
                s.use { road ->
                    val from = road.getInputStream()
                    temp.outputStream().use { to ->
                        val block = ByteArray(256 * 1024)
                        while (true) {
                            val n = from.read(block)
                            if (n < 0) break
                            to.write(block, 0, n); print.update(block, 0, n); got += n
                            events.receiving(wanted.name, got)
                        }
                        to.fd.sync()
                    }
                }
                if (got == 0L) throw IOException("it was empty")
                sha = print.digest().joinToString("") { "%02x".format(it) }
                // A camera sends its whole card again when asked to. In a new
                // load those would all be there a second time.
                // Also when the name is taken: by this very photo with a location written
                // into it since, or by another of its name from the camera's next folder.
                old = if (wanted.isFile && identical(temp, wanted)) null else events.already(wanted.name, sha, got)?.takeIf { it.isFile }
                old?.also { temp.delete() } ?: synchronized(placing) { settle(temp, wanted) }
            } catch (e: IOException) {
                temp.delete()
                events.failed(wanted.name, reason(e, got))
                say("426 It did not all arrive. Send it again")
                return
            }
            if (!folders) sent[key(at)] = Sent(kept, got)
            if (old != null) {
                if (folders) before[wanted] = kept
                lengths[kept] = got
                events.came(wanted.name); events.again(kept); say("226 Got it"); return
            }
            mine += kept
            // Written down first and answered after: a camera that has its answer
            // may be switched off, and Stop may be pressed, that same moment.
            try { events.arrived(kept, sha, got) }
            catch (e: IOException) { }          // the photo is here all the same
            events.came(wanted.name)
            events.received(kept)
            say("226 Got it")
        }

        /** In words a person can do something with. The system's own are for programmers. */
        private fun reason(e: IOException, got: Long) = when {
            "ENOSPC" in e.message.orEmpty() || "No space" in e.message.orEmpty() -> "this phone is full"
            got == 0L -> "nothing of it came"
            else -> "the connection was lost"
        }

        private fun list(rest: String, names: Boolean) {
            val typed = rest.split(' ').filterNot { it.startsWith("-") }.joinToString(" ")
            val at = place(typed)
            val dir = at?.let { fileAt(it) }
            say("150 Here it is")
            val s = road()
            if (s == null) { say("425 The data connection did not open"); return }
            if (!folders) return tell(s, if (at == null) emptyList() else remembered(at), names)
            val files = when {
                dir == null -> emptyList()
                dir.isFile -> listOf(dir)
                else -> dir.listFiles().orEmpty().filterNot { isTemp(it.name) }.sortedBy { it.name }
            }
            tell(s, files.map { Row(it.name, it.isDirectory, it.length(), it.lastModified()) }, names)
        }

        /** The camera's own folders as it left them, though the phone has none of them. */
        private fun remembered(at: List<String>): List<Row> {
            val top = if (at.isEmpty()) key(at) else key(at) + "/"
            val here = sent.filter { it.key.startsWith(top) && it.value.file.isFile }
            val files = here.filter { '/' !in it.key.removePrefix(top) }
                .map { Row(it.key.removePrefix(top), false, it.value.size, it.value.file.lastModified()) }
            val dirs = here.keys.map { it.removePrefix(top) }.filter { '/' in it }.map { it.substringBefore('/') } +
                       asked.filter { it.size > at.size && it.take(at.size) == at }.map { it[at.size] }
            return (dirs.distinct().map { Row(it, true, 0, System.currentTimeMillis()) } + files).sortedBy { it.name }
        }

        private fun tell(s: Socket, rows: List<Row>, names: Boolean) {
            val f = SimpleDateFormat("MMM dd HH:mm", Locale.US)
            try {
                s.use { it.getOutputStream().write(rows.joinToString("") { x ->
                    if (names) "${x.name}\r\n"
                    else "${if (x.folder) "drwxr-xr-x" else "-rw-r--r--"} 1 camera camera " +
                         "${x.size} ${f.format(Date(x.changed))} ${x.name}\r\n"
                }.toByteArray(Charsets.UTF_8)) }
                say("226 That is all")
            } catch (e: IOException) { say("426 It was cut off") }
        }

        /** A typed path as folder names under the inbox, or null if it is not one. */
        private fun place(typed: String): List<String>? {
            val to = ArrayList<String>(if (typed.startsWith("/")) emptyList() else cwd)
            for (part in typed.replace('\\', '/').split('/')) when {
                part.isEmpty() || part == "." -> {}
                part == ".." -> to.removeLastOrNull()
                part.any { it.code < 32 } || part.startsWith(".") -> return null
                else -> to += part.map { if (it in "<>:\"|?*") '_' else it }.joinToString("")
            }
            return to
        }

        private fun fileAt(parts: List<String>) =
            if (folders) parts.fold(root) { f, p -> File(f, p) } else parts.lastOrNull()?.let { File(root, it) } ?: root
    }

    private class Row(val name: String, val folder: Boolean, val size: Long, val changed: Long)

    /** Give what arrived its name: its own, or the next free one if another photo has it. */
    private fun settle(temp: File, wanted: File): File {
        if (wanted.isFile && identical(temp, wanted)) { temp.delete(); return wanted }
        val to = free(wanted)
        if (!temp.renameTo(to)) throw IOException("it could not be given its name")
        return to
    }

    companion object {
        const val MOST = 8
        private const val TEMP = ".part"

        private fun isTemp(name: String) = name.startsWith(".") && name.endsWith(TEMP)

        fun free(wanted: File): File {
            if (!wanted.exists()) return wanted
            val stem = wanted.nameWithoutExtension
            val ext = wanted.extension.let { if (it.isEmpty()) "" else ".$it" }
            var n = 1
            while (true) {
                val f = File(wanted.parentFile, "${stem}_$n$ext")
                if (!f.exists()) return f
                n++
            }
        }

        fun identical(a: File, b: File): Boolean {
            if (a.length() != b.length()) return false
            a.inputStream().buffered(1 shl 16).use { x ->
                b.inputStream().buffered(1 shl 16).use { y ->
                    while (true) {
                        val i = x.read()
                        if (i != y.read()) return false
                        if (i < 0) return true
                    }
                }
            }
        }

        /** On this network, rather than somewhere out on the internet. */
        fun isNear(a: InetAddress): Boolean =
            a.isLoopbackAddress || a.isSiteLocalAddress || a.isLinkLocalAddress ||
            (a.address.size == 16 && (a.address[0].toInt() and 0xfe) == 0xfc)

        private fun same(a: String, b: String) =
            MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

        private fun stamp() = SimpleDateFormat("yyyyMMddHHmmss", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }

        private fun portOf(t: String): InetSocketAddress? = try {
            val n = t.split(',').map { it.trim().toInt() }
            require(n.size == 6 && n.all { it in 0..255 })
            InetSocketAddress(InetAddress.getByAddress(ByteArray(4) { n[it].toByte() }), n[4] * 256 + n[5])
        } catch (e: Exception) { null }

        private fun eprtOf(t: String): InetSocketAddress? = try {
            val p = t.split(t[0])
            // Digits only: a host name here would be looked up.
            require(p[2].all { it.isLetterOrDigit() || it in ".:%" } && (':' in p[2] || p[2].all { it.isDigit() || it == '.' }))
            InetSocketAddress(InetAddress.getByName(p[2]), p[3].toInt())
        } catch (e: Exception) { null }

        private fun java.io.Closeable.quietly() { try { close() } catch (e: IOException) { } }
    }
}
