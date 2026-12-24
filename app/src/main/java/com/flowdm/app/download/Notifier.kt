package com.flowdm.app.download

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.flowdm.app.MainActivity
import com.flowdm.app.R
import com.flowdm.app.data.DownloadItem
import com.flowdm.app.data.UploadJob
import com.flowdm.app.util.Formatters
import kotlin.math.roundToInt

class Notifier(private val context: Context, private val prefs: SharedPreferences) {

    private val manager = NotificationManagerCompat.from(context)

    init {
        createChannels()
    }

    private fun createChannels() {
        val system = context.getSystemService(NotificationManager::class.java) ?: return
        val ongoing = NotificationChannel(
            CHANNEL_ONGOING,
            "Active transfers",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Shown while FlowDM is downloading or uploading in the background."
            setShowBadge(false)
        }
        val results = NotificationChannel(
            CHANNEL_RESULTS,
            "Transfer results",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Alerts when a download or upload finishes or needs attention."
        }
        system.createNotificationChannel(ongoing)
        system.createNotificationChannel(results)
    }

    fun buildOngoing(downloads: List<DownloadItem>, uploads: List<UploadJob>): Notification {
        val activeDownloads = downloads.filter { it.isActive }
        val activeUploads = uploads.filter { it.isActive }
        val title = when {
            activeDownloads.isNotEmpty() && activeUploads.isNotEmpty() -> "Downloading & uploading"
            activeDownloads.isNotEmpty() -> "Downloading ${activeDownloads.size} file${if (activeDownloads.size == 1) "" else "s"}"
            activeUploads.isNotEmpty() -> "Uploading ${activeUploads.size} file${if (activeUploads.size == 1) "" else "s"}"
            else -> "Finishing up…"
        }

        val knownWeights = ArrayList<Pair<Long, Float>>()
        activeDownloads.forEach { d -> if (d.size > 0L) knownWeights.add(d.size to d.progress) }
        activeUploads.forEach { u -> if (u.totalBytes > 0L) knownWeights.add(u.totalBytes to u.progress) }
        val allKnown = activeDownloads.all { it.size > 0L } && activeUploads.all { it.totalBytes > 0L }
        val knownTotal = knownWeights.sumOf { it.first.toDouble() }
        val percent = if (allKnown && knownTotal > 0.0) {
            (knownWeights.sumOf { it.first.toDouble() * it.second.toDouble() } / knownTotal * 100.0)
                .roundToInt().coerceIn(0, 100)
        } else {
            -1
        }

        val parts = ArrayList<String>()
        if (activeDownloads.isNotEmpty()) {
            val bytes = activeDownloads.filter { it.size > 0L }.sumOf { it.bytes }
            val knownBytes = activeDownloads.filter { it.size > 0L }.sumOf { it.size }
            parts.add(
                if (knownBytes > 0L) "${activeDownloads.size} download${if (activeDownloads.size == 1) "" else "s"} • ${Formatters.formatBytes(bytes)} of ${Formatters.formatBytes(knownBytes)}"
                else "${activeDownloads.size} download${if (activeDownloads.size == 1) "" else "s"}"
            )
        }
        if (activeUploads.isNotEmpty()) {
            parts.add("${activeUploads.size} upload${if (activeUploads.size == 1) "" else "s"}")
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_ONGOING)
            .setSmallIcon(R.drawable.ic_stat_flow)
            .setColor(ContextCompat.getColor(context, R.color.ic_launcher_background))
            .setContentTitle(title)
            .setContentText(parts.joinToString("  •  "))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openAppIntent())
        if (percent >= 0) {
            builder.setProgress(100, percent, false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    fun notifyOngoing(downloads: List<DownloadItem>, uploads: List<UploadJob>) {
        try {
            manager.notify(ONGOING_ID, buildOngoing(downloads, uploads))
        } catch (_: Throwable) {
        }
    }

    fun cancelOngoing() {
        try {
            manager.cancel(ONGOING_ID)
        } catch (_: Throwable) {
        }
    }

    fun notifyDownloadComplete(item: DownloadItem) {
        postResult(
            key = "d-${item.id}",
            title = "Download complete",
            text = "${item.name} was saved to Downloads/FlowDM",
            bigText = "${item.name}\nSaved to Downloads/FlowDM${if (item.relativeDir.isNotBlank()) "/${item.relativeDir}" else ""}"
        )
    }

    fun notifyDownloadFailed(item: DownloadItem) {
        postResult(
            key = "df-${item.id}",
            title = "Download failed",
            text = "${item.name}: ${item.error ?: "Open FlowDM to retry"}",
            bigText = "${item.name}\n${item.error ?: "Open FlowDM and tap Retry."}"
        )
    }

    fun notifyUploadComplete(job: UploadJob) {
        val link = job.shareLink
        val body = when {
            link.isNullOrBlank() -> "${job.name} finished uploading."
            job.files.size == 1 -> "${job.name} is ready to share:\n$link"
            else -> "${job.files.size} files are ready to share:\n$link"
        }
        postResult(
            key = "u-${job.id}",
            title = "Upload complete",
            text = if (link.isNullOrBlank()) "${job.name} finished uploading" else "Tap to open FlowDM • link ready: $link",
            bigText = body
        )
    }

    fun notifyUploadFailed(job: UploadJob) {
        postResult(
            key = "uf-${job.id}",
            title = "Upload failed",
            text = "${job.name}: ${job.error ?: "Open FlowDM to retry"}",
            bigText = "${job.name}\n${job.error ?: "Open FlowDM and tap Retry."}"
        )
    }

    private fun postResult(key: String, title: String, text: String, bigText: String) {
        if (!canPostResults()) return
        val notification = NotificationCompat.Builder(context, CHANNEL_RESULTS)
            .setSmallIcon(R.drawable.ic_stat_flow)
            .setColor(ContextCompat.getColor(context, R.color.ic_launcher_background))
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openAppIntent())
            .build()
        val id = RESULT_BASE + (key.hashCode() and 0x0fffffff)
        try {
            manager.notify(id, notification)
        } catch (_: Throwable) {
        }
    }

    private fun canPostResults(): Boolean {
        if (!prefs.getBoolean(KEY_NOTIFICATIONS, true)) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) return false
        }
        return true
    }

    private fun openAppIntent(): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        return PendingIntent.getActivity(
            context,
            1,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        const val ONGOING_ID = 1001
        private const val RESULT_BASE = 2000
        const val CHANNEL_ONGOING = "flowdm_transfers"
        const val CHANNEL_RESULTS = "flowdm_results"
        const val KEY_NOTIFICATIONS = "notify_enabled"
    }
}
