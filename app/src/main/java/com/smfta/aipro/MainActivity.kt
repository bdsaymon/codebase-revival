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
import com.smfta.aipro.ui.SmftaMainApp
import com.smfta.aipro.ui.theme.SmftaAiProTheme

class MainActivity : ComponentActivity() {

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        SmftaBackgroundAssistantService.syncServiceLifecycle(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handlePermissionIntent(intent)
        SmftaBackgroundAssistantService.syncServiceLifecycle(this)
        setContent {
            SmftaAiProTheme {
                SmftaMainApp()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handlePermissionIntent(intent)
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

    private fun handlePermissionIntent(incoming: Intent?) {
        if (incoming?.getBooleanExtra(EXTRA_REQUEST_MIC_PERMISSION, false) == true) {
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
                permissionLauncher.launch(permsToRequest.toTypedArray())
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

