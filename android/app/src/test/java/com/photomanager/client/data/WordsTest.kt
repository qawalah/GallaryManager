package com.photomanager.client.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WordsTest {

    @Test fun typedAddressesAllReachTheSamePlace() {
        val want = "http://192.168.0.24:8842"
        listOf("192.168.0.24:8842", "192.168.0.24:8842/", "http://192.168.0.24:8842/#library",
               " 192.168.0.24:8842 ").forEach { assertEquals(want, Words.normalAddress(it)) }
    }

    @Test fun oneSpellingPerMachine() {
        assertEquals(Words.normalAddress("NAS.local:8842"), Words.normalAddress("nas.local:8842"))
        assertEquals("https://nas.tail1234.ts.net", Words.normalAddress("HTTPS://NAS.tail1234.ts.net/"))
    }

    @Test fun rubbishIsNotAnAddress() {
        assertEquals("", Words.normalAddress(""))
        assertEquals("", Words.normalAddress("192.168 .0.24"))
        assertEquals("", Words.normalAddress("ftp://nas"))
        assertEquals("", Words.normalAddress("nas:99999"))
    }

    @Test fun ipv6IsNotCutAtTheFirstColon() {
        assertEquals("[fd00::1]", Words.hostOf("http://[fd00::1]:8842"))
        assertEquals("http://[fd00::1]:8842", Words.normalAddress("[fd00::1]:8842"))
        assertEquals(Words.Reach.LOCAL, Words.howToReach("http://[fd00::1]:8842"))
    }

    @Test fun homeNamesAreLocal() {
        listOf("http://192.168.0.24:8842", "http://10.0.0.5", "http://172.20.1.1", "http://nas:8842",
               "http://nas.local", "http://nas.lan", "http://box.home.arpa", "http://nas.internal")
            .forEach { assertEquals(it, Words.Reach.LOCAL, Words.howToReach(it)) }
    }

    @Test fun tailscaleIsTailscale() {
        assertEquals(Words.Reach.TAILNET, Words.howToReach("http://100.101.102.103:8842"))
        assertEquals(Words.Reach.TAILNET, Words.howToReach("https://nas.tail1234.ts.net"))
        assertEquals(Words.Reach.ELSEWHERE, Words.howToReach("https://photos.example.com"))
        assertEquals(Words.Reach.ELSEWHERE, Words.howToReach("http://172.40.1.1"))
    }

    @Test fun localComesFirst() {
        assertEquals(listOf("http://192.168.0.24:8842", "http://100.64.0.9:8842", "https://x.example.com"),
                     Words.inOrder(listOf("https://x.example.com", "http://100.64.0.9:8842", "http://192.168.0.24:8842")))
    }

    @Test fun pathsSplitOnEitherSlash() {
        assertEquals("2022", Words.leafOf("N:\\Photos\\2022"))
        assertEquals("Spain", Words.leafOf("/photos/2023/Spain/"))
        assertEquals("N:\\Photos", Words.folderOf("N:\\Photos\\a.jpg"))
    }

    @Test fun pickerLabelsGiveTheName() {
        assertEquals("Lumix GH5", Words.nameFromLabel("Lumix GH5 (DC-GH5)"))
    }

    @Test fun noF0ForMissingExposure() {
        assertEquals("", Words.exposure(null, "", null))
        assertEquals("", Words.exposure(0.0, "", 0))
        assertEquals("f/2.8  ·  1/125 s  ·  ISO 800", Words.exposure(2.8, "1/125", 800))
    }

    @Test fun sizesUseADotWhateverThePhoneSays() {
        java.util.Locale.setDefault(java.util.Locale.GERMANY)
        assertEquals("1.5 MB", Words.readableSize(1_572_864))
    }

    @Test fun suggestionsStartWithFirstThenMostUsed() {
        val words = listOf("Doha" to 400, "doha" to 1, "Corniche doha" to 30, "Dog" to 12, "Spain" to 50)
        val got = Words.suggest("do", words, emptyList()).map { it.first }
        assertEquals(listOf("Doha", "Dog", "Corniche doha"), got)
    }

    @Test fun suggestionsLeaveOutWhatItAlreadyHas() {
        val got = Words.suggest("", listOf("Doha" to 3, "Spain" to 2), listOf("doha ")).map { it.first }
        assertEquals(listOf("Spain"), got)
    }

    @Test fun aKnownWordInAnotherCaseIsNotNew() {
        val words = listOf("Doha" to 400)
        assertTrue(Words.known("doha ", words, emptyList()))
        assertFalse(Words.known("dohaa", words, emptyList()))
        assertEquals("Doha", Words.spelledAs(" DOHA", words))
    }

    /** The date written under a slide: a day, or nothing, and never a guess. */
    @Test fun aDayIsSaidTheWayItIsWrittenOnASlide() {
        assertEquals("12 Apr 2026", Words.day("2026-04-12 19:15:01"))
        assertEquals("5 Aug 2019", Words.day("2019-08-05"))
        for (none in listOf("", "0000:00:00 00:00:00", "2026-13-40", "not said")) assertEquals("", Words.day(none))
    }

    /** f/1.8 is drawn wider than f/2.8, and so on down; none is shut or falls out of the barrel. */
    @Test fun theLensIsDrawnAsOpenAsItsNumberSays() {
        val all = listOf(1f, 1.4f, 1.8f, 2.8f, 4f, 5.6f, 8f, 11f, 16f, 22f).map { com.photomanager.client.ui.openAt(it) }
        assertEquals(all.sortedDescending(), all)
        assertEquals(true, all.all { it in 0.1f..0.92f })
    }

    @Test fun aFolderSaysWhatIsInItAndNoDateItDoesNotHave() {
        fun said(photos: Int, videos: Int, newest: String) = Words.inFolder(photos, videos, newest).replace('\u00A0', ' ')
        assertEquals("161 photos  ·  30 videos  ·  newest 5 Apr 2025", said(161, 30, "2025-04-05"))
        assertEquals("1 photo", said(1, 0, "0000-00 20"))
        assertEquals("0 photos  ·  1 video", said(0, 1, ""))
        assertTrue("a date stays in one piece", Words.inFolder(2, 0, "2025-04-05").endsWith("5\u00A0Apr\u00A02025"))
    }

    /** Cut out of the middle, so that the disk and the folder's own name are both still there. */
    @Test fun aLongPathLosesItsMiddle() {
        fun cut(path: String, room: Int) = Words.shorter(path) { it.length <= room }
        val long = "/volume1/homes/Somebody/Photos/Inbox/2027-01-01 23.56"
        assertEquals(long, cut(long, 99))
        assertEquals("/volume1/…/Photos/Inbox/2027-01-01 23.56", cut(long, 42))
        assertEquals("/volume1/…/2027-01-01 23.56", cut(long, 28))
        assertEquals("…/2027-01-01 23.56", cut(long, 20))
        assertEquals("its name is never what goes", "…/2027-01-01 23.56", cut(long, 5))
        assertEquals("N:\\…\\Spain", cut("N:\\Photos\\2022\\Spain", 12))
        assertEquals("Photos", cut("Photos", 3))
    }
}
