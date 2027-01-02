package com.photomanager.client

import android.content.Context
import com.photomanager.client.data.Load
import com.photomanager.client.data.Loads
import com.photomanager.client.data.DayWay
import com.photomanager.client.data.PhoneTimeline
import com.photomanager.client.data.Api
import com.photomanager.client.data.ApiError
import com.photomanager.client.data.Backup
import com.photomanager.client.data.Card
import com.photomanager.client.data.Checked
import com.photomanager.client.data.Link
import com.photomanager.client.data.LocalFile
import com.photomanager.client.data.Missing
import com.photomanager.client.data.Server
import com.photomanager.client.data.Servers
import com.photomanager.client.data.list
import com.photomanager.client.data.bool
import com.photomanager.client.data.str
import com.photomanager.client.phone.BackupWorker
import com.photomanager.client.phone.CardSource
import com.photomanager.client.phone.Cards
import com.photomanager.client.phone.Locate
import com.photomanager.client.phone.PhoneLibrary
import com.photomanager.client.phone.PhoneService
import com.photomanager.client.phone.Share
import com.photomanager.client.phone.ShareWorker
import com.photomanager.client.phone.SyncWorker
import com.photomanager.client.phone.Storage
import com.photomanager.client.phone.TransferSettings
import com.photomanager.client.phone.TransferStore
import com.photomanager.client.phone.What
import com.photomanager.client.phone.Whereabouts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** What is on the phone, and how much of it the server has confirmed. */
data class Counted(val shots: Int = 0, val waiting: Int = 0, val waitingBytes: Long = 0,
                   val sent: Int = 0, val sentBytes: Long = 0, val known: Boolean = false,
                   /** Pictures of a kind the server does not take, by their ending. */
                   val passed: Map<String, Int> = emptyMap(), val away: List<String> = emptyList())

/** Asking the server what it still has, and what it said. */
data class Checking(val what: What, val done: Int = 0, val total: Int = 0,
                    val missing: List<LocalFile> = emptyList(), val place: String = "", val over: Boolean = false)

/** A day on a card: how many were taken, and how many of them the server lacks. */
data class CardDay(val day: java.time.LocalDate, val shots: Int, val new: Int)

data class CardNow(val source: CardSource? = null,
                   /** Looking: what at, how far. Blank when done. */
                   val doing: String = "", val done: Int = 0, val total: Int = 0,
                   val looked: Boolean = false, val shots: Int = 0, val new: Int = 0,
                   val days: List<CardDay> = emptyList(), val asked: Boolean = true, val error: String = "",
                   /** Sent before, and not on the server now. */
                   val gone: Int = 0)

