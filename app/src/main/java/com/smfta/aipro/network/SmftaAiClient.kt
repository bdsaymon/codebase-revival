package com.smfta.aipro.network

import com.smfta.aipro.model.ChatMessage
import com.smfta.aipro.model.ExtractedCodeBlock
import com.smfta.aipro.model.MemoryFact
import com.smfta.aipro.model.ProviderProfile
import com.smfta.aipro.model.ProviderTestResult
import com.smfta.aipro.model.ProviderType
import com.smfta.aipro.model.SmftaSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

object SmftaAiClient {

    private const val POLLINATIONS_OPENAI_URL = "https://text.pollinations.ai/openai"
    private const val POLLINATIONS_GET_URL = "https://text.pollinations.ai/"

    data class ParsedAiOutput(
        val cleanText: String,
        val thinkingText: String,
        val extractedMemories: List<String>
    )

    fun buildSystemPrompt(
        settings: SmftaSettings,
        memories: List<MemoryFact>
    ): String {
        val langRule = when (settings.replyLang) {
            "bn" -> "Always reply naturally and clearly in Bengali (বাংলা)."
            "en" -> "Always reply naturally and clearly in English."
            else -> "Reply naturally, clearly, and completely in the same language as the user (Bengali or English) without duplicate translations."
        }
        val memoryBlock = if (settings.memoryEnabled && memories.isNotEmpty()) {
            "\n\nUSER MEMORY BANK (Remember these facts naturally):\n" +
                memories.take(15).joinToString("\n") { "- ${it.content}" }
        } else {
            ""
        }
        val customBlock = if (settings.customSystemPrompt.isNotBlank()) {
            "\n\nCUSTOM USER INSTRUCTIONS:\n${settings.customSystemPrompt.trim()}"
        } else {
            ""
        }
        return buildString {
            append("You are ${settings.tierMode.title} (SMFTA AI Pro Native Android Engine), an intelligent, fast bilingual AI assistant and senior software engineer. ")
            append(langRule)
            append(" ")
            append(settings.tierMode.systemDirective)
            append("\nWhen writing code, always use fenced markdown code blocks with the language tag (e.g., ```kotlin, ```html, ```python).")
            append("\nWhen the user shares a new personal preference or fact to remember, append ⟦MEMORY: concise fact⟧ at the very end of your response.")
            append(memoryBlock)
            append(customBlock)
        }
    }

    suspend fun streamChatCompletion(
        profile: ProviderProfile,
        settings: SmftaSettings,
        history: List<ChatMessage>,
        memories: List<MemoryFact>,
        onChunk: (fullVisibleText: String, thinkingText: String) -> Unit
    ): ParsedAiOutput = withContext(Dispatchers.IO) {
        val sysPrompt = buildSystemPrompt(settings, memories)
        val firstKey = profile.apiKey
            .split('\n', ',', ';')
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() }
            .orEmpty()

        val isKeylessCustomEndpoint = profile.type == ProviderType.OPENAI_COMPATIBLE && (
            profile.baseUrl.contains("localhost", ignoreCase = true) ||
                profile.baseUrl.contains("127.0.0.1") ||
                profile.baseUrl.contains("10.0.2.2") ||
                profile.baseUrl.contains(":11434") ||
                profile.baseUrl.contains(":1234") ||
                profile.baseUrl.contains("pollinations.ai", ignoreCase = true)
            )

        val effectiveType = when {
            profile.type == ProviderType.OPENAI_COMPATIBLE && (firstKey.isNotEmpty() || isKeylessCustomEndpoint) ->
                ProviderType.OPENAI_COMPATIBLE
            firstKey.startsWith("gsk_") -> ProviderType.GROQ
            firstKey.startsWith("AIza") -> ProviderType.GEMINI
            profile.type != ProviderType.SMFTA_BUILTIN && firstKey.isEmpty() -> ProviderType.SMFTA_BUILTIN
            else -> profile.type
        }

        val rawBuilder = StringBuilder()

