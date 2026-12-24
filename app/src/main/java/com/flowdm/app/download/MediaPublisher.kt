package com.flowdm.app.download

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.flowdm.app.util.Formatters
import java.io.File
import java.io.IOException
import java.net.URLConnection

/** Saves finished downloads into the public Downloads collection under Download/FlowDM. */
class MediaPublisher(private val context: Context) {

    fun publish(source: File, displayName: String, relativeDir: String, mimeType: String?): Uri {
        val resolver = context.contentResolver
        val cleanDir = Formatters.sanitizeRelativeDir(relativeDir)
        val relativePath = buildString {
            append("Download/FlowDM/")
            if (cleanDir.isNotEmpty()) {
                append(cleanDir)
                append('/')
            }
        }
        val cleanMime = Formatters.cleanMimeType(mimeType)
            ?: URLConnection.guessContentTypeFromName(displayName)
            ?: "application/octet-stream"
        val baseName = Formatters.sanitizeSegment(displayName, "file")
        val finalName = uniqueName(relativePath, baseName)
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, finalName)
            put(MediaStore.Downloads.MIME_TYPE, cleanMime)
            put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values)
            ?: throw IOException("Couldn't create a file in Downloads.")
        try {
            val output = resolver.openOutputStream(uri, "w")
                ?: throw IOException("Couldn't open the Downloads destination.")
            output.use { out ->
                source.inputStream().use { input ->
                    input.copyTo(out, 64 * 1024)
                }
            }
            val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            return uri
        } catch (t: Throwable) {
            try {
                resolver.delete(uri, null, null)
            } catch (_: Throwable) {
            }
            throw if (t is IOException) t else IOException(t.message ?: "Couldn't save the file to Downloads.", t)
        }
    }

    private fun uniqueName(relativePath: String, name: String): String {
        if (!exists(relativePath, name)) return name
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0 && dot < name.length - 1) name.substring(0, dot) else name
        val ext = if (dot > 0 && dot < name.length - 1) name.substring(dot) else ""
        var index = 1
        while (index < 10_000) {
            val candidate = "$base ($index)$ext"
            if (!exists(relativePath, candidate)) return candidate
            index++
        }
        return "$base (${System.currentTimeMillis()})$ext"
    }

    private fun exists(relativePath: String, name: String): Boolean {
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val selection = "${MediaStore.Downloads.RELATIVE_PATH}=? AND ${MediaStore.Downloads.DISPLAY_NAME}=?"
        return try {
            context.contentResolver.query(
                collection,
                arrayOf(MediaStore.Downloads._ID),
                selection,
                arrayOf(relativePath, name),
                null
            )?.use { cursor -> cursor.moveToFirst() } ?: false
        } catch (_: Throwable) {
            false
        }
    }
}
