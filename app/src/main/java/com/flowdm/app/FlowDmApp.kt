package com.flowdm.app

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.core.content.ContextCompat
import com.flowdm.app.download.DownloadEngine
import com.flowdm.app.download.MediaPublisher
import com.flowdm.app.download.Notifier
import com.flowdm.app.download.UploadEngine
import com.flowdm.app.network.GofileClient
import com.flowdm.app.service.TransferService
import kotlinx.coroutines.flow.MutableSharedFlow

class FlowDmApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
    }
}

/** Manual dependency container shared by the UI, view model and foreground service. */
class AppGraph(context: Context) {
    val appContext: Context = context.applicationContext
    val prefs: SharedPreferences =
        appContext.getSharedPreferences("flowdm_prefs", Context.MODE_PRIVATE)
    val events = MutableSharedFlow<String>(extraBufferCapacity = 32)
    val notifier = Notifier(appContext, prefs)
    val client = GofileClient(prefs)
    val downloads: DownloadEngine
    val uploads: UploadEngine

    init {
        downloads = DownloadEngine(appContext, client, MediaPublisher(appContext), notifier, prefs, events)
        uploads = UploadEngine(appContext, client, notifier, prefs, events)
        downloads.onWorkChanged = { ensureService() }
        uploads.onWorkChanged = { ensureService() }
    }

    fun hasActiveWork(): Boolean = downloads.hasActive() || uploads.hasActive()

    /** Called when the UI comes to the foreground so interrupted work resumes. */
    fun resumePending() {
        downloads.kick()
        uploads.kick()
        if (hasActiveWork()) ensureService()
    }

    fun ensureService() {
        if (!hasActiveWork()) return
        if (TransferService.instance == null) {
            try {
                ContextCompat.startForegroundService(
                    appContext,
                    Intent(appContext, TransferService::class.java)
                )
            } catch (t: Throwable) {
                events.tryEmit("Couldn't start background transfers: ${t.message ?: "try again"}")
            }
        } else {
            TransferService.refreshIfRunning()
        }
    }
}
