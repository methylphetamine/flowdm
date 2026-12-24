package com.flowdm.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.flowdm.app.ui.FlowDmRoot
import com.flowdm.app.ui.FlowDmTheme

class MainActivity : ComponentActivity() {

    private var pendingLink by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            pendingLink = extractIncomingLink(intent)
        }
        setContent {
            FlowDmTheme {
                FlowDmRoot(
                    incomingLink = pendingLink,
                    onIncomingLinkConsumed = { pendingLink = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractIncomingLink(intent)?.let { pendingLink = it }
    }

    override fun onResume() {
        super.onResume()
        (application as FlowDmApp).graph.resumePending()
    }

    /** Returns the tapped Gofile link when FlowDM was opened from another app. */
    private fun extractIncomingLink(intent: Intent?): String? {
        if (intent?.action != Intent.ACTION_VIEW) return null
        val data = intent.data ?: return null
        val scheme = data.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        val host = data.host?.lowercase() ?: return null
        if (host != "gofile.io" && host != "www.gofile.io") return null
        return data.toString()
    }
}
