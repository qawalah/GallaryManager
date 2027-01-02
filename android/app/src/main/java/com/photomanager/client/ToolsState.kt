package com.photomanager.client

import android.content.Context
import com.photomanager.client.data.Api
import com.photomanager.client.data.ApiError
import com.photomanager.client.data.Family
import com.photomanager.client.data.PlanView
import com.photomanager.client.data.Server
import com.photomanager.client.data.Tool
import com.photomanager.client.data.ToolResult
import com.photomanager.client.data.Tools
import com.photomanager.client.data.bool
import com.photomanager.client.data.int
import com.photomanager.client.data.list
import com.photomanager.client.data.str
import com.photomanager.client.phone.PhoneService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

data class ToolList(val families: List<Family> = emptyList(), val settings: List<Family> = emptyList(), val loading: Boolean = false,
                    val error: String = "")

/** The steps every tool goes through: set up, check the list, apply, what happened. */
enum class Step { SET_UP, LOOKING, CHECK, APPLYING, DONE }

data class ToolRun(
    val tool: Tool, val on: String, val values: Map<String, String>, val step: Step = Step.SET_UP,
    val id: String = "", val done: Int = 0, val total: Int = 0, val now: String = "",
    val plan: PlanView? = null, val result: ToolResult? = null, val error: String = "",
    /** Where Back goes when this was opened from somewhere other than the list. */
    val from: Where = Where.TOOLS,
    /** On the photos of this phone, and not on a server's. */
    val local: Boolean = false,
)

/**
 * The tools of whichever library is showing, and the one that is open.
 *
 * A run is tied to the library it was started on: switching the library closes
 * the form, and the run itself goes on over there, listed under Runs.
 */
