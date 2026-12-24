package com.photomanager.client.phone

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

/** When the library's flows need the app awake: the next one, and the shortest time between two. */
data class FlowTimes(val next: Long, val every: Int) {
    val any get() = every > 0
    /** How often to look. Android offers a quarter of an hour at the least; past an hour a look is cheap, and late is worse. */
    val look get() = every.coerceIn(15, 60).toLong()
    /** Two minutes of grace, as Android's quarter of an hour is not to the second. */
    fun due(now: Long) = any && now >= next - 120
}

/**
 * The flows of the library on this phone, while the app is closed.
 *
 * With the app open the server's own loop runs them. Closed, Android wakes this
 * now and then; it starts the library only when a flow is due, so a flow that
 * runs once a day does not start Python every hour. Android gives it ten
 * minutes. A flow that needs longer goes on when the phone is charging.
 */
class FlowsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext
        val rest = inputData.getString(REST).orEmpty()
        if (rest.isBlank() && !times(app).due(System.currentTimeMillis() / 1000)) return Result.success()
        // Android may have taken the photos away since. The app says so when it is opened.
        if (PhoneLibrary.start(app) == null) return Result.success()
        val said = coroutineScope {
            val run = async(Dispatchers.IO) { PhoneLibrary.runFlows(rest) }
            try { withTimeoutOrNull(TimeUnit.MINUTES.toMillis(MINUTES)) { run.await() } ?: run { PhoneLibrary.stopFlows(); run.await() } }
            catch (e: CancellationException) { PhoneLibrary.stopFlows(); throw e }
        }
        follow(app)
        if (said == null) return Result.success()
        if (said.cut.isNotEmpty()) goOn(app, said.cut)
        tell(app, said.wrong)
        return Result.success()
    }

    /** Once for each thing that is wrong: a folder that is gone is as gone an hour later. */
    private fun tell(app: Context, wrong: List<String>) {
        val kept = kept(app)
        val words = wrong.joinToString("\n")
        if (words.isNotBlank() && words != kept.getString("wrong", ""))
            Notices.trouble(app, "A flow needs a look", words, Notices.FLOW)
        kept.edit().putString("wrong", words).apply()
    }

    companion object {
        private const val REST = "rest"
        private const val MINUTES = 9L

        private fun kept(app: Context) = app.getSharedPreferences("flows", Context.MODE_PRIVATE)

        private fun times(app: Context) = kept(app).let { FlowTimes(it.getLong("next", 0), it.getInt("every", 0)) }

        /** As the app leaves the screen: by then every change to a flow has been made. */
        fun leaving(context: Context) {
            val app = context.applicationContext
            CoroutineScope(Dispatchers.IO).launch { follow(app) }
        }

        /** Ask the library what it needs. One that is not running has not changed since it was asked. */
        private suspend fun follow(app: Context) { PhoneLibrary.flowTimes()?.let { schedule(app, it) } }

        fun schedule(app: Context, t: FlowTimes) {
            kept(app).edit().putLong("next", t.next).putInt("every", t.every).apply()
            val w = WorkManager.getInstance(app)
            if (!t.any) { w.cancelUniqueWork("flows"); w.cancelUniqueWork("flows-rest"); return }
            w.enqueueUniquePeriodicWork("flows", ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<FlowsWorker>(t.look, TimeUnit.MINUTES)
                    .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build()).build())
        }

        private fun goOn(app: Context, cut: List<String>) {
            WorkManager.getInstance(app).enqueueUniqueWork("flows-rest", ExistingWorkPolicy.APPEND_OR_REPLACE,
                OneTimeWorkRequestBuilder<FlowsWorker>().setInputData(workDataOf(REST to cut.joinToString(",")))
                    .setConstraints(Constraints.Builder().setRequiresCharging(true).build()).build())
        }
    }
}
