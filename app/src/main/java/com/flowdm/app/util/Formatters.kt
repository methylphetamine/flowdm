package com.flowdm.app.util

import java.security.MessageDigest
import java.util.Locale
import kotlin.math.abs

object Formatters {

    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "Unknown size"
        if (bytes < 1024L) return "$bytes B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var value = bytes.toDouble() / 1024.0
        var index = 0
        while (value >= 1024.0 && index < units.lastIndex) {
            value /= 1024.0
            index++
        }
        return if (value >= 100.0) {
            String.format(Locale.US, "%.0f %s", value, units[index])
        } else {
            String.format(Locale.US, "%.1f %s", value, units[index])
        }
    }

    fun formatDuration(seconds: Long): String {
        if (seconds <= 0L || seconds > 86_400L * 30) return ""
        val s = abs(seconds)
        return when {
            s < 60L -> "${s}s left"
            s < 3600L -> "${s / 60}m ${s % 60}s left"
            else -> "${s / 3600}h ${(s % 3600) / 60}m left"
        }
    }

    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) sb.append(String.format(Locale.US, "%02x", b.toInt() and 0xff))
        return sb.toString()
    }

    /** Makes a single path component safe for MediaStore while keeping it recognizable. */
    fun sanitizeSegment(raw: String, fallback: String = "file"): String {
        var s = raw.trim()
        s = s.replace(Regex("[\\u0000-\\u001f\\u007f]"), "")
        s = s.replace(Regex("[/\\\\:*?\"<>|]"), "_")
        s = s.trim().trimEnd('.', ' ')
        if (s.isEmpty() || s == "." || s == "..") s = fallback
        if (s.length > 140) {
            val dot = s.lastIndexOf('.')
            s = if (dot > 0 && s.length - dot <= 12) {
                s.take(140 - (s.length - dot)) + s.substring(dot)
            } else {
                s.take(140)
            }
        }
        return s.ifBlank { fallback }
    }

    fun sanitizeRelativeDir(raw: String): String =
        raw.split('/').asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "." && it != ".." }
            .map { sanitizeSegment(it, "Folder") }
            .joinToString("/")

    fun cleanMimeType(raw: String?): String? {
        val value = raw?.substringBefore(';')?.trim()?.lowercase(Locale.US) ?: return null
        return value.takeIf { it.contains('/') && it.length <= 100 }
    }

    fun formatDate(timestamp: Long): String {
        val fmt = java.text.SimpleDateFormat("MMM d, HH:mm", Locale.US)
        return fmt.format(java.util.Date(timestamp))
    }
}
