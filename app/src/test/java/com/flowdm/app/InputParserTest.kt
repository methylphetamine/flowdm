package com.flowdm.app

import com.flowdm.app.data.InputParser
import com.flowdm.app.data.ParsedInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InputParserTest {

    @Test fun parsesGofileShareLinksInText() {
        val parsed = InputParser.parse("Check this out: https://gofile.io/d/CKom4KNu?foo=bar")
        assertTrue(parsed is ParsedInput.GofileCode)
        assertEquals("CKom4KNu", (parsed as ParsedInput.GofileCode).code)
    }

    @Test fun parsesBareShareCode() {
        val parsed = InputParser.parse("  xWEKSlEQ ")
        assertEquals("xWEKSlEQ", (parsed as ParsedInput.GofileCode).code)
    }

    @Test fun parsesSchemeLessGofileLink() {
        val parsed = InputParser.parse("gofile.io/d/9VTZaY8z")
        assertEquals("9VTZaY8z", (parsed as ParsedInput.GofileCode).code)
    }

    @Test fun parsesDirectUrl() {
        val parsed = InputParser.parse("https://example.com/files/My%20Video.mp4?token=abc")
        assertTrue(parsed is ParsedInput.DirectUrl)
        parsed as ParsedInput.DirectUrl
        assertEquals("https://example.com/files/My%20Video.mp4?token=abc", parsed.url)
        assertEquals("My Video.mp4", parsed.suggestedName)
    }

    @Test fun gofileStoreLinkIsDirect() {
        val parsed = InputParser.parse("https://store-eu-par-22.gofile.io/download/web/id/name.txt")
        assertTrue(parsed is ParsedInput.DirectUrl)
    }

    @Test fun rejectsGarbageAndEmpty() {
        assertTrue(InputParser.parse("") is ParsedInput.Invalid)
        assertTrue(InputParser.parse("hello world") is ParsedInput.Invalid)
        assertTrue(InputParser.parse("https://gofile.io/d/") is ParsedInput.Invalid)
    }
}
