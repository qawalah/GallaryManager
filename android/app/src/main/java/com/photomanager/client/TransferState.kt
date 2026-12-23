package com.photomanager.client

import android.content.Context
import com.photomanager.client.data.Api
import com.photomanager.client.data.Backup
import com.photomanager.client.data.Card
import com.photomanager.client.data.Link
import com.photomanager.client.data.LocalFile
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
                   val sent: Int = 0, val sentBytes: Long = 0, val known: Boolean = false)

/** A day on a card: how many were taken, and how many of them the server lacks. */
data class CardDay(val day: java.time.LocalDate, val shots: Int, val new: Int)

data class CardNow(val source: CardSource? = null,
                   /** Looking: what at, how far. Blank when done. */
                   val doing: String = "", val done: Int = 0, val total: Int = 0,
                   val looked: Boolean = false, val shots: Int = 0, val new: Int = 0,
                   val days: List<CardDay> = emptyList(), val asked: Boolean = true, val error: String = "")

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

    fun change(how: (TransferSettings) -> TransferSettings) = scope.launch {
        store.change(how)
        BackupWorker.schedule(context, store.now()); Whereabouts.schedule(context, store.now())
        recount()
    }

    // ---------------------------------------------------------------- where the phone was

    private val _kept = MutableStateFlow<Pair<Int, java.time.LocalDate?>>(0 to null)
    val positions: StateFlow<Pair<Int, java.time.LocalDate?>> = _kept.asStateFlow()

    fun countPositions() = scope.launch { _kept.value = withContext(Dispatchers.IO) { Whereabouts.kept(context).kept() } }

    fun forgetPositions() = scope.launch {
        withContext(Dispatchers.IO) { Whereabouts.kept(context).forget() }
        say("The positions on this phone are gone."); countPositions()
    }

    /** The last month's, for photos on the server that were sent before. */
    suspend fun handOver(api: Api?) = withContext(Dispatchers.IO) {
        val today = java.time.LocalDate.now()
        Whereabouts.kept(context).around((0L..30L).mapTo(HashSet()) { today.minusDays(it) })
            .chunked(5000).forEach { api?.positions(it) }
    }

    fun ready() = scope.launch { store.withPassword(); recount() }

    fun recount() = scope.launch {
        if (!Storage.allowed(context)) return@launch
        val set = store.now()
        for (w in listOf(What.PHONE, What.INBOX)) {
            val c = withContext(Dispatchers.IO) {
                val all = BackupWorker.files(context, w, set)
                val (sent, waiting) = all.partition { set.server.isNotBlank() &&
                    BackupWorker.ledger(context).holds(BackupWorker.place(set, w), it) }
                Counted(all.count { Backup.isShot(it.file.name) }, waiting.count { Backup.isShot(it.file.name) },
                        waiting.sumOf { it.size }, sent.count { Backup.isShot(it.file.name) },
                        sent.sumOf { it.size }, known = true)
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
                    val new = found.new.filter { Backup.isShot(it.name) }
                    val fresh = new.toSet()
                    fun day(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
                    _counts.update { it + (What.CARD to Counted(found.all.size, new.size, found.new.sumOf { f -> f.size }, known = true)) }
                    _card.value = CardNow(source, looked = true, shots = found.all.size, new = new.size, asked = found.asked,
                        days = found.all.groupBy { day(it.modified) }.map { (d, on) -> CardDay(d, on.size, on.count { it in fresh }) }
                            .sortedByDescending { it.day })
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { _card.value = CardNow(source, error = e.message ?: "It could not be read.") }
            }
        }
    }

    // ---------------------------------------------------------------- making room

    /**
     * Remove from the inbox what the server has, exactly as it is here now. The
     * server answered each with the fingerprint of what it wrote, and every one
     * is read through and compared with it before it goes. A photo changed
     * since then no longer matches and stays.
     */
    fun clearSent() = scope.launch {
        val set = store.now()
        val n = withContext(Dispatchers.IO) {
            val place = BackupWorker.place(set, What.INBOX)
            val gone = ArrayList<File>()
            for (f: LocalFile in BackupWorker.files(context, What.INBOX, set))
                if (BackupWorker.ledger(context).sentWhole(place, f) && f.file.delete()) {
                    BackupWorker.ledger(context).forget(place, f.file.path)
                    gone += f.file
                }
            Storage.inbox.walkBottomUp().filter { it.isDirectory && it != Storage.inbox }.forEach { it.delete() }
            Storage.announce(context, gone)
            PhoneLibrary.changed()
            gone.count { Backup.isShot(it.name) }
        }
        say(if (n == 0) "Nothing to remove." else "$n removed from this phone. The server has them.")
        recount(); changed()
    }

    fun emptyBin() = scope.launch {
        withContext(Dispatchers.IO) {
            Storage.bins(context).forEach { b ->
                b.listFiles().orEmpty().filter { it.name != ".nomedia" }.forEach { it.deleteRecursively() } }
        }
        say("The bin is empty."); recount()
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
