package com.photomanager.client.phone

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.photomanager.client.data.Api
import com.photomanager.client.data.ApiError
import com.photomanager.client.data.Backup
import com.photomanager.client.data.SyncBook
import com.photomanager.client.data.SyncDevice
import com.photomanager.client.data.SyncFolder
import com.photomanager.client.data.Synced
import com.photomanager.client.data.TreeDone
import com.photomanager.client.data.list
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.util.concurrent.TimeUnit

/** What can be kept the same here and on the server, by the server's own names for it. */
enum class Share(val key: String, val words: String, val why: String) {
    PREVIEWS("previews", "Previews", "Smaller photos, to look at and rate without the server"),
    DEVELOP("develop", "Develop", "What was sent to develop, to open in Lightroom"),
    DEVELOPED("developed", "Developed", "Edits saved in this folder go to the server"),
    MARKS("marks", "Stars, colours and tags", "A rating given on one device reaches the others");

    val folder get() = this != MARKS
}

data class SyncNow(val on: Boolean = false, val doing: String = "", val done: Int = 0, val total: Int = 0)

/** What the server said last: its folders, this phone as it knows it, and the other devices. */
data class SyncSeen(val folders: List<SyncFolder> = emptyList(), val me: SyncDevice? = null,
                    val others: List<SyncDevice> = emptyList(), val asked: Boolean = false, val error: String = "")

