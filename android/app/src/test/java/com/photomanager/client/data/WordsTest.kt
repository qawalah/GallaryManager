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
}
