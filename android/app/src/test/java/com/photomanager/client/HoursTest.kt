package com.photomanager.client

import com.photomanager.client.phone.Hours
import com.photomanager.client.phone.TransferSettings
import com.photomanager.client.phone.What
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime

/** The hours a backup may run by itself. */
class HoursTest {
    private fun at(h: Int, m: Int = 0) = LocalTime.of(h, m)

    @Test fun aNightGoesPastMidnight() {
        val night = Hours(true, 23, 7)
        for (t in listOf(at(23), at(0), at(6, 59))) assertTrue("$t", night.open(t))
        for (t in listOf(at(7), at(12), at(22, 59))) assertFalse("$t", night.open(t))
        val day = Hours(true, 9, 17)
        assertTrue(day.open(at(9))); assertFalse(day.open(at(17))); assertFalse(day.open(at(3)))
    }

    @Test fun offOrTheSameHourTwiceIsAnyTime() {
        for (h in 0..23) { assertTrue(Hours(false, 9, 10).open(at(h))); assertTrue(Hours(true, 9, 9).open(at(h))) }
    }

    @Test fun itWaitsForTheNextOpening() {
        val noon = ZonedDateTime.parse("2026-12-24T12:30:00+03:00[Asia/Riyadh]")
        assertEquals(Duration.ofMinutes(630), Hours(true, 23, 7).wait(noon))
        assertEquals("tomorrow", Duration.ofMinutes(1230), Hours(true, 9, 11).wait(noon))
        assertEquals(Duration.ZERO, Hours(true, 12, 13).wait(noon))
    }

    /** Settings written by an older app keep what they said, and gain no new limits. */
    @Test fun olderSettingsKeepTheirMeaning() {
        val set = Json.decodeFromString<TransferSettings>("""{"auto":true,"wifiOnly":false,"chargingOnly":true,"sendInbox":true}""")
        assertFalse(set.wifi(What.PHONE)); assertTrue(set.charging(What.PHONE)); assertFalse(set.hours(What.PHONE).on)
        assertTrue(set.wifi(What.INBOX)); assertFalse(set.charging(What.INBOX)); assertFalse(set.hours(What.INBOX).on)
    }
}
