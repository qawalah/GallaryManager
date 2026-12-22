package com.photomanager.client.data

import kotlinx.coroutines.runBlocking
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The password goes only to a host that answered, in this session, with the id
 * saved for that server. Two real HTTP servers on the loopback - one with
 * somebody else's id, one with the right one - and every header each of them
 * received is inspected. The impostor gets "who are you", unsigned, and
 * nothing else, ever.
 */
class PasswordGateTest {

    private lateinit var real: MockWebServer
    private lateinit var impostor: MockWebServer
    private val realSeen = java.util.Collections.synchronizedList(ArrayList<RecordedRequest>())
    private val fakeSeen = java.util.Collections.synchronizedList(ArrayList<RecordedRequest>())

    private fun answering(id: String, seen: MutableList<RecordedRequest>, redirectTo: () -> String = { "" }) =
        object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                seen += request
                val path = request.path.orEmpty()
                return when {
                    path.startsWith("/api/client") -> MockResponse().setBody(
                        """{"app":"photo-manager","api":1,"id":"$id","name":"NAS","locked":true}""")
                    path.startsWith("/api/hop") -> MockResponse().setResponseCode(302)
                        .setHeader("Location", redirectTo() + "/api/files?path=")
                    else -> MockResponse().setBody(
                        """{"path":"/x","parent":"","folders":[],"files":[],"crumbs":[],"roots":[]}""")
                }
            }
        }

    @Before fun up() {
        real = MockWebServer(); impostor = MockWebServer()
        impostor.dispatcher = answering("somebody-else", fakeSeen)
        real.dispatcher = answering("the-right-one", realSeen) { impostor.url("/").toString().trimEnd('/') }
        real.start(); impostor.start()
    }

    @After fun down() { real.shutdown(); impostor.shutdown() }

    private fun base(s: MockWebServer) = "http://127.0.0.1:${s.port}"

    private fun server() = Server(
        id = "the-right-one", name = "NAS",
        url = base(impostor),                      // saved first, and local: sorted ahead
        addresses = listOf(base(impostor), base(real)),
        password = "secret",
    )

    private fun signed(r: RecordedRequest) = r.getHeader("Authorization") != null

    @Test fun theImpostorNeverSeesThePassword() = runBlocking {
        val s = server()
        val link = Link(Api.http())
        link.follow(s)
        val chosen = link.again()
        assertEquals(base(real), chosen?.address)

        val api = Api(s, Api.http(), link)
        api.files("")
        api.folderStatus("/x")

        assertTrue(realSeen.any { it.path!!.startsWith("/api/files") && signed(it) })
        assertTrue(fakeSeen.isNotEmpty())
        assertTrue("impostor only ever asked who it is",
                   fakeSeen.all { it.path!!.startsWith("/api/client") })
        assertTrue("and never signed", fakeSeen.none(::signed))
        assertTrue("the probe itself is unsigned everywhere",
                   realSeen.filter { it.path!!.startsWith("/api/client") }.none(::signed))
    }

    @Test fun nothingIsSignedBeforeAnAddressHasProvedItself() = runBlocking {
        val s = server()
        val link = Link(Api.http())
        link.follow(s)
        val api = Api(s, Api.http(), link)
        val failed = try { api.files(""); false } catch (e: ApiError) { true }
        // With no look yet, a request waits for one; nothing may have been sent signed.
        assertTrue(failed || realSeen.any { it.path!!.startsWith("/api/files") })
        assertTrue(fakeSeen.none(::signed))
    }

    @Test fun lookingAgainForgetsEveryProofFirst() = runBlocking {
        val s = server()
        val link = Link(Api.http())
        link.follow(s)
        link.again()
        assertTrue(link.proven(okhttp3.HttpUrl.Builder().scheme("http").host("127.0.0.1").port(real.port).build()))
        real.shutdown()                                  // the phone has moved on
        link.again()
        assertNull(link.now())
        assertTrue(!link.proven(okhttp3.HttpUrl.Builder().scheme("http").host("127.0.0.1").port(real.port).build()))
    }

    @Test fun theImageLoaderGetsTheSameGate() = runBlocking {
        val s = server()
        val link = Link(Api.http())
        link.follow(s)
        link.again()
        val api = Api(s, Api.http(), link)
        val images = Api.gate(Api.http()) { api }
        images.newCall(Request.Builder().url(base(impostor) + "/api/thumb?path=a&s=s").build()).execute().close()
        images.newCall(Request.Builder().url(base(real) + "/api/thumb?path=a&s=s").build()).execute().close()
        assertTrue(fakeSeen.filter { it.path!!.startsWith("/api/thumb") }.none(::signed))
        assertTrue(realSeen.filter { it.path!!.startsWith("/api/thumb") }.all(::signed))
    }

    @Test fun aRedirectDoesNotCarryThePasswordAway() = runBlocking {
        val s = server()
        val link = Link(Api.http())
        link.follow(s)
        link.again()
        val api = Api(s, Api.http(), link)
        // The API client does not follow redirects at all; the image loader's
        // gate judges every hop on its own host.
        val images = Api.gate(Api.http()) { api }
        images.newCall(Request.Builder().url(base(real) + "/api/hop").build()).execute().close()
        assertTrue(fakeSeen.isNotEmpty())
        assertTrue(fakeSeen.none(::signed))
    }

    @Test fun aServerThatAnswersAsSomebodyElseIsMarkedSo() = runBlocking {
        val link = Link(Api.http())
        link.follow(server())
        link.again()
        assertTrue(link.probes.value[base(impostor)]!!.impostor)
        assertTrue(link.probes.value[base(real)]!!.answered)
    }
}
