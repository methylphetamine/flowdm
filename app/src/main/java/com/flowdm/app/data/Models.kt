package com.flowdm.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class TaskState {
    QUEUED, RUNNING, PAUSED, COMPLETED, FAILED, CANCELLED
}

data class DownloadItem(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val url: String = "",
    val relativeDir: String = "",
    val size: Long = -1L,
    val bytes: Long = 0L,
    val state: TaskState = TaskState.QUEUED,
    val error: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null,
    val completedUri: String? = null,
    val mimeType: String? = null,
    val sourceCode: String? = null,
    val sourceId: String? = null,
    val passwordHash: String? = null
) {
    val progress: Float
        get() = if (size > 0L) (bytes.toFloat() / size.toFloat()).coerceIn(0f, 1f) else 0f

    val isActive: Boolean
        get() = state == TaskState.QUEUED || state == TaskState.RUNNING

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("url", url)
        put("relativeDir", relativeDir)
        put("size", size)
        put("bytes", bytes)
        put("state", state.name)
        put("error", error ?: JSONObject.NULL)
        put("createdAt", createdAt)
        put("completedAt", completedAt ?: JSONObject.NULL)
        put("completedUri", completedUri ?: JSONObject.NULL)
        put("mimeType", mimeType ?: JSONObject.NULL)
        put("sourceCode", sourceCode ?: JSONObject.NULL)
        put("sourceId", sourceId ?: JSONObject.NULL)
        put("passwordHash", passwordHash ?: JSONObject.NULL)
    }

    companion object {
        fun fromJson(o: JSONObject): DownloadItem = DownloadItem(
            id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
            name = o.optString("name", "file"),
            url = o.optString("url"),
            relativeDir = o.optString("relativeDir"),
            size = o.optLong("size", -1L),
            bytes = o.optLong("bytes", 0L),
            state = parseState(o.optString("state")),
            error = o.nullableString("error"),
            createdAt = o.optLong("createdAt", System.currentTimeMillis()),
            completedAt = o.nullableLong("completedAt"),
            completedUri = o.nullableString("completedUri"),
            mimeType = o.nullableString("mimeType"),
            sourceCode = o.nullableString("sourceCode"),
            sourceId = o.nullableString("sourceId"),
            passwordHash = o.nullableString("passwordHash")
        )
    }
}

data class UploadFile(
    val id: String = UUID.randomUUID().toString(),
    val uri: String,
    val name: String,
    val size: Long = -1L,
    val mimeType: String? = null,
    val bytes: Long = 0L,
    val state: TaskState = TaskState.QUEUED,
    val error: String? = null,
    val link: String? = null,
    val code: String? = null,
    val retries: Int = 0,
    val lastModified: Long = 0L
) {
    val progress: Float
        get() = when {
            state == TaskState.COMPLETED -> 1f
            size > 0L -> (bytes.toFloat() / size.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("uri", uri)
        put("name", name)
        put("size", size)
        put("mimeType", mimeType ?: JSONObject.NULL)
        put("bytes", bytes)
        put("state", state.name)
        put("error", error ?: JSONObject.NULL)
        put("link", link ?: JSONObject.NULL)
        put("code", code ?: JSONObject.NULL)
        put("retries", retries)
        put("lastModified", lastModified)
    }

    companion object {
        fun fromJson(o: JSONObject): UploadFile = UploadFile(
            id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
            uri = o.optString("uri"),
            name = o.optString("name", "file"),
            size = o.optLong("size", -1L),
            mimeType = o.nullableString("mimeType"),
            bytes = o.optLong("bytes", 0L),
            state = parseState(o.optString("state")),
            error = o.nullableString("error"),
            link = o.nullableString("link"),
            code = o.nullableString("code"),
            retries = o.optInt("retries", 0),
            lastModified = o.optLong("lastModified", 0L)
        )
    }
}

data class UploadJob(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val files: List<UploadFile>,
    val state: TaskState = TaskState.QUEUED,
    val folderId: String? = null,
    val folderCode: String? = null,
    val folderLink: String? = null,
    val error: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null
) {
    val completedCount: Int get() = files.count { it.state == TaskState.COMPLETED }
    val failedCount: Int get() = files.count { it.state == TaskState.FAILED }

    val totalBytes: Long get() = files.filter { it.size > 0L }.sumOf { it.size }
    val knownBytes: Long get() = files.filter { it.size > 0L }.sumOf { it.bytes.coerceAtMost(it.size) }

    val progress: Float
        get() {
            if (files.isEmpty()) return 0f
            return files.sumOf { f ->
                when {
                    f.state == TaskState.COMPLETED -> 1.0
                    f.size > 0L -> (f.bytes.toDouble() / f.size.toDouble()).coerceIn(0.0, 1.0)
                    else -> 0.0
                }
            }.toFloat().div(files.size).coerceIn(0f, 1f)
        }

    /** Primary share link: the file page for a single file, otherwise the shared folder page. */
    val shareLink: String?
        get() = when {
            files.size == 1 && !files.first().link.isNullOrBlank() -> files.first().link
            !folderLink.isNullOrBlank() -> folderLink
            else -> files.firstOrNull { !it.link.isNullOrBlank() }?.link
        }

    val isActive: Boolean
        get() = state == TaskState.QUEUED || state == TaskState.RUNNING ||
            files.any { it.state == TaskState.QUEUED || it.state == TaskState.RUNNING }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        val arr = JSONArray()
        files.forEach { arr.put(it.toJson()) }
        put("files", arr)
        put("state", state.name)
        put("folderId", folderId ?: JSONObject.NULL)
        put("folderCode", folderCode ?: JSONObject.NULL)
        put("folderLink", folderLink ?: JSONObject.NULL)
        put("error", error ?: JSONObject.NULL)
        put("createdAt", createdAt)
        put("completedAt", completedAt ?: JSONObject.NULL)
    }

    companion object {
        fun fromJson(o: JSONObject): UploadJob {
            val arr = o.optJSONArray("files") ?: JSONArray()
            val files = ArrayList<UploadFile>(arr.length())
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { files.add(UploadFile.fromJson(it)) }
            }
            return UploadJob(
                id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                name = o.optString("name", "Upload"),
                files = files,
                state = parseState(o.optString("state")),
                folderId = o.nullableString("folderId"),
                folderCode = o.nullableString("folderCode"),
                folderLink = o.nullableString("folderLink"),
                error = o.nullableString("error"),
                createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                completedAt = o.nullableLong("completedAt")
            )
        }
    }
}

private fun parseState(value: String?): TaskState =
    runCatching { TaskState.valueOf(value ?: "") }.getOrDefault(TaskState.QUEUED)

private fun JSONObject.nullableString(name: String): String? {
    if (!has(name) || isNull(name)) return null
    return optString(name).takeIf { it.isNotEmpty() }
}

private fun JSONObject.nullableLong(name: String): Long? {
    if (!has(name) || isNull(name)) return null
    return optLong(name)
}