class ToolsState(
    private val context: Context,
    private val scope: CoroutineScope,
    private val api: () -> Api?,
    private val server: () -> Server?,
    private val say: (String) -> Unit,
    private val changed: () -> Unit,
    /** Before a tool looks: what it needs is fetched, for the ones that need something of this phone. */
    private val ready: suspend (String) -> Unit = {},
) {
    private val _list = MutableStateFlow(ToolList())
    val list: StateFlow<ToolList> = _list.asStateFlow()
    private val _run = MutableStateFlow<ToolRun?>(null)
    val run: StateFlow<ToolRun?> = _run.asStateFlow()
    private var all: Map<String, Tool> = emptyMap()
    private var watch: Job? = null

    fun forget() { watch?.cancel(); _list.value = ToolList(); _run.value = null; all = emptyMap() }

    fun load() = scope.launch { fetch() }

    private suspend fun fetch(): Boolean {
        val api = api() ?: return false
        _list.update { it.copy(loading = true, error = "") }
        return try {
            val got = api.tasks()
            all = Tools.byName(got)
            _list.value = ToolList(Tools.families(got), Tools.settings(got))
            true
        } catch (e: Exception) {
            _list.update { it.copy(loading = false, error = e.message ?: "The tools did not load.") }
            false
        }
    }

    /** Open a tool with some of its boxes filled in. `look` goes straight to the list. */
    fun open(name: String, filled: Map<String, String> = emptyMap(), look: Boolean = false,
             from: Where = Where.TOOLS) = scope.launch {
        if (all.isEmpty() && !fetch()) { say("The tools did not load."); return@launch }
        val t = all[name] ?: run { say("This library does not have that tool."); return@launch }
        watch?.cancel()
        _run.value = ToolRun(t, server()?.name.orEmpty(), t.defaults() + filled, from = from, local = server()?.local == true)
        if (look) look()
    }

    fun set(name: String, value: String) = _run.update { it?.copy(values = it.values + (name to value)) }

    fun close() { watch?.cancel(); _run.value = null }

    /** Back one step: from the list to the form, with everything still filled in. */
    fun back(): Boolean {
        val r = _run.value ?: return false
        when (r.step) {
            Step.SET_UP, Step.DONE -> close()
            Step.LOOKING -> { stop(); _run.value = r.copy(step = Step.SET_UP, id = "") ; watch?.cancel() }
            Step.CHECK -> _run.value = r.copy(step = Step.SET_UP, plan = null, id = "")
            // It goes on without the screen; Runs has it.
            Step.APPLYING -> { close(); say("${r.tool.title} goes on. It is under Runs.") }
        }
        return true
    }

    fun look() {
        val r = _run.value ?: return
        val api = api() ?: return
        watch?.cancel()
        _run.value = r.copy(step = Step.LOOKING, error = "", plan = null, result = null, done = 0, total = 0)
        watch = scope.launch {
            try {
                if (r.tool.settings) {
                    val got = api.save(r.tool.name, r.values)
                    failed(got.str("error")); failed(got.str("blocked"))
                    _run.value = r.copy(step = Step.DONE, result = Tools.result(
                        got["result"] as? JsonObject ?: JsonObject(emptyMap())))
                    fetch(); changed()
                    return@launch
                }
                ready(r.tool.name)
                val got = api.plan(r.tool.name, r.values)
                failed(got.str("blocked"))
                val id = got.str("id")
                awakeIfPhone()
                follow(api, id, Step.LOOKING) { it.str("phase") != "planning" }?.let { s ->
                    val p = Tools.plan(s["plan"] as? JsonObject ?: JsonObject(emptyMap()))
                    _run.update { it?.copy(step = Step.CHECK, id = id, plan = p) }
                }
            } catch (e: Exception) { fail(e) }
        }
    }

    fun apply() {
        val r = _run.value?.takeIf { it.step == Step.CHECK && it.id.isNotBlank() } ?: return
        val api = api() ?: return
        _run.value = r.copy(step = Step.APPLYING, error = "", done = 0)
        watch = scope.launch {
            try { api.apply(r.id) } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                // Refused before it began (another run holds the folders): the
                // list is still good, so stay on it.
                _run.update { it?.copy(step = Step.CHECK, error = e.message ?: "It did not start.") }
                return@launch
            }
            try {
                awakeIfPhone()
                follow(api, r.id, Step.APPLYING) { it.bool("finished") }?.let { s ->
                    val res = Tools.result(s["result"] as? JsonObject ?: JsonObject(emptyMap()))
                    _run.update { it?.copy(step = Step.DONE, result = res) }
                    changed()
                }
            } catch (e: Exception) {
                if (e is ApiError && e.code == 0) {
                    // The phone lost it, not the server: there is nothing here
                    // to apply a second time.
                    close(); say("Lost touch with ${r.on}. ${r.tool.title} goes on there. It is under Runs.")
                } else fail(e)
                changed()
            }
        }
    }

    fun stop() {
        val r = _run.value ?: return
        if (r.id.isBlank()) return
        scope.launch { try { api()?.cancel(r.id) } catch (e: Exception) { } }
    }

    private fun failed(why: String) { if (why.isNotBlank()) throw IllegalStateException(why) }

    private fun fail(e: Exception) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        _run.update { it?.copy(step = Step.SET_UP, error = e.message ?: "That did not work.") }
    }

    private fun awakeIfPhone() { if (server()?.local == true) PhoneService.work(context) }

    private suspend fun follow(api: Api, id: String, step: Step, enough: (JsonObject) -> Boolean): JsonObject? {
        var missed = 0
        var wait = 200L
        _run.update { it?.copy(id = id) }
        while (true) {
            val s = try { api.progress(id).also { missed = 0 } } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                // The run does not stop because the phone lost it for a moment.
                if (++missed >= 5) throw e
                delay(2000); continue
            }
            failed(s.str("error").trim().lines().last())
            if (enough(s)) return s
            _run.update { it?.copy(step = step, done = s.int("done"), total = s.int("total"), now = s.str("now")) }
            delay(wait); wait = (wait * 3 / 2).coerceAtMost(1000)
        }
    }

    // ------------------------------------------------------------- choosing a folder

    data class Place(val name: String, val path: String, val file: Boolean, val allowed: Boolean)
    data class Places(val path: String, val parent: String?, val items: List<Place>, val error: String)

    suspend fun browse(path: String, suffixes: List<String> = emptyList(), with: Api? = null): Places = try {
        read((with ?: api())!!.browse(path, suffixes.joinToString(",")))
    } catch (e: Exception) { Places(path, null, emptyList(), e.message ?: "That folder could not be read.") }

    /** A new folder while choosing one. Its path, or an [com.photomanager.client.data.ApiError] that says why not. */
    suspend fun makeFolder(into: String, name: String): String = makeFolder(into, name, null)
    suspend fun makeFolder(into: String, name: String, with: Api?): String =
        (with ?: api() ?: throw com.photomanager.client.data.ApiError("No server is chosen.")).makeFolder(into, name).str("path")

    companion object {
        fun read(got: JsonObject): Places {
            fun of(o: JsonObject) = Place(o.str("name"), o.str("path"), o.bool("file"), o.bool("allowed", true))
            return Places(got.str("path"),
                          (got["parent"] as? kotlinx.serialization.json.JsonPrimitive)
                              ?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.content,
                          got.list("folders").filterNot { it.bool("system") }.map(::of) + got.list("files").map(::of),
                          got.str("error"))
        }
    }
}
