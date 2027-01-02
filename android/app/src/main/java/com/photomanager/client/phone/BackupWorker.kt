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
        val rest = inputData.getBoolean("rest", false)
        val set = TransferStore(applicationContext).now()
        if (!byHand) {
            // Turned off since this one was arranged. What is left of a press of Send goes all the same.
            if (!rest && !set.automatic(what)) return Result.success()
            if (closed(set, what)) { atOpening(applicationContext, set, what, rest, tags); return Result.success() }
        }
        var ended = false
        fun follows(r: BackupResult) = byHand && r.cut && !stop && what != What.CARD
        val r = turn.withLock {
            stop = false                 // a Stop pressed for the one before is not for this one
            _sending.value = _sending.value.copy(what = what, progress = BackupProgress(),
                                                 said = _sending.value.said - what)
            var words = "Stopped."
            try {
                val got = try { send(what) { (!byHand && closed(set, what)).also { if (it) ended = true } } }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (e: Exception) { BackupResult(0, 0, emptyList(), e.message ?: "It did not run.") }
                // Its hours are over, which is what was asked for and no trouble.
                words = if (ended) say(got.copy(stopped = "The rest goes from ${Hours.clock(set.hours(what).from)}")) else say(got) + if (follows(got)) " The rest follows by itself." else ""
                remember(what, words, trouble = !got.offline && !stop &&
                             (got.failed.isNotEmpty() || (got.stopped.isNotBlank() && !ended)),
                         tell = !byHand, whole = got.failed.isEmpty() && got.stopped.isBlank())
                got
            } finally {
                _sending.value = _sending.value.copy(what = null, said = _sending.value.said + (what to words))
            }
        }
        if (ended) atOpening(applicationContext, set, what, rest, tags)
        // Walked out of the Wi-Fi in the middle of it. The rest follows by
        // itself, on Wi-Fi and in the hours chosen, without another press.
        if (follows(r)) finish(applicationContext, set, what)
        // By hand, a server out of reach is said now. By itself, it is ordinary
        // - the phone is out - and the next hour will do. The first few minutes
        // are tried closer together, for a camera that has just gone quiet.
        val tries = if (rest) 12 else if (what == What.INBOX) 5 else 0
        return if (r.offline && !byHand && runAttemptCount < tries) Result.retry()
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

    private suspend fun send(what: What, over: () -> Boolean): BackupResult = withContext(Dispatchers.IO) {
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
        Api.device = PhoneLibrary.deviceName(app)
        val api = Api(target, http, link)
        val telling = com.photomanager.client.data.Telling(api, into, what.words)
        var told = 0L
        val tell: suspend (BackupProgress) -> Unit = { p ->
            _sending.value = _sending.value.copy(progress = p)
            telling.at(p)
            if (System.currentTimeMillis() - told > 1500) {
                told = System.currentTimeMillis()
                try { setForeground(info("Sending to ${target.name}", p.done, p.total)) } catch (e: Exception) { }
            }
        }
        val enough = { isStopped || stop || over() }
        if (card != null) Card.send(api, into, place(set, what), card, ledger(app), enough, tell).also { telling.end(_sending.value.progress, it) }.let {
            if (set.insert && it.rels.isNotEmpty() && !it.offline) it.copy(placed = placed(api, into, it.rels, card)) else it }
        else {
            // Written down first: Android may end this between two photos, and those sent by then want
            // their place too. A folder that waits already is left to PlaceWorker, whatever comes of this.
            val before = if (what == What.INBOX && set.insert) Placing.folders(into, files.map { it.rel })
                .filterNot { "${target.id}|$it" in set.unplaced } else emptyList()
            PlaceWorker.wait(app, target.id, before)
            val got = Backup.send(api, into, place(set, what), files, ledger(app), enough, tell)
                .also { telling.end(_sending.value.progress, it) }
                .let { if (it.stopped.isBlank()) it.copy(stopped = without) else it }
            if (what != What.INBOX || !set.insert || got.offline) got
            else if (got.rels.isNotEmpty()) got.copy(placed = filled(api, into, got.rels, Placing.SURE, before))
            else got.also { PlaceWorker.settled(app, target.id, before) }
        }
    }

    /** Never a reason to call the sending failed: the photos are there, and Add locations can be pressed again. */
    private suspend fun placed(api: Api, into: String, rels: List<String>, card: Look): String = try {
        val days = card.new.mapTo(HashSet()) {
            java.time.Instant.ofEpochMilli(it.modified).atZone(java.time.ZoneId.systemDefault()).toLocalDate() }
        // The phone's own photos know where it was as well, also on days nothing was written down.
        val own = if (PhoneLibrary.start(applicationContext) == null) emptyList() else {
            PhoneLibrary.scanPlaces(applicationContext, seconds = 60); PhoneLibrary.photoLines(days) }
        val some = (Whereabouts.kept(applicationContext).around(days) + own).sorted().distinctBy { it.substring(0, 16) }
        // With none of its own, another phone may have told the server.
        if (some.isEmpty()) filled(api, into, rels, Placing.SURE)
        else if (!api.can("positions")) "Adding locations there needs server 4.4.0"
        else { for (part in some.chunked(5000)) api.positions(part); filled(api, into, rels, Placing.NEAR) }
    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
    catch (e: Exception) { "Locations were not added (${e.message})" }

    /** The server's own Geotag on the folders just filled, and again later for what has no position near it yet. */
    private suspend fun filled(api: Api, into: String, rels: List<String>, minutes: Int, before: List<String> = emptyList()): String {
        val folders = Placing.folders(into, rels)
        return try {
            val got = Placing.fill(api, folders, minutes)
            PlaceWorker.settled(applicationContext, api.server.id, before + folders - got.waiting.toSet())
            PlaceWorker.wait(applicationContext, api.server.id, got.waiting)
            listOfNotNull("${got.done} given a location".takeIf { got.done > 0 },
                          "${got.left} wait for a position".takeIf { got.left > 0 }).joinToString(", ")
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) {
            PlaceWorker.wait(applicationContext, api.server.id, folders)
            "Locations were not added (${e.message})"
        }
    }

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
            else SyncWorker.copies(context, set).let { copies -> Backup.scan(folders(set), Storage.roots(context))
                .filterNot { it.file.startsWith(Storage.inbox) || it.file.path in copies } }

        fun stop() { if (_sending.value.what != null) stop = true }

        fun closed(set: TransferSettings, what: What) = !set.hours(what).open(java.time.LocalTime.now())

        private fun conditions(set: TransferSettings, what: What) = Constraints.Builder()
            .setRequiredNetworkType(if (set.wifi(what)) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresCharging(set.charging(what)).build()

        private fun later(set: TransferSettings, what: What, rest: Boolean, wait: Long) =
            OneTimeWorkRequestBuilder<BackupWorker>()
                .setInputData(workDataOf("what" to what.name, "rest" to rest))
                .setConstraints(conditions(set, what))
                .setInitialDelay(wait, TimeUnit.MILLISECONDS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 60, TimeUnit.SECONDS)

        /** Once more when its hours begin: the hourly one alone could miss a short night. */
        private fun atOpening(context: Context, set: TransferSettings, what: What, rest: Boolean, mine: Set<String>) {
            val name = "hours-$what-$rest"
            val wait = set.hours(what).wait(java.time.ZonedDateTime.now()).toMillis()
            // One that arranges its own next turn stands in line behind itself; any other finds it arranged.
            WorkManager.getInstance(context).enqueueUniqueWork(name,
                if (name in mine) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP,
                later(set, what, rest, wait).addTag(name).build())
        }

        /** The rest of what was sent by hand, once the server can be reached again. */
        private fun finish(context: Context, set: TransferSettings, what: What) {
            WorkManager.getInstance(context).enqueueUniqueWork("rest-$what", ExistingWorkPolicy.REPLACE,
                later(set, what, rest = true, wait = 60_000).build())
        }

        fun now(context: Context, what: What, byHand: Boolean, set: TransferSettings = TransferSettings()) {
            val ask = OneTimeWorkRequestBuilder<BackupWorker>()
                .setInputData(workDataOf("what" to what.name, "by_hand" to byHand))
                // By hand, no waiting: Android calls a network connected only when
                // it reaches the internet, and a NAS on a hotspot needs none. The
                // worker looks for the server itself and says if it is not there.
                .setConstraints(if (byHand) Constraints.NONE else conditions(set, what))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 60, TimeUnit.SECONDS).build()
            // By itself: one more behind the one running, for what arrived
            // meanwhile. By hand: now, whatever an earlier press is waiting for.
            WorkManager.getInstance(context).enqueueUniqueWork("send-$what-$byHand",
                if (byHand) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.APPEND_OR_REPLACE, ask)
        }

        fun schedule(context: Context, set: TransferSettings) {
            val w = WorkManager.getInstance(context)
            fun hourly(name: String, what: What) {
                if (!set.automatic(what)) { w.cancelUniqueWork(name); return }
                w.enqueueUniquePeriodicWork(name, ExistingPeriodicWorkPolicy.UPDATE,
                    PeriodicWorkRequestBuilder<BackupWorker>(1, TimeUnit.HOURS)
                        .setInputData(workDataOf("what" to what.name))
                        .setConstraints(conditions(set, what))
                        .build())
            }
            hourly("backup", What.PHONE)
            // Asked again every hour too: a day out on a hotel's Wi-Fi used up
            // the few tries there were, and the photos never left the phone.
            hourly("inbox", What.INBOX)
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
