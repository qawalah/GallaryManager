package com.photomanager.client

import com.photomanager.client.phone.Group
import com.photomanager.client.phone.Hotspot
import com.photomanager.client.phone.Radio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The camera's hotspot, on a radio that does what Android's does. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HotspotTest {
    private class Fake : Radio {
        var why = ""; var no = ""; var group: Group? = null; var at = Hotspot.USUAL
        var made = 0; var removed = 0; var late = false
        val waiting = ArrayList<() -> Unit>()
        private fun answer(what: () -> Unit) { if (late) waiting += what else what() }
        fun answerAll() { while (waiting.isNotEmpty()) waiting.removeAt(0)() }
        override fun problem() = why
        override fun group(then: (Group?) -> Unit) = answer { then(group) }
        override fun create(name: String, password: String, fast: Boolean, then: (String) -> Unit) = answer {
            if (no.isEmpty()) { made++; group = Group(name, password, true, "p2p0") }
            then(no) }
        override fun remove() { removed++; group = null }
        override fun address(card: String) = at
    }
    private val radio = Fake()
    private var now = Hotspot.Now()
    private val spot = Hotspot(radio, Hotspot.NAME, "12345678", false) { now = it }

    @Test fun itStartsOnceAndSaysHowToJoin() {
        repeat(5) { spot.keep() }
        assertEquals(1, radio.made)
        assertEquals(Hotspot.Now(Hotspot.NAME, "12345678", "192.168.49.1"), now)
        spot.stop(); spot.stop()
        assertEquals(1, radio.removed)
        spot.keep()
        assertEquals("stopped is stopped", 1, radio.made)
    }

    @Test fun itComesBackAfterWifiWasOff() {
        spot.keep(); radio.group = null; radio.why = "Turn on Wi-Fi."
        spot.keep()
        assertEquals("Turn on Wi-Fi.", now.error); assertEquals(1, radio.made)
        radio.why = ""; spot.keep(); spot.keep()
        assertEquals(2, radio.made); assertEquals("192.168.49.1", now.address)
    }

    /** Left on by an app that was killed: the camera is still on it. */
    @Test fun oneLeftOnIsTakenOver() {
        radio.group = Group(Hotspot.NAME, "12345678", true, "p2p0")
        spot.keep()
        assertEquals(0, radio.made); assertEquals("192.168.49.1", now.address)
    }

    @Test fun itSaysHowManyJoined() {
        spot.keep(); radio.group = radio.group!!.copy(joined = 1); spot.keep()
        assertEquals(1, now.joined)
    }

    @Test fun anotherAppsGroupIsLeftAlone() {
        radio.group = Group("DIRECT-tv", "x", false, "p2p0")
        spot.keep(); spot.stop()
        assertTrue(now.error.contains("Another app")); assertEquals(0 to 0, radio.made to radio.removed)
    }

    /** Stop pressed while Android is still starting it must not leave it on. */
    @Test fun stoppedWhileItStartsItDoesNotStayOn() {
        radio.late = true
        spot.keep(); radio.waiting.removeAt(0)()
        spot.stop(); radio.answerAll()
        assertEquals(1 to 1, radio.made to radio.removed)
        assertEquals(null, radio.group)
    }

    @Test fun anAddressAndroidChangedIsTheOneShown() {
        radio.at = "10.12.4.7"; spot.keep(); spot.keep()
        assertEquals("10.12.4.7", now.address)
        radio.group = null; radio.no = "Android did not start it."; spot.keep()
        assertEquals("Android did not start it.", now.error)
    }

    @Test fun whatAWifiPasswordMayBe() {
        for (p in listOf("12345678", "a".repeat(63))) assertTrue(p, Hotspot.goodPassword(p))
        for (p in listOf("", "1234567", "a".repeat(64), "pässwörd1")) assertFalse(p, Hotspot.goodPassword(p))
        // Android refuses any other beginning.
        assertTrue(Hotspot.NAME.matches(Regex("DIRECT-[a-zA-Z0-9]{2}.*")) && Hotspot.NAME.length <= 32)
    }
}
