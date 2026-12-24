package com.flowdm.app.network

import com.flowdm.app.util.Formatters
import org.mozilla.javascript.Context
import org.mozilla.javascript.Function

/**
 * Generates Gofile's X-Website-Token. The website rotates its embedded secret, so the live
 * wt.obf.js is evaluated in a sandboxed Rhino context when available. The SHA-256 formula is
 * kept as an offline fallback.
 */
object GofileWt {
    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 16; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    const val LANGUAGE = "en-US"
    const val FALLBACK_SALT = "12af056dacea0b"
    private const val SLOT_SECONDS = 14_400L

    private val hex64 = Regex("^[0-9a-f]{64}$")

    fun generate(script: String?, accountToken: String, nowSeconds: Long = System.currentTimeMillis() / 1000L): String {
        if (!script.isNullOrBlank()) {
            try {
                return fromScript(script, accountToken)
            } catch (_: Throwable) {
                // Fall through to the deterministic formula.
            }
        }
        return fallback(accountToken, nowSeconds)
    }

    fun fallback(accountToken: String, nowSeconds: Long = System.currentTimeMillis() / 1000L): String {
        val slot = nowSeconds / SLOT_SECONDS
        val raw = "$USER_AGENT::$LANGUAGE::$accountToken::$slot::$FALLBACK_SALT"
        return Formatters.sha256Hex(raw)
    }

    fun fromScript(script: String, accountToken: String): String {
        val cx = Context.enter()
        try {
            cx.optimizationLevel = -1
            cx.languageVersion = Context.VERSION_ES6
            val scope = cx.initSafeStandardObjects()
            cx.evaluateString(
                scope,
                "var window = this; var self = this; var globalThis = this;" +
                    "var navigator = { userAgent: \"$USER_AGENT\", language: \"$LANGUAGE\", languages: [\"$LANGUAGE\"] };" +
                    "var location = { href: \"https://gofile.io/\", hostname: \"gofile.io\", host: \"gofile.io\", origin: \"https://gofile.io\", protocol: \"https:\", pathname: \"/\" };",
                "prelude", 1, null
            )
            cx.evaluateString(scope, script, "wt.obf.js", 1, null)
            val generator = scope.get("generateWT", scope)
            if (generator !is Function) throw IllegalStateException("generateWT is not defined")
            val result = Context.toString(generator.call(cx, scope, scope, arrayOf<Any>(accountToken)))
            if (!hex64.matches(result)) throw IllegalStateException("Unexpected website token format")
            return result
        } finally {
            Context.exit()
        }
    }
}
