package com.photomanager.client.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RangesTest {
    @Test fun aValueIsSaidAsACameraSaysIt() {
        assertEquals("Any", Ranges.say("", Ranges.iso))
        assertEquals("f/2.8", Ranges.say("2.8", Ranges.aperture))
        assertEquals("ISO 100", Ranges.say("100", Ranges.iso))
        assertEquals("640", Ranges.say("640", Ranges.iso))
        assertEquals("what a chart asks for, in seconds", "1/400", Ranges.say("0.0025", Ranges.shutter))
        assertEquals("0.7", Ranges.say("0.7", Ranges.shutter))
        assertEquals("not a speed", "0.5", Ranges.say("0.5", Ranges.aperture))
    }

    @Test fun halfANumberIsNotAskedFor() {
        for (yes in listOf("", "2", "2.8", "2,8", "1/250")) assertTrue(yes, Ranges.ready(yes))
        for (no in listOf("1/", "2.", "/", "fast", "1/2/3")) assertFalse(no, Ranges.ready(no))
    }
}
