package com.smfta.aipro.bridge

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.webkit.JavascriptInterface
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.smfta.aipro.BuildConfig
import com.smfta.aipro.MainActivity
import com.smfta.aipro.data.SmftaLocalStore
import com.smfta.aipro.model.ProviderProfile
import com.smfta.aipro.model.ProviderType
import com.smfta.aipro.service.SmftaAccessibilityService
import com.smfta.aipro.service.SmftaBackgroundAssistantService
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

class SmftaApkBridge(
    private val context: Context,
    private val onBridgeEvent: (String) -> Unit = {}
) : TextToSpeech.OnInitListener {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val store = SmftaLocalStore(context.applicationContext)
    private var tts: TextToSpeech? = null
    @Volatile
    private var ttsReady = false

    @Volatile
    private var pendingSpeech: Pair<String, String>? = null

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
            tts?.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    SmftaBackgroundAssistantService.webTtsCallback?.invoke(
                        JSONObject().put("type", "start").put("utteranceId", utteranceId.orEmpty()).toString()
                    )
                }

                override fun onDone(utteranceId: String?) {
                    SmftaBackgroundAssistantService.webTtsCallback?.invoke(
                        JSONObject().put("type", "end").put("utteranceId", utteranceId.orEmpty()).toString()
                    )
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    SmftaBackgroundAssistantService.webTtsCallback?.invoke(
                        JSONObject().put("type", "error").put("utteranceId", utteranceId.orEmpty()).toString()
                    )
                }
            })
            onBridgeEvent("Native Android TTS Ready (bn-BD / en-US)")
            val queued = pendingSpeech
            pendingSpeech = null
            if (queued != null) {
                mainHandler.post {
                    speakText(queued.first, queued.second)
                }
            }
        }
    }

    @JavascriptInterface
    fun startWebSpeechRecognition(lang: String?, continuous: Boolean, interimResults: Boolean): Boolean {
        val localeTag = if (lang.isNullOrBlank()) "bn-BD" else lang.trim()
        return SmftaBackgroundAssistantService.startWebSpeechFromBridge(
            context = context,
            lang = localeTag,
            continuous = continuous,
            interimResults = interimResults
        )
    }

    @JavascriptInterface
    fun stopWebSpeechRecognition() {
        SmftaBackgroundAssistantService.stopWebSpeechFromBridge(abort = false)
    }

    @JavascriptInterface
    fun abortWebSpeechRecognition() {
        SmftaBackgroundAssistantService.stopWebSpeechFromBridge(abort = true)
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
        val localeTag = if (lang.isNullOrBlank()) "bn-BD" else lang.trim()

        // Coordinate with Background Assistant Service when active so microphone listening pauses during speech
        if (SmftaBackgroundAssistantService.speakFromBridge(clean, localeTag)) {
            onBridgeEvent("Speaking via Background Agent ($localeTag): ${clean.take(36)}...")
            return true
        }

        val engine = tts
        if (!ttsReady || engine == null) {
            pendingSpeech = clean to localeTag
            return true
        }

        return try {
            SmftaBackgroundAssistantService.applyBestTtsLanguage(engine, localeTag)
            engine.setSpeechRate(1.0f)
            engine.speak(
                clean.take(3900),
                TextToSpeech.QUEUE_FLUSH,
                null,
                "smfta_utterance_${System.currentTimeMillis()}"
            )
            onBridgeEvent("Speaking ($localeTag): ${clean.take(36)}...")
            true
        } catch (_: Throwable) {
            false
        }
    }

    @JavascriptInterface
    fun stopSpeech() {
        try {
            pendingSpeech = null
            SmftaBackgroundAssistantService.stopSpeechFromBridge()
            tts?.stop()
            SmftaBackgroundAssistantService.webTtsCallback?.invoke(
                JSONObject().put("type", "end").put("utteranceId", "").toString()
            )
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
            put("backgroundServiceRunning", SmftaBackgroundAssistantService.isServiceRunning)
            put("accessibilityEnabled", SmftaAccessibilityService.isAccessibilityServiceEnabled(context))
        }.toString()
    }

    @JavascriptInterface
    fun getBackgroundAgentStatus(): String {
        val settings = store.loadSettings()
        val micGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        val accessibilityEnabled = SmftaAccessibilityService.isAccessibilityServiceEnabled(context)
        val batteryIgnored = isBatteryOptimizationIgnored()
        val activeWakeWords = JSONArray().apply {
            if (settings.wakeWordEnabled) {
                if (settings.smftWakeWordEnabled) put("SMFT")
                if (settings.myAgentWakeWordEnabled) put("My Agent")
            }
        }

        return JSONObject().apply {
            put("ok", true)
            put("isNativeAndroid", true)
            put("backgroundAssistantEnabled", settings.backgroundAssistantEnabled)
            put("wakeWordEnabled", settings.wakeWordEnabled)
            put("smftWakeWordEnabled", settings.smftWakeWordEnabled)
            put("myAgentWakeWordEnabled", settings.myAgentWakeWordEnabled)
            put("voiceResponseEnabled", settings.voiceResponseEnabled)
            put("serviceRunning", SmftaBackgroundAssistantService.isServiceRunning)
            put("serviceState", SmftaBackgroundAssistantService.serviceState)
            put("micPermissionGranted", micGranted)
            put("accessibilityEnabled", accessibilityEnabled)
            put("batteryOptimizationIgnored", batteryIgnored)
            put("activeWakeWords", activeWakeWords)
            put("lastWakeWordDetected", SmftaBackgroundAssistantService.lastWakeWordDetected ?: JSONObject.NULL)
            put("lastActionSummary", SmftaBackgroundAssistantService.lastActionSummary ?: JSONObject.NULL)
            put("lastLifecycleBlockReason", SmftaBackgroundAssistantService.lastLifecycleBlockReason ?: JSONObject.NULL)
        }.toString()
    }

    @JavascriptInterface
    fun configureBackgroundAgent(configJson: String?): String {
        if (!configJson.isNullOrBlank()) {
            try {
                val obj = JSONObject(configJson)
                val current = store.loadSettings()
                val updated = current.copy(
                    backgroundAssistantEnabled = obj.optBoolean(
                        "backgroundAssistantEnabled",
                        current.backgroundAssistantEnabled
                    ),
                    wakeWordEnabled = obj.optBoolean(
                        "wakeWordEnabled",
                        current.wakeWordEnabled
                    ),
                    smftWakeWordEnabled = obj.optBoolean(
                        "smftWakeWordEnabled",
                        current.smftWakeWordEnabled
                    ),
                    myAgentWakeWordEnabled = obj.optBoolean(
                        "myAgentWakeWordEnabled",
                        current.myAgentWakeWordEnabled
                    ),
                    voiceResponseEnabled = obj.optBoolean(
                        "voiceResponseEnabled",
                        current.voiceResponseEnabled
                    ),
                    replyLang = obj.optString("replyLang", current.replyLang)
                )
                store.saveSettings(updated)
                SmftaBackgroundAssistantService.syncServiceLifecycle(context)
                onBridgeEvent(
                    "Background Agent synced (ON=${updated.backgroundAssistantEnabled}, SMFT=${updated.smftWakeWordEnabled}, MyAgent=${updated.myAgentWakeWordEnabled})"
                )
            } catch (_: Throwable) {
                // Ignore invalid JSON
            }
        }
        return getBackgroundAgentStatus()
    }

    @JavascriptInterface
    fun syncAiEngineConfig(configJson: String?): Boolean {
        if (configJson.isNullOrBlank()) return false
        return try {
            val obj = JSONObject(configJson)
            val rawProviderId = obj.optString("provider", "")
                .ifBlank { obj.optString("providerId", "") }
                .trim()
            val providerId = rawProviderId.ifBlank { "gemini_custom" }
            val apiKey = obj.optString("externalKeys", "")
                .ifBlank { obj.optString("apiKey", "") }
                .trim()
            val model = obj.optString("externalModel", "")
                .ifBlank { obj.optString("model", "") }
                .ifBlank { obj.optString("activeModel", "") }
                .trim()
            val explicitBaseUrl = obj.optString("externalBaseUrl", "")
                .ifBlank { obj.optString("baseUrl", "") }
                .trim()
            val customHeadersJson = obj.optString("customHeaders", "")
                .ifBlank { obj.optString("customHeadersJson", "") }
                .trim()
            val customInst = obj.optString("customInst", "").trim()
            val globalInst = obj.optString("globalInstructions", "").trim()
            val combinedInstructions = listOf(globalInst, customInst)
                .filter { it.isNotEmpty() }
                .distinct()
                .joinToString("\n\n")

            val pType = resolveProviderType(providerId, rawProviderId.isNotEmpty(), apiKey)
            val resolvedBaseUrl = explicitBaseUrl.ifBlank {
                resolveDefaultBaseUrlForWebProvider(providerId, pType)
            }
            val resolvedModel = model.ifBlank {
                resolveDefaultModelForWebProvider(providerId, pType)
            }

            val profiles = store.loadProfiles().toMutableList()
            val syncedProfile = ProviderProfile(
                id = "web_synced_active",
                name = "Synced Web AI Engine ($providerId)",
                type = pType,
                apiKey = apiKey,
                model = resolvedModel,
                baseUrl = resolvedBaseUrl,
                customHeadersJson = customHeadersJson
            )
            val existingIdx = profiles.indexOfFirst { it.id == "web_synced_active" }
            if (existingIdx >= 0) {
                profiles[existingIdx] = syncedProfile
            } else {
                profiles.add(0, syncedProfile)
            }
            store.saveProfiles(profiles)

            val currentSettings = store.loadSettings()
            val modeStr = obj.optString("mode", "")
                .ifBlank { obj.optString("tierMode", currentSettings.tierMode.id) }
            val replyLang = obj.optString("replyLang", currentSettings.replyLang)
                .ifBlank { currentSettings.replyLang }
            val showThinking = if (obj.has("thinkingEnabled")) {
                obj.optBoolean("thinkingEnabled", currentSettings.showThinking)
            } else if (obj.has("showThinking")) {
                obj.optBoolean("showThinking", currentSettings.showThinking)
            } else {
                currentSettings.showThinking
            }
            val memoryEnabled = if (obj.has("autoMemory")) {
                obj.optBoolean("autoMemory", currentSettings.memoryEnabled)
            } else if (obj.has("memoryEnabled")) {
                obj.optBoolean("memoryEnabled", currentSettings.memoryEnabled)
            } else {
                currentSettings.memoryEnabled
            }
            val voiceResp = if (obj.has("voiceResponseEnabled")) {
                obj.optBoolean("voiceResponseEnabled", currentSettings.voiceResponseEnabled)
            } else {
                currentSettings.voiceResponseEnabled
            }

            val updatedSettings = currentSettings.copy(
                activeProfileId = "web_synced_active",
                tierMode = com.smfta.aipro.model.SmftaTierMode.fromId(modeStr),
                customSystemPrompt = if (obj.has("customInst") || obj.has("globalInstructions")) {
                    combinedInstructions
                } else {
                    currentSettings.customSystemPrompt
                },
                replyLang = replyLang,
                showThinking = showThinking,
                memoryEnabled = memoryEnabled,
                voiceResponseEnabled = voiceResp,
                autoSpeakReplies = voiceResp
            )
            store.saveSettings(updatedSettings)
            onBridgeEvent("AI Engine synced: provider=$providerId, model=$resolvedModel")
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun resolveProviderType(
        providerId: String,
        hasExplicitProvider: Boolean,
        apiKey: String
    ): ProviderType {
        val lower = providerId.lowercase()
        if (hasExplicitProvider) {
            when (lower) {
                "groq" -> return ProviderType.GROQ
                "gemini_custom", "gemini", "gemini_direct" -> return ProviderType.GEMINI
                "smfta_cloud", "xrahat", "smfta_builtin" -> return ProviderType.SMFTA_BUILTIN
                "gemini_openai",
                "openai",
                "openrouter",
                "deepseek",
                "cerebras",
                "mistral",
                "fireworks",
                "together",
                "perplexity",
                "xai",
                "sambanova",
                "github",
                "nvidia",
                "huggingface",
                "novita",
                "hyperbolic",
                "chutes",
                "scaleway",
                "nebius",
                "cohere",
                "cloudflare",
                "lmstudio",
                "ollama",
                "mercury",
                "inceptionlabs",
                "unorouter",
                "codecraft",
                "anthropic",
                "custom" -> return ProviderType.OPENAI_COMPATIBLE
            }
        }
        val firstKey = apiKey.split('\n', ',', ';').map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
        return when {
            firstKey.startsWith("gsk_") -> ProviderType.GROQ
            firstKey.startsWith("AIza") -> ProviderType.GEMINI
            firstKey.isEmpty() -> ProviderType.SMFTA_BUILTIN
            else -> ProviderType.OPENAI_COMPATIBLE
        }
    }

    private fun resolveDefaultBaseUrlForWebProvider(providerId: String, pType: ProviderType): String {
        return when (providerId.lowercase()) {
            "openrouter" -> "https://openrouter.ai/api/v1/chat/completions"
            "deepseek" -> "https://api.deepseek.com/v1/chat/completions"
            "openai" -> "https://api.openai.com/v1/chat/completions"
            "groq" -> ProviderType.GROQ.defaultBaseUrl
            "gemini_openai" -> "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"
            "cerebras" -> "https://api.cerebras.ai/v1/chat/completions"
            "mistral" -> "https://api.mistral.ai/v1/chat/completions"
            "fireworks" -> "https://api.fireworks.ai/inference/v1/chat/completions"
            "together" -> "https://api.together.xyz/v1/chat/completions"
            "perplexity" -> "https://api.perplexity.ai/chat/completions"
            "xai" -> "https://api.x.ai/v1/chat/completions"
            "sambanova" -> "https://api.sambanova.ai/v1/chat/completions"
            "github" -> "https://models.inference.ai.azure.com/chat/completions"
            "nvidia" -> "https://integrate.api.nvidia.com/v1/chat/completions"
            "novita" -> "https://api.novita.ai/v3/openai/chat/completions"
            "hyperbolic" -> "https://api.hyperbolic.xyz/v1/chat/completions"
            "chutes" -> "https://llm.chutes.ai/v1/chat/completions"
            "nebius" -> "https://api.studio.nebius.ai/v1/chat/completions"
            "lmstudio" -> "http://localhost:1234/v1/chat/completions"
            "ollama" -> "http://localhost:11434/v1/chat/completions"
            else -> pType.defaultBaseUrl
        }
    }

    private fun resolveDefaultModelForWebProvider(providerId: String, pType: ProviderType): String {
        return when (providerId.lowercase()) {
            "deepseek" -> "deepseek-chat"
            "openrouter" -> "openai/gpt-4o-mini"
            "gemini_openai" -> "gemini-2.5-flash"
            "cerebras" -> "llama-3.3-70b"
            "mistral" -> "mistral-small-latest"
            "xai" -> "grok-2-latest"
            else -> pType.defaultModel
        }
    }

    @JavascriptInterface
    fun executeAutomationCommand(commandJson: String?): String {
        if (commandJson.isNullOrBlank()) {
            return JSONObject().apply {
                put("ok", false)
                put("actionType", "unknown")
                put("message", "Empty automation command JSON")
            }.toString()
        }
        return try {
            val cmd = JSONObject(commandJson)
            val result = SmftaAccessibilityService.executeCommand(context, cmd)
            val summary = "${result.optString("actionType")}: ${result.optString("message")}"
            SmftaBackgroundAssistantService.lastActionSummary = summary
            onBridgeEvent(summary)
            result.toString()
        } catch (e: Throwable) {
            JSONObject().apply {
                put("ok", false)
                put("actionType", "error")
                put("message", "Automation error: ${e.message}")
            }.toString()
        }
    }

    @JavascriptInterface
    fun readCurrentScreenUi(): String {
        val cmd = JSONObject().put("type", "read_ui")
        return SmftaAccessibilityService.executeCommand(context, cmd).toString()
    }

    @JavascriptInterface
    fun requestMicrophonePermission(): Boolean {
        val alreadyGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (alreadyGranted) {
            SmftaBackgroundAssistantService.syncServiceLifecycle(context)
            return true
        }
        return try {
            val intent = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(MainActivity.EXTRA_REQUEST_MIC_PERMISSION, true)
            }
            context.startActivity(intent)
            true
        } catch (_: Throwable) {
            false
        }
    }

    @JavascriptInterface
    fun openAccessibilitySettings(): Boolean {
        return try {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            onBridgeEvent("Opened Android Accessibility Settings")
            true
        } catch (_: Throwable) {
            false
        }
    }

    @SuppressLint("BatteryLife")
    @JavascriptInterface
    fun requestIgnoreBatteryOptimizations(): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                val pkg = context.packageName
                val intent = if (pm != null && !pm.isIgnoringBatteryOptimizations(pkg)) {
                    Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:$pkg")
                    )
                } else {
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                }
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                onBridgeEvent("Opened Battery Optimization Settings")
                true
            } else {
                true
            }
        } catch (_: Throwable) {
            try {
                val fallback = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallback)
                true
            } catch (_: Throwable) {
                false
            }
        }
    }

    fun isBatteryOptimizationIgnored(): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
            } else {
                true
            }
        } catch (_: Throwable) {
            false
        }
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

