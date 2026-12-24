package com.flowdm.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.flowdm.app.ui.FlowDmRoot
import com.flowdm.app.ui.FlowDmTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            FlowDmTheme {
                FlowDmRoot()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        (application as FlowDmApp).graph.resumePending()
    }
}
