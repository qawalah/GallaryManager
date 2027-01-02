package com.photomanager.client.phone

import android.annotation.SuppressLint
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Writes down where the phone is all the time, with a notification that says so.
 *
 * All day ([PositionWorker]) leaves the moment to Android, which lets hours go
 * by on a phone whose app is seldom opened: the phone that is carried while the
 * photos are sent from a tablet. A service with a notification is the one thing
 * Android does not put off.
 */
class TrackService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var listener: LocationListener? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, id: Int): Int {
        try {
            val n = Notices.tracking(this)
            if (Build.VERSION.SDK_INT >= 29) startForeground(Notices.TRACK, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            else startForeground(Notices.TRACK, n)
        } catch (e: RuntimeException) {
            // The location was taken back, or Android does not let it start
            // from here. PositionWorker tries again, and goes on meanwhile.
            stopSelf(); return START_NOT_STICKY
        }
        listen()
        // Ended for want of memory, Android starts it again by itself.
        return START_STICKY
    }

    override fun onDestroy() {
        listener?.let { getSystemService(LocationManager::class.java).removeUpdates(it) }; listener = null
        scope.cancel(); super.onDestroy()
    }

    @SuppressLint("MissingPermission")              // start() looked, and a refusal is caught
    private fun listen() {
        if (listener != null) return
        val m = getSystemService(LocationManager::class.java)
        val l = object : LocationListener {
            private var last: Location? = null
            override fun onLocationChanged(at: Location) {
                if (!Whereabouts.good(at) || !worth(last, at)) return
                // While receiving, that service writes them down closer together.
                if (PhoneService.state.value.let { it.on && it.positions > 0 }) return
                last = at
                scope.launch { Whereabouts.note(this@TrackService, at) }
            }
            // Called by older Androids, where they have no body to fall back on.
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
            @Deprecated("Android 9 and earlier")
            override fun onStatusChanged(p: String?, s: Int, e: android.os.Bundle?) {}
        }
        // Wi-Fi and masts cost little and know a town. The satellites are asked
        // less often, for the hill where there are neither.
        val near = if (Build.VERSION.SDK_INT >= 31) LocationManager.FUSED_PROVIDER else LocationManager.NETWORK_PROVIDER
        for ((way, pace) in listOf(near to OFTEN, LocationManager.GPS_PROVIDER to SELDOM)) try {
            if (way !in m.allProviders) continue
            if (Build.VERSION.SDK_INT >= 31) m.requestLocationUpdates(way, android.location.LocationRequest.Builder(pace)
                .setQuality(if (way == near) android.location.LocationRequest.QUALITY_BALANCED_POWER_ACCURACY
                            else android.location.LocationRequest.QUALITY_HIGH_ACCURACY).build(), mainExecutor, l)
            else m.requestLocationUpdates(way, pace, 0f, l, Looper.getMainLooper())
        } catch (e: SecurityException) { }          // only the approximate one was allowed
        listener = l
    }

    companion object {
        private const val OFTEN = 60_000L
        private const val SELDOM = 5 * 60_000L
        private const val STILL = 10 * 60_000L

        /** Somewhere else than the last one written, or ten minutes on: a night at home is not a thousand lines. */
        fun worth(last: Location?, at: Location): Boolean {
            if (last == null) return true
            val gone = at.time - last.time
            // Within the error of the two it may be the same place.
            val far = maxOf(25f, if (at.hasAccuracy()) at.accuracy else 0f)
            // Back by that much: the clock was ahead and has been set right.
            return gone >= STILL || gone <= -STILL || (gone >= OFTEN / 2 && at.distanceTo(last) >= far)
        }

        /** Harmless when it runs already. Android refuses it at some moments with the app closed; the next one will do. */
        fun start(context: Context) {
            if (!Whereabouts.allDay(context)) return
            try { context.startForegroundService(Intent(context, TrackService::class.java)) }
            catch (e: IllegalStateException) { }
        }

        fun stop(context: Context) { context.stopService(Intent(context, TrackService::class.java)) }
    }
}

/** The phone was restarted, or the app updated: both end the service, and both are moments Android lets it start. */
class TrackAgain : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val wait = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { if (TransferStore(context).now().locating == Locate.ALWAYS) TrackService.start(context) }
            finally { wait.finish() }
        }
    }
}
