package com.photomanager.client

import com.photomanager.client.phone.TransferSettings
import com.photomanager.client.phone.What
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A backup that stopped running by itself is said, after days and not before. */
class BehindTest {
    private val day = 24 * 3600_000L

    @Test fun daysAreCountedFromTheLastTimeItFinished() {
        val set = TransferSettings(auto = true).counting(100 * day)
        assertNull(set.behind(What.PHONE, 102 * day))
        assertEquals(3L, set.behind(What.PHONE, 103 * day))
        assertEquals("looking again does not start it over", set, set.counting(103 * day))
        assertNull(set.copy(good = mapOf("PHONE" to 103 * day)).behind(What.PHONE, 104 * day))
    }

    @Test fun whatIsSentByHandIsNeverLate() {
        val set = TransferSettings(auto = true).counting(0).copy(auto = false)
        assertNull(set.behind(What.PHONE, 100 * day))
        assertNull(TransferSettings().counting(0).behind(What.INBOX, 100 * day))
        val card = TransferSettings(auto = true, sendInbox = true, good = mapOf("CARD" to 0L))
        assertNull("a card waits for a person", card.behind(What.CARD, 100 * day))
        // Turned on again after a month off, it starts from now.
        assertNull(set.counting(50 * day).copy(auto = true).counting(100 * day).behind(What.PHONE, 101 * day))
    }
}
