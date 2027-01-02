package com.photomanager.client.phone

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.photomanager.client.data.Api
import com.photomanager.client.data.ApiError
import com.photomanager.client.data.Link
import com.photomanager.client.data.Placing
import com.photomanager.client.data.Servers
import com.photomanager.client.data.Sharing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/** The server, if it answers and proves who it is. */
internal suspend fun reach(context: Context, id: String): Api? {
    val s = Servers(context).all.first().firstOrNull { it.id == id && !it.local } ?: return null
    val http = Api.http(); val link = Link(http)
    link.follow(s)
    return if (link.again() == null) null else Api(s, http, link)
}

/**
 * Hands the server where this phone was, once somebody turned that on.
 *
 * Every hour, and as the app opens. No condition on the network: Android calls
 * one connected only when it reaches the internet, and a NAS at home needs
 * none. Out of reach, what was written down waits for the next time.
 */
class ShareWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result { share(applicationContext); return Result.success() }

    companion object {
        private val turn = Mutex()

        /** What came of it in words, for whoever pressed. */
        suspend fun share(context: Context): String = withContext(Dispatchers.IO) { turn.withLock {
            val store = TransferStore(context)
            val set = store.now()
            if (!set.share || set.server.isBlank()) return@withLock "Choose the server first."
            val now = System.currentTimeMillis()
            // A phone whose clock was once ahead must not wait for that day to come.
            val upTo = minOf(set.shared[set.server] ?: 0, now / 1000)
            val due = Sharing.due(Whereabouts.kept(context), set.shareFrom, upTo)
            if (due.isEmpty()) return@withLock "The server has all of them."
            val api = reach(context, set.server) ?: return@withLock "The server did not answer. They go when it is in reach."
            suspend fun said(words: String, trouble: Boolean) = words.also {
                store.change { it.copy(shareSaid = LastSent(words, now, trouble)) } }
            try {
                if (!api.can("positions")) return@withLock said("The server needs Gallery Manager 4.4.0 or later for this.", true)
                val n = Sharing.send(api, due) { newest -> store.change { it.copy(shared = it.shared + (set.server to newest)) } }
                said(if (n == 1) "1 position sent." else "%,d positions sent.".format(n), false)
            } catch (e: CancellationException) { throw e }
            catch (e: ApiError) {
                if (e.code == 0) "The server did not answer. They go when it is in reach."
                else said(e.message ?: "The server did not take them.", true)
            }
        } }

        fun schedule(context: Context, set: TransferSettings) {
            val w = WorkManager.getInstance(context)
            if (!set.share || set.server.isBlank()) { w.cancelUniqueWork("share"); return }
            w.enqueueUniquePeriodicWork("share", ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<ShareWorker>(1, TimeUnit.HOURS).build())
        }

        fun now(context: Context, set: TransferSettings) {
            if (set.share && set.server.isNotBlank()) WorkManager.getInstance(context).enqueueUniqueWork("share-now",
                ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<ShareWorker>().build())
        }
    }
}

/**
 * Asks the server once more to place photos that had no position near them when
 * they were sent: after half an hour, then less and less often, for three days.
 * The phone that was with the camera may have been out of reach that long.
 */
class PlaceWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val app = applicationContext
        val store = TransferStore(app)
        val now = System.currentTimeMillis()
        val set = store.now()
        if (!set.insert) { store.change { it.copy(unplaced = emptyMap()) }; return@withContext Result.success() }
        val done = HashSet<String>(); var placed = 0; var left = 0; var asked = false
        for ((id, mine) in set.unplaced.entries.groupBy { it.key.substringBefore('|') }) {
            val api = reach(app, id)
            for ((key, since) in mine) {
                val old = now - since
                if (api != null) try {
                    val got = Placing.fill(api, listOf(key.substringAfter('|')), if (old > DAY) Placing.NEAR else Placing.SURE)
                    asked = true; placed += got.done; left += got.left
                    if (got.waiting.isEmpty()) done += key
                } catch (e: ApiError) { }           // out of reach again, or its password changed
                if (old > KEEP) done += key
            }
        }
        // Only what this looked at: more may have been sent meanwhile.
        store.change { s ->
            s.copy(unplaced = s.unplaced.filterNot { (k, since) -> k in done && since == set.unplaced[k] },
                   placedSaid = if (!asked) s.placedSaid else LastSent(words(placed, left), now))
        }
        if (store.now().unplaced.isEmpty()) Result.success() else Result.retry()
    }

    companion object {
        private const val DAY = 24 * 3600_000L
        const val KEEP = 3 * DAY

        fun words(placed: Int, left: Int) = listOfNotNull(
            "${if (placed == 1) "1 photo" else "$placed photos"} on the server got a location.".takeIf { placed > 0 },
            "$left have no position near their time.".takeIf { left > 0 }).joinToString(" ").ifBlank { "No photos on the server wait for a location." }

        /** Nothing in these waits any more. */
        suspend fun settled(context: Context, server: String, folders: List<String>) =
            TransferStore(context).change { s -> s.copy(unplaced = s.unplaced - folders.map { "$server|$it" }.toSet()) }

        /** Photos in these folders on that server have no position near them yet. */
        suspend fun wait(context: Context, server: String, folders: List<String>) {
            if (folders.isEmpty()) return
            val now = System.currentTimeMillis()
            TransferStore(context).change { s -> s.copy(unplaced = s.unplaced + folders.associate { "$server|$it" to now }) }
            WorkManager.getInstance(context).enqueueUniqueWork("place", ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<PlaceWorker>().setInitialDelay(30, TimeUnit.MINUTES)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES).build())
        }
    }
}
