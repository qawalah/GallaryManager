package com.photomanager.client.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assume.assumeTrue
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The repo's own Python server, started the way the app starts it
 * (src/main/python/pm_phone.py), over folders in a temporary place. The tests
 * talk to the real thing, so a route that changes breaks them the same day.
 */
class RealServer(val dir: File) : AutoCloseable {
    val top = File(dir, "storage").apply { File(this, "DCIM").mkdirs() }
    private val run: Process
    val server: Server
    val link = Link(Api.http())
    val api: Api

    init {
        val glue = listOf(File("src/main/python/pm_phone.py"), File("app/src/main/python/pm_phone.py"))
            .first { it.exists() }
        run = try {
            ProcessBuilder("python3", glue.absolutePath, File(dir, "data").path, top.path)
                .redirectError(File(dir, "server.log")).start()
        } catch (e: java.io.IOException) {
            assumeTrue("no python3 here", false); throw e
        }
        val line = run.inputStream.bufferedReader().readLine()
            ?: error("the server did not start: " + File(dir, "server.log").readText())
        val said = Json.parseToJsonElement(line) as JsonObject
        val url = "http://127.0.0.1:${said.int("port")}"
        server = Server(id = said.str("id"), name = "Test", url = url, addresses = listOf(url),
                        password = "word", locked = true)
        link.follow(server)
        api = Api(server, Api.http(), link)
    }

    override fun close() { run.destroyForcibly().waitFor(5, TimeUnit.SECONDS) }

    companion object {
        private val fixtures = generateSequence(File(".").absoluteFile) { it.parentFile }
            .map { File(it, "tests/fixtures") }.first { it.isDirectory }

        /** A real photo with a date and no location; `n` picks a different one. */
        fun photo(n: Int = 1): ByteArray = File(fixtures, "aeb$n.jpg").readBytes()

        /** One taken at another moment: the ones above are a bracket, all of one second. */
        fun later(): ByteArray = File(fixtures, "burst1.jpg").readBytes()
    }
}
