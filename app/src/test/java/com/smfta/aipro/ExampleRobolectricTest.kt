package com.smfta.aipro

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceRequest
import androidx.test.core.app.ApplicationProvider
import com.smfta.aipro.bridge.SmftaApkBridge
import com.smfta.aipro.bridge.SmftaWebAssetServer
import com.smfta.aipro.data.SmftaLocalStore
import com.smfta.aipro.model.SmftaTierMode
import com.smfta.aipro.network.SmftaAiClient
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExampleRobolectricTest {

    @Test
    fun `verify app_name and bridge info`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("SMFTA AI Pro", appName)

        val bridge = SmftaApkBridge(context)
        val infoJson = JSONObject(bridge.getAppInfo())
        assertEquals("SMFTA AI Pro", infoJson.getString("appName"))
        assertEquals("Android Native WebView", infoJson.getString("engine"))
        bridge.shutdown()
    }

    @Test
    fun `verify native ai parser and local store persistence`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = SmftaLocalStore(context)

        val settings = store.loadSettings().copy(tierMode = SmftaTierMode.POWER, replyLang = "bn")
        store.saveSettings(settings)
        val reloaded = store.loadSettings()
        assertEquals(SmftaTierMode.POWER, reloaded.tierMode)
        assertEquals("bn", reloaded.replyLang)

        val rawOutput = """
            <think>Analyzing user request for Jetpack Compose...</think>
            Here is your Kotlin code:
            ```kotlin
            fun greet() = "Hello SMFTA"
            ```
            ⟦MEMORY: User prefers Jetpack Compose⟧
        """.trimIndent()

        val parsed = SmftaAiClient.parseThinkingAndMemories(rawOutput)
        assertEquals("Analyzing user request for Jetpack Compose...", parsed.thinkingText)
        assertEquals(listOf("User prefers Jetpack Compose"), parsed.extractedMemories)

        val codeBlocks = SmftaAiClient.extractCodeBlocks(parsed.cleanText)
        assertEquals(1, codeBlocks.size)
        assertEquals("kotlin", codeBlocks.first().language)
        assertTrue(codeBlocks.first().code.contains("Hello SMFTA"))
    }

    @Test
    fun `verify web asset server serves index html and virtual health api`() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        val indexReq = object : WebResourceRequest {
            override fun getUrl(): Uri = Uri.parse("https://appassets.androidplatform.net/")
            override fun isForMainFrame(): Boolean = true
            override fun isRedirect(): Boolean = false
            override fun hasGesture(): Boolean = false
            override fun getMethod(): String = "GET"
            override fun getRequestHeaders(): MutableMap<String, String> = mutableMapOf()
        }
        val indexResp = SmftaWebAssetServer.intercept(context, indexReq)
        assertNotNull(indexResp)
        assertEquals("text/html", indexResp?.mimeType)
        val htmlText = indexResp?.data?.bufferedReader()?.use { it.readText() }.orEmpty()
        assertTrue(htmlText.contains("SMFTA AI Pro"))

        val healthReq = object : WebResourceRequest {
            override fun getUrl(): Uri = Uri.parse("https://appassets.androidplatform.net/api/health")
            override fun isForMainFrame(): Boolean = false
            override fun isRedirect(): Boolean = false
            override fun hasGesture(): Boolean = false
            override fun getMethod(): String = "GET"
            override fun getRequestHeaders(): MutableMap<String, String> = mutableMapOf()
        }
        val healthResp = SmftaWebAssetServer.intercept(context, healthReq)
        assertNotNull(healthResp)
        assertEquals(200, healthResp?.statusCode)
        val healthJson = JSONObject(healthResp?.data?.bufferedReader()?.use { it.readText() }.orEmpty())
        assertTrue(healthJson.getBoolean("ok"))
        assertTrue(healthJson.getBoolean("apk"))
    }

    @Test
    fun `verify wake word matcher for SMFT and My Agent and background agent persistence`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = SmftaLocalStore(context)

        val defaultSettings = store.loadSettings()
        assertTrue(defaultSettings.backgroundAssistantEnabled)
        assertTrue(defaultSettings.wakeWordEnabled)
        assertTrue(defaultSettings.smftWakeWordEnabled)
        assertTrue(defaultSettings.myAgentWakeWordEnabled)
        assertTrue(defaultSettings.voiceResponseEnabled)

        val smftMatch = com.smfta.aipro.service.SmftaWakeWordMatcher.match(
            transcript = "Hello SMFT open WhatsApp",
            settings = defaultSettings
        )
        assertTrue(smftMatch.matched)
        assertEquals("SMFT", smftMatch.wakeWord)
        assertEquals("open WhatsApp", smftMatch.commandText)

        val myAgentMatch = com.smfta.aipro.service.SmftaWakeWordMatcher.match(
            transcript = "Hello My Agent scroll down",
            settings = defaultSettings
        )
        assertTrue(myAgentMatch.matched)
        assertEquals("My Agent", myAgentMatch.wakeWord)
        assertEquals("scroll down", myAgentMatch.commandText)

        val onlyMyAgentSettings = defaultSettings.copy(smftWakeWordEnabled = false, myAgentWakeWordEnabled = true)
        val disabledSmftMatch = com.smfta.aipro.service.SmftaWakeWordMatcher.match(
            transcript = "Hello SMFT",
            settings = onlyMyAgentSettings
        )
        assertEquals(false, disabledSmftMatch.matched)

        val bridge = SmftaApkBridge(context)
        val configRes = JSONObject(
            bridge.configureBackgroundAgent(
                JSONObject()
                    .put("backgroundAssistantEnabled", true)
                    .put("wakeWordEnabled", true)
                    .put("smftWakeWordEnabled", false)
                    .put("myAgentWakeWordEnabled", true)
                    .put("voiceResponseEnabled", true)
                    .toString()
            )
        )
        assertTrue(configRes.getBoolean("ok"))
        assertEquals(false, store.loadSettings().smftWakeWordEnabled)
        assertTrue(store.loadSettings().myAgentWakeWordEnabled)
        bridge.shutdown()
    }

    @Test
    fun `verify audit fixes 1 and 2 - webWakeCallback signature and syncAiEngineConfig persistence`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = SmftaLocalStore(context)
        val bridge = SmftaApkBridge(context)

        // Issue 1: Verify webWakeCallback ((String) -> Boolean)? contract
        var capturedPayload: JSONObject? = null
        com.smfta.aipro.service.SmftaBackgroundAssistantService.webWakeCallback = { payloadJson: String ->
            capturedPayload = JSONObject(payloadJson)
            true
        }
        val callbackResult = com.smfta.aipro.service.SmftaBackgroundAssistantService.webWakeCallback?.invoke(
            JSONObject()
                .put("wakeWord", "My Agent")
                .put("command", "open Settings")
                .put("fullTranscript", "My Agent open Settings")
                .toString()
        )
        assertEquals(true, callbackResult)
        assertEquals("My Agent", capturedPayload?.getString("wakeWord"))
        assertEquals("open Settings", capturedPayload?.getString("command"))
        com.smfta.aipro.service.SmftaBackgroundAssistantService.webWakeCallback = null

        // Issue 2: Verify syncAiEngineConfig persists active Web AI provider, key, model, baseUrl, headers, tier, and instructions
        val syncOk = bridge.syncAiEngineConfig(
            JSONObject()
                .put("provider", "openrouter")
                .put("externalKeys", "sk-or-v1-testkey123")
                .put("externalModel", "anthropic/claude-3.5-sonnet")
                .put("externalBaseUrl", "https://openrouter.ai/api/v1/chat/completions")
                .put("customHeaders", """{"HTTP-Referer":"https://smfta.ai"}""")
                .put("globalInstructions", "Always explain architecture clearly.")
                .put("customInst", "Use Bengali and English technical terms.")
                .put("mode", "power")
                .put("replyLang", "bn")
                .put("thinkingEnabled", true)
                .put("autoMemory", true)
                .put("voiceResponseEnabled", true)
                .toString()
        )
        assertTrue(syncOk)

        val savedSettings = store.loadSettings()
        assertEquals("web_synced_active", savedSettings.activeProfileId)
        assertEquals(SmftaTierMode.POWER, savedSettings.tierMode)
        assertEquals("bn", savedSettings.replyLang)
        assertTrue(savedSettings.customSystemPrompt.contains("Always explain architecture clearly."))
        assertTrue(savedSettings.customSystemPrompt.contains("Use Bengali and English technical terms."))

        val syncedProfile = store.loadProfiles().firstOrNull { it.id == "web_synced_active" }
        assertNotNull(syncedProfile)
        assertEquals(com.smfta.aipro.model.ProviderType.OPENAI_COMPATIBLE, syncedProfile?.type)
        assertEquals("sk-or-v1-testkey123", syncedProfile?.apiKey)
        assertEquals("anthropic/claude-3.5-sonnet", syncedProfile?.model)
        assertEquals("https://openrouter.ai/api/v1/chat/completions", syncedProfile?.baseUrl)
        assertEquals("""{"HTTP-Referer":"https://smfta.ai"}""", syncedProfile?.customHeadersJson)
        bridge.shutdown()
    }

    @Test
    fun `verify audit fix 3 - multi_step window transition readiness and bounded timeout reporting`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        try {
            // Simulate window becoming ready on attempt 3
            var observedAttempts = 0
            com.smfta.aipro.service.SmftaAccessibilityService.testWindowReadinessProvider =
                { prevStepType, _, _, _, attempt ->
                    observedAttempts = attempt
                    if (attempt >= 3) {
                        com.smfta.aipro.service.SmftaAccessibilityService.Companion.WindowReadinessStatus(
                            ready = true,
                            activePackage = "com.android.settings",
                            reason = "Settings window ready on attempt $attempt after $prevStepType"
                        )
                    } else {
                        com.smfta.aipro.service.SmftaAccessibilityService.Companion.WindowReadinessStatus(
                            ready = false,
                            activePackage = "com.smfta.aipro",
                            reason = "Still transitioning (attempt $attempt)"
                        )
                    }
                }

            val multiCmdSuccess = JSONObject().apply {
                put("type", "multi_step")
                put("pollIntervalMs", 15L)
                put(
                    "steps",
                    org.json.JSONArray()
                        .put(JSONObject().put("type", "open_app").put("target", "Settings").put("timeoutMs", 500L))
                        .put(JSONObject().put("type", "open_app").put("target", "Settings"))
                )
            }
            val resSuccess = com.smfta.aipro.service.SmftaAccessibilityService.executeCommand(context, multiCmdSuccess)
            assertTrue(resSuccess.getBoolean("ok"))
            assertTrue(observedAttempts >= 3)
            val stepsArr = resSuccess.getJSONArray("stepResults")
            assertEquals(2, stepsArr.length())
            assertTrue(stepsArr.getJSONObject(0).getBoolean("windowReady"))
            assertEquals("com.android.settings", stepsArr.getJSONObject(0).getString("activePackage"))

            // Simulate window never becoming ready within bounded timeout
            com.smfta.aipro.service.SmftaAccessibilityService.testWindowReadinessProvider =
                { _, _, _, _, _ ->
                    com.smfta.aipro.service.SmftaAccessibilityService.Companion.WindowReadinessStatus(
                        ready = false,
                        activePackage = "com.smfta.aipro",
                        reason = "Target UI element 'Search' not yet present"
                    )
                }

            val multiCmdTimeout = JSONObject().apply {
                put("type", "multi_step")
                put("pollIntervalMs", 15L)
                put(
                    "steps",
                    org.json.JSONArray()
                        .put(JSONObject().put("type", "open_app").put("target", "Settings").put("timeoutMs", 80L))
                        .put(JSONObject().put("type", "click").put("target", "Search"))
                )
            }
            val resTimeout = com.smfta.aipro.service.SmftaAccessibilityService.executeCommand(context, multiCmdTimeout)
            assertEquals(false, resTimeout.getBoolean("ok"))
            assertTrue(resTimeout.getString("message").contains("Timed out"))
            val timeoutSteps = resTimeout.getJSONArray("stepResults")
            assertEquals(2, timeoutSteps.length())
            assertEquals(false, timeoutSteps.getJSONObject(0).getBoolean("windowReady"))
            assertEquals(false, timeoutSteps.getJSONObject(1).getBoolean("ok"))
        } finally {
            com.smfta.aipro.service.SmftaAccessibilityService.testWindowReadinessProvider = null
        }
    }

    @Test
    fun `verify audit fix 4 - Android 14 15 16 microphone ForegroundService lifecycle restrictions`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val shadowApp = org.robolectric.Shadows.shadowOf(app)

        try {
            MainActivity.isActivityVisible = false
            com.smfta.aipro.service.SmftaAccessibilityService.instance = null
            com.smfta.aipro.service.SmftaBackgroundAssistantService.isServiceRunning = false

            // 1. Without RECORD_AUDIO permission, starting microphone FGS is blocked on all Android versions
            shadowApp.denyPermissions(android.Manifest.permission.RECORD_AUDIO)
            val canStartWithoutMic = com.smfta.aipro.service.SmftaBackgroundAssistantService
                .canStartMicrophoneForegroundService(context, sdkInt = 35)
            assertEquals(false, canStartWithoutMic)
            val startedWithoutMic = com.smfta.aipro.service.SmftaBackgroundAssistantService
                .syncServiceLifecycle(context, sdkInt = 35)
            assertEquals(false, startedWithoutMic)
            assertEquals(
                "awaiting_mic_permission",
                com.smfta.aipro.service.SmftaBackgroundAssistantService.serviceState
            )

            // 2. With RECORD_AUDIO granted, when MainActivity is visible (foreground), Android 14/15/16 allows start
            shadowApp.grantPermissions(android.Manifest.permission.RECORD_AUDIO)
            MainActivity.isActivityVisible = true
            val canStartInForeground = com.smfta.aipro.service.SmftaBackgroundAssistantService
                .canStartMicrophoneForegroundService(context, sdkInt = 35)
            assertTrue(canStartInForeground)
            val startedInForeground = com.smfta.aipro.service.SmftaBackgroundAssistantService
                .syncServiceLifecycle(context, sdkInt = 35)
            assertTrue(startedInForeground)
        } finally {
            MainActivity.isActivityVisible = false
            com.smfta.aipro.service.SmftaAccessibilityService.instance = null
        }
    }
}


