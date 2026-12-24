package com.flowdm.app.data

import java.net.URI
import java.net.URLDecoder

sealed interface ParsedInput {
    data class GofileCode(val code: String) : ParsedInput
    data class DirectUrl(val url: String, val suggestedName: String) : ParsedInput
    data class Invalid(val message: String) : ParsedInput
}

object InputParser {

    private val gofileLinkRegex =
        Regex("""(?i)(?:https?://)?(?:[\w-]+\.)*gofile\.io/(?:d|contents)/([A-Za-z0-9]{6,12})""")
    private val gofileQueryRegex =
        Regex("""(?i)gofile\.io/?\?content=([A-Za-z0-9]{6,12})""")
    private val urlRegex = Regex("""https?://[^\s<>"']+""")
    private val bareCodeRegex = Regex("""^[A-Za-z0-9]{6,10}$""")

    fun parse(raw: String): ParsedInput {
        val text = raw.trim()
        if (text.isEmpty()) return ParsedInput.Invalid("Paste a Gofile link, share code, or direct URL first.")

        gofileLinkRegex.find(text)?.let { return ParsedInput.GofileCode(it.groupValues[1]) }
        gofileQueryRegex.find(text)?.let { return ParsedInput.GofileCode(it.groupValues[1]) }

        val match = urlRegex.find(text)
        if (match != null) {
            val url = match.value.trimEnd('.', ',', ';', ')', ']', '}', '!', '?', '\'', '"')
            val uri = try {
                URI(url)
            } catch (e: Exception) {
                return ParsedInput.Invalid("That URL doesn't look valid.")
            }
            val scheme = uri.scheme?.lowercase()
            if (scheme != "http" && scheme != "https") {
                return ParsedInput.Invalid("Only http and https links are supported.")
            }
            val host = uri.host?.lowercase()
                ?: return ParsedInput.Invalid("That URL doesn't look valid.")
            if (host == "gofile.io" || host == "www.gofile.io") {
                val segments = uri.path.orEmpty().split('/').filter { it.isNotBlank() }
                val marker = segments.indexOfFirst { it.equals("d", true) || it.equals("contents", true) }
                if (marker >= 0 && marker + 1 < segments.size) {
                    val code = segments[marker + 1]
                    if (bareCodeRegex.matches(code)) return ParsedInput.GofileCode(code)
                }
                return ParsedInput.Invalid("That Gofile link is missing its share code.")
            }
            return ParsedInput.DirectUrl(url, suggestName(url))
        }

        if (bareCodeRegex.matches(text)) return ParsedInput.GofileCode(text)
        return ParsedInput.Invalid("That doesn't look like a Gofile link, share code, or URL.")
    }

    fun suggestName(url: String): String {
        val raw = try {
            val path = URI(url).rawPath.orEmpty()
            val last = path.substringAfterLast('/')
            if (last.isBlank()) "" else URLDecoder.decode(last.replace("+", "%2B"), "UTF-8")
        } catch (e: Exception) {
            ""
        }
        val cleaned = raw.replace(Regex("[/\\\\:*?\"<>|\\u0000-\\u001f]"), "_").trim()
        return cleaned.ifBlank { "download" }
    }
}
