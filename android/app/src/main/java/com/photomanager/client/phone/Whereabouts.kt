package com.photomanager.client.phone

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Looper
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.photomanager.client.data.Positions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/** When the phone writes down where it is. */
enum class Locate(val words: String) {
    NEVER("Never"),
    CAMERA("While receiving from a camera"),
    DAY("All day, more often with a camera"),
    ALWAYS("All the time, every minute"),
    ;

    /** Also with the app closed. */
    val closed get() = this == DAY || this == ALWAYS
}

/** Where the phone was: written down here, by the receiving service or by itself through the day. */
object Whereabouts {
    private var one: Positions? = null

    @Synchronized fun kept(context: Context): Positions =
        one ?: Positions(File(context.applicationContext.filesDir, "track.tsv")).also { one = it }

    fun allowed(context: Context) =
        Storage.has(context, Manifest.permission.ACCESS_FINE_LOCATION) ||
        Storage.has(context, Manifest.permission.ACCESS_COARSE_LOCATION)

    /** Also with the app closed. Android 9 and earlier make no difference. */
    fun allDay(context: Context) = allowed(context) &&
        (Build.VERSION.SDK_INT < 29 || Storage.has(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION))

    /** Near enough to be the place and not the town. */
    fun good(at: Location) = !at.hasAccuracy() || at.accuracy <= 200

    fun note(context: Context, at: Location) {
        val t = ZonedDateTime.ofInstant(Instant.ofEpochMilli(at.time), ZoneId.systemDefault())
        kept(context).note(t.toLocalDateTime(), t.offset.totalSeconds / 60, at.latitude, at.longitude,
                           if (at.hasAccuracy()) at.accuracy else 0f)
    }

    /** Where the phone is now, asking whatever answers: the network first, which costs almost nothing. */
    @SuppressLint("MissingPermission")
    suspend fun look(context: Context): Location? {
        if (!allowed(context)) return null
        val m = context.getSystemService(LocationManager::class.java)
        val ways = (listOfNotNull(if (Build.VERSION.SDK_INT >= 31) LocationManager.FUSED_PROVIDER else null) +
                    listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER))
            .filter { try { it in m.allProviders && m.isProviderEnabled(it) } catch (e: Exception) { false } }
        try {
            // Another app may have asked a moment ago.
            ways.mapNotNull { m.getLastKnownLocation(it) }.filter { good(it) && System.currentTimeMillis() - it.time < 120_000 }
                .maxByOrNull { it.time }?.let { return it }
            for (way in ways) withTimeoutOrNull(40_000) { ask(context, m, way) }?.takeIf(::good)?.let { return it }
        } catch (e: SecurityException) { }          // only sometimes allowed, and this is not one
        return null
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private suspend fun ask(context: Context, m: LocationManager, way: String): Location? =
        suspendCancellableCoroutine { go ->
            if (Build.VERSION.SDK_INT >= 30) {
                val enough = CancellationSignal()
                go.invokeOnCancellation { enough.cancel() }
                m.getCurrentLocation(way, enough, context.mainExecutor) { if (go.isActive) go.resume(it) }
            } else {
                val l = object : LocationListener {
                    override fun onLocationChanged(at: Location) { if (go.isActive) go.resume(at) }
                    override fun onProviderEnabled(provider: String) {}
                    override fun onProviderDisabled(provider: String) {}
                    @Deprecated("Android 9 and earlier")
                    override fun onStatusChanged(p: String?, s: Int, e: android.os.Bundle?) {}
                }
                go.invokeOnCancellation { m.removeUpdates(l) }
                m.requestSingleUpdate(way, l, Looper.getMainLooper())
            }
        }

    /** Once, if the last one is not from just now. */
    suspend fun noteNow(context: Context, notWithin: Long = 5) {
        val last = kept(context).last()
        if (last != null && last.isAfter(LocalDateTime.now().minusMinutes(notWithin)) && last.isBefore(LocalDateTime.now())) return
        look(context)?.let { note(context, it) }
    }

    fun schedule(context: Context, set: TransferSettings) {
        val w = WorkManager.getInstance(context)
        if (set.locating == Locate.ALWAYS) TrackService.start(context) else TrackService.stop(context)
        if (!set.locating.closed) { w.cancelUniqueWork("positions"); return }
        // A quarter of an hour is the shortest Android offers. It stretches it
        // while the phone lies still, when there is nothing new to write.
        w.enqueueUniquePeriodicWork("positions", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<PositionWorker>(15, TimeUnit.MINUTES).build())
    }
}

class PositionWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val always = TransferStore(applicationContext).now().locating == Locate.ALWAYS
        // Android or a battery saver may have ended it. Until it may start
        // again, a quarter of an hour is what there is.
        if (always) TrackService.start(applicationContext)
        // While receiving, the service writes them down closer together. All
        // the time, a phone lying still is written down every ten minutes.
        if (!PhoneService.state.value.on) Whereabouts.noteNow(applicationContext, if (always) 12 else 5)
        Whereabouts.kept(applicationContext).prune()
        return Result.success()
    }
}
