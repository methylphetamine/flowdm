package com.flowdm.app.download

import android.content.Context
import android.content.SharedPreferences
import com.flowdm.app.data.DownloadItem
import com.flowdm.app.data.TaskState
import com.flowdm.app.network.GofileClient
import com.flowdm.app.network.GofileException
import com.flowdm.app.network.GofileWt
import com.flowdm.app.network.NonRetryableDownloadException
import com.flowdm.app.network.PasswordRequiredException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

class DownloadEngine(
    context: Context,
    private val client: GofileClient,
    private val publisher: MediaPublisher,
    private val notifier: Notifier,
    private val prefs: SharedPreferences,
    private val events: MutableSharedFlow<String>
) {
    private val appContext = context.applicationContext
    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = HashMap<String, Job>()

    private val _items = MutableStateFlow<List<DownloadItem>>(emptyList())
    val items: StateFlow<List<DownloadItem>> = _items.asStateFlow()

    private val storeFile = File(appContext.filesDir, "downloads.json")
    private val partsDir = File(appContext.filesDir, "parts").apply { mkdirs() }

    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private var maxConcurrent: Int = prefs.getInt(KEY_CONCURRENCY, 2).coerceIn(1, 4)

    /** Called whenever queued/running work changes so the foreground service can start, update or stop. */
    var onWorkChanged: (() -> Unit)? = null

    init {
        load()
    }

    // -------------------------------------------------------------- persistence

    private fun load() {
        val parsed = try {
            if (!storeFile.exists()) emptyList() else {
                val arr = JSONArray(storeFile.readText())
                val list = ArrayList<DownloadItem>(arr.length())
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { list.add(DownloadItem.fromJson(it)) }
                }
                list
            }
        } catch (_: Throwable) {
            emptyList()
        }

        val normalized = parsed.map { item ->
            var updated = item
            if (updated.state == TaskState.RUNNING) updated = updated.copy(state = TaskState.QUEUED, error = null)
            if (updated.state != TaskState.COMPLETED) {
                val partLength = try {
                    File(partsDir, "${updated.id}.part").let { if (it.exists()) it.length() else 0L }
                } catch (_: Throwable) {
                    0L
                }
                updated = updated.copy(
                    bytes = partLength,
                    error = if (updated.state == TaskState.QUEUED) null else updated.error
                )
            }
            updated
        }
        _items.value = normalized
        if (normalized != parsed) {
            synchronized(lock) { saveLocked() }
        }
    }

    private fun saveLocked() {
        try {
            val arr = JSONArray()
            _items.value.forEach { arr.put(it.toJson()) }
            val text = arr.toString()
            val tmp = File(storeFile.parentFile, storeFile.name + ".tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(storeFile)) {
                storeFile.writeText(text)
                tmp.delete()
            }
        } catch (_: Throwable) {
        }
    }

    private fun updateItem(
        id: String,
        persist: Boolean = false,
        transform: (DownloadItem) -> DownloadItem
    ): DownloadItem? = synchronized(lock) {
        val list = _items.value
        val index = list.indexOfFirst { it.id == id }
        if (index < 0) return null
        val old = list[index]
        val newItem = transform(old)
        if (newItem != old) {
            val copy = list.toMutableList()
            copy[index] = newItem
            _items.value = copy
        }
        if (persist) saveLocked()
        newItem
    }

    // ------------------------------------------------------------------ public

    fun enqueue(newItems: List<DownloadItem>) {
        if (newItems.isEmpty()) return
        synchronized(lock) {
            _items.value = _items.value + newItems
            saveLocked()
        }
        kick()
    }

    fun pause(id: String) {
        var changed = false
        updateItem(id, persist = true) { item ->
            if (item.state == TaskState.RUNNING || item.state == TaskState.QUEUED) {
                changed = true
                item.copy(state = TaskState.PAUSED, error = null)
            } else {
                item
            }
        }
        if (changed) {
            val job = synchronized(lock) { jobs[id] }
            job?.cancel()
            onWorkChanged?.invoke()
        }
    }

    fun resume(id: String) {
        updateItem(id, persist = true) { item ->
            if (item.state == TaskState.PAUSED) item.copy(state = TaskState.QUEUED, error = null) else item
        }
        kick()
    }

    fun retry(id: String) {
        updateItem(id, persist = true) { item ->
            if (item.state == TaskState.FAILED) item.copy(state = TaskState.QUEUED, error = null) else item
        }
        kick()
    }

    fun remove(id: String) {
        val job = synchronized(lock) { jobs.remove(id) }
        job?.cancel()
        synchronized(lock) {
            val list = _items.value
            if (list.none { it.id == id }) return
            _items.value = list.filterNot { it.id == id }
            saveLocked()
        }
        File(partsDir, "$id.part").delete()
        onWorkChanged?.invoke()
    }

    fun clearCompleted() {
        synchronized(lock) {
            _items.value = _items.value.filterNot { it.state == TaskState.COMPLETED }
            saveLocked()
        }
    }

    fun setConcurrency(value: Int) {
        val clamped = value.coerceIn(1, 4)
        prefs.edit().putInt(KEY_CONCURRENCY, clamped).apply()
        synchronized(lock) { maxConcurrent = clamped }
        kick()
        onWorkChanged?.invoke()
    }

    fun hasActive(): Boolean = _items.value.any { it.isActive }

    fun kick() {
        val started = synchronized(lock) { kickLocked() }
        if (started) onWorkChanged?.invoke()
    }

    private fun kickLocked(): Boolean {
        var started = false
        for (item in _items.value) {
            if (jobs.size >= maxConcurrent) break
            if (item.state == TaskState.QUEUED && !jobs.containsKey(item.id)) {
                val job = scope.launch { runDownload(item.id) }
                jobs[item.id] = job
                started = true
            }
        }
        return started
    }

    // ------------------------------------------------------------------ engine

    private suspend fun runDownload(id: String) {
        val self = currentCoroutineContext()[Job]
        try {
            val item = updateItem(id, persist = true) {
                if (it.state == TaskState.QUEUED) it.copy(state = TaskState.RUNNING, error = null) else it
            } ?: return
            if (item.state != TaskState.RUNNING) return
            downloadLoop(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val message = friendlyError(e)
            val failed = updateItem(id, persist = true) {
                if (it.state == TaskState.RUNNING || it.state == TaskState.QUEUED) {
                    it.copy(state = TaskState.FAILED, error = message)
                } else it
            }
            if (failed != null && failed.state == TaskState.FAILED) {
                notifier.notifyDownloadFailed(failed)
                events.tryEmit("Download failed: $message")
            }
        } finally {
            synchronized(lock) {
                if (self != null) jobs.remove(id, self)
                kickLocked()
            }
            onWorkChanged?.invoke()
        }
    }

    private suspend fun downloadLoop(id: String) {
        val part = File(partsDir, "$id.part")
        var item = _items.value.firstOrNull { it.id == id } ?: return
        if (item.state != TaskState.RUNNING) return
        if (item.size > 0L && part.exists() && part.length() > item.size) part.delete()
        if (item.size > 0L && part.exists() && part.length() == item.size) {
            finalizePublish(id, part)
            return
        }

        var attempt = 0
        var linkRefreshes = 0
        val maxAttempts = 5
        while (true) {
            currentCoroutineContext().ensureActive()
            item = _items.value.firstOrNull { it.id == id } ?: return
            if (item.state != TaskState.RUNNING) return
            val offset = if (part.exists()) part.length() else 0L
            if (item.size > 0L && offset == item.size) {
                finalizePublish(id, part)
                return
            }
            try {
                downloadOnce(id, item, part, offset)
                finalizePublish(id, part)
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: LinkExpiredException) {
                if (item.sourceCode.isNullOrBlank()) {
                    throw NonRetryableDownloadException("The server refused this download (HTTP ${e.code}).")
                }
                if (linkRefreshes >= 2) {
                    throw NonRetryableDownloadException("The download link expired. Tap Retry to get a fresh one.")
                }
                linkRefreshes++
                refreshLink(id)
            } catch (e: NonRetryableDownloadException) {
                throw e
            } catch (e: GofileException) {
                if (!e.retryable) throw e
                attempt++
                if (attempt >= maxAttempts) throw e
                delay(backoffMs(attempt))
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                attempt++
                if (attempt >= maxAttempts) throw e
                delay(backoffMs(attempt))
            }
        }
    }

    private fun backoffMs(attempt: Int): Long = minOf(1500L * attempt, 6000L)

    private suspend fun refreshLink(id: String) {
        val item = _items.value.firstOrNull { it.id == id } ?: return
        val code = item.sourceCode
            ?: throw NonRetryableDownloadException("The download link expired and can't be refreshed.")
        val link = try {
            client.refreshFileLink(code, item.passwordHash)
        } catch (e: PasswordRequiredException) {
            throw NonRetryableDownloadException("This Gofile link needs its password again. Paste the link to retry.")
        }
        if (link.isBlank()) throw NonRetryableDownloadException("Gofile didn't return a fresh download link.")
        updateItem(id) { it.copy(url = link) }
    }

    private suspend fun downloadOnce(id: String, item: DownloadItem, part: File, offset: Long) {
        val isGofile = isGofileHost(item.url)
        val builder = Request.Builder()
            .url(item.url)
            .header("User-Agent", GofileWt.USER_AGENT)
            .header("Accept", "*/*")
            .header("Accept-Encoding", "identity")
        if (offset > 0L) builder.header("Range", "bytes=$offset-")
        if (isGofile) {
            builder.header("Origin", "https://gofile.io")
            builder.header("Referer", "https://gofile.io/")
            val token = client.cachedToken()
            if (!token.isNullOrBlank()) {
                builder.header("Authorization", "Bearer $token")
                builder.header("Cookie", "accountToken=$token")
            }
        }
        val call = http.newCall(builder.build())
        val job = currentCoroutineContext()[Job]
        val handle = job?.invokeOnCompletion { cause ->
            if (cause != null) runCatching { call.cancel() }
        }
        try {
            val response: Response = try {
                call.execute()
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                throw e
            }
            response.use { resp ->
                when (val code = resp.code) {
                    200, 206 -> streamResponse(id, item, part, offset, resp)
                    416 -> {
                        if (item.size > 0L && offset >= item.size) return
                        if (part.exists()) part.delete()
                        updateItem(id) { it.copy(bytes = 0L) }
                        throw IOException("The server couldn't resume this download. Restarting from the beginning.")
                    }
                    401, 403, 404, 410 -> {
                        if (!item.sourceCode.isNullOrBlank()) throw LinkExpiredException(code)
                        throw NonRetryableDownloadException(httpErrorMessage(code))
                    }
                    408, 429 -> throw RetryableHttpException(code)
                    else -> {
                        if (code >= 500) throw RetryableHttpException(code)
                        throw NonRetryableDownloadException(httpErrorMessage(code))
                    }
                }
            }
        } finally {
            handle?.dispose()
        }
    }

    private suspend fun streamResponse(id: String, item: DownloadItem, part: File, offset: Long, resp: Response) {
        val isPartial = resp.code == 206
        val contentRange = resp.header("Content-Range")
        val headerLength = resp.body?.contentLength() ?: -1L
        var totalSize = item.size
        var startOffset = offset
        val parsedRange = if (isPartial) parseContentRange(contentRange) else null

        if (isPartial) {
            if (parsedRange == null || parsedRange.first != offset) {
                if (part.exists()) part.delete()
                updateItem(id, persist = true) { it.copy(bytes = 0L) }
                throw IOException("The server returned an unexpected range.")
            }
            if (parsedRange.third > 0L) totalSize = parsedRange.third
        } else {
            if (headerLength >= 0L) totalSize = headerLength
            startOffset = 0L
        }

        val body = resp.body ?: throw IOException("The server returned an empty response.")
        val resolvedTotal = if (totalSize > 0L) totalSize else -1L
        val append = startOffset > 0L && part.exists() && part.length() == startOffset
        val actualStart = if (append) startOffset else 0L
        var written = actualStart

        updateItem(id) { it.copy(bytes = written, size = resolvedTotal) }
        var lastUpdate = 0L
        var lastPersist = 0L
        FileOutputStream(part, append).use { output ->
            body.byteStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read == -1) break
                    output.write(buffer, 0, read)
                    written += read
                    val now = System.currentTimeMillis()
                    if (now - lastUpdate >= 150L) {
                        lastUpdate = now
                        val persist = now - lastPersist >= 1500L
                        if (persist) lastPersist = now
                        updateItem(id, persist = persist) { it.copy(bytes = written, size = resolvedTotal) }
                    }
                }
            }
        }

        val expectedEnd = if (isPartial) {
            when {
                parsedRange != null && parsedRange.third > 0L -> parsedRange.third
                headerLength >= 0L -> startOffset + headerLength
                else -> resolvedTotal
            }
        } else {
            headerLength
        }
        updateItem(id, persist = true) { it.copy(bytes = written, size = resolvedTotal) }
        if (expectedEnd > 0L && written < expectedEnd) {
            throw IOException("The connection ended early. Tap Retry to resume.")
        }
    }

    private suspend fun finalizePublish(id: String, part: File) {
        currentCoroutineContext().ensureActive()
        val existing = _items.value.firstOrNull { it.id == id } ?: return
        if (existing.state == TaskState.COMPLETED) return
        if (existing.state != TaskState.RUNNING) return
        val size = part.length()
        val uri = publisher.publish(part, existing.name, existing.relativeDir, existing.mimeType)
        val completed = updateItem(id, persist = true) { item ->
            item.copy(
                state = TaskState.COMPLETED,
                bytes = size,
                size = size,
                completedAt = System.currentTimeMillis(),
                completedUri = uri.toString(),
                error = null
            )
        }
        part.delete()
        if (completed != null && completed.state == TaskState.COMPLETED) {
            notifier.notifyDownloadComplete(completed)
            events.tryEmit("Saved ${completed.name} to Downloads/FlowDM")
        }
    }

    private fun isGofileHost(url: String): Boolean {
        val host = url.toHttpUrlOrNull()?.host?.lowercase() ?: return false
        return host == "gofile.io" || host.endsWith(".gofile.io")
    }

    private fun parseContentRange(header: String?): Triple<Long, Long, Long>? {
        if (header == null) return null
        val match = Regex("""^bytes\s+(\d+)-(\d+)/(\d+|\*)$""").find(header.trim()) ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        val end = match.groupValues[2].toLongOrNull() ?: return null
        val total = match.groupValues[3].toLongOrNull() ?: -1L
        return Triple(start, end, total)
    }

    private fun httpErrorMessage(code: Int): String = when (code) {
        401, 403 -> "The download was refused (HTTP $code)."
        404 -> "The file is no longer available (HTTP 404)."
        410 -> "The download link has expired (HTTP 410)."
        else -> "Download failed (HTTP $code)."
    }

    private fun friendlyError(e: Throwable): String = when (e) {
        is NonRetryableDownloadException -> e.message ?: "Download failed."
        is GofileException -> e.message ?: "Gofile request failed."
        is RetryableHttpException -> when (e.status) {
            429 -> "The server is rate limiting downloads. Tap Retry in a moment."
            else -> "Server error (HTTP ${e.status}). Tap Retry to resume."
        }
        is UnknownHostException -> "No internet connection. Tap Retry to resume."
        is SocketTimeoutException -> "The connection timed out. Tap Retry to resume."
        is PasswordRequiredException -> e.message ?: "This link needs a password. Paste the link again."
        is IOException -> e.message?.takeIf { it.isNotBlank() } ?: "Network error. Tap Retry to resume."
        else -> e.message?.takeIf { it.isNotBlank() } ?: "Download failed."
    }

    private class LinkExpiredException(val code: Int) : Exception("HTTP $code")
    private class RetryableHttpException(val status: Int) : IOException("HTTP $status")

    companion object {
        const val KEY_CONCURRENCY = "download_concurrency"
    }
}
