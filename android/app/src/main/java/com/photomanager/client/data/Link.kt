package com.photomanager.client.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap

/** What one address did the last time it was asked. */
data class Probe(
    val address: String,
    val answered: Boolean,
    val millis: Long = 0,
    /** Answered, but as some other server. Never trusted, never signed. */
    val impostor: Boolean = false,
)

/** The address currently carrying traffic for one server. */
data class Chosen(val serverId: String, val address: String, val said: JsonObject)

/**
 * Which address of the current server to talk to, and - the reason this class
 * exists - which hosts may be given the password.
 *
 * **One gate: the password goes only to a host that answered, in this session,
 * with the id this app has saved for that server.** A saved address proves
 * nothing: `192.168.0.24` is the NAS at home, a router's admin page on café
 * wifi and a printer in an office, and all three accept a password offered to
 * them. An address that worked an hour ago on another network proves nothing
 * either, which is why [again] forgets every proof before it asks.
 *
 * The probe is `/api/client`, which needs no credentials - it is the call that
 * says whether any are needed - so it is sent unsigned and anything whose id
 * does not match is refused.
 */
class Link(base: OkHttpClient) {

    /** Short on purpose: an address that has not answered in five seconds is not the one to use. */
    private val http = base.newBuilder().callTimeout(5, java.util.concurrent.TimeUnit.SECONDS).build()

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val lock = Mutex()

    private val _chosen = MutableStateFlow<Chosen?>(null)
    val chosen: StateFlow<Chosen?> = _chosen.asStateFlow()

    private val _probes = MutableStateFlow<Map<String, Probe>>(emptyMap())
    val probes: StateFlow<Map<String, Probe>> = _probes.asStateFlow()

    /** "scheme://host:port" of every origin proved for [provenFor] in this session. */
    private val proven = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var provenFor: String = ""

    /** The server being looked for, read fresh every time so an added address counts at once. */
    @Volatile private var server: Server? = null

    /** Bumped by every [again], so a slow old look cannot write over a newer one. */
    @Volatile private var round = 0

    fun follow(s: Server?) {
        val changed = s?.id != server?.id
        server = s
        if (changed) forgetAll()
    }

    private fun forgetAll() {
        proven.clear()
        provenFor = server?.id.orEmpty()
        _chosen.value = null
        _probes.value = emptyMap()
    }

    /**
     * May this request carry the password? The single decision - the API and
     * the image loader both go through it.
     */
    fun proven(to: HttpUrl): Boolean {
        val id = server?.id ?: return false
        return provenFor == id && origin(to) in proven
    }

    /** The address to use now, or null while nothing has proved itself. */
    fun now(): String? = _chosen.value?.takeIf { it.serverId == server?.id }?.address

    /** Wait (briefly) for an address that has proved itself, rather than guessing one. */
    suspend fun ready(waitMillis: Long = 8000): String? {
        now()?.let { return it }
        return withTimeoutOrNull(waitMillis) {
            _chosen.first { it != null && it.serverId == server?.id }?.address
        }
    }

