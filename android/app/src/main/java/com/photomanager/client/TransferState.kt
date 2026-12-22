package com.photomanager.client

import android.content.Context
import com.photomanager.client.data.Api
import com.photomanager.client.data.Backup
import com.photomanager.client.data.Link
import com.photomanager.client.data.LocalFile
import com.photomanager.client.data.Server
import com.photomanager.client.data.list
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
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** What is on the phone, and how much of it the server has confirmed. */
data class Counted(val shots: Int = 0, val waiting: Int = 0, val waitingBytes: Long = 0,
                   val sent: Int = 0, val sentBytes: Long = 0, val known: Boolean = false)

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
        BackupWorker.schedule(context, store.now())
        recount()
    }

    fun ready() = scope.launch { store.withPassword(); recount() }

    fun recount() = scope.launch {
        if (!Storage.allowed(context)) return@launch
        val set = store.now()
        for (w in What.entries) {
            val c = withContext(Dispatchers.IO) {
                val all = BackupWorker.files(w, set)
                val (sent, waiting) = all.partition { set.server.isNotBlank() &&
                    BackupWorker.ledger(context).holds(BackupWorker.place(set, w), it) }
                Counted(all.count { Backup.isShot(it.file.name) }, waiting.count { Backup.isShot(it.file.name) },
                        waiting.sumOf { it.size }, sent.count { Backup.isShot(it.file.name) },
                        sent.sumOf { it.size }, known = true)
            }
            _counts.update { it + (w to c) }
        }
        _binned.value = withContext(Dispatchers.IO) {
            Storage.bin.walkTopDown().filter { it.isFile && it.name != ".nomedia" }.sumOf { it.length() }
        }
    }

    // ---------------------------------------------------------------- the destination

    /** Point the backup at a server, with folders of its own to start from. */
    fun choose(s: Server) = scope.launch {
        val api = apiOf(s)
        if (api == null) { say("${s.name} did not answer. Choose it when it is in reach."); return@launch }
        try {
            val said = api.client()
            if ("upload" !in (said["can"] as? kotlinx.serialization.json.JsonArray).orEmpty()
                    .map { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }) {
                say("${s.name} runs Photo Manager ${said.str("release")}. Receiving photos needs 4.1.0 or later."); return@launch
            }
            val library = said.list("trees").firstOrNull { it.str("key") == "library" }.str("path")
            if (library.isBlank()) { say("Set a library folder in Setup on ${s.name} first."); return@launch }
            store.change { t ->
                if (t.server == s.id && t.backupInto.isNotBlank()) t
                else t.copy(server = s.id,
                            backupInto = Backup.join(Backup.join(library, "From phone"),
                                                     safe(PhoneLibrary.deviceName(context))),
                            inboxInto = Backup.join(library, "Camera inbox"))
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

    fun send(what: What) {
        if (settings.value.server.isBlank()) { say("Choose the server first."); return }
        BackupWorker.now(context, what, byHand = true)
    }

    fun stopSending() = BackupWorker.stop()

    // ---------------------------------------------------------------- making room

    /**
     * Remove from the inbox what the server has, exactly as it is here now. The
     * server answered each with the fingerprint of what it wrote, and a photo
     * changed since then no longer matches and stays.
     */
    fun clearSent() = scope.launch {
        val set = store.now()
        val n = withContext(Dispatchers.IO) {
            val place = BackupWorker.place(set, What.INBOX)
            val gone = ArrayList<File>()
            for (f: LocalFile in BackupWorker.files(What.INBOX, set))
                if (BackupWorker.ledger(context).holds(place, f) && f.file.delete()) gone += f.file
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
            Storage.bin.listFiles().orEmpty().filter { it.name != ".nomedia" }.forEach { it.deleteRecursively() }
        }
        say("The bin is empty."); recount()
    }

    /** A folder on the phone, picked from the phone's own list of them. */
    fun phoneFolders(path: String): ToolsState.Places {
        val at = if (path.isBlank()) Storage.main else File(path)
        val up = at.takeIf { it != Storage.main }?.parent
        return ToolsState.Places(at.path, up, at.listFiles().orEmpty()
            .filter { it.isDirectory && !it.name.startsWith(".") && it.name != "#recycle" }
            .sortedBy { it.name.lowercase() }
            .map { ToolsState.Place(it.name, it.path, false, true) }, "")
    }
}
