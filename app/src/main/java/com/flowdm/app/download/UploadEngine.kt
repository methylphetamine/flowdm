package com.flowdm.app.download

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.provider.OpenableColumns
import com.flowdm.app.data.TaskState
import com.flowdm.app.data.UploadFile
import com.flowdm.app.data.UploadJob
import com.flowdm.app.network.AuthExpiredException
import com.flowdm.app.network.GofileClient
import com.flowdm.app.network.GofileException
import com.flowdm.app.network.GofileFolder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Background anonymous Gofile uploader.
 *
 * A job creates one fresh public Gofile folder under the guest account, then uploads its files
 * (two at a time across all jobs). Partial failures retry automatically with backoff, stalled
 * sockets time out and retry, and a lost guest session transparently starts a fresh folder.
 */
class UploadEngine(
    context: Context,
    private val client: GofileClient,
    private val notifier: Notifier,
    private val prefs: SharedPreferences,
    private val events: MutableSharedFlow<String>
) {
    private val appContext = context.applicationContext
    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val active = HashMap<String, Job>()
    private val uploadSlots = Semaphore(MAX_FILE_UPLOADS)

    private val _jobs = MutableStateFlow<List<UploadJob>>(emptyList())
    val jobs: StateFlow<List<UploadJob>> = _jobs.asStateFlow()

    private val storeFile = File(appContext.filesDir, "uploads.json")
    private val stagingDir = File(appContext.filesDir, "upload_staging").apply { mkdirs() }

    var onWorkChanged: (() -> Unit)? = null

    init {
        load()
    }

    // -------------------------------------------------------------- persistence

    private fun load() {
        val parsed = try {
            if (!storeFile.exists()) emptyList() else {
                val arr = JSONArray(storeFile.readText())
                val list = ArrayList<UploadJob>(arr.length())
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { list.add(UploadJob.fromJson(it)) }
                }
                list
            }
        } catch (_: Throwable) {
            emptyList()
        }

        val normalized = parsed.map { job ->
            val files = job.files.map { f ->
                when (f.state) {
                    TaskState.RUNNING -> f.copy(state = TaskState.QUEUED, bytes = 0L, error = null)
                    TaskState.QUEUED -> f.copy(bytes = 0L)
                    else -> f
                }
            }
            var state = if (job.state == TaskState.RUNNING) TaskState.QUEUED else job.state
            if (files.isNotEmpty() && files.all { it.state == TaskState.COMPLETED }) {
                state = TaskState.COMPLETED
            } else if (state == TaskState.COMPLETED) {
                state = TaskState.QUEUED
            }
            if (state == TaskState.QUEUED && files.isNotEmpty() && files.none { it.state == TaskState.QUEUED || it.state == TaskState.RUNNING }) {
                state = when {
                    files.all { it.state == TaskState.COMPLETED } -> TaskState.COMPLETED
                    files.any { it.state == TaskState.FAILED } -> TaskState.FAILED
                    files.any { it.state == TaskState.PAUSED } -> TaskState.PAUSED
                    else -> state
                }
            }
            job.copy(
                files = files,
                state = state,
                error = if (state == TaskState.QUEUED) null else job.error
            )
        }
        _jobs.value = normalized
        if (normalized != parsed) {
            synchronized(lock) { saveLocked() }
        }
    }

    private fun saveLocked() {
        try {
            val arr = JSONArray()
            _jobs.value.forEach { arr.put(it.toJson()) }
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

    private fun updateJob(
        id: String,
        persist: Boolean = false,
        transform: (UploadJob) -> UploadJob
    ): UploadJob? = synchronized(lock) {
        val list = _jobs.value
        val index = list.indexOfFirst { it.id == id }
        if (index < 0) return null
        val old = list[index]
        val newJob = transform(old)
        if (newJob != old) {
            val copy = list.toMutableList()
            copy[index] = newJob
            _jobs.value = copy
        }
        if (persist) saveLocked()
        newJob
    }

    private fun updateFile(
        jobId: String,
        fileId: String,
        persist: Boolean = false,
        transform: (UploadFile) -> UploadFile
    ): UploadFile? = synchronized(lock) {
        val list = _jobs.value
        val jobIndex = list.indexOfFirst { it.id == jobId }
        if (jobIndex < 0) return null
        val job = list[jobIndex]
        val fileIndex = job.files.indexOfFirst { it.id == fileId }
        if (fileIndex < 0) return null
        val oldFile = job.files[fileIndex]
        val newFile = transform(oldFile)
        if (newFile != oldFile) {
            val newFiles = job.files.toMutableList()
            newFiles[fileIndex] = newFile
            val newJob = job.copy(files = newFiles)
            val copy = list.toMutableList()
            copy[jobIndex] = newJob
            _jobs.value = copy
        }
        if (persist) saveLocked()
        newFile
    }

    // ------------------------------------------------------------------ public

    fun enqueueJob(files: List<UploadFile>, name: String? = null): String? {
        if (files.isEmpty()) return null
        val job = UploadJob(
            name = name?.takeIf { it.isNotBlank() } ?: files.first().name,
            files = files
        )
        synchronized(lock) {
            _jobs.value = _jobs.value + job
            saveLocked()
        }
        kick()
        return job.id
    }

    fun pauseJob(id: String) {
        var changed = false
        updateJob(id, persist = true) { job ->
            if (job.state == TaskState.RUNNING || job.state == TaskState.QUEUED) {
                changed = true
                job.copy(
                    state = TaskState.PAUSED,
                    error = null,
                    files = job.files.map { f ->
                        if (f.state == TaskState.RUNNING || f.state == TaskState.QUEUED) {
                            f.copy(state = TaskState.PAUSED, bytes = 0L, error = null)
                        } else f
                    }
                )
            } else job
        }
        if (changed) {
            val running = synchronized(lock) { active[id] }
            running?.cancel()
            onWorkChanged?.invoke()
        }
    }

    fun resumeJob(id: String) {
        var changed = false
        updateJob(id, persist = true) { job ->
            if (job.state == TaskState.PAUSED) {
                changed = true
                job.copy(
                    state = TaskState.QUEUED,
                    error = null,
                    files = job.files.map { f ->
                        if (f.state == TaskState.PAUSED) f.copy(state = TaskState.QUEUED, bytes = 0L, error = null) else f
                    }
                )
            } else job
        }
        if (changed) kick()
    }

    fun retryJob(id: String) {
        var changed = false
        updateJob(id, persist = true) { job ->
            if (job.state == TaskState.FAILED || job.state == TaskState.PAUSED) {
                changed = true
                job.copy(
                    state = TaskState.QUEUED,
                    error = null,
                    completedAt = null,
                    files = job.files.map { f ->
                        if (f.state == TaskState.FAILED || f.state == TaskState.PAUSED || f.state == TaskState.QUEUED) {
                            f.copy(state = TaskState.QUEUED, bytes = 0L, error = null, retries = 0)
                        } else f
                    }
                )
            } else job
        }
        if (changed) kick()
    }

    fun removeJob(id: String) {
        val running = synchronized(lock) { active.remove(id) }
        running?.cancel()
        val removed = synchronized(lock) {
            val job = _jobs.value.firstOrNull { it.id == id }
            if (job != null) {
                _jobs.value = _jobs.value.filterNot { it.id == id }
                saveLocked()
            }
            job
        }
        removed?.files?.forEach { deleteStaging(it.id) }
        onWorkChanged?.invoke()
    }

    fun hasActive(): Boolean = _jobs.value.any { it.isActive }

    fun kick() {
        val started = synchronized(lock) { kickLocked() }
        if (started) onWorkChanged?.invoke()
    }

    private fun kickLocked(): Boolean {
        var started = false
        for (job in _jobs.value) {
            if (job.state == TaskState.QUEUED && !active.containsKey(job.id) && job.files.any { it.state == TaskState.QUEUED || it.state == TaskState.RUNNING }) {
                val handle = scope.launch { runJob(job.id) }
                active[job.id] = handle
                started = true
            }
        }
        return started
    }

    // ------------------------------------------------------------------ engine

    private suspend fun runJob(jobId: String) {
        val self = currentCoroutineContext()[Job]
        try {
            var recoveredSession = false
            while (true) {
                try {
                    performJob(jobId)
                    break
                } catch (e: AuthExpiredException) {
                    if (recoveredSession) throw e
                    recoveredSession = true
                    client.resetSession()
                    val reset = updateJob(jobId, persist = true) { j ->
                        if (j.state != TaskState.RUNNING && j.state != TaskState.QUEUED) j
                        else j.copy(
                            folderId = null,
                            folderCode = null,
                            folderLink = null,
                            state = TaskState.RUNNING,
                            error = null,
                            files = j.files.map { f ->
                                if (f.state == TaskState.RUNNING || f.state == TaskState.QUEUED) {
                                    f.copy(state = TaskState.QUEUED, bytes = 0L, error = null, retries = 0)
                                } else f
                            }
                        )
                    } ?: return
                    if (reset.state != TaskState.RUNNING) return
                }
            }
            val finalJob = _jobs.value.firstOrNull { it.id == jobId } ?: return
            when (finalJob.state) {
                TaskState.COMPLETED -> {
                    notifier.notifyUploadComplete(finalJob)
                    events.tryEmit("Upload complete: ${finalJob.name}")
                }
                TaskState.FAILED -> {
                    notifier.notifyUploadFailed(finalJob)
                    events.tryEmit("Upload failed: ${finalJob.error ?: finalJob.name}")
                }
                else -> Unit
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val message = friendlyError(e)
            val failed = updateJob(jobId, persist = true) { j ->
                if (j.state != TaskState.RUNNING && j.state != TaskState.QUEUED) j
                else j.copy(
                    state = TaskState.FAILED,
                    error = message,
                    files = j.files.map { f ->
                        if (f.state == TaskState.RUNNING || f.state == TaskState.QUEUED) {
                            f.copy(state = TaskState.FAILED, error = message, bytes = 0L)
                        } else f
                    }
                )
            }
            if (failed != null && failed.state == TaskState.FAILED) {
                notifier.notifyUploadFailed(failed)
                events.tryEmit("Upload failed: $message")
            }
        } finally {
            synchronized(lock) {
                if (self != null) active.remove(jobId, self)
                kickLocked()
            }
            onWorkChanged?.invoke()
        }
    }

    private suspend fun performJob(jobId: String) {
        var job = updateJob(jobId, persist = true) { j ->
            if (j.state == TaskState.QUEUED) j.copy(state = TaskState.RUNNING, error = null) else j
        } ?: return
        if (job.state != TaskState.RUNNING) return

        if (job.folderId.isNullOrBlank() || job.folderLink.isNullOrBlank()) {
            val folder = createFolderWithRetry()
            job = updateJob(jobId, persist = true) { j ->
                if (j.state != TaskState.RUNNING && j.state != TaskState.QUEUED) j
                else j.copy(
                    folderId = folder.id,
                    folderCode = folder.code,
                    folderLink = "https://gofile.io/d/${folder.code}"
                )
            } ?: return
            if (job.state != TaskState.RUNNING) return
        }

        val folderId = job.folderId ?: return
        val pending = job.files.filter { it.state == TaskState.QUEUED }
        coroutineScope {
            pending.forEach { file ->
                launch {
                    uploadSlots.withPermit {
                        uploadFileWithRetries(jobId, folderId, file.id)
                    }
                }
            }
        }

        updateJob(jobId, persist = true) { j ->
            when {
                j.state != TaskState.RUNNING -> j
                j.files.isNotEmpty() && j.files.all { it.state == TaskState.COMPLETED } -> j.copy(
                    state = TaskState.COMPLETED,
                    completedAt = System.currentTimeMillis(),
                    error = null
                )
                j.files.any { it.state == TaskState.FAILED } -> j.copy(
                    state = TaskState.FAILED,
                    error = j.files.firstOrNull { it.state == TaskState.FAILED }?.error ?: "Upload failed."
                )
                j.files.any { it.state == TaskState.QUEUED } -> j.copy(state = TaskState.QUEUED)
                else -> j
            }
        }
    }

    private suspend fun createFolderWithRetry(): GofileFolder {
        var attempt = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            try {
                return client.createPublicFolder()
            } catch (e: CancellationException) {
                throw e
            } catch (e: AuthExpiredException) {
                throw e
            } catch (e: GofileException) {
                if (!e.retryable) throw e
                attempt++
                if (attempt > 2) throw e
                delay(1500L * attempt)
            } catch (e: IOException) {
                attempt++
                if (attempt > 2) throw e
                delay(1500L * attempt)
            }
        }
    }

    private suspend fun uploadFileWithRetries(jobId: String, folderId: String, fileId: String) {
        while (true) {
            currentCoroutineContext().ensureActive()
            val job = _jobs.value.firstOrNull { it.id == jobId } ?: return
            if (job.state == TaskState.PAUSED || job.state == TaskState.FAILED || job.state == TaskState.COMPLETED) return
            val current = job.files.firstOrNull { it.id == fileId } ?: return
            if (current.state == TaskState.COMPLETED) return

            updateFile(jobId, fileId, persist = true) { f ->
                f.copy(state = TaskState.RUNNING, bytes = 0L, error = null)
            }
            try {
                uploadSingle(jobId, folderId, current)
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: AuthExpiredException) {
                throw e
            } catch (e: UploadFatalException) {
                markFailed(jobId, fileId, e.message ?: "Upload failed.")
                return
            } catch (e: Throwable) {
                val transient = isTransient(e)
                val latest = _jobs.value.firstOrNull { it.id == jobId }?.files?.firstOrNull { it.id == fileId } ?: return
                if (transient && latest.retries < MAX_AUTO_RETRIES) {
                    val retries = latest.retries + 1
                    updateFile(jobId, fileId, persist = true) { f ->
                        f.copy(
                            state = TaskState.RUNNING,
                            bytes = 0L,
                            error = "Interrupted — retrying ($retries/$MAX_AUTO_RETRIES)…",
                            retries = retries
                        )
                    }
                    delay(retryDelayMs(retries))
                    continue
                }
                markFailed(jobId, fileId, friendlyError(e))
                return
            }
        }
    }

    private suspend fun markFailed(jobId: String, fileId: String, message: String) {
        val job = _jobs.value.firstOrNull { it.id == jobId } ?: return
        if (job.state == TaskState.PAUSED) return
        updateFile(jobId, fileId, persist = true) { f ->
            if (f.state == TaskState.COMPLETED) f else f.copy(state = TaskState.FAILED, error = message, bytes = 0L)
        }
    }

    private fun isTransient(e: Throwable): Boolean = when (e) {
        is UploadFatalException -> false
        is GofileException -> e.retryable
        is IOException -> true
        else -> false
    }

    private fun retryDelayMs(retries: Int): Long = when (retries) {
        1 -> 2000L
        2 -> 5000L
        else -> 10000L
    }

    // ------------------------------------------------------------------ upload

    private class Payload(
        val size: Long,
        val mimeType: String?,
        val lastModified: Long,
        val file: File?,
        val uri: Uri?
    )

    private class UploadFatalException(message: String) : Exception(message)

    private suspend fun uploadSingle(jobId: String, folderId: String, file: UploadFile) {
        currentCoroutineContext().ensureActive()
        val payload = preparePayload(file)

        updateFile(jobId, file.id, persist = true) { f ->
            if (f.state != TaskState.RUNNING) f
            else f.copy(
                size = if (payload.size > 0L) payload.size else f.size,
                mimeType = f.mimeType ?: payload.mimeType
            )
        }
        val latest = _jobs.value.firstOrNull { it.id == jobId }?.files?.firstOrNull { it.id == file.id } ?: return
        if (latest.state != TaskState.RUNNING) return

        var lastEmit = 0L
        var lastSent = 0L
        val uploaded = client.uploadFile(
            folderId = folderId,
            fileName = latest.name,
            mimeType = payload.mimeType,
            modTimeSec = if (payload.lastModified > 0L) payload.lastModified / 1000L else null,
            size = payload.size,
            openStream = { openPayload(payload) },
            onProgress = { sent ->
                lastSent = sent
                val now = System.currentTimeMillis()
                if ((payload.size > 0L && sent >= payload.size) || now - lastEmit >= 120L) {
                    lastEmit = now
                    updateFile(jobId, file.id, persist = false) { f ->
                        if (f.state == TaskState.RUNNING) f.copy(bytes = sent) else f
                    }
                }
            }
        )

        val finalBytes = if (payload.size > 0L) payload.size else lastSent
        updateFile(jobId, file.id, persist = true) { f ->
            if (f.state == TaskState.COMPLETED) f
            else f.copy(
                state = TaskState.COMPLETED,
                bytes = finalBytes,
                size = if (f.size > 0L) f.size else payload.size,
                error = null,
                link = uploaded.link,
                code = uploaded.code
            )
        }
        deleteStaging(file.id)
    }

    private suspend fun preparePayload(file: UploadFile): Payload {
        val staging = File(stagingDir, file.id)
        val uri = Uri.parse(file.uri)
        val baseMime = file.mimeType ?: try {
            appContext.contentResolver.getType(uri)
        } catch (_: Throwable) {
            null
        }
        if (staging.exists() && staging.length() > 0L) {
            return Payload(
                size = staging.length(),
                mimeType = baseMime,
                lastModified = file.lastModified.takeIf { it > 0L } ?: staging.lastModified(),
                file = staging,
                uri = null
            )
        }

        val persisted = try {
            appContext.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
        } catch (_: Throwable) {
            false
        }
        val knownSize = if (file.size > 0L) file.size else querySize(uri)
        if (persisted && knownSize > 0L) {
            return Payload(
                size = knownSize,
                mimeType = baseMime,
                lastModified = file.lastModified,
                file = null,
                uri = uri
            )
        }

        // No long-term URI permission (or unknown size): copy to app storage once so retries and
        // background uploads never depend on a temporary picker grant.
        stagingDir.mkdirs()
        val tmp = File(stagingDir, "${file.id}.part")
        tmp.delete()
        try {
            val input = appContext.contentResolver.openInputStream(uri)
                ?: throw UploadFatalException("Couldn't read the selected file. Pick it again.")
            input.use { ins ->
                FileOutputStream(tmp).use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = ins.read(buffer)
                        if (read == -1) break
                        out.write(buffer, 0, read)
                    }
                }
            }
            if (tmp.length() <= 0L && file.size > 0L) {
                throw UploadFatalException("The selected file couldn't be read. Pick it again.")
            }
            if (staging.exists()) staging.delete()
            if (!tmp.renameTo(staging)) {
                tmp.copyTo(staging, overwrite = true)
                tmp.delete()
            }
        } catch (e: CancellationException) {
            tmp.delete()
            throw e
        } catch (e: UploadFatalException) {
            tmp.delete()
            throw e
        } catch (e: SecurityException) {
            tmp.delete()
            throw UploadFatalException("Access to the selected file expired. Pick the file again.")
        } catch (e: IOException) {
            tmp.delete()
            throw e
        }
        val length = staging.length()
        return Payload(
            size = if (length > 0L) length else file.size,
            mimeType = baseMime,
            lastModified = file.lastModified.takeIf { it > 0L } ?: staging.lastModified(),
            file = staging,
            uri = null
        )
    }

    private fun openPayload(payload: Payload): InputStream {
        payload.file?.let { return FileInputStream(it) }
        val uri = payload.uri ?: throw IOException("No file selected.")
        return appContext.contentResolver.openInputStream(uri)
            ?: throw IOException("Couldn't open the selected file.")
    }

    private fun querySize(uri: Uri): Long {
        return try {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return -1L
                val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (idx >= 0 && !cursor.isNull(idx)) cursor.getLong(idx) else -1L
            } ?: -1L
        } catch (_: Throwable) {
            -1L
        }
    }

    private fun deleteStaging(fileId: String) {
        try {
            File(stagingDir, fileId).delete()
            File(stagingDir, "$fileId.part").delete()
        } catch (_: Throwable) {
        }
    }

    private fun friendlyError(e: Throwable): String = when (e) {
        is UploadFatalException -> e.message ?: "Upload failed."
        is GofileException -> e.message ?: "Gofile upload failed."
        is AuthExpiredException -> "Gofile session expired. Tap Retry to start a fresh upload."
        is SocketTimeoutException -> "The upload connection stalled. Tap Retry to continue."
        is UnknownHostException -> "No internet connection. Tap Retry to upload."
        is IOException -> e.message?.takeIf { it.isNotBlank() } ?: "Network error during upload. Tap Retry."
        else -> e.message?.takeIf { it.isNotBlank() } ?: "Upload failed."
    }

    companion object {
        private const val MAX_FILE_UPLOADS = 2
        private const val MAX_AUTO_RETRIES = 3
    }
}
