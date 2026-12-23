package com.photomanager.client

import android.content.Context
import com.photomanager.client.data.Api
import com.photomanager.client.data.ApiError
import com.photomanager.client.data.Backup
import com.photomanager.client.data.Checked
import com.photomanager.client.data.Link
import com.photomanager.client.data.LocalFile
import com.photomanager.client.data.Server
import com.photomanager.client.data.Servers
import com.photomanager.client.data.list
import com.photomanager.client.data.bool
import com.photomanager.client.data.str
import com.photomanager.client.phone.BackupWorker
import com.photomanager.client.phone.PhoneLibrary
import com.photomanager.client.phone.PhoneService
import com.photomanager.client.phone.Storage
import com.photomanager.client.phone.TransferSettings
import com.photomanager.client.phone.TransferStore
import com.photomanager.client.phone.What
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
        store.change { how(it).counting() }
        BackupWorker.schedule(context, store.now())
        recount()
    }

    fun ready() = scope.launch {
        store.withPassword()
        // An app updated from before days were counted starts counting now.
        store.change { it.counting() }
        BackupWorker.schedule(context, store.now())
        recount()
    }

    fun recount() = scope.launch {
        if (!Storage.allowed(context)) return@launch
        val set = store.now()
        for (w in What.entries) {
            val c = withContext(Dispatchers.IO) {
                val all = BackupWorker.files(context, w, set)
                val (sent, waiting) = all.partition { set.server.isNotBlank() &&
                    BackupWorker.ledger(context).holds(BackupWorker.place(set, w), it) }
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
            val kept = (got.here + got.aside + got.missing).count { Backup.isShot(it.file.name) } - n
            say((if (n == 0) "Nothing was removed." else "$n removed from this phone. The server has them.") +
                if (kept > 0) " $kept stay, because the server does not have all of them now." else "")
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
