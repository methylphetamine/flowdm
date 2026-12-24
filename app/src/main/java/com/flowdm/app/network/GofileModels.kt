package com.flowdm.app.network

import java.io.IOException

open class GofileException(
    message: String,
    val code: String? = null,
    val retryable: Boolean = false,
    cause: Throwable? = null
) : IOException(message, cause)

class AuthExpiredException(message: String = "Gofile session expired. Please try again.") : Exception(message)

class RateLimitedException(message: String = "Gofile is rate limiting requests. Please wait a moment and try again.") : Exception(message)

class PasswordRequiredException(val wrong: Boolean, message: String) : Exception(message)

class NonRetryableDownloadException(message: String) : Exception(message)

data class GofileFile(
    val id: String,
    val code: String,
    val name: String,
    val relativeDir: String,
    val link: String,
    val size: Long,
    val mimeType: String?,
    val passwordHash: String?
)

data class ResolvedContent(
    val rootName: String,
    val files: List<GofileFile>
)

data class GofileFolder(
    val id: String,
    val code: String,
    val name: String
)

data class GofileUploadedFile(
    val id: String,
    val code: String,
    val link: String,
    val parentFolderCode: String?
)

data class GofileAuth(
    val token: String,
    val rootFolder: String
)
