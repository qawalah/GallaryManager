package com.photomanager.client.phone

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.chaquo.python.PyException
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import com.photomanager.client.data.Api
import com.photomanager.client.data.DayWay
import com.photomanager.client.data.Link
import com.photomanager.client.data.Server
import com.photomanager.client.data.str
import com.photomanager.client.data.int
import com.photomanager.client.data.bool
import com.photomanager.client.data.PhoneTimeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.security.SecureRandom

/**
 * "This phone": the Photo Manager server, running in this process.
 *
 * To every screen it is one more [Server], which is the whole idea - viewing,
 * rating and all the tools work on the phone's photos because they are the same
 * code asking the same questions. It lives as long as the app does, listens on
 * 127.0.0.1 only, and has a new random password every time it starts.
 */
object PhoneLibrary {
    /** What it is saved under before it has started once and has an id of its own. */
    const val NAME = "This phone"

    sealed class State {
        data object Off : State()
        data object Starting : State()
        data class On(val server: Server) : State()
        data class Failed(val why: String) : State()
    }

    private val _state = MutableStateFlow<State>(State.Off)
    val state: StateFlow<State> = _state.asStateFlow()
    private val lock = Mutex()
    private var api: Api? = null

    /** Start it if it is not running. Null, with [state] saying why, if it cannot. */
    suspend fun start(context: Context): Server? = lock.withLock {
        (_state.value as? State.On)?.let { return it.server }
        val app = context.applicationContext
        if (!Storage.allowed(app)) {
            _state.value = State.Failed("Gallery Manager may not see the photos on this phone yet.")
            return null
        }
        _state.value = State.Starting
        withContext(Dispatchers.IO) {
            try {
                if (!Python.isStarted()) Python.start(AndroidPlatform(app))
                val word = ByteArray(24).also { SecureRandom().nextBytes(it) }
                    .joinToString("") { "%02x".format(it) }
                Storage.inbox.mkdirs()
                val said = Json.parseToJsonElement(
                    glue().callAttr("start", File(app.filesDir, "library").path,
                                    Storage.roots(app).joinToString("\n") { it.path },
                                    word, deviceName(app)).toString()) as JsonObject
                val url = "http://127.0.0.1:${said.int("port")}"
                val s = Server(id = said.str("id"), name = NAME, url = url, addresses = listOf(url),
                               password = word, locked = true, platform = "linux",
                               release = said.str("release"), local = true)
                val link = Link(Api.http())
                link.follow(s); link.again()
                api = Api(s, Api.http(), link)
                _state.value = State.On(s)
                s
            } catch (e: Throwable) {
                // UnsatisfiedLinkError too: a phone with a 32-bit processor.
                _state.value = State.Failed(
                    if (e is LinkageError) "This phone's processor cannot run the library. " +
                                           "Servers still work."
                    else "The library on this phone did not start: ${e.message?.lines()?.last { it.isNotBlank() }}")
                null
            }
        }
    }

    private fun glue() = Python.getInstance().getModule("pm_phone")

    /** The phone's own library, whichever one the screens are showing. */
    suspend fun api(context: Context): Api? = if (start(context) == null) null else api

    /** Files arrived that no tool put there. */
    suspend fun changed() = quietly { glue().callAttr("changed") }

    suspend fun busy(): Boolean = quietly { glue().callAttr("busy").toBoolean() } ?: false

    /** What the flows need of Android. Null when the library is not running. */
    suspend fun flowTimes(): FlowTimes? = quietly {
        val o = Json.parseToJsonElement(glue().callAttr("flows").toString()) as JsonObject
        FlowTimes(o.str("next").toLongOrNull() ?: 0, o.int("every"))
    }

    data class Flows(val cut: List<String>, val wrong: List<String>)

    /** The flows that are due, and [rest], one after the other. Returns when they are done or [stopFlows] is called. */
    suspend fun runFlows(rest: String): Flows? = quietly {
        val o = Json.parseToJsonElement(glue().callAttr("run_flows", rest).toString()) as JsonObject
        fun words(k: String) = (o[k] as? kotlinx.serialization.json.JsonArray).orEmpty()
            .mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
        Flows(words("cut"), words("wrong"))
    }

    fun stopFlows() { try { glue().callAttr("stop_flows") } catch (e: PyException) { } }

    /**
     * Everything this phone knows about where it was, ready for its own Geotag:
     * the positions it wrote down, and those its photos carry. Null when the
     * library did not start. The first of [Scan] is how many photos had one.
     */
    suspend fun scanPlaces(context: Context, seconds: Int = 120): Scan? {
        takePositions(context)
        return quietly {
            val o = Json.parseToJsonElement(glue().callAttr("places", Storage.inbox.path, "$seconds").toString()) as JsonObject
            Scan(o.int("photos"), o.bool("ready"))
        }
    }

    data class Scan(val photos: Int, val whole: Boolean)

    suspend fun timeline(): PhoneTimeline? = quietly {
        PhoneTimeline.read(Json.parseToJsonElement(glue().callAttr("days").toString()) as JsonObject) }

    /** One day of it, moment by moment. */
    suspend fun way(day: java.time.LocalDate): DayWay? = quietly {
        DayWay.read(Json.parseToJsonElement(glue().callAttr("day_track", day.toString()).toString()) as JsonObject) }

    /** What the phone's photos say of these days, as the lines a server takes. */
    suspend fun photoLines(days: Set<java.time.LocalDate>): List<String> = quietly {
        glue().callAttr("photo_lines", days.joinToString(",")).toString().lines().filter { it.isNotBlank() } }.orEmpty()

    /** Out of the phone's own library as well: "gone" has to mean it. */
    suspend fun forgetPositions(context: Context) { if (start(context) != null) quietly { glue().callAttr("forget_track") } }

    /** Hand what was written down to the phone's own library, which is on the phone too. The log stays as it is. */
    private suspend fun takePositions(context: Context): Int {
        val some = withContext(Dispatchers.IO) { Whereabouts.kept(context).everything() }
        if (some.isEmpty()) return 0
        val file = File.createTempFile("positions", ".tsv", context.cacheDir)
        return try {
            file.writeText(some.joinToString("") { "$it\n" })
            quietly { glue().callAttr("take_track", file.path).toInt() } ?: 0
        } finally { file.delete(); File(file.path + ".taken").delete() }
    }

    private suspend fun <T> quietly(what: () -> T): T? = withContext(Dispatchers.IO) {
        if (_state.value !is State.On) null else try { what() } catch (e: PyException) { null }
    }

    fun deviceName(context: Context): String =
        Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
            ?.takeIf { it.isNotBlank() } ?: Build.MODEL ?: "Phone"
}
