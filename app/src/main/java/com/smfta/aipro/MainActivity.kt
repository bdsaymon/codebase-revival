package com.smfta.aipro

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.smfta.aipro.service.SmftaBackgroundAssistantService
import com.smfta.aipro.ui.SmftaWorkspaceScreen
import com.smfta.aipro.ui.theme.SmftaAiProTheme

class MainActivity : ComponentActivity() {

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        SmftaBackgroundAssistantService.syncServiceLifecycle(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        isActivityVisible = true
        enableEdgeToEdge()
        ensureRuntimePermissions(intent, requestOnLaunch = true)
        SmftaBackgroundAssistantService.syncServiceLifecycle(this)
        setContent {
            SmftaAiProTheme {
                SmftaWorkspaceScreen()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        ensureRuntimePermissions(intent, requestOnLaunch = false)
        SmftaBackgroundAssistantService.syncServiceLifecycle(this)
    }

    override fun onStart() {
        super.onStart()
        isActivityVisible = true
        SmftaBackgroundAssistantService.syncServiceLifecycle(this)
    }

    override fun onResume() {
        super.onResume()
        isActivityVisible = true
        SmftaBackgroundAssistantService.syncServiceLifecycle(this)
    }

    override fun onStop() {
        isActivityVisible = false
        super.onStop()
    }

    private fun ensureRuntimePermissions(incoming: Intent?, requestOnLaunch: Boolean) {
        val shouldCheck =
            requestOnLaunch || incoming?.getBooleanExtra(EXTRA_REQUEST_MIC_PERMISSION, false) == true
        if (!shouldCheck) return

        val permsToRequest = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            permsToRequest.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            permsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (permsToRequest.isNotEmpty()) {
            try {
                permissionLauncher.launch(permsToRequest.toTypedArray())
            } catch (_: Throwable) {
                // Ignore if activity is not in a state to launch permission dialog during unit tests
            }
        }
    }

    companion object {
        const val EXTRA_REQUEST_MIC_PERMISSION = "extra_request_mic_permission"

        @Volatile
        var isActivityVisible: Boolean = false
            internal set
    }
}
