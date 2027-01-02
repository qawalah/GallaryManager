package com.photomanager.client.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** What went wrong, in words worth showing a person. */
class ApiError(message: String, val code: Int = 0, val needsPassword: Boolean = false)
    : IOException(message)

/**
 * Every call this app makes, against one server.
 *
 * Read as loose JSON rather than into strict classes, on purpose. The server
 * grows fields between releases and a client that refuses to parse an answer
 * because it grew a key is a client that breaks on every upgrade. Everything
 * here reads what it needs and steps over the rest.
 */
class Api(
    val server: Server,
    private val client: OkHttpClient,
    private val link: Link,
) {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun build(base: String, path: String, vararg query: Pair<String, String?>): HttpUrl {
        val root = base.trimEnd('/').toHttpUrlOrNull()
            ?: throw ApiError("That address does not look like one: $base")
        val b = root.newBuilder()
        path.trim('/').split('/').forEach { if (it.isNotEmpty()) b.addPathSegment(it) }
        query.forEach { (k, v) -> if (v != null) b.addQueryParameter(k, v) }
        return b.build()
    }

    /**
     * A URL against the address in use NOW, or null while none has proved
     * itself. For things handed to an image loader or a player during drawing,
     * which must never throw - a stray space in a saved address once took the
     * whole app down from inside `setContent`.
     */
    private fun urlNow(path: String, vararg query: Pair<String, String?>): String? =
        try { link.now()?.let { build(it, path, *query).toString() } } catch (e: Exception) { null }

    /**
     * The password goes on a request only if [Link.proven] says the host it is
     * going to answered, in this session, as this server. That is the whole of
     * the rule; see [Link]. Redirects are not followed by [http] at all, so a
     * header cannot be carried on to somewhere else by a hop.
     */
    private fun signed(builder: Request.Builder, to: HttpUrl): Request.Builder {
        // Its name, so that the server's page can say which phone is doing what.
        if (device.isNotBlank() && link.proven(to)) builder.header("X-PM-Device", encoded(device))
        if (server.password.isNotEmpty() && link.proven(to)) {
            builder.header("Authorization",
                           Credentials.basic(server.username.ifBlank { "photos" },
                                             server.password))
        }
        return builder
    }

    /** The image loader's copy of the same decision, made per request in [Api.gate]. */
    fun authFor(to: HttpUrl): String? =
        if (server.password.isNotEmpty() && link.proven(to))
            Credentials.basic(server.username.ifBlank { "photos" }, server.password)
        else null

    private fun call(request: Request, with: OkHttpClient = client): String {
        val answer = try {
            with.newCall(request).execute()
        } catch (e: IOException) {
            throw ApiError("Could not reach ${server.name}. Is it on, and are " +
                           "you on the same network?")
        }
        answer.use {
            val body = it.body?.string().orEmpty()
            if (it.isSuccessful) return body
            throw when (it.code) {
                401 -> ApiError("${server.name} needs its password.", 401, true)
                403 -> ApiError(reason(body) ?: "${server.name} will not go outside the " +
                                "folders it was told to work in.", 403)
                404 -> ApiError("That is not there any more.", 404)
                else -> ApiError(reason(body) ?: "${server.name} said no (${it.code}).",
                                 it.code)
            }
        }
    }

    /** The server puts a sentence in `error` on purpose. Use it when it is there. */
    private fun reason(body: String): String? = try {
        (json.parseToJsonElement(body) as? JsonObject)
            ?.get("error")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
    } catch (e: Exception) { null }

    private suspend fun where(): String =
        link.ready() ?: throw ApiError("Could not reach ${server.name} on any of its " +
                                       "addresses. Is it on?")

    /**
     * GETs, and only GETs, are tried a second time - after looking again for an
     * address, because "the server is not there" is usually "the phone changed
     * network". A write is never re-sent: an IOException also covers a reset
     * AFTER the server acted, and a re-sent delete deletes nothing the second
     * time, comes back without its moves, and destroys the undo.
     */
    private suspend fun getJson(path: String, vararg query: Pair<String, String?>)
            : JsonObject = withContext(Dispatchers.IO) {
        suspend fun once(): JsonObject {
            // Read the address ONCE per request, so the URL and the header can
            // never be about two different hosts.
            val to = build(where(), path, *query)
            val text = call(signed(Request.Builder().url(to).get(), to).build())
            return json.parseToJsonElement(text) as? JsonObject ?: JsonObject(emptyMap())
        }
        try { once() } catch (e: ApiError) {
            if (e.code != 0) throw e
            link.again()
            once()
        }
    }

    private val patient by lazy { client.newBuilder().readTimeout(20, TimeUnit.MINUTES).build() }

    private suspend fun postJson(path: String, body: String, with: OkHttpClient = client): JsonObject =
        withContext(Dispatchers.IO) {
            val to = build(where(), path)
            val request = signed(
                Request.Builder().url(to).post(
                    body.toRequestBody("application/json; charset=utf-8".toMediaType())),
                to).build()
            json.parseToJsonElement(call(request, with)) as? JsonObject ?: JsonObject(emptyMap())
        }

    // ------------------------------------------------------------- what it is

    suspend fun health(): JsonObject = getJson("/api/health")

    /** Signed in, `/api/client` also carries the trees - asked once a password is in. */
    suspend fun client(): JsonObject = getJson("/api/client")

    /** The settings a client reads: here, only the five quick tags. */
    suspend fun tasks(): JsonObject = getJson("/api/tasks")

    // ------------------------------------------------------------- the library

    suspend fun dashboard(): JsonObject = getJson("/api/dashboard")

    suspend fun timeline(ask: Map<String, String>, offset: Int, limit: Int,
                         by: String, album: String): JsonObject {
        val q = ArrayList<Pair<String, String?>>()
        q += "offset" to offset.toString()
        q += "limit" to limit.toString()
        q += "by" to by
        if (album.isNotEmpty()) q += "album" to album
        ask.forEach { (k, v) -> if (v.isNotBlank()) q += k to v }
        return getJson("/api/timeline", *q.toTypedArray())
    }

    /** Where the photos were taken, one pin for each square of the server's [zoom]. */
    suspend fun places(zoom: Int): JsonObject = getJson("/api/places", "zoom" to "$zoom")

    suspend fun albums(): JsonObject = getJson("/api/albums")

    suspend fun inside(path: String, ask: Map<String, String>, offset: Int,
                       limit: Int): JsonObject {
        val q = ArrayList<Pair<String, String?>>()
        q += "path" to path
        q += "offset" to offset.toString()
        q += "limit" to limit.toString()
        ask.forEach { (k, v) -> if (v.isNotBlank()) q += k to v }
        return getJson("/api/inside", *q.toTypedArray())
    }

    suspend fun choices(): JsonObject = getJson("/api/choices")

    suspend fun item(path: String): JsonObject = getJson("/api/item", "path" to path)

    /** Through the platform player; the server answers Range, so a long clip starts at once. */
    fun videoUrl(path: String): String? = urlNow("/api/video", "path" to path)

    // ------------------------------------------------------------- browsing

    suspend fun files(path: String, hidden: Boolean = false): JsonObject =
        getJson("/api/files", "path" to path, "hidden" to if (hidden) "1" else "0")

    suspend fun folderStatus(path: String): JsonObject =
        getJson("/api/folder-status", "path" to path)

    /** Not fetched here - handed to Coil, which caches and cancels properly. */
    fun thumbUrl(path: String, size: String = "m"): String? =
        urlNow("/api/thumb", "path" to path, "s" to size)

    fun fileUrl(path: String): String? = urlNow("/api/file", "path" to path)

    // ------------------------------------------------- one photograph

    suspend fun photo(path: String): JsonObject = getJson("/api/photo", "path" to path)

    /** A mark that was saved. The other devices are to hear of it ([marked]). */
    private suspend fun mark(body: String): JsonObject = postJson("/api/photo", body).also { marked?.invoke() }

    suspend fun stars(path: String, n: Int): JsonObject =
        mark("""{"do":"stars","path":${q(path)},"value":$n}""")

    suspend fun colour(path: String, name: String): JsonObject =
        mark("""{"do":"colour","path":${q(path)},"value":${q(name)}}""")

    suspend fun tag(path: String, word: String): JsonObject =
        mark("""{"do":"tag","path":${q(path)},"value":${q(word)}}""")

    suspend fun untag(path: String, word: String): JsonObject =
        mark("""{"do":"untag","path":${q(path)},"value":${q(word)}}""")

    suspend fun delete(path: String): JsonObject =
        postJson("/api/photo", """{"do":"delete","path":${q(path)}}""")

    /** How many photos wait in the server's Inbox, outside its library. */
    suspend fun waiting(): JsonObject = getJson("/api/waiting")

    /** Puts a delete back, using the moves the delete itself handed over. */
    suspend fun undo(moves: List<Pair<String, String>>): JsonObject {
        val list = moves.joinToString(",") { "[${q(it.first)},${q(it.second)}]" }
        return postJson("/api/photo", """{"do":"undo","moves":[$list]}""")
    }

    // --------------------------------------------------------- searching

    /**
     * Search is an ordinary task, so it is an ordinary plan. Options are sent
     * as they are typed and the server decides what they mean - this app does
     * not get a second opinion about what "wide" is.
     */
    suspend fun search(options: Map<String, String>, folders: List<String>): JsonObject {
        val opts = HashMap<String, String>(options)
        if (folders.isNotEmpty()) opts["folders"] = folders.joinToString("\n")
        // Planning is a job with an id, not an answer: wait for the list itself.
        val id = plan("search", opts).str("id")
        while (true) {
            val state = progress(id)
            if (state.str("phase") != "planning") {
                if (state.str("error").isNotBlank()) throw ApiError("That search did not run.", 500)
                return state["plan"] as? JsonObject ?: JsonObject(emptyMap())
            }
            kotlinx.coroutines.delay(300)
        }
    }

    // --------------------------------------------------------- any tool

    private fun options(o: Map<String, String>) =
        o.entries.joinToString(",", "{", "}") { "${q(it.key)}:${q(it.value)}" }

    /** Start looking. The answer is `{"id"}` to watch, or a plan with `blocked` said. */
    suspend fun plan(task: String, opts: Map<String, String>): JsonObject =
        postJson("/api/plan", """{"task":${q(task)},"options":${options(opts)}}""")

    suspend fun progress(id: String): JsonObject = getJson("/api/progress", "id" to id)

    suspend fun apply(id: String): JsonObject = postJson("/api/apply", """{"id":${q(id)}}""")

    /** A settings screen saves in one press; there is no list to check. */
    suspend fun save(task: String, opts: Map<String, String>): JsonObject =
        postJson("/api/save", """{"task":${q(task)},"options":${options(opts)}}""")

    /** Folders for a picker, and files too when [suffixes] says which. */
    suspend fun browse(path: String, suffixes: String = ""): JsonObject =
        getJson("/api/browse", "path" to path, "files" to suffixes)

    suspend fun makeFolder(into: String, name: String): JsonObject =
        postJson("/api/files", """{"do":"mkdir","into":${q(into)},"name":${q(name)}}""")

    /** Copy or move files. It answers with an id to ask [carried] about. */
    suspend fun carry(paths: List<String>, into: String, move: Boolean): JsonObject =
        postJson("/api/files", """{"do":"${if (move) "move" else "copy"}","into":${q(into)},"paths":${these(paths)}}""", patient)

    suspend fun carried(id: String): JsonObject = getJson("/api/files/progress", "id" to id)
    suspend fun carryStop(id: String): JsonObject = postJson("/api/files", """{"do":"cancel","id":${q(id)}}""")
    suspend fun renameFile(path: String, name: String): JsonObject =
        postJson("/api/files", """{"do":"rename","path":${q(path)},"name":${q(name)}}""", patient)
    suspend fun deleteFiles(paths: List<String>): JsonObject =
        postJson("/api/files", """{"do":"delete","paths":${these(paths)}}""", patient)
    suspend fun undoFiles(moves: List<Pair<String, String>>): JsonObject = postJson("/api/files",
        """{"do":"undo","moves":[${moves.joinToString(",") { "[${q(it.first)},${q(it.second)}]" }}]}""", patient)

    private fun these(paths: List<String>) = paths.joinToString(",", "[", "]") { q(it) }

    /** For the editors (data/Editors.kt), which build their own questions. */
    suspend fun get(path: String, query: List<Pair<String, String?>>): JsonObject = getJson(path, *query.toTypedArray())
    suspend fun post(path: String, body: JsonObject, slow: Boolean = false): JsonObject =
        postJson(path, body.toString(), if (slow) patient else client)

    /**
     * Into the server's own page: its address, and the cookie it gives a
     * browser that signs in. The password itself never reaches the browser.
     * (address, cookie or "", origin)
     */
    suspend fun signIn(): Triple<String, String, String> = withContext(Dispatchers.IO) {
        val base = where()
        val to = build(base, "/api/login")
        val origin = Link.origin(to)
        if (server.password.isEmpty()) return@withContext Triple(base, "", origin)
        if (!link.proven(to)) throw ApiError("Could not reach ${server.name}.")
        val body = """{"password":${q(server.password)},"remember":false}"""
            .toRequestBody("application/json; charset=utf-8".toMediaType())
        val answer = try { client.newCall(Request.Builder().url(to).post(body).build()).execute() }
                     catch (e: IOException) { throw ApiError("Could not reach ${server.name}.") }
        answer.use {
            if (!it.isSuccessful) throw ApiError("${server.name} did not accept its password.", it.code, true)
            Triple(base, it.header("Set-Cookie").orEmpty(), origin)
        }
    }

    // --------------------------------------------------------- backing up

    /** Which of these are there already: place under [into] -> fingerprint. */
    /** What the server has of these: for each place asked about, fingerprint to where it is. */
    suspend fun uploadHave(into: String, files: List<LocalFile>): Map<String, Map<String, String>> {
        val list = files.joinToString(",") { """{"rel":${q(it.rel)},"size":${it.size}}""" }
        // The server reads every file of the same size through before it answers.
        val got = postJson("/api/upload/have", """{"into":${q(into)},"files":[$list]}""", patient)
        // Under the name asked for, and under a number it had to take instead.
        val out = HashMap<String, HashMap<String, String>>()
        (got["named"] as? JsonObject)?.forEach { (rel, copies) ->
            (copies as? JsonObject)?.forEach { (sha, at) ->
                (at as? JsonPrimitive)?.contentOrNull?.let { out.getOrPut(rel) { HashMap() }[sha] = it } } }
        (got["have"] as? JsonObject)?.forEach { (rel, sha) ->
            (sha as? JsonPrimitive)?.contentOrNull?.let { out.getOrPut(rel) { HashMap() }[it] = rel } }
        return out
    }

    /**
     * Is what was sent still there, whole? "here", "aside" (culled or in the
     * bin) or "" for each, in the order asked. Null from a server before 4.2.0,
     * which cannot say. A POST that changes nothing.
     */
    suspend fun uploadStill(into: String, asks: List<StillAsk>): List<String>? {
        val list = asks.joinToString(",") { a ->
            """{"rel":${q(a.rel)},"size":${a.size},"sha":${q(a.sha)},"picture":${q(a.picture)},"text":${q(a.text)}}""" }
        val got = try { postJson("/api/upload/still", """{"into":${q(into)},"files":[$list]}""", patient) }
            catch (e: ApiError) { if (e.code == 404) return null; throw e }
        val said = got.words("still")
        // An answer that does not match the question is no answer.
        return if (said.size == asks.size) said else throw ApiError("The server did not say what it has.")
    }

    /*
     * One file, streamed. Never tried again here: the caller asks the server
     * what it has before the next try, and the server keeps one copy anyway.
     */

    /** How much of it the server kept from a sending that was cut off. Null from one before 4.7.0, which keeps none. */
    suspend fun uploadHeld(into: String, rel: String, size: Long, sha: String): Long? = try {
        (postJson("/api/upload/held", """{"into":${q(into)},"rel":${q(rel)},"size":$size,"sha256":${q(sha)}}""", patient)
            ["held"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()?.coerceIn(0, size) ?: 0
    } catch (e: ApiError) { if (e.code == 404) null else throw e }

    /** With [from], [body] is the file from that byte on, and the server keeps what came if it is cut off. */
    suspend fun upload(into: String, rel: String, modified: Long, body: okhttp3.RequestBody, sha: String,
                       replaces: String = "", from: Long? = null, broken: () -> Boolean): JsonObject = withContext(Dispatchers.IO) {
        val to = build(where(), "/api/upload", "into" to into, "rel" to rel, "sha256" to sha,
                       "mtime" to (modified / 1000.0).toString(),
                       "replaces" to replaces.ifBlank { null }, "from" to from?.toString(),
                       "batch" to batch.ifBlank { null })
        val request = signed(Request.Builder().url(to).post(body), to).build()
        val said = try { call(request, patient) } catch (e: ApiError) {
            if (e.code == 0 && broken()) throw IOException("the file changed")
            throw e
        }
        json.parseToJsonElement(said) as? JsonObject ?: JsonObject(emptyMap())
    }

    /** Whether the server says it can do this (`can`). */
    suspend fun can(what: String): Boolean = (client()["can"] as? kotlinx.serialization.json.JsonArray).orEmpty()
        .any { (it as? kotlinx.serialization.json.JsonPrimitive)?.content == what }

    /** The sending its uploads belong to ([Telling]). */
    @Volatile var batch = ""

    /** How far a batch is, for the server's own page. With [end] it is over. */
    suspend fun sending(into: String, what: String, p: BackupProgress, end: BackupResult? = null) {
        val over = end?.let { ""","over":true,"sent":${it.sent},"same":${it.already},"failed":${it.failed.size},"why":${q(it.stopped)}""" }.orEmpty()
        postJson("/api/sending", """{"batch":${q(batch)},"into":${q(into)},"what":${q(what)},"done":${p.done},"total":${p.total},""" +
            """"bytes":${p.bytes},"all":${p.allBytes},"now":${q(p.now)}$over}""")
    }

    /** One file as it is, to a place on this phone. Nothing is left of one that did not come whole. */
    suspend fun download(path: String, to: java.io.File): Unit = withContext(Dispatchers.IO) {
        val at = build(where(), "/api/download", "path" to path)
        var whole = false
        try {
            patient.newCall(signed(Request.Builder().url(at).get(), at).build()).execute().use {
                if (!it.isSuccessful) throw when (it.code) {
                    401 -> ApiError("${server.name} needs its password.", 401, true)
                    404 -> ApiError("That is not there any more.", 404)
                    413 -> ApiError("That file is over 2 GB, which is too large to share from here.", 413)
                    else -> ApiError("${server.name} said no (${it.code}).", it.code)
                }
                val body = it.body ?: throw ApiError("Nothing came.")
                val n = to.outputStream().use { out -> body.byteStream().copyTo(out, 1 shl 18) }
                if (body.contentLength() >= 0 && n != body.contentLength()) throw ApiError("It did not come whole.")
            }
            whole = true
        } catch (e: ApiError) { throw e                    // it has said why; it is an IOException as well
        } catch (e: IOException) {
            throw ApiError("It could not be fetched. ${to.parentFile?.usableSpace?.let { s -> if (s < 50_000_000) "This phone is nearly full." else "" }.orEmpty()}".trim())
        } finally { if (!whole) to.delete() }
    }

    /** Where this phone was (data/Positions.kt), into that server's Timeline. */
    suspend fun positions(lines: List<String>) {
        postJson("/api/positions", """{"lines":[${lines.joinToString(",") { q(it) }}]}""", patient)
    }

    /** What of these the server has under any name, anywhere (core/whereis.py). In their order. */
    suspend fun uploadKnown(into: String, files: List<Asked>, fresh: Boolean = false): List<Seen> {
        val list = files.joinToString(",") { """{"name":${q(it.name)},"size":${it.size}""" +
            (it.shot?.let { s -> ""","taken":${q(s.taken)},"camera":${q(s.camera)}""" } ?: "") + "}" }
        val got = postJson("/api/upload/known", """{"into":${q(into)},"fresh":$fresh,"files":[$list]}""", patient)["files"]
        return (got as? kotlinx.serialization.json.JsonArray).orEmpty().map { one ->
            val o = one as? JsonObject ?: JsonObject(emptyMap())
            Seen((o["prints"] as? JsonObject).orEmpty()
                     .mapValues { (_, at) -> (at as? JsonPrimitive)?.contentOrNull.orEmpty() }, o.bool("named"), o.str("shot"))
        }
    }

    /** What the library really holds, for a picker. Never a free-text guess. */
    suspend fun values(dim: String, folders: List<String> = emptyList()): List<Pair<String, Int>> {
        val path = "/api/values"
        val query = ArrayList<Pair<String, String?>>()
        query.add("dim" to dim)
        folders.forEach { query.add("path" to it) }
        val got = getJson(path, *query.toTypedArray())
        return got["values"]?.jsonArray.elements().mapNotNull {
            val o = it as? JsonObject ?: return@mapNotNull null
            val name = o["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            name to (o["photos"]?.jsonPrimitive?.intOrNull ?: 0)
        }
    }

    // ------------------------------------------------------------- runs

    suspend fun jobs(): JsonObject = getJson("/api/jobs")

    suspend fun cancel(id: String): JsonObject = postJson("/api/cancel", """{"id":${q(id)}}""")

    companion object {
        /** What this phone calls itself. Set once, as the app or a worker starts. */
        @Volatile var device = ""
        /** Called after each mark given in the app, on whichever library. */
        @Volatile var marked: (() -> Unit)? = null
        internal fun encoded(name: String): String = java.net.URLEncoder.encode(name.take(60), "UTF-8").replace("+", "%20")

        /**
         * The image loader's client: the API's, plus the same gate on every hop.
         * A NETWORK interceptor, so a redirect is judged again on its own host
         * rather than inheriting the first one's header.
         */
        fun gate(base: OkHttpClient, api: () -> Api?): OkHttpClient =
            base.newBuilder().addNetworkInterceptor { chain ->
                val r = chain.request()
                val auth = api()?.authFor(r.url)
                chain.proceed(if (auth != null) r.newBuilder().header("Authorization", auth).build()
                              else r.newBuilder().removeHeader("Authorization").build())
            }.followRedirects(true).build()

        fun http(): OkHttpClient = OkHttpClient.Builder()
            // A NAS reading the front of four hundred JPEGs over SMB is slow in
            // a way that is completely normal, so the read timeout is generous
            // on purpose. The CONNECT timeout stays short, because "the server
            // is not there" should be said in seconds, not in a minute.
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            // Off: OkHttp's own retry can replay a request whose connection died
            // after the server read it. GETs are retried by hand in getJson.
            .retryOnConnectionFailure(false)
            .followRedirects(false)
            .followSslRedirects(false)
            // The server closes after every answer (it speaks HTTP/1.0) without
            // saying so in a way OkHttp hears, so the next request went out on a
            // dead connection and "could not reach" the server it had just
            // talked to. Over https there is a proxy in between that does keep
            // connections, and there keeping them is worth a handshake each.
            .addNetworkInterceptor { chain ->
                val r = chain.request()
                chain.proceed(if (r.url.isHttps) r
                              else r.newBuilder().header("Connection", "close").build())
            }
            .build()

        /** JSON-quote one string. Small, and used everywhere a body is built. */
        fun q(text: String): String = JsonPrimitive(text).toString()
    }
}

// ----------------------------------------------------------- reading answers
//
// Small helpers rather than data classes, for the same reason the parser is
// lenient: what comes back grows, and none of these should be the reason an
// upgrade breaks the app.

fun JsonObject?.str(key: String, fallback: String = ""): String =
    (this?.get(key) as? JsonPrimitive)?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.contentOrNull ?: fallback

fun JsonObject?.int(key: String, fallback: Int = 0): Int =
    (this?.get(key) as? JsonPrimitive)?.let { it.intOrNull ?: it.doubleOrNull?.toInt() } ?: fallback

fun JsonObject?.long(key: String, fallback: Long = 0L): Long =
    (this?.get(key) as? JsonPrimitive)?.doubleOrNull?.toLong() ?: fallback

fun JsonObject?.bool(key: String, fallback: Boolean = false): Boolean =
    (this?.get(key) as? JsonPrimitive)?.booleanOrNull ?: fallback

/**
 * Not called `orEmpty`. The standard library already has `List<T>?.orEmpty()`,
 * and a JsonArray IS a List - so a second one with the same name made every
 * call site ambiguous, in errors that pointed at the call rather than at this.
 */
fun JsonArray?.elements(): List<kotlinx.serialization.json.JsonElement> = this ?: emptyList()

fun JsonObject?.list(key: String): List<JsonObject> =
    this?.get(key)?.let { it as? JsonArray }.elements().mapNotNull { it as? JsonObject }

fun JsonObject?.words(key: String): List<String> =
    this?.get(key)?.let { it as? JsonArray }.elements()
        .mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