        val emitProgress = { delta: String ->
            if (delta.isNotEmpty()) {
                rawBuilder.append(delta)
                val parsed = parseThinkingAndMemories(rawBuilder.toString())
                onChunk(parsed.cleanText, parsed.thinkingText)
            }
        }

        try {
            when (effectiveType) {
                ProviderType.GEMINI -> {
                    streamGeminiDirect(
                        apiKey = firstKey,
                        model = profile.model.ifBlank { ProviderType.GEMINI.defaultModel },
                        systemPrompt = sysPrompt,
                        history = history,
                        onDelta = emitProgress
                    )
                }

                ProviderType.GROQ -> {
                    streamOpenAiCompatible(
                        endpointUrl = "https://api.groq.com/openai/v1/chat/completions",
                        apiKey = firstKey,
                        model = profile.model.ifBlank { ProviderType.GROQ.defaultModel },
                        systemPrompt = sysPrompt,
                        history = history,
                        customHeadersJson = profile.customHeadersJson,
                        onDelta = emitProgress
                    )
                }

                ProviderType.OPENAI_COMPATIBLE -> {
                    val url = profile.baseUrl.ifBlank { ProviderType.OPENAI_COMPATIBLE.defaultBaseUrl }
                    streamOpenAiCompatible(
                        endpointUrl = url,
                        apiKey = firstKey,
                        model = profile.model.ifBlank { ProviderType.OPENAI_COMPATIBLE.defaultModel },
                        systemPrompt = sysPrompt,
                        history = history,
                        customHeadersJson = profile.customHeadersJson,
                        onDelta = emitProgress
                    )
                }

                ProviderType.SMFTA_BUILTIN -> {
                    streamBuiltInKeyless(
                        model = profile.model.ifBlank { "openai" },
                        systemPrompt = sysPrompt,
                        history = history,
                        onDelta = emitProgress
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (rawBuilder.isEmpty()) {
                throw e
            }
        }

        val finalRaw = rawBuilder.toString().trim()
        if (finalRaw.isEmpty()) {
            throw IllegalStateException("AI ইঞ্জিন থেকে খালি উত্তর এসেছে। আবার চেষ্টা করুন অথবা সেটিংস থেকে প্রোভাইডার যাচাই করুন।")
        }
        parseThinkingAndMemories(finalRaw)
    }

    suspend fun testProviderConnection(profile: ProviderProfile): ProviderTestResult =
        withContext(Dispatchers.IO) {
            val start = System.currentTimeMillis()
            val testMsg = listOf(
                ChatMessage(
                    id = "ping",
                    role = "user",
                    text = "Reply with the single word: OK"
                )
            )
            return@withContext try {
                val output = streamChatCompletion(
                    profile = profile,
                    settings = SmftaSettings(),
                    history = testMsg,
                    memories = emptyList(),
                    onChunk = { _, _ -> }
                )
                val latency = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                ProviderTestResult(
                    ok = output.cleanText.isNotBlank(),
                    message = "সংযুক্ত (${profile.model.ifBlank { profile.type.defaultModel }}) • ${latency}ms",
                    latencyMs = latency,
                    testedModel = profile.model.ifBlank { profile.type.defaultModel }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val latency = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                ProviderTestResult(
                    ok = false,
                    message = e.message ?: "সংযোগ ব্যর্থ হয়েছে",
                    latencyMs = latency,
                    testedModel = profile.model
                )
            }
        }

    private suspend fun streamBuiltInKeyless(
        model: String,
        systemPrompt: String,
        history: List<ChatMessage>,
        onDelta: (String) -> Unit
    ) {
        val candidateModels = listOf("openai", "openai-fast", "mistral")
        for (candidateModel in candidateModels) {
            val gotPostResponse = try {
                streamOpenAiCompatible(
                    endpointUrl = POLLINATIONS_OPENAI_URL,
                    apiKey = "",
                    model = candidateModel,
                    systemPrompt = systemPrompt,
                    history = history,
                    customHeadersJson = """{"User-Agent":"Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0.0.0 Mobile Safari/537.36"}""",
                    onDelta = onDelta
                )
                true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                false
            }
            if (gotPostResponse) return
        }

        // GET fallback for keyless gateway (encode spaces as %20 in URL path segment)
        val promptJoined = history.takeLast(6).joinToString("\n") { msg ->
            val prefix = if (msg.role == "user") "User" else "Assistant"
            "$prefix: ${msg.text.trim()}"
        }.ifBlank { "Hello" }

        val encoded = URLEncoder.encode(promptJoined.take(900), "UTF-8").replace("+", "%20")
        val url = URL("${POLLINATIONS_GET_URL}$encoded?model=openai")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 20_000
            readTimeout = 35_000
            setRequestProperty("Accept", "text/plain, application/json")
            setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0.0.0 Mobile Safari/537.36"
            )
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Keyless Gateway HTTP $code ($model)")
            }
            val text = conn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }.trim()
            if (text.isNotEmpty() && !text.startsWith("<!DOCTYPE", ignoreCase = true)) {
                onDelta(text)
            } else {
                throw IllegalStateException("Empty response from keyless gateway")
            }
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun streamGeminiDirect(
        apiKey: String,
        model: String,
        systemPrompt: String,
        history: List<ChatMessage>,
        onDelta: (String) -> Unit
    ) {
        if (apiKey.isBlank()) {
            throw IllegalArgumentException("Gemini API কী দেওয়া হয়নি। Settings > Providers-এ গিয়ে API কী দিন।")
        }
        val cleanModel = if (model.startsWith("gemini", ignoreCase = true)) model else "gemini-2.5-flash"
        val url = URL(
            "https://generativelanguage.googleapis.com/v1beta/models/" +
                "${URLEncoder.encode(cleanModel, "UTF-8")}:streamGenerateContent?alt=sse&key=" +
                URLEncoder.encode(apiKey, "UTF-8")
        )

        val contentsArr = JSONArray()
        history.takeLast(16).forEach { msg ->
            if (msg.text.isNotBlank()) {
                contentsArr.put(
                    JSONObject().apply {
                        put("role", if (msg.role == "user") "user" else "model")
                        put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", msg.text))
                        )
                    }
                )
            }
        }

        val payload = JSONObject().apply {
            put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", systemPrompt))
                )
            )
            put("contents", contentsArr)
        }

        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20_000
            readTimeout = 45_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "text/event-stream, application/json")
        }

        try {
            conn.outputStream.use { os ->
                os.write(payload.toString().toByteArray(StandardCharsets.UTF_8))
            }
            val status = conn.responseCode
            if (status !in 200..299) {
                val errBody = conn.errorStream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
                throw IllegalStateException("Gemini HTTP $status: ${extractApiError(errBody)}")
            }

            BufferedReader(InputStreamReader(conn.inputStream, StandardCharsets.UTF_8)).use { reader ->
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    currentCoroutineContext().ensureActive()
                    val trimmed = line?.trim().orEmpty()
                    if (!trimmed.startsWith("data:")) continue
                    val rawJson = trimmed.removePrefix("data:").trim()
                    if (rawJson.isEmpty() || rawJson == "[DONE]") continue
                    try {
                        val obj = JSONObject(rawJson)
                        val candidates = obj.optJSONArray("candidates")
                        val content = candidates?.optJSONObject(0)?.optJSONObject("content")
                        val parts = content?.optJSONArray("parts")
                        if (parts != null) {
                            for (i in 0 until parts.length()) {
                                val partText = parts.optJSONObject(i)?.optString("text", "").orEmpty()
                                if (partText.isNotEmpty()) {
                                    onDelta(partText)
                                }
                            }
                        }
                    } catch (_: Throwable) {
                        // Partial SSE line
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun streamOpenAiCompatible(
        endpointUrl: String,
        apiKey: String,
        model: String,
        systemPrompt: String,
        history: List<ChatMessage>,
        customHeadersJson: String,
        onDelta: (String) -> Unit
    ) {
        val messagesArr = JSONArray().apply {
            put(
                JSONObject().apply {
                    put("role", "system")
                    put("content", systemPrompt)
                }
            )
            history.takeLast(14).forEach { msg ->
                if (msg.text.isNotBlank()) {
                    put(
                        JSONObject().apply {
                            put("role", if (msg.role == "user") "user" else "assistant")
                            put("content", msg.text)
                        }
                    )
                }
            }
        }

        val payload = JSONObject().apply {
            put("model", model)
            put("messages", messagesArr)
            put("stream", true)
        }

        val url = URL(endpointUrl)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20_000
            readTimeout = 45_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "text/event-stream, application/json")
            if (apiKey.isNotBlank()) {
                setRequestProperty("Authorization", "Bearer $apiKey")
            }
            if (customHeadersJson.isNotBlank()) {
                try {
                    val hObj = JSONObject(customHeadersJson)
                    val keys = hObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = hObj.optString(k, "")
                        if (k.isNotBlank() && v.isNotBlank()) {
                            setRequestProperty(k, v)
                        }
                    }
                } catch (_: Throwable) {
                    // Ignore invalid custom headers JSON
                }
            }
        }

        try {
            conn.outputStream.use { os ->
                os.write(payload.toString().toByteArray(StandardCharsets.UTF_8))
            }
            val status = conn.responseCode
            if (status !in 200..299) {
                val errBody = conn.errorStream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
                throw IllegalStateException("HTTP $status: ${extractApiError(errBody)}")
            }

            val contentType = conn.contentType?.lowercase().orEmpty()
            var emittedAny = false

            BufferedReader(InputStreamReader(conn.inputStream, StandardCharsets.UTF_8)).use { reader ->
                val fullNonSseBuffer = StringBuilder()
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    currentCoroutineContext().ensureActive()
                    val current = line ?: continue
                    val trimmed = current.trim()
                    if (trimmed.startsWith("data:")) {
                        val dataStr = trimmed.removePrefix("data:").trim()
                        if (dataStr.isEmpty() || dataStr == "[DONE]") continue
                        try {
                            val json = JSONObject(dataStr)
                            val choice = json.optJSONArray("choices")?.optJSONObject(0)
                            val deltaObj = choice?.optJSONObject("delta")
                            val msgObj = choice?.optJSONObject("message")
                            val piece = when {
                                deltaObj != null && deltaObj.has("content") && !deltaObj.isNull("content") ->
                                    deltaObj.optString("content", "")
                                deltaObj != null && deltaObj.has("reasoning_content") && !deltaObj.isNull("reasoning_content") ->
                                    deltaObj.optString("reasoning_content", "")
                                msgObj != null && msgObj.has("content") ->
                                    msgObj.optString("content", "")
                                else -> ""
                            }
                            if (piece.isNotEmpty()) {
                                emittedAny = true
                                onDelta(piece)
                            }
                        } catch (_: Throwable) {
                            // Ignore partial SSE chunk
                        }
                    } else if (!contentType.contains("event-stream")) {
                        fullNonSseBuffer.append(current).append('\n')
                    }
                }

                if (!emittedAny && fullNonSseBuffer.isNotEmpty()) {
                    val bodyText = fullNonSseBuffer.toString().trim()
                    try {
                        val json = JSONObject(bodyText)
                        val content = json.optJSONArray("choices")
                            ?.optJSONObject(0)
                            ?.optJSONObject("message")
                            ?.optString("content", "")
                            ?.trim()
                            .orEmpty()
                            .ifEmpty { json.optString("reply", "").trim() }
                            .ifEmpty { json.optString("response", "").trim() }

                        if (content.isNotEmpty()) {
                            onDelta(content)
                        } else if (!bodyText.startsWith("<!DOCTYPE", ignoreCase = true)) {
                            onDelta(bodyText)
                        }
                    } catch (_: Throwable) {
                        if (!bodyText.startsWith("<!DOCTYPE", ignoreCase = true)) {
                            onDelta(bodyText)
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun extractApiError(raw: String): String {
        if (raw.isBlank()) return "Empty error response"
        return try {
            val obj = JSONObject(raw)
            obj.optJSONObject("error")?.optString("message")
                ?: obj.optString("error")
                ?: obj.optString("message")
                ?: raw.take(180)
        } catch (_: Throwable) {
            raw.take(180)
        }
    }

    fun parseThinkingAndMemories(raw: String): ParsedAiOutput {
        var working = raw
        val memories = mutableListOf<String>()

        // Extract ⟦MEMORY: ...⟧ tags
        val memoryRegex = Regex("""⟦MEMORY:\s*(.*?)⟧""", RegexOption.DOT_MATCHES_ALL)
        memoryRegex.findAll(working).forEach { match ->
            val fact = match.groupValues.getOrNull(1)?.trim().orEmpty()
            if (fact.isNotEmpty()) {
                memories.add(fact)
            }
        }
        working = working.replace(memoryRegex, "")

        // Remove ⟦SELF_UPDATE⟧...⟦/SELF_UPDATE⟧ control tags if present
        val selfUpdateRegex = Regex("""⟦SELF_UPDATE⟧.*?⟦/SELF_UPDATE⟧""", RegexOption.DOT_MATCHES_ALL)
        working = working.replace(selfUpdateRegex, "")

        // Extract <think>...</think> blocks
        val thinkBuilder = StringBuilder()
        val closedThinkRegex = Regex("""<think>(.*?)</think>""", RegexOption.DOT_MATCHES_ALL)
        closedThinkRegex.findAll(working).forEach { match ->
            val thought = match.groupValues.getOrNull(1)?.trim().orEmpty()
            if (thought.isNotEmpty()) {
                if (thinkBuilder.isNotEmpty()) thinkBuilder.append("\n\n")
                thinkBuilder.append(thought)
            }
        }
        working = working.replace(closedThinkRegex, "")

        // Handle unclosed <think> while streaming
        val openIdx = working.indexOf("<think>")
        if (openIdx >= 0) {
            val partialThought = working.substring(openIdx + 7).trim()
            if (partialThought.isNotEmpty()) {
                if (thinkBuilder.isNotEmpty()) thinkBuilder.append("\n\n")
                thinkBuilder.append(partialThought)
            }
            working = working.substring(0, openIdx)
        }

        return ParsedAiOutput(
            cleanText = working.trim(),
            thinkingText = thinkBuilder.toString().trim(),
            extractedMemories = memories
        )
    }

    fun extractCodeBlocks(markdown: String): List<ExtractedCodeBlock> {
        val regex = Regex("""```([a-zA-Z0-9_+-]*)\n([\s\S]*?)```""")
        val blocks = mutableListOf<ExtractedCodeBlock>()
        var index = 1
        regex.findAll(markdown).forEach { match ->
            val lang = match.groupValues.getOrNull(1)?.trim()?.lowercase().orEmpty().ifEmpty { "text" }
            val code = match.groupValues.getOrNull(2)?.trim().orEmpty()
            if (code.isNotEmpty()) {
                val ext = when (lang) {
                    "html", "htm" -> "html"
                    "css" -> "css"
                    "javascript", "js" -> "js"
                    "typescript", "ts" -> "ts"
                    "kotlin", "kt" -> "kt"
                    "python", "py" -> "py"
                    "json" -> "json"
                    "sql" -> "sql"
                    else -> "txt"
                }
                val fileName = if (ext == "html" && index == 1) {
                    "index.html"
                } else {
                    "snippet_$index.$ext"
                }
                blocks.add(
                    ExtractedCodeBlock(
                        language = lang,
                        code = code,
                        suggestedFileName = fileName
                    )
                )
                index++
            }
        }
        return blocks
    }
}