/**
 * Keeps this phone's synced folders and marks the same as the server's (data/Synced.kt).
 *
 * As the app opens, half a minute after a rating, every hour, and when it is pressed. Hourly and not oftener
 * because each time the server reads its folders through, and a NAS that is asked every few minutes never rests.
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val byHand = inputData.getBoolean("by_hand", false)
        if (byHand) try { setForeground(info("Syncing", 0, 0)) } catch (e: Exception) { }   // not always allowed
        var told = 0L
        sync(applicationContext, { isStopped }) { words, done, total ->
            if (total > 0 && System.currentTimeMillis() - told > 1500) {
                told = System.currentTimeMillis()
                try { setForeground(info(words, done, total)) } catch (e: Exception) { }
            }
        }
        return Result.success()
    }

    override suspend fun getForegroundInfo() = info("Syncing", 0, 0)

    private fun info(words: String, done: Int, total: Int): ForegroundInfo {
        val n = Notices.quiet(applicationContext, words, if (total > 0) "$done of $total" else "", done, total)
        return if (Build.VERSION.SDK_INT >= 29)
            ForegroundInfo(Notices.SYNC, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(Notices.SYNC, n)
    }

    companion object {
        private val turn = Mutex()
        private val _now = MutableStateFlow(SyncNow())
        val now: StateFlow<SyncNow> = _now.asStateFlow()
        private val _seen = MutableStateFlow(SyncSeen())
        val seen: StateFlow<SyncSeen> = _seen.asStateFlow()
        private var book: SyncBook? = null
        @Volatile private var stop = false

        @Synchronized private fun book(context: Context): SyncBook =
            book ?: SyncBook(File(context.applicationContext.filesDir, "synced.json")).also { book = it }

        fun folder(set: TransferSettings, s: Share) = File(set.syncFolders[s.key]
            ?: File(Storage.main, "Pictures/Gallery Manager/${s.words}").path)

        /** The files on this phone that are copies of the server's own. Backing them up would send them round. */
        fun copies(context: Context, set: TransferSettings): Set<String> = listOf(Share.PREVIEWS, Share.DEVELOP).flatMapTo(HashSet()) { s ->
            val at = folder(set, s); book(context).holds(s.key, at)?.keys?.toList().orEmpty().map { File(at, it).path } }

        private fun failed(e: Exception) = if (e is ApiError && e.code == 404) "The server needs Gallery Manager 4.10.0 or later for this."
                                           else e.message ?: "The server did not answer."

        private suspend fun read(api: Api, id: String) {
            val o = api.get("/api/sync", emptyList())
            val all = o.list("devices").map(Synced::device)
            _seen.value = SyncSeen(Synced.folders(o), all.firstOrNull { it.id == id }, all.filter { it.id != id }, true)
        }

        private suspend fun hello(api: Api, context: Context, set: TransferSettings, has: Map<String, TreeDone> = emptyMap(), said: String? = null): JsonObject =
            Synced.ask(api, "hello", "id" to JsonPrimitive(set.device), "name" to JsonPrimitive(PhoneLibrary.deviceName(context)),
                "has" to JsonObject(has.mapValues { Synced.has(it.value) }), "said" to JsonPrimitive(said))

        /** What the server knows, for the page. Turning it on is what adds this phone to its list. */
        suspend fun look(context: Context) = withContext(Dispatchers.IO) {
            val set = TransferStore(context).now()
            val api = reach(context, set.server)
            if (api == null) { _seen.value = _seen.value.copy(error = "The server did not answer."); return@withContext }
            try { if (set.sync) hello(api, context, set); read(api, set.device) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { _seen.value = _seen.value.copy(error = failed(e)) }
        }

        /** Another choice of what this phone keeps, or how much room previews may take. The server holds the answer. */
        suspend fun want(context: Context, wants: Map<String, Boolean> = emptyMap(), room: Int? = null): String = withContext(Dispatchers.IO) {
            val set = TransferStore(context).now()
            val api = reach(context, set.server) ?: return@withContext "The server did not answer, so nothing was changed."
            try {
                hello(api, context, set)
                Synced.ask(api, "want", "id" to JsonPrimitive(set.device),
                    "wants" to JsonObject(wants.mapValues { JsonPrimitive(it.value) }), "room" to JsonPrimitive(room))
                read(api, set.device); ""
            } catch (e: CancellationException) { throw e } catch (e: Exception) { failed(e) }
        }

        /** Out of the server's list. What was copied stays here. */
        suspend fun leave(context: Context) = withContext(Dispatchers.IO) {
            val set = TransferStore(context).now()
            try { reach(context, set.server)?.let { Synced.ask(it, "forget", "id" to JsonPrimitive(set.device)); read(it, set.device) } }
            catch (e: CancellationException) { throw e } catch (e: Exception) { }
        }

        /** Take the copies of one folder off this phone. */
        suspend fun drop(context: Context, s: Share): Int = withContext(Dispatchers.IO) { turn.withLock {
            val set = TransferStore(context).now()
            Synced.drop(book(context), s.key, folder(set, s)) { Storage.announce(context, it) }
                .also { PhoneLibrary.changed() }
        } }

        /** How many copies of one folder are on this phone. */
        fun here(context: Context, set: TransferSettings, s: Share): Int = book(context).holds(s.key, folder(set, s))?.size ?: 0

        fun stop() { stop = true }

        private suspend fun sync(app: Context, over: () -> Boolean, tell: suspend (String, Int, Int) -> Unit) = withContext(Dispatchers.IO) { turn.withLock {
            val store = TransferStore(app)
            val set = store.now()
            if (!set.sync || set.server.isBlank() || set.device.isBlank()) return@withLock
            stop = false
            _now.value = SyncNow(true, "Looking for changes")
            var words = ""; var trouble = false
            try {
                val far = reach(app, set.server) ?: run { words = "The server did not answer. It syncs when it is in reach."; return@withLock }
                val wants = Synced.device(hello(far, app, set)["device"] as? JsonObject ?: throw ApiError("The server did not say what to sync.")).wants
                read(far, set.device)
                val may = Storage.allowed(app)
                val near = if (may) PhoneLibrary.api(app) else null
                val marks = wants["marks"] == true
                val has = HashMap<String, TreeDone>(); val said = ArrayList<String>(); val wrong = ArrayList<String>()
                if (!may) wrong += "Gallery Manager may not see the photos on this phone."
                val stopped = { stop || over() }
                var step = ""
                val sync = Synced(far, near, book(app), aside = ::aside, arrived = { Storage.announce(app, it) }, stopped = stopped) { file, done, total ->
                    _now.value = SyncNow(true, "$step  ·  $file", done, total); tell(step, done, total) }

                if (may && marks && near != null) try {
                    val n = sync.shots()
                    if (n > 0) said += "$n of this phone's photos got new marks"
                    if (!stopped()) has["marks"] = TreeDone()
                } catch (e: ApiError) { if (e.code == 0) throw e; wrong += e.message.orEmpty() }
                for (s in listOf(Share.DEVELOP, Share.PREVIEWS)) if (may && wants[s.key] == true && !stopped()) {
                    step = s.words
                    try {
                        val r = sync.down(s.key, folder(set, s), set.device, marks)
                        has[s.key] = r
                        listOfNotNull("${r.got} new".takeIf { r.got > 0 }, "${r.removed} removed".takeIf { r.removed > 0 },
                                      "${r.marked} marked".takeIf { r.marked > 0 }, "${r.left} left".takeIf { r.left > 0 })
                            .takeIf { it.isNotEmpty() }?.let { said += "${s.words}: ${it.joinToString(", ")}" }
                        if (r.why.isNotBlank() && r.why != "Stopped.") wrong += r.why
                    } catch (e: ApiError) { if (e.code == 0 || e.needsPassword) throw e; wrong += "${s.words}: ${e.message}" }
                }
                if (may && wants[Share.DEVELOPED.key] == true && !stopped()) up(app, far, set, stopped, has, said, wrong)
                PhoneLibrary.changed()
                hello(far, app, set, has, wrong.joinToString(" "))
                read(far, set.device)
                trouble = wrong.isNotEmpty()
                words = (said.map { "$it." } + wrong).joinToString(" ").ifBlank { if (stopped()) "Stopped." else "Everything is in sync." }
            } catch (e: CancellationException) { words = "Stopped."; throw e }
            catch (e: Exception) { words = failed(e); trouble = (e as? ApiError)?.code != 0 }
            finally {
                _now.value = SyncNow()
                if (words.isNotBlank()) withContext(kotlinx.coroutines.NonCancellable) {
                    store.change { it.copy(syncSaid = LastSent(words, System.currentTimeMillis(), trouble)) } }
            }
        } }

        /** Finished edits, by the same road as every photo that is sent: asked about first, checked as they land. */
        private suspend fun up(app: Context, far: Api, set: TransferSettings, stopped: () -> Boolean,
                               has: HashMap<String, TreeDone>, said: ArrayList<String>, wrong: ArrayList<String>) {
            val into = _seen.value.folders.firstOrNull { it.key == Share.DEVELOPED.key }?.path.orEmpty()
            val from = folder(set, Share.DEVELOPED)
            from.mkdirs()
            if (into.isBlank()) { wrong += "Choose the Developed folder in Setup on the server first."; return }
            val place = "${set.server}|$into"; val ledger = BackupWorker.ledger(app)
            val all = Backup.scan(listOf(from), listOf(from))
            val due = Backup.due(all, ledger, place)
            if (due.isNotEmpty()) {
                val telling = com.photomanager.client.data.Telling(far, into, Share.DEVELOPED.words)
                var at = com.photomanager.client.data.BackupProgress()
                val r = Backup.send(far, into, place, due, ledger, stopped) { p ->
                    at = p; telling.at(p); _now.value = SyncNow(true, "Developed  ·  ${p.now}", p.done, p.total) }
                telling.end(at, r)
                if (r.sent > 0) said += "Developed: ${r.sent} sent"
                if (r.offline) throw ApiError(r.stopped)
                r.failed.firstOrNull()?.let { wrong += "${it.first}: ${it.second}" }
            }
            has[Share.DEVELOPED.key] = TreeDone(all.size, all.sumOf { it.size }, Backup.due(all, ledger, place).size)
        }

        /** Somebody's own file where a copy has to go: into the bin of this phone, under a name that is free. */
        private fun aside(f: File) {
            val bin = File(Storage.main, "#recycle").apply { mkdirs() }
            val to = generateSequence(0) { it + 1 }.map { n -> File(bin, if (n == 0) f.name else "${f.nameWithoutExtension}_$n.${f.extension}") }.first { !it.exists() }
            if (!f.renameTo(to)) throw java.io.IOException("${f.name} could not be moved out of the way.")
        }

        private fun conditions(set: TransferSettings) = Constraints.Builder()
            .setRequiredNetworkType(if (set.syncWifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED).build()

        fun schedule(context: Context, set: TransferSettings) {
            val w = WorkManager.getInstance(context)
            if (!set.sync || set.server.isBlank()) { w.cancelUniqueWork("sync"); w.cancelUniqueWork("sync-soon"); return }
            w.enqueueUniquePeriodicWork("sync", ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<SyncWorker>(1, TimeUnit.HOURS).setConstraints(conditions(set)).build())
        }

        fun now(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork("sync-now", ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<SyncWorker>().setInputData(workDataOf("by_hand" to true)).build())
        }

        /** After a rating, or as the app opens. Each rating starts the wait again, so a hundred of them are one sync. */
        fun soon(context: Context, set: TransferSettings, seconds: Long = 30) {
            if (set.sync && set.server.isNotBlank()) WorkManager.getInstance(context).enqueueUniqueWork("sync-soon", ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<SyncWorker>().setInitialDelay(seconds, TimeUnit.SECONDS).setConstraints(conditions(set)).build())
        }
    }
}
