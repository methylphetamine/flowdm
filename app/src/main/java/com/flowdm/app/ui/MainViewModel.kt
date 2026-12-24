package com.flowdm.app.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.flowdm.app.FlowDmApp
import com.flowdm.app.data.DownloadItem
import com.flowdm.app.data.InputParser
import com.flowdm.app.data.ParsedInput
import com.flowdm.app.data.UploadFile
import com.flowdm.app.data.UploadJob
import com.flowdm.app.download.DownloadEngine
import com.flowdm.app.download.Notifier
import com.flowdm.app.network.AuthExpiredException
import com.flowdm.app.network.GofileException
import com.flowdm.app.network.PasswordRequiredException
import com.flowdm.app.util.Formatters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val graph = (application as FlowDmApp).graph

    val events: SharedFlow<String> = graph.events
    val downloads: StateFlow<List<DownloadItem>> = graph.downloads.items
    val uploads: StateFlow<List<UploadJob>> = graph.uploads.jobs

    private val _resolving = MutableStateFlow(false)
    val resolving: StateFlow<Boolean> = _resolving.asStateFlow()

    private val _passwordRequest = MutableStateFlow<PasswordRequest?>(null)
    val passwordRequest: StateFlow<PasswordRequest?> = _passwordRequest.asStateFlow()

    private val _concurrency = MutableStateFlow(
        graph.prefs.getInt(DownloadEngine.KEY_CONCURRENCY, 2).coerceIn(1, 4)
    )
    val concurrency: StateFlow<Int> = _concurrency.asStateFlow()

    private val _notificationsEnabled = MutableStateFlow(
        graph.prefs.getBoolean(Notifier.KEY_NOTIFICATIONS, true)
    )
    val notificationsEnabled: StateFlow<Boolean> = _notificationsEnabled.asStateFlow()

    data class PasswordRequest(val code: String, val wrong: Boolean)

    // -------------------------------------------------------------- downloads

    fun submitInput(raw: String, password: String? = null) {
        when (val parsed = InputParser.parse(raw)) {
            is ParsedInput.Invalid -> graph.events.tryEmit(parsed.message)
            is ParsedInput.DirectUrl -> {
                graph.downloads.enqueue(
                    listOf(
                        DownloadItem(
                            name = parsed.suggestedName,
                            url = parsed.url,
                            relativeDir = ""
                        )
                    )
                )
                graph.events.tryEmit("Download queued: ${parsed.suggestedName}")
            }
            is ParsedInput.GofileCode -> resolveGofile(parsed.code, password)
        }
    }

    private fun resolveGofile(code: String, password: String?) {
        if (_resolving.value) return
        _resolving.value = true
        viewModelScope.launch {
            try {
                val passwordHash = password?.takeIf { it.isNotEmpty() }?.let { Formatters.sha256Hex(it) }
                val resolved = graph.client.resolve(code, passwordHash)
                if (resolved.files.isEmpty()) {
                    _passwordRequest.value = null
                    graph.events.tryEmit("That Gofile link has no downloadable files.")
                } else {
                    val items = resolved.files.map { file ->
                        DownloadItem(
                            name = file.name,
                            url = file.link,
                            relativeDir = file.relativeDir,
                            size = file.size,
                            mimeType = file.mimeType,
                            sourceCode = file.code.takeIf { it.isNotBlank() },
                            sourceId = file.id.takeIf { it.isNotBlank() },
                            passwordHash = file.passwordHash
                        )
                    }
                    _passwordRequest.value = null
                    graph.downloads.enqueue(items)
                    graph.events.tryEmit(
                        "Added ${items.size} file${if (items.size == 1) "" else "s"} from ${resolved.rootName.ifBlank { "Gofile" }}"
                    )
                }
            } catch (e: PasswordRequiredException) {
                _passwordRequest.value = PasswordRequest(code = code, wrong = e.wrong)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                graph.events.tryEmit(resolveErrorMessage(e))
            } finally {
                _resolving.value = false
            }
        }
    }

    /** Handles a gofile.io link opened from another app and starts downloading right away. */
    fun openIncomingLink(raw: String) {
        if (_resolving.value) {
            graph.events.tryEmit("Still resolving a link. Open the Gofile link again in a moment.")
            return
        }
        submitInput(raw)
    }

    fun submitPassword(password: String) {
        if (_resolving.value) return
        val request = _passwordRequest.value ?: return
        if (password.isEmpty()) {
            graph.events.tryEmit("Enter the folder password.")
            return
        }
        resolveGofile(request.code, password)
    }

    fun dismissPasswordDialog() {
        if (!_resolving.value) _passwordRequest.value = null
    }

    private fun resolveErrorMessage(e: Exception): String = when (e) {
        is GofileException -> e.message ?: "Gofile request failed. Please try again."
        is AuthExpiredException -> e.message ?: "Gofile session expired. Please try again."
        is IOException -> e.message?.takeIf { it.isNotBlank() }
            ?: "Couldn't reach Gofile. Check your connection and try again."
        else -> e.message?.takeIf { it.isNotBlank() } ?: "Couldn't resolve that Gofile link."
    }

    fun pauseDownload(id: String) = graph.downloads.pause(id)
    fun resumeDownload(id: String) = graph.downloads.resume(id)
    fun retryDownload(id: String) = graph.downloads.retry(id)
    fun removeDownload(id: String) = graph.downloads.remove(id)
    fun clearCompletedDownloads() {
        graph.downloads.clearCompleted()
        graph.events.tryEmit("Completed list cleared. Files stay in Downloads/FlowDM.")
    }

    // ---------------------------------------------------------------- uploads

    fun enqueueUploads(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val app = getApplication<Application>()
            val files = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri -> readUploadFile(app, uri) }
            }
            if (files.isEmpty()) {
                graph.events.tryEmit("Couldn't read the selected files.")
                return@launch
            }
            val name = if (files.size == 1) files.first().name else "${files.first().name} +${files.size - 1} more"
            val jobId = graph.uploads.enqueueJob(files, name)
            if (jobId != null) {
                graph.events.tryEmit(
                    "Uploading ${files.size} file${if (files.size == 1) "" else "s"} anonymously in the background"
                )
            }
        }
    }

    private fun readUploadFile(app: Application, uri: Uri): UploadFile? {
        try {
            app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Throwable) {
        }
        var name = uri.lastPathSegment?.substringAfterLast('/').orEmpty()
        var size = -1L
        try {
            app.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIndex >= 0 && !cursor.isNull(nameIndex)) {
                        name = cursor.getString(nameIndex) ?: name
                    }
                    val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                        size = cursor.getLong(sizeIndex)
                    }
                }
            }
        } catch (_: Throwable) {
        }
        val mime = try {
            app.contentResolver.getType(uri)
        } catch (_: Throwable) {
            null
        }
        return UploadFile(
            uri = uri.toString(),
            name = name.ifBlank { "file" },
            size = if (size > 0L) size else -1L,
            mimeType = mime
        )
    }

    fun pauseUpload(id: String) = graph.uploads.pauseJob(id)
    fun resumeUpload(id: String) = graph.uploads.resumeJob(id)
    fun retryUpload(id: String) = graph.uploads.retryJob(id)
    fun removeUpload(id: String) = graph.uploads.removeJob(id)

    // --------------------------------------------------------------- settings

    fun setConcurrency(value: Int) {
        val clamped = value.coerceIn(1, 4)
        _concurrency.value = clamped
        graph.downloads.setConcurrency(clamped)
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        graph.prefs.edit().putBoolean(Notifier.KEY_NOTIFICATIONS, enabled).apply()
        _notificationsEnabled.value = enabled
    }

    fun refreshGofileSession() {
        graph.client.resetSession()
        graph.events.tryEmit("Gofile session cleared. The next request gets a fresh guest account.")
    }
}
