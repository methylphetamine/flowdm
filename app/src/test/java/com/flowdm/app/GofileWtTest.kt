package com.flowdm.app

import com.flowdm.app.network.GofileWt
import com.flowdm.app.util.Formatters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GofileWtTest {

    private fun loadScript(): String = javaClass.classLoader!!.getResourceAsStream("wt.obf.js")!!
        .bufferedReader().use { it.readText() }

    @Test fun fallbackIsDeterministicSha256() {
        val token = "Xq5yY3aD21RFi1atWFcIVf2RUGp8d2ra"
        val now = 1_798_086_400L
        val a = GofileWt.fallback(token, now)
        val b = GofileWt.fallback(token, now)
        assertEquals(a, b)
        assertEquals(64, a.length)
        assertTrue(Regex("^[0-9a-f]{64}$").matches(a))
    }

    @Test fun rhinoEvaluatesLiveWebsiteScript() {
        val token = "uMHcezN6Of2CuzfHYTzMwjE3ap7F69Br"
        val scriptResult = GofileWt.fromScript(loadScript(), token)
        val before = GofileWt.fallback(token)
        val after = GofileWt.fallback(token)
        assertTrue(Regex("^[0-9a-f]{64}$").matches(scriptResult))
        assertTrue(scriptResult == before || scriptResult == after)
    }

    @Test fun generateFallsBackWhenScriptIsMissing() {
        val token = "28uM8fAbtKhCuDlMTTskMl1hDvWBrtR1"
        val now = 1_798_086_400L
        assertEquals(GofileWt.fallback(token, now), GofileWt.generate(null, token, now))
        assertEquals(GofileWt.fallback(token, now), GofileWt.generate("this is not javascript {{{", token, now))
    }

    @Test fun formatsSanitizeAndHash() {
        assertEquals("He_llo", Formatters.sanitizeSegment("He/llo"))
        assertEquals("..hidden", Formatters.sanitizeSegment("..hidden"))
        assertEquals("file", Formatters.sanitizeSegment(".."))
        assertEquals("Season 01/subfolder.txt", Formatters.sanitizeRelativeDir("Season 01/../subfolder.txt"))
        assertEquals("2.0 KB", Formatters.formatBytes(2048))
        assertEquals("1.5 MB", Formatters.formatBytes(1572864))
        assertEquals(64, Formatters.sha256Hex("abc").length)
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Formatters.sha256Hex("abc"))
    }
}
