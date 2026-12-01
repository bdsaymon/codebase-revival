package com.smfta.aipro.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.smfta.aipro.data.SmftaLocalStore

class SmftaUnlockReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        val ctx = context?.applicationContext ?: return
        val action = intent?.action ?: return
        val store = SmftaLocalStore(ctx)
        val settings = store.loadSettings()
        if (!settings.backgroundAssistantEnabled) return

        when (action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                // On Android 14-16, syncServiceLifecycle checks whether RECORD_AUDIO is granted
                // and whether SmftaAccessibilityService is active or the process is foreground-eligible
                // before attempting to start the microphone ForegroundService.
                SmftaBackgroundAssistantService.syncServiceLifecycle(
                    ctx,
                    SmftaBackgroundAssistantService.ACTION_BOOT_READY
                )
            }
            Intent.ACTION_USER_PRESENT -> {
                // Note: On Android 8.0+, implicit USER_PRESENT broadcasts are delivered to the
                // dynamically registered receivers inside SmftaAccessibilityService and
                // SmftaBackgroundAssistantService. If delivered explicitly, syncServiceLifecycle
                // still enforces Android 14-16 microphone FGS start eligibility.
                SmftaBackgroundAssistantService.syncServiceLifecycle(
                    ctx,
                    SmftaBackgroundAssistantService.ACTION_UNLOCK_READY
                )
            }
        }
    }
}

