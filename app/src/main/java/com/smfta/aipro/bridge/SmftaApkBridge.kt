package com.smfta.aipro.bridge

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.webkit.JavascriptInterface
import android.widget.Toast
import com.smfta.aipro.BuildConfig
import org.json.JSONObject
import java.util.Locale

class SmftaApkBridge(
    private val context: Context,
    private val onBridgeEvent: (String) -> Unit = {}
) : TextToSpeech.OnInitListener {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    @Volatile
    private var ttsReady = false

    init {
        mainHandler.post {
            try {
                tts = TextToSpeech(context.applicationContext, this)
            } catch (_: Throwable) {
                ttsReady = false
            }
        }
    }

    override fun onInit(status: Int) {
        ttsReady = (status == TextToSpeech.SUCCESS)
        if (ttsReady) {
            onBridgeEvent("Native Android TTS Ready (bn-BD / en-US)")
        }
    }

    @JavascriptInterface
    fun copyToClipboard(text: String?): Boolean {
        if (text == null) return false
        return try {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            if (clipboard != null) {
                val clip = ClipData.newPlainText("SMFTA AI Pro", text)
                clipboard.setPrimaryClip(clip)
                onBridgeEvent("Copied ${text.length} chars to clipboard")
                true
            } else {
                false
            }
        } catch (_: Throwable) {
            false
        }
    }

    @JavascriptInterface
    fun speakText(text: String?, lang: String?): Boolean {
        val clean = text?.trim().orEmpty()
        if (clean.isEmpty()) return false
        val engine = tts ?: return false
        if (!ttsReady) return false

        return try {
            val localeTag = if (lang.isNullOrBlank()) "bn-BD" else lang.trim()
            val locale = Locale.forLanguageTag(localeTag)
            engine.language = locale
            engine.setSpeechRate(1.0f)
            engine.speak(
                clean.take(3900),
                TextToSpeech.QUEUE_FLUSH,
                null,
                "smfta_utterance_${System.currentTimeMillis()}"
            )
            onBridgeEvent("Speaking (${locale.toLanguageTag()}): ${clean.take(36)}...")
            true
        } catch (_: Throwable) {
            false
        }
    }

    @JavascriptInterface
    fun stopSpeech() {
        try {
            tts?.stop()
            onBridgeEvent("Speech stopped")
        } catch (_: Throwable) {
            // Ignore
        }
    }

    @JavascriptInterface
    fun showToast(message: String?) {
        val msg = message?.trim().orEmpty()
        if (msg.isEmpty()) return
        mainHandler.post {
            Toast.makeText(context.applicationContext, msg, Toast.LENGTH_SHORT).show()
        }
    }

    @JavascriptInterface
    fun vibrate(ms: Int) {
        val duration = ms.coerceIn(5, 500).toLong()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator?.vibrate(
                    VibrationEffect.createOneShot(duration, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                @Suppress("DEPRECATION")
                val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator?.vibrate(
                        VibrationEffect.createOneShot(duration, VibrationEffect.DEFAULT_AMPLITUDE)
                    )
                } else {
                    @Suppress("DEPRECATION")
                    vibrator?.vibrate(duration)
                }
            }
        } catch (_: Throwable) {
            // Ignore
        }
    }

    @JavascriptInterface
    fun getAppInfo(): String {
        return JSONObject().apply {
            put("appName", "SMFTA AI Pro")
            put("version", BuildConfig.VERSION_NAME)
            put("engine", "Android Native WebView")
            put("ttsReady", ttsReady)
        }.toString()
    }

    fun shutdown() {
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Throwable) {
            // Ignore
        }
    }
}
