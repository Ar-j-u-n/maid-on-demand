package com.maidondemand.partner.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.maidondemand.partner.PartnerApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val graph = (application as PartnerApplication).graph
        // Registered here, before the activity starts, as Android's permission prompt and result launchers require.
        val positions = AndroidPositionSource(this)
        val camera = AndroidVisitCamera(this, debugBuild = BuildConfig.DEVELOPER_TOOLS)
        setContent { PartnerApp(graph, positions, camera) }
    }
}
