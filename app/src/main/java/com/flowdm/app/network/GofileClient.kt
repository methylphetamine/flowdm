package com.flowdm.app.network

import android.content.SharedPreferences
import com.flowdm.app.util.Formatters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException

class GofileClient(private val prefs: SharedPreferences) {

    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val uploadHttp: OkHttpClient = http.newBuilder()
        .writeTimeout(45, TimeUnit.SECONDS)
        .readTimeout(100, TimeUnit.SECONDS)
        .build()

    private val authMutex = Mutex()

    private data class HttpResult(val code: Int, val body: String)

    private data class ContentsPage(
        val data: JSONObject,
        val children: List<JSONObject>,
        val hasNextPage: Boolean
    )

    // ---------------------------------------------------------------- session

    private suspend fun ensureAuth(forceNew: Boolean): GofileAuth = authMutex.withLock {
        if (!forceNew) {
            val token = prefs.getString(KEY_TOKEN, null)
            val root = prefs.getString(KEY_ROOT, null)
            if (!token.isNullOrBlank() && !root.isNullOrBlank()) return GofileAuth(token, root)
        }
        prefs.edit().remove(KEY_TOKEN).remove(KEY_ROOT).apply()
        createGuestAccountLocked()
    }

    private suspend fun createGuestAccountLocked(): GofileAuth {
        var attempt = 0
        while (true) {
            try {
                val wt = GofileWt.generate(wtScript(forceRefresh = false), "")
                val request = Request.Builder()
                    .url("$API_BASE/accounts")
                    .header("User-Agent", GofileWt.USER_AGENT)
                    .header("X-BL", GofileWt.LANGUAGE)
                    .header("X-Website-Token", wt)
                    .header("Origin", "https://gofile.io")
                    .header("Referer", "https://gofile.io/")
                    .header("Accept", "application/json")
                    .post(ByteArray(0).toRequestBody(null))
                    .build()
                val response = execute(http, request)
                val json = parseJson(response.body)
                val status = json?.optString("status") ?: ""
                if (response.code in 200..299 && status == "ok") {
                    val data = json?.optJSONObject("data")
                        ?: throw GofileException("Gofile returned an empty account.")
                    val token = data.optString("token")
                    val root = data.optString("rootFolder")
                    if (token.isBlank() || root.isBlank()) {
                        throw GofileException("Gofile returned an incomplete account.")
                    }
                    prefs.edit().putString(KEY_TOKEN, token).putString(KEY_ROOT, root).apply()
                    return GofileAuth(token, root)
                }
                if (status == "error-rateLimit" || response.code == 429) {
                    attempt++
                    if (attempt > 3) throw RateLimitedException()
                    delay(2000L * attempt)
                    continue
                }
                if (status == "error-notPremium" || response.code == 401) {
                    attempt++
                    if (attempt > 2) {
                        throw GofileException("Gofile rejected the session handshake. Please try again later.", code = status)
                    }
                    wtScript(forceRefresh = true)
                    continue
                }
                throw buildApiError(status, response.code, json?.opt("data"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: GofileException) {
                throw e
            } catch (e: RateLimitedException) {
                throw e
            } catch (e: AuthExpiredException) {
                throw GofileException("Gofile rejected the session handshake. Please try again later.")
            } catch (e: IOException) {
                attempt++
                if (attempt > 2) {
                    throw GofileException(
                        "Couldn't reach Gofile. Check your connection and try again.",
                        retryable = true,
                        cause = e
                    )
                }
                delay(1500L * attempt)
            }
        }
    }

    /** Clears the guest account and cached website-token script so the next request starts fresh. */
    fun resetSession() {
        prefs.edit()
            .remove(KEY_TOKEN).remove(KEY_ROOT)
            .remove(KEY_WT_SCRIPT).remove(KEY_WT_AT)
            .apply()
    }

    fun cachedToken(): String? = prefs.getString(KEY_TOKEN, null)

    private suspend fun wtScript(forceRefresh: Boolean): String? {
        val now = System.currentTimeMillis()
        val cached = prefs.getString(KEY_WT_SCRIPT, null)
        val cachedAt = prefs.getLong(KEY_WT_AT, 0L)
        if (!forceRefresh && !cached.isNullOrBlank() && now - cachedAt in 0 until WT_TTL_MS) {
            return cached
        }
        try {
            val request = Request.Builder()
                .url(WT_URL)
                .header("User-Agent", GofileWt.USER_AGENT)
                .header("Accept", "*/*")
                .header("Referer", "https://gofile.io/")
                .get()
                .build()
            val response = execute(http, request)
            if (response.code in 200..299 && response.body.contains("generateWT")) {
                prefs.edit().putString(KEY_WT_SCRIPT, response.body).putLong(KEY_WT_AT, now).apply()
                return response.body
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Use the cached copy or deterministic fallback below.
        }
        return cached
    }

    // ------------------------------------------------------------- core calls

    private suspend fun authed(
        retryRateLimit: Boolean = true,
        block: suspend (GofileAuth) -> Any?
    ): Any? {
        var wtRefreshed = false
        var accountRecreated = false
        var needNewAccount = false
        var rateAttempts = 0
        while (true) {
            val auth = ensureAuth(forceNew = needNewAccount)
            needNewAccount = false
            try {
                return block(auth)
            } catch (e: AuthExpiredException) {
                when {
                    !wtRefreshed -> {
                        wtRefreshed = true
                        wtScript(forceRefresh = true)
                    }
                    !accountRecreated -> {
                        accountRecreated = true
                        needNewAccount = true
                    }
                    else -> throw AuthExpiredException("Gofile session could not be refreshed. Please try again.")
                }
            } catch (e: RateLimitedException) {
                if (!retryRateLimit) {
                    throw GofileException(
                        e.message ?: "Gofile is rate limiting requests.",
                        code = "error-rateLimit",
                        retryable = true
                    )
                }
                rateAttempts++
                if (rateAttempts > 2) {
                    throw GofileException(
                        e.message ?: "Gofile is rate limiting requests. Please wait a moment and try again.",
                        code = "error-rateLimit",
                        retryable = true
                    )
                }
                delay(2000L * rateAttempts)
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T> authedResult(
        retryRateLimit: Boolean = true,
        block: suspend (GofileAuth) -> T
    ): T = authed(retryRateLimit) { auth -> block(auth) } as T

    private suspend fun apiRequest(auth: GofileAuth, url: HttpUrl, jsonBody: JSONObject? = null): JSONObject {
        val wt = GofileWt.generate(wtScript(forceRefresh = false), auth.token)
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", GofileWt.USER_AGENT)
            .header("Authorization", "Bearer ${auth.token}")
            .header("Cookie", "accountToken=${auth.token}")
            .header("X-Website-Token", wt)
            .header("X-BL", GofileWt.LANGUAGE)
            .header("Origin", "https://gofile.io")
            .header("Referer", "https://gofile.io/")
            .header("Accept", "application/json")
        if (jsonBody != null) {
            builder.post(jsonBody.toString().toRequestBody(JSON_MEDIA))
        } else {
            builder.get()
        }
        val response = try {
            execute(http, builder.build())
        } catch (e: IOException) {
            throw GofileException(
                "Couldn't reach Gofile. Check your connection and try again.",
                retryable = true,
                cause = e
            )
        }
        val json = parseJson(response.body)
            ?: throw GofileException(
                if (response.code >= 500) "Gofile is having trouble right now (HTTP ${response.code})."
                else "Gofile returned an unexpected response (HTTP ${response.code}).",
                retryable = response.code >= 500 || response.code == 408 || response.code == 429
            )
        val status = json.optString("status")
        if (status != "ok" || response.code !in 200..299) {
            throw buildApiError(status, response.code, json.opt("data"))
        }
        return json
    }

    private suspend fun fetchPage(
        code: String,
        passwordHash: String?,
        page: Int,
        pageSize: Int
    ): ContentsPage {
        val url = "$API_BASE/contents/$code".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("pageSize", pageSize.toString())
            .addQueryParameter("sortField", "name")
            .addQueryParameter("sortDirection", "1")
            .apply { if (!passwordHash.isNullOrBlank()) addQueryParameter("password", passwordHash) }
            .build()
        val obj = authedResult { auth -> apiRequest(auth, url) }
        val data = obj.optJSONObject("data") ?: JSONObject()

        val passwordStatus = data.optString("passwordStatus")
        if (passwordStatus.isNotEmpty() && passwordStatus != "passwordOk") {
            val wrong = passwordStatus.equals("passwordWrong", ignoreCase = true) ||
                passwordStatus.equals("passwordWrong", ignoreCase = true) && !passwordHash.isNullOrBlank()
            throw PasswordRequiredException(
                wrong = wrong,
                message = if (wrong) "Incorrect password. Try again." else "This Gofile folder is password protected."
            )
        }
        val canAccess = if (data.has("canAccess")) data.optBoolean("canAccess", true) else true
        if (!canAccess) {
            if (data.optBoolean("password", false) || data.has("passwordStatus")) {
                val wrong = !passwordHash.isNullOrBlank()
                throw PasswordRequiredException(
                    wrong = wrong,
                    message = if (wrong) "Incorrect password. Try again." else "This Gofile folder is password protected."
                )
            }
            throw GofileException("This Gofile link is private, expired, or unavailable.")
        }

        val children = ArrayList<JSONObject>()
        when (val raw = data.opt("children")) {
            is JSONObject -> {
                val keys = raw.keys()
                while (keys.hasNext()) raw.optJSONObject(keys.next())?.let { children.add(it) }
            }
            is JSONArray -> {
                for (i in 0 until raw.length()) raw.optJSONObject(i)?.let { children.add(it) }
            }
        }
        val metadata = data.optJSONObject("metadata")
        val hasNext = metadata?.optBoolean("hasNextPage", false) ?: false
        return ContentsPage(data, children, hasNext)
    }

    private suspend fun fetchAllPages(code: String, passwordHash: String?): ContentsPage {
        val first = fetchPage(code, passwordHash, 1, PAGE_SIZE)
        if (!first.hasNextPage) return first
        val all = ArrayList(first.children)
        var page = 2
        var hasNext = first.hasNextPage
        while (hasNext && page <= 100) {
            val next = fetchPage(code, passwordHash, page, PAGE_SIZE)
            all.addAll(next.children)
            hasNext = next.hasNextPage
            page++
        }
        return first.copy(children = all, hasNextPage = false)
    }

    // --------------------------------------------------------------- resolving

    suspend fun resolve(code: String, passwordHash: String? = null): ResolvedContent {
        val rootPages = fetchAllPages(code, passwordHash)
        val root = rootPages.data
        val type = root.optString("type")
        if (type == "file") {
            val file = parseFile(root, "", passwordHash)
            if (file.link.isBlank()) throw GofileException("Gofile didn't return a download link for this file.")
            return ResolvedContent("", listOf(file))
        }
        if (type != "folder") {
            throw GofileException("Unsupported Gofile content type.")
        }
        val rootName = Formatters.sanitizeSegment(
            root.optString("name").ifBlank { root.optString("code").ifBlank { code } },
            "Gofile"
        )
        val out = ArrayList<GofileFile>()
        val visited = HashSet<String>()
        root.optString("id").takeIf { it.isNotBlank() }?.let { visited.add(it) }
        collectFolder(rootPages.children, rootName, passwordHash, out, visited, 0)
        return ResolvedContent(rootName, out)
    }

    private suspend fun collectFolder(
        children: List<JSONObject>,
        relativeDir: String,
        passwordHash: String?,
        out: MutableList<GofileFile>,
        visited: MutableSet<String>,
        depth: Int
    ) {
        if (depth > 12) return
        for (child in children) {
            val type = child.optString("type")
            if (type == "folder") {
                val id = child.optString("id").ifBlank { child.optString("code") }
                if (id.isBlank() || !visited.add(id)) continue
                val pages = fetchAllPages(id, passwordHash)
                val folderName = pages.data.optString("name").ifBlank { child.optString("name") }.ifBlank { "Folder" }
                val subDir = "$relativeDir/${Formatters.sanitizeSegment(folderName, "Folder")}"
                collectFolder(pages.children, subDir, passwordHash, out, visited, depth + 1)
            } else {
                val file = parseFile(child, relativeDir, passwordHash)
                if (file.link.isNotBlank()) out.add(file)
            }
        }
    }

    private fun parseFile(o: JSONObject, relativeDir: String, passwordHash: String?): GofileFile {
        val id = o.optString("id")
        val code = o.optString("code").ifBlank { id }
        val name = o.optString("name").ifBlank { "file" }
        val link = o.optString("link")
        val size = o.optLong("size", -1L)
        val mime = Formatters.cleanMimeType(o.optString("mimetype").takeIf { it.isNotBlank() })
        return GofileFile(id, code, name, relativeDir, link, size, mime, passwordHash)
    }

    /** Fetches a fresh direct link for a single Gofile file code. */
    suspend fun refreshFileLink(code: String, passwordHash: String? = null): String {
        val page = fetchPage(code, passwordHash, 1, PAGE_SIZE)
        val data = page.data
        if (data.optString("type") == "file") {
            val link = data.optString("link")
            if (link.isNotBlank()) return link
        }
        val match = page.children.firstOrNull {
            it.optString("type") == "file" && (it.optString("code") == code || it.optString("id") == code)
        } ?: page.children.firstOrNull { it.optString("type") == "file" }
        val link = match?.optString("link").orEmpty()
        if (link.isBlank()) throw GofileException("Gofile didn't return a fresh download link.")
        return link
    }

    // ------------------------------------------------------------------ upload

    suspend fun createPublicFolder(): GofileFolder = authedResult { auth ->
        val body = JSONObject().apply {
            put("parentFolderId", auth.rootFolder)
            put("public", true)
        }
        val obj = apiRequest(auth, "$API_BASE/contents/createFolder".toHttpUrl(), body)
        val data = obj.optJSONObject("data") ?: throw GofileException("Gofile didn't return the new folder.")
        val id = data.optString("id")
        val code = data.optString("code")
        if (id.isBlank() || code.isBlank()) throw GofileException("Gofile didn't return the new folder.")
        GofileFolder(id = id, code = code, name = data.optString("name"))
    }

    suspend fun uploadFile(
        folderId: String,
        fileName: String,
        mimeType: String?,
        modTimeSec: Long?,
        size: Long,
        openStream: () -> InputStream,
        onProgress: (Long) -> Unit
    ): GofileUploadedFile = authedResult(retryRateLimit = false) { auth ->
        val fileBody = object : RequestBody() {
            override fun contentType() =
                (mimeType?.takeIf { it.isNotBlank() } ?: "application/octet-stream")
                    .toMediaTypeOrNull() ?: "application/octet-stream".toMediaType()

            override fun contentLength(): Long = if (size > 0L) size else -1L

            override fun writeTo(sink: BufferedSink) {
                openStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    var sent = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        sink.write(buffer, 0, read)
                        sent += read
                        onProgress(sent)
                    }
                }
            }
        }

        val multipartBuilder = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("token", auth.token)
            .addFormDataPart("folderId", folderId)
        if (modTimeSec != null && modTimeSec > 0L) {
            multipartBuilder.addFormDataPart("modTime", modTimeSec.toString())
        }
        multipartBuilder.addFormDataPart("file", fileName, fileBody)

        val request = Request.Builder()
            .url(UPLOAD_URL)
            .header("User-Agent", GofileWt.USER_AGENT)
            .header("X-BL", GofileWt.LANGUAGE)
            .header("Accept", "application/json")
            .header("Origin", "https://gofile.io")
            .header("Referer", "https://gofile.io/")
            .header("Authorization", "Bearer ${auth.token}")
            .header("Cookie", "accountToken=${auth.token}")
            .post(multipartBuilder.build())
            .build()

        val response = try {
            execute(uploadHttp, request)
        } catch (e: IOException) {
            throw GofileException(
                "Upload connection interrupted: ${e.message ?: "network error"}",
                retryable = true,
                cause = e
            )
        }
        val json = parseJson(response.body)
        val status = json?.optString("status") ?: ""
        if (response.code in 200..299 && status == "ok") {
            val data = json?.optJSONObject("data") ?: JSONObject()
            val id = data.optString("id")
            val code = data.optString("code")
            val parentCode = data.optString("parentFolderCode").takeIf { it.isNotBlank() }
            val link = if (code.isNotBlank()) "https://gofile.io/d/$code" else data.optString("downloadPage")
            if (link.isBlank()) {
                throw GofileException("Gofile finished the upload but returned no share link.", retryable = false)
            }
            GofileUploadedFile(
                id = id,
                code = code.ifBlank { link.substringAfterLast('/') },
                link = link,
                parentFolderCode = parentCode
            )
        } else {
            val error = buildApiError(status, response.code, json?.opt("data"))
            when (error) {
                is AuthExpiredException -> throw error
                is RateLimitedException -> throw GofileException(
                    error.message ?: "Gofile is rate limiting uploads. Retrying…",
                    code = "error-rateLimit",
                    retryable = true
                )
                is GofileException -> throw error
                else -> throw GofileException(
                    error.message ?: "Upload failed.",
                    code = status.ifBlank { null },
                    retryable = false
                )
            }
        }
    }

    // ----------------------------------------------------------------- helpers

    private suspend fun execute(client: OkHttpClient, request: Request): HttpResult {
        val response = client.newCall(request).await()
        response.use { r ->
            return HttpResult(r.code, r.body?.string().orEmpty())
        }
    }

    private fun parseJson(body: String): JSONObject? = try {
        JSONObject(body)
    } catch (_: Throwable) {
        null
    }

    private fun buildApiError(status: String, httpCode: Int, data: Any?): Throwable {
        val lower = status.lowercase()
        return when {
            lower == "error-notpremium" || lower == "error-token" ||
                lower == "error-accountid" || lower == "error-notowner" -> AuthExpiredException()
            lower == "error-ratelimit" || httpCode == 429 -> RateLimitedException()
            lower.contains("password") -> PasswordRequiredException(
                wrong = lower.contains("wrong"),
                message = if (lower.contains("wrong")) "Incorrect password. Try again."
                else "This Gofile folder is password protected."
            )
            status.isBlank() && (httpCode == 401 || httpCode == 403) -> AuthExpiredException()
            httpCode >= 500 || httpCode == 408 -> GofileException(
                "Gofile is having trouble right now (HTTP $httpCode).",
                code = status.ifBlank { null },
                retryable = true
            )
            else -> GofileException(
                errorMessage(status, data, httpCode),
                code = status.ifBlank { null },
                retryable = false
            )
        }
    }

    private fun errorMessage(status: String, data: Any?, httpCode: Int): String {
        val detail = (data as? String)?.takeIf { it.isNotBlank() }
        return when (status.lowercase()) {
            "error-notfound" -> "This Gofile link doesn't exist, or the content was removed."
            "error-limits" -> detail ?: "This Gofile account has reached its storage or content limit."
            "error-notpremium" -> "Gofile rejected the session. Please try again."
            "error-token" -> "Gofile rejected the session token. Please try again."
            "error-ratelimit" -> "Gofile is rate limiting requests. Please wait a moment and try again."
            "error-notowner" -> "This Gofile folder is no longer owned by the current session."
            else -> when {
                detail != null -> detail
                status.isNotBlank() -> "Gofile error: $status"
                httpCode >= 500 -> "Gofile is having trouble right now (HTTP $httpCode)."
                else -> "Gofile request failed (HTTP $httpCode)."
            }
        }
    }

    companion object {
        private const val API_BASE = "https://api.gofile.io"
        private const val UPLOAD_URL = "https://upload.gofile.io/uploadfile"
        private const val WT_URL = "https://gofile.io/js/wt.obf.js"
        private const val PAGE_SIZE = 100
        private const val WT_TTL_MS = 30 * 60 * 1000L

        const val KEY_TOKEN = "gofile_guest_token"
        const val KEY_ROOT = "gofile_root_folder"
        const val KEY_WT_SCRIPT = "gofile_wt_script"
        const val KEY_WT_AT = "gofile_wt_at"

        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    }
}

private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation {
        try {
            cancel()
        } catch (_: Throwable) {
        }
    }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (cont.isActive) cont.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            if (cont.isActive) cont.resumeWith(Result.success(response)) else response.close()
        }
    })
}
