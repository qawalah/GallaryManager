package com.photomanager.client.phone

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.BackoffPolicy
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
import com.photomanager.client.data.Backup
import com.photomanager.client.data.BackupProgress
import com.photomanager.client.data.BackupResult
import com.photomanager.client.data.Card
import com.photomanager.client.data.Ledger
import com.photomanager.client.data.Look
import com.photomanager.client.data.Placing
import com.photomanager.client.data.Link
import com.photomanager.client.data.LocalFile
import com.photomanager.client.data.Servers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

/** What is sent. The camera's photos go to one folder, whichever way they came. */
enum class What(val words: String) { PHONE("Phone backup"), INBOX("Camera inbox"), CARD("Card backup") }

data class Sending(val what: What? = null, val progress: BackupProgress = BackupProgress(),
                   /** How the last one ended, per kind, until the next starts. */
                   val said: Map<What, String> = emptyMap())

/**
 * Sending photos to a server, in the background.
 *
 * Android's own scheduler runs it, so it survives the app being closed, waits
 * for the Wi-Fi it was told to wait for, and picks up after a restart. What was
 * sent is written down file by file, so being stopped anywhere costs one file.
 */
class BackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val what = What.entries.firstOrNull { it.name == inputData.getString("what") } ?: What.PHONE
        val byHand = inputData.getBoolean("by_hand", false)
        val r = turn.withLock {
            stop = false                 // a Stop pressed for the one before is not for this one
            _sending.value = _sending.value.copy(what = what, progress = BackupProgress(),
                                                 said = _sending.value.said - what)
            var words = "Stopped."
            try {
                val got = try { send(what, byHand) }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (e: Exception) { BackupResult(0, 0, emptyList(), e.message ?: "It did not run.") }
                words = say(got)
                remember(what, words, trouble = !got.offline && !stop && (got.failed.isNotEmpty() || got.stopped.isNotBlank()),
                         tell = !byHand, whole = got.failed.isEmpty() && got.stopped.isBlank())
                got
            } finally {
                _sending.value = _sending.value.copy(what = null, said = _sending.value.said + (what to words))
            }
        }
        // By hand, a server out of reach is said now. By itself, it is ordinary
        // - the phone is out - and the next hour will do. The first few minutes
        // are tried closer together, for a camera that has just gone quiet.
        return if (r.offline && !byHand && what == What.INBOX && runAttemptCount < 5) Result.retry()
               else Result.success()
    }

    /** Kept for the page, and said out loud once if nobody was there to see it fail. */
    private suspend fun remember(what: What, words: String, trouble: Boolean, tell: Boolean, whole: Boolean) {
        val store = TransferStore(applicationContext)
        val was = store.now().last[what.name]
        val now = System.currentTimeMillis()
        store.change { it.copy(last = it.last + (what.name to LastSent(words, now, trouble)),
                               good = if (whole) it.good + (what.name to now) else it.good) }
        if (trouble && tell && !(was?.trouble == true && was.words == words))
            Notices.trouble(applicationContext, "${what.words} needs a look", words)
    }

    private fun say(r: BackupResult): String {
        val bits = ArrayList<String>()
        if (r.sent > 0) bits += "${r.sent} sent"
        if (r.already > 0) bits += "${r.already} there already"
        if (r.placed.isNotBlank()) bits += r.placed
        if (r.failed.isNotEmpty()) bits += "${r.failed.size} not sent (${r.failed.first().first}: ${r.failed.first().second})"
        if (r.stopped.isNotBlank() && r.failed.none { it.second == r.stopped }) bits += r.stopped
        return if (bits.isEmpty()) "Nothing new to send." else bits.joinToString(". ").trimEnd('.') + "."
    }

    private suspend fun send(what: What, byHand: Boolean): BackupResult = withContext(Dispatchers.IO) {
        val app = applicationContext
        fun no(why: String) = BackupResult(0, 0, emptyList(), why)
        val card = card.takeIf { what == What.CARD }
        if (what == What.CARD && card == null) return@withContext no(Card.PULLED)
        if (card == null && !Storage.allowed(app)) return@withContext no("Gallery Manager may not see the photos on this phone.")
        val set = TransferStore(app).now()
        val target = Servers(app).all.first().firstOrNull { it.id == set.server && !it.local }
        val into = if (what == What.PHONE) set.backupInto else set.inboxInto
        if (target == null || into.isBlank()) return@withContext no("Choose where to send them first.")
        val files = if (card != null) emptyList() else Backup.due(files(app, what, set), ledger(app), place(set, what))
        // A folder that is not there has nothing due, which is not "all sent".
        val away = if (what == What.PHONE) Backup.missing(chosen(set)) else emptyList()
        val without = if (away.isEmpty()) "" else away.joinToString(", ") { it.name } + " could not be read on this phone."
        val many = card?.new?.size ?: files.size
        if (many == 0) return@withContext BackupResult(0, 0, emptyList(), without)

        val http = Api.http()
        val link = Link(http)
        link.follow(target)
        if (link.again() == null)
            return@withContext BackupResult(0, 0, emptyList(), "${target.name} did not answer.", offline = true)
        // Only once there is something to do and somewhere to do it: a
        // notification every hour to say nothing happened is one people turn off.
        try { setForeground(info("Sending $many to ${target.name}", 0, many)) }
        catch (e: Exception) { }                 // in the background, not always allowed
        var told = 0L
        val tell: suspend (BackupProgress) -> Unit = { p ->
            _sending.value = _sending.value.copy(progress = p)
            if (System.currentTimeMillis() - told > 1500) {
                told = System.currentTimeMillis()
                try { setForeground(info("Sending to ${target.name}", p.done, p.total)) } catch (e: Exception) { }
            }
        }
        val api = Api(target, http, link)
        val enough = { isStopped || stop }
        if (card != null) Card.send(api, into, place(set, what), card, ledger(app), enough, tell).let {
            if (set.insert && it.rels.isNotEmpty() && !it.offline) it.copy(placed = placed(api, into, it.rels, card)) else it }
        else Backup.send(api, into, place(set, what), files, ledger(app), enough, tell)
            .let { if (it.stopped.isBlank()) it.copy(stopped = without) else it }
    }

    /** Never a reason to call the sending failed: the photos are there, and Add locations can be pressed again. */
    private suspend fun placed(api: Api, into: String, rels: List<String>, card: Look): String = try {
        val days = card.new.mapTo(HashSet()) {
            java.time.Instant.ofEpochMilli(it.modified).atZone(java.time.ZoneId.systemDefault()).toLocalDate() }
        // The phone's own photos know where it was as well, also on days nothing was written down.
        val own = if (PhoneLibrary.start(applicationContext) == null) emptyList() else {
            PhoneLibrary.scanPlaces(applicationContext, seconds = 60); PhoneLibrary.photoLines(days) }
        val some = (Whereabouts.kept(applicationContext).around(days) + own).sorted().distinctBy { it.substring(0, 16) }
        if (some.isEmpty()) "" else {
            val can = (api.client()["can"] as? kotlinx.serialization.json.JsonArray).orEmpty()
                .any { (it as? kotlinx.serialization.json.JsonPrimitive)?.content == "positions" }
            if (!can) "Adding locations there needs server 4.4.0"
            else Placing.onServer(api, some, Placing.folders(into, rels)).let { "$it given a location" }
        }
    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
    catch (e: Exception) { "Locations were not added (${e.message})" }

    override suspend fun getForegroundInfo() = info("Sending photos", 0, 0)

    private fun info(words: String, done: Int, total: Int): ForegroundInfo {
        val n = Notices.quiet(applicationContext, words, if (total > 0) "$done of $total" else "", done, total)
        return if (Build.VERSION.SDK_INT >= 29)
            ForegroundInfo(Notices.SENDING, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(Notices.SENDING, n)
    }

    companion object {
        private val _sending = MutableStateFlow(Sending())
        val sending: StateFlow<Sending> = _sending.asStateFlow()
        private val turn = Mutex()
        @Volatile private var stop = false
        private var book: Ledger? = null

        /** What the last look at a card found. Gone with the app, as the card may be. */
        @Volatile var card: Look? = null

        /** One for the whole app: two would each miss what the other wrote. */
        @Synchronized fun ledger(context: Context): Ledger =
            book ?: Ledger(File(context.applicationContext.filesDir, "sent.jsonl")).also { book = it }

        fun place(set: TransferSettings, what: What) =
            set.server + "|" + if (what == What.PHONE) set.backupInto else set.inboxInto

        /** The folders to back up: the ones chosen, or the camera roll. */
        fun folders(set: TransferSettings): List<File> =
            chosen(set).filter { it.isDirectory }

        fun chosen(set: TransferSettings): List<File> =
            set.folders.map(::File).ifEmpty { listOf(Storage.camera) }

        fun files(context: Context, what: What, set: TransferSettings): List<LocalFile> =
            if (what == What.INBOX)
                if (Storage.inbox.isDirectory) Backup.scan(listOf(Storage.inbox), listOf(Storage.inbox)) else emptyList()
            // The camera's photos have a folder of their own on the server.
            else Backup.scan(folders(set), Storage.roots(context))
                .filterNot { it.file.startsWith(Storage.inbox) }

        fun stop() { if (_sending.value.what != null) stop = true }

        fun now(context: Context, what: What, byHand: Boolean) {
            val ask = OneTimeWorkRequestBuilder<BackupWorker>()
                .setInputData(workDataOf("what" to what.name, "by_hand" to byHand))
                // By hand, no waiting: Android calls a network connected only when
                // it reaches the internet, and a NAS on a hotspot needs none. The
                // worker looks for the server itself and says if it is not there.
                .setConstraints(Constraints.Builder().setRequiredNetworkType(
                    if (byHand) NetworkType.NOT_REQUIRED else NetworkType.UNMETERED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 60, TimeUnit.SECONDS).build()
            // By itself: one more behind the one running, for what arrived
            // meanwhile. By hand: now, whatever an earlier press is waiting for.
            WorkManager.getInstance(context).enqueueUniqueWork("send-$what-$byHand",
                if (byHand) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.APPEND_OR_REPLACE, ask)
        }

        fun schedule(context: Context, set: TransferSettings) {
            val w = WorkManager.getInstance(context)
            fun hourly(name: String, what: What, on: Boolean, wifi: Boolean, charging: Boolean) {
                if (!on) { w.cancelUniqueWork(name); return }
                w.enqueueUniquePeriodicWork(name, ExistingPeriodicWorkPolicy.UPDATE,
                    PeriodicWorkRequestBuilder<BackupWorker>(1, TimeUnit.HOURS)
                        .setInputData(workDataOf("what" to what.name))
                        .setConstraints(Constraints.Builder()
                            .setRequiredNetworkType(if (wifi) NetworkType.UNMETERED else NetworkType.CONNECTED)
                            .setRequiresCharging(charging).build())
                        .build())
            }
            hourly("backup", What.PHONE, set.auto, set.wifiOnly, set.chargingOnly)
            // Asked again every hour too: a day out on a hotel's Wi-Fi used up
            // the few tries there were, and the photos never left the phone.
            hourly("inbox", What.INBOX, set.sendInbox, wifi = true, charging = false)
            // With no conditions at all: the hourly one says nothing when Android
            // never starts it, and that is the failure nobody hears of.
            if (set.auto || set.sendInbox)
                w.enqueueUniquePeriodicWork("behind", ExistingPeriodicWorkPolicy.KEEP,
                    PeriodicWorkRequestBuilder<BehindWorker>(1, TimeUnit.DAYS).build())
            else w.cancelUniqueWork("behind")
        }
    }
}

/** Once a day: is a backup that runs by itself really running? Says so when photos have waited for days. */
class BehindWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val app = applicationContext
        val set = TransferStore(app).now()
        for (what in What.entries) {
            val days = set.behind(what) ?: continue
            val waiting = if (!Storage.allowed(app)) 0 else
                Backup.due(BackupWorker.files(app, what, set), BackupWorker.ledger(app), BackupWorker.place(set, what))
                    .count { Backup.isShot(it.file.name) }
            if (waiting > 0 || !Storage.allowed(app))
                Notices.trouble(app, "${what.words} has not finished for $days days",
                    (if (waiting > 0) "$waiting photos and videos are only on this phone. " else "") +
                    set.last[what.name]?.words.orEmpty())
        }
        Result.success()
    }
}