/** Receiving from a camera and backing up: everything the Transfer pages show and press. */
class TransferState(
    private val context: Context,
    private val scope: CoroutineScope,
    private val say: (String) -> Unit,
    private val changed: () -> Unit,
) {
    private val store = TransferStore(context)
    val settings: StateFlow<TransferSettings> =
        store.all.stateIn(scope, SharingStarted.Eagerly, TransferSettings())
    val receiving get() = PhoneService.state
    val sending get() = BackupWorker.sending

    private val _counts = MutableStateFlow<Map<What, Counted>>(emptyMap())
    val counts: StateFlow<Map<What, Counted>> = _counts.asStateFlow()
    private val _binned = MutableStateFlow(0L)
    val binned: StateFlow<Long> = _binned.asStateFlow()

    private val _missing = MutableStateFlow(Missing())
    /** What the camera began to send and did not finish, and the numbers it left out. */
    val missing: StateFlow<Missing> = _missing.asStateFlow()

    init { scope.launch { withContext(Dispatchers.IO) { PhoneService.roll(context) }.now.collect { _missing.value = it } } }

    fun clearFailed() = scope.launch(Dispatchers.IO) { PhoneService.roll(context).clearFailed() }
    fun hideGaps() = scope.launch(Dispatchers.IO) { PhoneService.roll(context).hideGaps() }

    fun change(how: (TransferSettings) -> TransferSettings) = scope.launch {
        store.change { how(it).counting() }
        BackupWorker.schedule(context, store.now()); Whereabouts.schedule(context, store.now()); ShareWorker.schedule(context, store.now())
        SyncWorker.schedule(context, store.now())
        recount()
    }

    // ---------------------------------------------------------------- synced folders

    val syncing get() = SyncWorker.now
    val synced get() = SyncWorker.seen
    private val _copies = MutableStateFlow<Map<Share, Int>>(emptyMap())
    /** How many copies of each folder are on this phone. */
    val copies: StateFlow<Map<Share, Int>> = _copies.asStateFlow()

    fun countCopies() = scope.launch {
        val set = store.now()
        _copies.value = withContext(Dispatchers.IO) { Share.entries.filter { it.folder }.associateWith { SyncWorker.here(context, set, it) } }
    }

    fun lookAtSync() = scope.launch { if (store.now().server.isNotBlank()) SyncWorker.look(context); countCopies() }

    fun sync(on: Boolean) = scope.launch {
        if (!on) SyncWorker.leave(context)
        store.change { it.copy(sync = on, device = it.device.ifBlank { java.util.UUID.randomUUID().toString() }) }
        SyncWorker.schedule(context, store.now())
        if (on) { SyncWorker.look(context); syncAgain() } else SyncWorker.stop()
    }

    fun keep(what: Share, yes: Boolean) = wanting(mapOf(what.key to yes), null)
    fun previewRoom(gb: Int) = wanting(emptyMap(), gb)

    private fun wanting(wants: Map<String, Boolean>, room: Int?) = scope.launch {
        val no = SyncWorker.want(context, wants, room)
        if (no.isNotBlank()) say(no) else syncAgain()
    }

    fun syncNow() = SyncWorker.now(context)
    /** After another choice: at once, but not over mobile data without being asked. */
    private suspend fun syncAgain() = if (metered()) SyncWorker.soon(context, store.now(), seconds = 0) else SyncWorker.now(context)
    fun stopSync() = SyncWorker.stop()

    fun syncInto(what: Share, folder: String) = scope.launch {
        val set = store.now()
        val other = Share.entries.firstOrNull { it.folder && it != what && SyncWorker.folder(set, it).let { f ->
            f.startsWith(File(folder)) || File(folder).startsWith(f) } }
        if (other != null) { say("That folder is used for ${other.words}. Choose another."); return@launch }
        // The camera's own photos are no copies of the server's, and a whole storage is no folder to send.
        if (Storage.roots(context).any { it == File(folder) || File(it, "DCIM") == File(folder) } ||
            listOf(Storage.camera, Storage.inbox).any { it.startsWith(File(folder)) || File(folder).startsWith(it) }) {
            say("The camera's photos are in there. Choose a folder of its own."); return@launch }
        store.change { it.copy(syncFolders = it.syncFolders + (what.key to folder)) }
        countCopies(); syncAgain()
    }

    fun dropCopies(what: Share) = scope.launch {
        val n = SyncWorker.drop(context, what)
        say(if (n == 1) "1 copy removed from this phone." else "$n copies removed from this phone."); countCopies()
    }

    // ---------------------------------------------------------------- where the phone was

    private val _kept = MutableStateFlow<Pair<Int, java.time.LocalDate?>>(0 to null)
    val positions: StateFlow<Pair<Int, java.time.LocalDate?>> = _kept.asStateFlow()

    fun countPositions() = scope.launch { _kept.value = withContext(Dispatchers.IO) { Whereabouts.kept(context).kept() } }

    fun forgetPositions() = scope.launch {
        withContext(Dispatchers.IO) { Whereabouts.kept(context).forget() }
        PhoneLibrary.forgetPositions(context)
        say("The positions on this phone are gone."); countPositions(); showTimeline()
    }

    /** Hand the server what it was not told yet, and say what came of it. */
    fun shareNow() = scope.launch { say(ShareWorker.share(context)) }

    private val _timeline = MutableStateFlow<PhoneTimeline?>(null)
    /** Where this phone was, a day at a time. Null until it was asked for. */
    val timeline: StateFlow<PhoneTimeline?> = _timeline.asStateFlow()
    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    private suspend fun showTimeline() { if (_timeline.value != null) readTimeline() }

    private suspend fun readTimeline() {
        val got = PhoneLibrary.timeline()
        _timeline.value = got
        // The day on show stays on show, with what is new in it. At first, the newest.
        val shown = _way.value?.day?.takeIf { it in got?.all.orEmpty() }
        val day = wanted?.takeIf { it in got?.all.orEmpty() } ?: shown ?: got?.all?.lastOrNull()
        if (day == null) _way.value = null else openDay(day)
    }

    private val _way = MutableStateFlow<DayWay?>(null)
    /** The day the scrubber goes through. */
    val way: StateFlow<DayWay?> = _way.asStateFlow()
    private var wanted: java.time.LocalDate? = null

    /** Only the last day asked for may come on show, however long an earlier one takes. */
    fun openDay(day: java.time.LocalDate) {
        wanted = day
        scope.launch { val got = PhoneLibrary.way(day); if (wanted == day && got != null) _way.value = got }
    }

    /** Look through the phone's photos for where they were taken. The first time takes a while; what is known shows at once. */
    fun scanPlaces() = scope.launch {
        if (_scanning.value || !Storage.allowed(context)) return@launch
        _scanning.value = true
        try {
            if (PhoneLibrary.start(context) == null) { say("The library on this phone did not start."); return@launch }
            readTimeline()
            // A phone with years of photos on it is read in parts, and shows each as it is done.
            do {
                val got = PhoneLibrary.scanPlaces(context, seconds = 20) ?: break
                readTimeline()
            } while (!got.whole)
        } finally { _scanning.value = false }
    }

    /** The loads in the inbox, newest first. */
    private val _loads = MutableStateFlow<List<Load>>(emptyList())
    val loads: StateFlow<List<Load>> = _loads.asStateFlow()

    fun startNamed(named: String, then: () -> Unit) = scope.launch { store.change { it.copy(loadName = named.trim()) }; then() }
    fun nextLoad(named: String) = PhoneService.next(context, named)

    /** The last month's, for photos on the server that were sent before. */
    suspend fun handOver(api: Api?) = withContext(Dispatchers.IO) {
        val today = java.time.LocalDate.now()
        val days = (0L..30L).mapTo(HashSet()) { today.minusDays(it) }
        val own = if (PhoneLibrary.start(context) == null) emptyList() else {
            PhoneLibrary.scanPlaces(context, seconds = 60); PhoneLibrary.photoLines(days) }
        (Whereabouts.kept(context).around(days) + own).sorted().distinctBy { it.substring(0, 16) }
            .chunked(5000).forEach { api?.positions(it) }
    }

    fun ready() = scope.launch {
        store.withPassword()
        // An app updated from before days were counted starts counting now.
        store.change { it.counting() }
        BackupWorker.schedule(context, store.now()); Whereabouts.schedule(context, store.now())
        ShareWorker.schedule(context, store.now()); ShareWorker.now(context, store.now())
        SyncWorker.schedule(context, store.now()); SyncWorker.soon(context, store.now(), seconds = 3)
        Api.marked = { scope.launch { SyncWorker.soon(context, store.now()) } }
        recount()
    }

    fun recount() = scope.launch {
        if (!Storage.allowed(context)) return@launch
        val set = store.now()
        for (w in listOf(What.PHONE, What.INBOX)) {
            val c = withContext(Dispatchers.IO) {
                val all = BackupWorker.files(context, w, set)
                val (sent, waiting) = all.partition { set.server.isNotBlank() &&
                    BackupWorker.ledger(context).holds(BackupWorker.place(set, w), it) }
                if (w == What.INBOX) _loads.value = Loads.list(Storage.inbox, all, waiting.mapTo(HashSet()) { it.file.path })
                Counted(all.count { Backup.isShot(it.file.name) }, waiting.count { Backup.isShot(it.file.name) },
                        waiting.sumOf { it.size }, sent.count { Backup.isShot(it.file.name) },
                        sent.sumOf { it.size }, known = true,
                        passed = Backup.passedOver(if (w == What.PHONE) BackupWorker.folders(set) else listOf(Storage.inbox)),
                        away = if (w == What.PHONE) Backup.missing(BackupWorker.chosen(set)).map { it.name } else emptyList())
            }
            _counts.update { it + (w to c) }
        }
        _binned.value = withContext(Dispatchers.IO) {
            Storage.bins(context).sumOf { b ->
                b.walkTopDown().filter { it.isFile && it.name != ".nomedia" }.sumOf { it.length() } }
        }
    }

    // ---------------------------------------------------------------- the destination

    /** Point the backup at a server, with folders of its own to start from. */
    fun choose(s: Server, quietly: Boolean = false) = scope.launch {
        // Offered rather than pressed: out of reach is then nothing to complain of.
        val say = if (quietly) { _ -> } else say
        val api = apiOf(s)
        if (api == null) { say("${s.name} did not answer. Choose it when it is in reach."); return@launch }
        try {
            val said = api.client()
            if (s.locked && !said.bool("signed_in")) {
                say("${s.name} needs its password. Enter it under Servers."); return@launch
            }
            if ("upload" !in (said["can"] as? kotlinx.serialization.json.JsonArray).orEmpty()
                    .map { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }) {
                say("${s.name} runs Gallery Manager ${said.str("release")}. Receiving photos needs 4.1.0 or later."); return@launch
            }
            fun tree(key: String) = said.list("trees").firstOrNull { it.str("key") == key }.str("path")
            val library = tree("library")
            if (library.isBlank()) { say("Set a library folder in Setup on ${s.name} first."); return@launch }
            store.change { t ->
                if (t.server == s.id && t.backupInto.isNotBlank()) t
                else t.copy(server = s.id,
                            backupInto = Backup.join(Backup.join(library, "From phone"),
                                                     safe(PhoneLibrary.deviceName(context))),
                            // Setup's Inbox is where that server's own tools look for new
                            // photos. Without one, a folder of its own in the library.
                            inboxInto = tree("inbox").ifBlank { Backup.join(library, "Camera inbox") })
            }
            ShareWorker.schedule(context, store.now())
            recount()
        } catch (e: Exception) { say(e.message ?: "${s.name} did not say where its library is.") }
    }

    private fun safe(name: String) = name.map { if (it in "<>:\"|?*/\\") '_' else it }.joinToString("").trim(' ', '.')

    /** To a server that is not the one on screen: a look of its own, and its own proof. */
    suspend fun apiOf(s: Server): Api? {
        val http = Api.http()
        val link = Link(http)
        link.follow(s)
        return if (link.again() == null) null else Api(s, http, link)
    }

    /** On a connection that is counted, by Android's own word for it. */
    fun metered(): Boolean =
        context.getSystemService(android.net.ConnectivityManager::class.java)?.isActiveNetworkMetered == true

    fun send(what: What) {
        if (settings.value.server.isBlank()) { say("Choose the server first."); return }
        BackupWorker.now(context, what, byHand = true)
    }

    fun stopSending() = BackupWorker.stop()

    // ---------------------------------------------------------------- a card, a drive, a camera on a cable

    val cards get() = Cards.here
    private val _card = MutableStateFlow(CardNow())
    val card: StateFlow<CardNow> = _card.asStateFlow()
    private var looking: Job? = null

    fun listenForCards() = Cards.listen(context)

    /** Connected means here: worth a line, for the last photos before it. */
    private fun noteHere() = scope.launch {
        if (store.now().locating != Locate.NEVER) { Whereabouts.noteNow(context); countPositions() }
    }

    fun refreshCards() = Cards.refresh(context)
    fun pickCard(tree: android.net.Uri) = scope.launch {
        withContext(Dispatchers.IO) { Cards.pick(context, tree) }
        cards.value.filterIsInstance<CardSource.Picked>().firstOrNull()?.let(::look)
    }

    /** It was pulled out, or another destination was chosen: what was found no longer holds. */
    fun forgetCard() {
        looking?.cancel(); BackupWorker.card = null; _card.value = CardNow()
        _counts.update { it - What.CARD }
    }

    /** Read what is on it and find what the server does not have. Sends nothing. */
    fun look(source: CardSource) {
        forgetCard()
        _card.value = CardNow(source, doing = "Reading ${source.name}")
        Cards.allow(context, source) { yes ->
            if (!yes) { _card.value = CardNow(source, error = "Android was told not to let the app use this camera."); return@allow }
            noteHere()
            looking = scope.launch {
                try {
                    val set = store.now()
                    val to = Servers(context).all.first().firstOrNull { it.id == set.server && !it.local }
                    if (to == null || set.inboxInto.isBlank()) { _card.value = CardNow(source); return@launch }
                    val api = apiOf(to) ?: throw java.io.IOException("${to.name} did not answer.")
                    val can = (api.client()["can"] as? kotlinx.serialization.json.JsonArray).orEmpty()
                        .any { (it as? kotlinx.serialization.json.JsonPrimitive)?.content == "known" }
                    val found = withContext(Dispatchers.IO) {
                        val job = coroutineContext[Job]
                        Card.look(api, set.inboxInto, BackupWorker.place(set, What.CARD), Cards.files(context, source),
                                  BackupWorker.ledger(context), can, stopped = { job?.isActive == false }) { done, all ->
                            _card.update { it.copy(doing = "Comparing with ${to.name}", done = done, total = all) }
                        }
                    }
                    BackupWorker.card = found
                    // What came over the cable or from the card is not missing from the Wi-Fi.
                    withContext(Dispatchers.IO) {
                        val not = (found.new + found.gone).toSet()
                        PhoneService.roll(context).elsewhere(found.all.filter { it !in not }.map { it.name })
                    }
                    val new = found.new.filter { Backup.isShot(it.name) }
                    val fresh = new.toSet()
                    fun day(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
                    _counts.update { it + (What.CARD to Counted(found.all.size, new.size, found.new.sumOf { f -> f.size }, known = true)) }
                    _card.value = CardNow(source, looked = true, shots = found.all.size, new = new.size, asked = found.asked,
                        gone = found.gone.count { Backup.isShot(it.name) },
                        days = found.all.groupBy { day(it.modified) }.map { (d, on) -> CardDay(d, on.size, on.count { it in fresh }) }
                            .sortedByDescending { it.day })
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { _card.value = CardNow(source, error = e.message ?: "It could not be read.") }
            }
        }
    }

    /** What is not on the server any more is sent with the rest. */
    fun sendGone() {
        val all = BackupWorker.card?.again() ?: return
        BackupWorker.card = all
        val n = all.new.count { Backup.isShot(it.name) }
        _card.update { it.copy(new = n, gone = 0) }
        _counts.update { it + (What.CARD to Counted(all.all.size, n, all.new.sumOf { f -> f.size }, known = true)) }
    }

    // ---------------------------------------------------------------- making room

    private val _checking = MutableStateFlow<Checking?>(null)
    val checking: StateFlow<Checking?> = _checking.asStateFlow()

    /** The server's answer about everything it was sent, or null when that was said instead. */
    private suspend fun ask(what: What, set: TransferSettings, files: List<LocalFile>): Checked? {
        val s = Servers(context).all.first().firstOrNull { it.id == set.server && !it.local }
        val api = s?.let { apiOf(it) }
        if (api == null) { say("${s?.name ?: "The server"} did not answer, so nothing was removed or changed."); return null }
        val into = if (what == What.PHONE) set.backupInto else set.inboxInto
        val got = Backup.check(api, into, BackupWorker.place(set, what), files, BackupWorker.ledger(context)) { n ->
            _checking.update { it?.copy(done = n) } }
        if (got == null) say("${s.name} is too old to say what it still has. Update it to Gallery Manager 4.2.0 or later.")
        return got
    }

    private fun checked(what: What, work: suspend (TransferSettings, List<LocalFile>) -> Checking?) = scope.launch {
        if (_checking.value?.over == false) return@launch
        var after: Checking? = null
        try {
            val set = store.now()
            _checking.value = Checking(what)
            after = withContext(Dispatchers.IO) {
                val place = BackupWorker.place(set, what)
                val files = BackupWorker.files(context, what, set)
                _checking.value = Checking(what, 0, files.count { BackupWorker.ledger(context).holds(place, it) })
                work(set, files)
            }
        } catch (e: ApiError) { say(e.message ?: "The server did not say what it has.") }
        catch (e: java.io.IOException) { say("A file could not be read, so it stopped there.") }
        finally { _checking.value = after }
        recount(); changed()
    }

    /**
     * Remove from the inbox what the server has NOW. What was written down when
     * it was sent is not enough: the copy may have been deleted there since, or
     * its disk lost, and this would then be the last one. So the server looks
     * for each and reads it through, and every file here is compared with what
     * was sent before it goes. A shot goes whole or stays whole.
     */
    fun clearSent() = checked(What.INBOX) { set, all ->
        val got = ask(What.INBOX, set, all)
        if (got != null) {
            val ledger = BackupWorker.ledger(context)
            val place = BackupWorker.place(set, What.INBOX)
            val gone = ArrayList<File>()
            val sure = got.here.filter { ledger.sentWhole(place, it) }
            for (f in Backup.removable(all, sure))
                // Looked at once more: a rating may have been given meanwhile.
                if (f.file.length() == f.size && f.file.lastModified() == f.modified && f.file.delete()) {
                    ledger.forget(place, f.file.path)
                    gone += f.file
                }
            Storage.inbox.walkBottomUp().filter { it.isDirectory && it != Storage.inbox }.forEach { it.delete() }
            Storage.announce(context, gone)
            PhoneLibrary.changed()
            val n = gone.count { Backup.isShot(it.name) }
            val kept = (got.here + got.aside + got.elsewhere + got.missing).count { Backup.isShot(it.file.name) } - n
            say((if (n == 0) "Nothing was removed." else "$n removed from this phone. The server has them.") +
                if (kept > 0) " $kept stay, because the server could not confirm all of each." else "")
        }
        null
    }

    /** Is everything that was sent still there? Changes nothing; what is missing is offered to be sent again. */
    fun check(what: What) = checked(what) { set, all ->
        val got = ask(what, set, all)
        when {
            got == null -> null
            got.missing.isEmpty() -> {
                val aside = got.aside.count { Backup.isShot(it.file.name) }
                say("The server has all of them." + if (aside > 0) " $aside are culled or in its Recycle Bin." else "")
                null
            }
            else -> Checking(what, missing = got.missing, place = BackupWorker.place(set, what), over = true)
        }
    }

    fun forgetCheck() { if (_checking.value?.over == true) _checking.value = null }

    /** Send again what the server no longer has. */
    fun sendMissing(c: Checking) {
        _checking.value = null
        scope.launch {
            withContext(Dispatchers.IO) { c.missing.forEach { BackupWorker.ledger(context).lose(c.place, it.file.path) } }
            recount(); send(c.what)
        }
    }

    fun emptyBin() = scope.launch {
        withContext(Dispatchers.IO) {
            Storage.bins(context).forEach { b ->
                b.listFiles().orEmpty().filter { it.name != ".nomedia" }.forEach { it.deleteRecursively() } }
        }
        say("The bin is empty."); recount()
    }

    /** A new folder on the phone, and its path. */
    suspend fun makePhoneFolder(where: String, name: String): String = withContext(Dispatchers.IO) {
        val to = File(where, safe(name).ifBlank { throw ApiError("Give the folder a name.") })
        if (to.exists()) throw ApiError("There is a folder of that name already.")
        if (!to.mkdir()) throw ApiError("It could not be made here.")
        to.path
    }

    /** A folder on the phone, picked from the phone's own list of them. */
    fun phoneFolders(path: String): ToolsState.Places {
        val tops = Storage.roots(context)
        // With a card in the phone there are two places to start from.
        if (path.isBlank() && tops.size > 1) return ToolsState.Places("", null, tops.mapIndexed { n, f ->
            ToolsState.Place(if (n == 0) "This phone" else "SD card", f.path, false, true) }, "")
        val at = if (path.isBlank()) Storage.main else File(path)
        val up = if (at in tops) "".takeIf { tops.size > 1 } else at.parent
        return ToolsState.Places(at.path, up, at.listFiles().orEmpty()
            .filter { it.isDirectory && !it.name.startsWith(".") && it.name != "#recycle" }
            .sortedBy { it.name.lowercase() }
            .map { ToolsState.Place(it.name, it.path, false, true) }, "")
    }
}
