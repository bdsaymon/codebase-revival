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
}
