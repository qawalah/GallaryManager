package com.photomanager.client.phone

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import com.photomanager.client.R
import com.photomanager.client.data.Backup
import com.photomanager.client.data.Every
import com.photomanager.client.data.FtpServer
import com.photomanager.client.data.Loads
import com.photomanager.client.data.Placing
import com.photomanager.client.data.Roll
import com.photomanager.client.data.Tools
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.ConcurrentLinkedQueue

data class Receiving(
    val on: Boolean = false, val port: Int = 0, val addresses: List<String> = emptyList(),
    val cameras: Int = 0, val count: Int = 0, val now: String = "", val last: String = "",
    val error: String = "", val doing: String = "", val positions: Int = 0,
    /** The folder photos go into now, sent again and here already, and what adding locations came to. */
    val load: String = "", val again: Int = 0, val placed: String = "",
    /** The app's own hotspot, when it was asked for. */
    val hotspot: Hotspot.Now? = null,
)

/**
 * What keeps going when the screen goes off: receiving from a camera, and a
 * tool working through the phone's photos.
 *
 * Started only by a button and stopped by one, in the app or in the
 * notification. It never starts itself: a phone that opens a door on every
 * Wi-Fi it joins is not one to carry around.
 */
class PhoneService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var ftp: FtpServer? = null
    private var hotspot: Hotspot? = null
    private var awake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private var listener: LocationListener? = null
    @Volatile private var every = 0L
    private var settle: Job? = null
    private var working = false
    private var opening = false
    private val stepping = java.util.concurrent.atomic.AtomicInteger()
    private val arrived = ConcurrentLinkedQueue<File>()
    private val steps = Mutex()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, id: Int): Int {
        when (intent?.action) {
            RECEIVE -> receive()
            NEXT -> nextLoad(intent.getStringExtra("name").orEmpty())
            STOP -> { shut(); finishIfIdle() }
            WORK -> { working = true; show(); watchWork() }
            else -> { show(); finishIfIdle() }
        }
        return START_NOT_STICKY
    }

    /** Android gives this kind of work six hours a day, then calls here. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        working = false
        // Showing again without that kind of work is what Android is asking for.
        if (ftp != null) show() else { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
    }

    override fun onDestroy() { shut(); scope.cancel(); super.onDestroy() }

    private fun finishIfIdle() {
        if (ftp != null || opening || working || settle?.isActive == true || stepping.get() > 0) return
        stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
    }

    private fun lost() = roll(this).now.value.failed.size.let { if (it > 0) ", $it did not all arrive" else "" }

    private fun show() {
        val r = state.value
        val n: Notification = if (ftp != null || r.on)
            // Android has no sign of its own for this hotspot, so this is it.
            Notices.quiet(this, if (r.hotspot?.address.isNullOrEmpty()) "Ready for the camera" else "Hotspot on, ready for the camera",
                r.hotspot?.error.orEmpty().ifBlank { r.doing.ifBlank { r.now.ifBlank {
                    "${r.count} received" + lost() + "  ·  ${r.addresses.firstOrNull() ?: "no Wi-Fi"}" } } },
                action = Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_notice), "Stop",
                    PendingIntent.getService(this, 1, Intent(this, PhoneService::class.java).setAction(STOP),
                                             PendingIntent.FLAG_IMMUTABLE)).build())
        else Notices.quiet(this, "Working on the phone's photos", r.doing)
        if (Build.VERSION.SDK_INT >= 29) {
            var type = 0
            if (ftp != null || opening) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            if (listener != null) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            if (working || type == 0) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            startForeground(Notices.PHONE, n, type)
        } else startForeground(Notices.PHONE, n)
    }

    // ---------------------------------------------------------------- the camera

    private fun receive() {
        val already = ftp != null || opening
        if (!already) opening = true
        show()                      // within five seconds of being started, always
        if (already) return
        scope.launch {
            val set = TransferStore(this@PhoneService).withPassword()
            if (!Storage.allowed(this@PhoneService)) {
                _state.update { Receiving(error = "Gallery Manager may not save photos on this phone yet.") }
                opening = false; finishIfIdle(); return@launch
            }
            val into = Loads.folder(Storage.inbox, set.every, set.loadName)
            val f = FtpServer(into, set.ftpUser, set.ftpPassword, Ears(), top = Storage.inbox, folders = set.cameraFolders)
            try { f.start(set.ftpPort) } catch (e: Exception) {
                _state.update { Receiving(error = "Port ${set.ftpPort} is taken by another app. Choose another.") }
                opening = false; finishIfIdle(); return@launch
            }
            ftp = f; opening = false
            // The name was for this load. The next one is not that wedding again.
            if (set.loadName.isNotBlank()) TransferStore(this@PhoneService).change { it.copy(loadName = "") }
            _state.update { Receiving(on = true, port = f.port, addresses = addresses(), load = loadName(into)) }
            stayAwake()
            if (set.hotspot) launch(Dispatchers.Main) { if (ftp === f) spot(set) }
            if (set.locating != Locate.NEVER) launch(Dispatchers.Main) { writeTrack(IDLE); show() } else launch(Dispatchers.Main) { show() }
            var near = 0L
            var today = java.time.LocalDate.now()
            while (ftp === f) {             // the hotspot comes on, the Wi-Fi changes
                delay(3000)
                // Cameras come and go with every photo, so "connected" lasts a while.
                if (state.value.cameras > 0) near = System.currentTimeMillis()
                val pace = if (System.currentTimeMillis() - near < 10 * 60_000) CLOSE else IDLE
                if (listener != null && pace != every) launch(Dispatchers.Main) { if (ftp === f) writeTrack(pace) }
                // Past midnight, a folder a day means the next one.
                if (set.every == Every.DAY && java.time.LocalDate.now() != today) {
                    today = java.time.LocalDate.now()
                    f.root = Loads.folder(Storage.inbox, Every.DAY)
                    _state.update { it.copy(load = loadName(f.root)) }
                }
                if (set.hotspot) launch(Dispatchers.Main) { hotspot?.keep() }
                // With a hotspot of its own there is one address to type, not a choice of them.
                val own = state.value.hotspot?.address.orEmpty()
                val now = if (own.isNotEmpty()) listOf(own) else addresses()
                if (now != state.value.addresses) { _state.update { it.copy(addresses = now) }; show() }
            }
        }
    }

    private fun spot(set: TransferSettings) {
        _state.update { it.copy(hotspot = Hotspot.Now()) }
        hotspot = Hotspot(PhoneRadio(this), Hotspot.NAME, set.hotspotPassword, set.hotspotFast) { now ->
            if (ftp != null && state.value.hotspot != now) {
                _state.update { it.copy(hotspot = now,
                    addresses = if (now.address.isEmpty()) it.addresses else listOf(now.address)) }
                show()
            }
        }.also { it.keep() }
    }

    private inner class Ears : FtpServer.Events {
        override fun connected(who: String) = _state.update { it.copy(cameras = it.cameras + 1, error = "") }
        override fun left(who: String) = _state.update { it.copy(cameras = (it.cameras - 1).coerceAtLeast(0)) }
        override fun began(name: String) = roll(this@PhoneService).began(name)
        override fun came(name: String) = roll(this@PhoneService).came(name)
        override fun receiving(name: String, bytes: Long) {
            if (state.value.now != name) { settle?.cancel(); _state.update { it.copy(now = name) }; show() }
        }
        override fun failed(name: String, why: String) {
            roll(this@PhoneService).failed(name, why)
            _state.update { it.copy(now = "") }; show()
            if (arrived.isNotEmpty()) after()
        }
        override fun arrived(file: File, sha: String, size: Long) =
            BackupWorker.ledger(this@PhoneService).arrived(file, sha, size)
        override fun already(name: String, sha: String, size: Long) = BackupWorker.ledger(this@PhoneService).here(name, sha)
        override fun again(file: File) {
            _state.update { it.copy(now = "", last = file.name, again = it.again + 1, error = "") }; show()
        }
        override fun renamed(from: File, to: File) {
            BackupWorker.ledger(this@PhoneService).renamed(from, to)
            arrived -= from; arrived += to
            _state.update { it.copy(last = to.name) }
            after()
        }
        override fun received(file: File) {
            arrived += file
            _state.update { it.copy(now = "", last = file.name, count = it.count + 1, error = "") }
            show(); after()
        }
    }

    /** A burst is one arrival: wait until the camera has been quiet for a moment. */
    @Synchronized private fun after() {
        settle?.cancel()
        settle = scope.launch {
            delay(QUIET)
            // Not cancelled by the next photo once it has begun: a step cut in
            // half would leave the rest of the burst out.
            // Counted, so that Stop pressed meanwhile waits for it: the photos
            // that came were otherwise never looked at nor sent.
            stepping.incrementAndGet()
            scope.launch {
                try { steps.withLock { process() } }
                finally { stepping.decrementAndGet(); if (ftp == null) finishIfIdle() }
            }
        }
    }

    private suspend fun process() {
        val new = generateSequence { arrived.poll() }.filter { it.isFile }.toList()
        if (new.isEmpty()) return
        val set = TransferStore(this).now()
        try {
            val api = PhoneLibrary.api(this)
            if (api != null) {
                PhoneLibrary.changed()
                val folders = new.map { Loads.of(Storage.inbox, it).path }.distinct()
                if (set.onBlurry != Blurry.LEAVE) {
                    doing("Looking for blurry photos")
                    for (f in folders) Tools.runNow(api, "blur", mapOf("folder" to f,
                        "do" to if (set.onBlurry == Blurry.TAG) "tag" else "aside"))
                }
                if (set.insert) {
                    doing("Adding locations")
                    PhoneLibrary.scanPlaces(this, seconds = 45)
                    val got = Placing.here(api, folders)
                    _state.update { it.copy(placed = got.words) }
                }
            }
        } catch (e: Exception) {
            _state.update { it.copy(error = e.message ?: "The photos arrived, but the next step did not run.") }
        }
        doing("")
        Storage.announce(this, new.filter { it.isFile && Backup.isShot(it.name) })
        if (set.sendInbox) BackupWorker.now(this, What.INBOX, byHand = false, set = set)
    }

    /** Another folder from here on, with the camera still connected. */
    private fun nextLoad(named: String) {
        val f = ftp ?: return finishIfIdle()
        scope.launch {
            val every = TransferStore(this@PhoneService).now().every.takeIf { it != Every.NONE } ?: Every.TIME
            var to = Loads.folder(Storage.inbox, every, named)
            // Twice in one minute, or twice in a day of one folder: still a new one.
            var n = 2
            while (to == f.root || to.exists()) to = Loads.folder(Storage.inbox, every, "$named ${n++}")
            f.root = to
            _state.update { it.copy(load = loadName(to)) }
        }
    }

    private fun loadName(f: File) = if (f == Storage.inbox) "" else f.name

    private fun doing(what: String) { _state.update { it.copy(doing = what) }; show() }

    @Suppress("DEPRECATION")
    @SuppressLint("WakelockTimeout")                // held while receiving, which a person ends
    private fun stayAwake() {
        awake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "photomanager:camera").apply { acquire() }
        wifi = (applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)
            ?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "photomanager:camera")?.apply { acquire() }
    }

    private fun shut() {
        ftp?.stop(); ftp = null
        hotspot?.stop(); hotspot = null
        awake?.takeIf { it.isHeld }?.release(); awake = null
        wifi?.takeIf { it.isHeld }?.release(); wifi = null
        listener?.let { getSystemService(LocationManager::class.java).removeUpdates(it) }; listener = null
        _state.update { it.copy(on = false, cameras = 0, now = "", hotspot = null) }
    }

    // ---------------------------------------------------------------- where the phone was

    @SuppressLint("MissingPermission")              // checked on the first line
    private fun writeTrack(pace: Long) {
        if (ftp == null || !Whereabouts.allowed(this)) return
        val m = getSystemService(LocationManager::class.java)
        val l = object : LocationListener {
            private var last = 0L
            override fun onLocationChanged(at: Location) {
                if (at.time - last < pace / 2 || !Whereabouts.good(at)) return
                last = at.time
                scope.launch { Whereabouts.note(this@PhoneService, at) }
                _state.update { it.copy(positions = it.positions + 1) }
            }
            // Called by older Androids, where they have no body to fall back on.
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
            @Deprecated("Android 9 and earlier")
            override fun onStatusChanged(p: String?, s: Int, e: android.os.Bundle?) {}
        }
        for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER))
            if (p in m.allProviders) m.requestLocationUpdates(p, pace, 0f, l, Looper.getMainLooper())
        listener?.let(m::removeUpdates)
        listener = l; every = pace
    }

    // ---------------------------------------------------------------- a tool at work

    private var watching: Job? = null
    private fun watchWork() {
        if (watching?.isActive == true) return
        watching = scope.launch {
            delay(3000)
            while (working && PhoneLibrary.busy()) delay(2000)
            working = false
            if (ftp != null) show() else finishIfIdle()
        }
    }

    companion object {
        private const val RECEIVE = "receive"
        private const val STOP = "stop"
        private const val NEXT = "next"
        private const val WORK = "work"
        private const val QUIET = 8000L
        /** Between positions: while waiting for a camera, and with one about. */
        private const val IDLE = 60_000L
        private const val CLOSE = 15_000L

        private val _state = MutableStateFlow(Receiving())
        val state: StateFlow<Receiving> = _state.asStateFlow()

        private var names: Roll? = null

        /** What came and what did not. One for the whole app: two would each miss what the other wrote. */
        @Synchronized fun roll(context: Context): Roll =
            names ?: Roll(File(context.applicationContext.filesDir, "camera.jsonl")).also { names = it }

        private fun go(context: Context, action: String) = context.startForegroundService(
            Intent(context, PhoneService::class.java).setAction(action))

        fun receive(context: Context) = go(context, RECEIVE)
        /** Nothing to stop when it is not running, and starting it to stop it would show a notification. */
        fun stop(context: Context) { if (state.value.on) go(context, STOP) }
        fun next(context: Context, named: String) {
            if (state.value.on) context.startForegroundService(
                Intent(context, PhoneService::class.java).setAction(NEXT).putExtra("name", named))
        }
        fun work(context: Context) { try { go(context, WORK) } catch (e: IllegalStateException) { } }

        /** The newest position the phone has, as "lat, lon". It does not wake the GPS for it. */
        @SuppressLint("MissingPermission")
        fun lastPosition(context: Context): String? {
            if (!Whereabouts.allowed(context)) return null
            val m = context.getSystemService(LocationManager::class.java)
            val at = try { m.allProviders.mapNotNull { m.getLastKnownLocation(it) }.maxByOrNull { it.time } }
                     catch (e: SecurityException) { null } ?: return null
            // "Now" has to mean it: an hour-old fix is another town.
            if (System.currentTimeMillis() - at.time > 15 * 60_000) return null
            return "%.6f, %.6f".format(java.util.Locale.US, at.latitude, at.longitude)
        }

        /** Every address a camera could reach, the phone's own hotspot included. */
        fun addresses(): List<String> = try {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback && !it.name.startsWith("rmnet") && !it.name.startsWith("ccmni") &&
                          !it.name.startsWith("tun") }
                .flatMap { it.inetAddresses.toList() }
                .filter { it is Inet4Address && it.isSiteLocalAddress }
                .map { it.hostAddress.orEmpty() }.distinct()
        } catch (e: Exception) { emptyList() }
    }
}