    /**
     * Ask every address at once and use whichever answers.
     *
     * A local address that replies wins immediately; otherwise the best of
     * whatever replied within [patienceMillis]. Every proof from before is
     * dropped FIRST, so moving from home wifi to a café does not treat an
     * address proved at home as proved there.
     */
    suspend fun again(patienceMillis: Long = 4000): Chosen? = lock.withLock {
        val s = server ?: return@withLock null
        val mine = ++round
        proven.clear()
        provenFor = s.id
        _chosen.value = null
        val ways = s.ways
        if (ways.isEmpty()) return@withLock null

        val local = CompletableDeferred<Pair<String, JsonObject>?>()
        val answers = ConcurrentHashMap<String, Pair<Long, JsonObject>>()
        val probes = ConcurrentHashMap<String, Probe>()

        val best = coroutineScope {
            val jobs = ways.map { address ->
                async {
                    val started = System.nanoTime()
                    val said = ask(address)
                    val ms = (System.nanoTime() - started) / 1_000_000
                    when {
                        said == null -> probes[address] = Probe(address, false)
                        said.str("app") != "photo-manager" || said.str("id") != s.id ->
                            probes[address] = Probe(address, false, ms, impostor = true)
                        else -> {
                            probes[address] = Probe(address, true, ms)
                            answers[address] = ms to said
                            if (Words.howToReach(address) == Words.Reach.LOCAL)
                                local.complete(address to said)
                        }
                    }
                }
            }
            launch { jobs.forEach { it.await() }; local.complete(null) }
            val quick = withTimeoutOrNull(patienceMillis) { local.await() }
            if (quick == null) {
                // No local winner in time (or none at all): wait out the rest of
                // the patience for the others, then rank what came back.
                withTimeoutOrNull(patienceMillis) { jobs.forEach { it.await() } }
            } else {
                // A local winner is used at once; the others get a moment to
                // report, so the Servers screen can say what each one did.
                withTimeoutOrNull(300) { jobs.forEach { it.await() } }
            }
            jobs.forEach { it.cancel() }
            quick ?: answers.entries
                .minWithOrNull(compareBy({ Words.howToReach(it.key).rank }, { it.value.first }))
                ?.let { it.key to it.value.second }
        }

        if (mine != round || server?.id != s.id) return@withLock null
        answers.keys.forEach { a -> a.toHttpUrlOrNull()?.let { proven.add(origin(it)) } }
        _probes.value = ways.associateWith { probes[it] ?: Probe(it, false) }
        val picked = best?.let { Chosen(s.id, it.first, it.second) }
        _chosen.value = picked
        picked
    }

    /** One unsigned `/api/client`, or null if nothing sensible answered. */
    private suspend fun ask(address: String): JsonObject? {
        val url = address.toHttpUrlOrNull()?.newBuilder()
            ?.addPathSegment("api")?.addPathSegment("client")?.build() ?: return null
        val call = http.newCall(Request.Builder().url(url).get().build())
        // Asynchronous so that cancelling the look really stops the request -
        // a blocking execute() would hold the whole look open until it timed out.
        val text = kotlinx.coroutines.suspendCancellableCoroutine<String?> { cont ->
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, e: java.io.IOException) {
                    if (cont.isActive) cont.resumeWith(Result.success(null))
                }
                override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                    val body = response.use { r ->
                        if (r.isSuccessful) try { r.body?.string() } catch (e: Exception) { null }
                        else null
                    }
                    if (cont.isActive) cont.resumeWith(Result.success(body))
                }
            })
        }
        return try { text?.let { json.parseToJsonElement(it) as? JsonObject } }
               catch (e: Exception) { null }
    }

    companion object {
        private val LOOSE = Json { ignoreUnknownKeys = true; isLenient = true }

        /**
         * Who answers at an address - unsigned, for the connect screen and for
         * checking a discovery answer before it is believed. A server id is not
         * a secret (`/api/client` hands it to anyone, the responder broadcasts
         * it), so anyone on the wifi could answer the shout claiming to be the
         * NAS; the address is only written down once it says so over HTTP too.
         */
        suspend fun whoIsAt(http: OkHttpClient, address: String): JsonObject? =
            kotlinx.coroutines.withContext(Dispatchers.IO) {
                val url = address.toHttpUrlOrNull()?.newBuilder()
                    ?.addPathSegment("api")?.addPathSegment("client")?.build()
                    ?: return@withContext null
                try {
                    http.newBuilder().callTimeout(8, java.util.concurrent.TimeUnit.SECONDS).build()
                        .newCall(Request.Builder().url(url).get().build()).execute().use { r ->
                            if (!r.isSuccessful) null
                            else LOOSE.parseToJsonElement(r.body?.string().orEmpty()) as? JsonObject
                        }
                } catch (e: Exception) { null }
            }

        fun origin(u: HttpUrl): String = "${u.scheme}://${u.host.lowercase()}:${u.port}"
    }
}
