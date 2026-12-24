package com.flowdm.app.service

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.ServiceCompat
import com.flowdm.app.FlowDmApp
import com.flowdm.app.download.Notifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * Single foreground service for downloads and uploads. It keeps the process alive with a partial
 * wake lock while work is queued/running and stops itself as soon as everything is idle.
 */
class TransferService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var graph: com.flowdm.app.AppGraph
    private var wakeLock: PowerManager.WakeLock? = null
    private var foregroundStarted = false
    private var startedCommand = false
    private var lastNotifyAt = 0L
    private var lastSignature = ""

    override fun onCreate() {
        super.onCreate()
        instance = this
        graph = (application as FlowDmApp).graph
        serviceScope.launch {
            graph.downloads.items.collect { refresh() }
        }
        serviceScope.launch {
            graph.uploads.jobs.collect { refresh() }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startedCommand = true
        if (!foregroundStarted) {
            ServiceCompat.startForeground(
                this,
                Notifier.ONGOING_ID,
                graph.notifier.buildOngoing(graph.downloads.items.value, graph.uploads.jobs.value),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
            foregroundStarted = true
            lastNotifyAt = SystemClock.elapsedRealtime()
            lastSignature = signature(graph.downloads.items.value, graph.uploads.jobs.value)
            acquireWakeLock()
        }
        refresh()
        return START_STICKY
    }

    fun refresh() {
        if (!startedCommand || !::graph.isInitialized) return
        val downloads = graph.downloads.items.value
        val uploads = graph.uploads.jobs.value
        val active = downloads.any { it.isActive } || uploads.any { it.isActive }
        if (!active) {
            stopTransfers()
            return
        }

        graph.downloads.kick()
        graph.uploads.kick()

        if (!foregroundStarted) {
            ServiceCompat.startForeground(
                this,
                Notifier.ONGOING_ID,
                graph.notifier.buildOngoing(downloads, uploads),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
            foregroundStarted = true
            lastNotifyAt = SystemClock.elapsedRealtime()
            lastSignature = signature(downloads, uploads)
        } else {
            val now = SystemClock.elapsedRealtime()
            val sig = signature(downloads, uploads)
            if (sig != lastSignature || now - lastNotifyAt >= 1000L) {
                graph.notifier.notifyOngoing(downloads, uploads)
                lastNotifyAt = now
                lastSignature = sig
            }
        }
        if (wakeLock?.isHeld != true) acquireWakeLock()
    }

    private fun signature(downloads: List<com.flowdm.app.data.DownloadItem>, uploads: List<com.flowdm.app.data.UploadJob>): String {
        val d = downloads.filter { it.isActive }.joinToString(",") { "${it.id}:${it.state}" }
        val u = uploads.filter { it.isActive }.joinToString(",") { job ->
            val done = job.files.count { it.state == com.flowdm.app.data.TaskState.COMPLETED }
            val failed = job.files.count { it.state == com.flowdm.app.data.TaskState.FAILED }
            "${job.id}:${job.state}:$done:$failed"
        }
        return "$d|$u"
    }

    private fun stopTransfers() {
        if (foregroundStarted) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            foregroundStarted = false
        }
        releaseWakeLock()
        stopSelf()
    }

    private fun acquireWakeLock() {
        try {
            val pm = getSystemService(PowerManager::class.java) ?: return
            val lock = wakeLock ?: pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FlowDM:transfers").apply {
                setReferenceCounted(false)
            }
            wakeLock = lock
            if (!lock.isHeld) lock.acquire(60 * 60 * 1000L)
        } catch (_: Throwable) {
        }
    }

    private fun releaseWakeLock() {
        try {
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Throwable) {
        }
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        @Volatile
        var instance: TransferService? = null
            private set

        fun refreshIfRunning() {
            instance?.refresh()
        }
    }
}
