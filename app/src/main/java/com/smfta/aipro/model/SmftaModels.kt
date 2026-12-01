package com.smfta.aipro.model

import androidx.compose.ui.graphics.Color
import com.smfta.aipro.ui.theme.SmftaAmber
import com.smfta.aipro.ui.theme.SmftaEmerald
import com.smfta.aipro.ui.theme.SmftaIndigo
import com.smfta.aipro.ui.theme.SmftaSky

enum class SmftaTab(val route: String, val labelBn: String, val labelEn: String) {
    CHAT("chat", "চ্যাট", "AI Chat"),
    CODE_STUDIO("code_studio", "কোড ল্যাব", "Code Studio"),
    NOTEBOOK("notebook", "নোট ও মেমোরি", "Notebook"),
    WEB_ENGINE("web_engine", "প্রো ওয়েব", "Web Studio"),
    SETTINGS("settings", "সেটিংস", "Settings")
}

enum class SmftaTierMode(
    val id: String,
    val title: String,
    val badgeBn: String,
    val systemDirective: String
) {
    FAST(
        id = "fast",
        title = "SMFTA FAST",
        badgeBn = "দ্রুত ও সরাসরি",
        systemDirective = "ACTIVE MODE — SMFTA FAST (দ্রুত ও সরাসরি উত্তর): Deliver a fast, direct, concise, and immediately useful answer without unnecessary filler."
    ),
    BALANCED(
        id = "balanced",
        title = "SMFTA PRO",
        badgeBn = "স্মার্ট ও ভারসাম্যপূর্ণ",
        systemDirective = "ACTIVE MODE — SMFTA PRO (স্মার্ট ও ভারসাম্যপূর্ণ): Deliver a clear, well-structured, balanced response with practical examples."
    ),
    POWER(
        id = "power",
        title = "SMFTA ULTRA",
        badgeBn = "গভীর বিশ্লেষণ",
        systemDirective = "ACTIVE MODE — SMFTA ULTRA (গভীর বিশ্লেষণ ও বিশেষ বিচার): Examine the user request deeply from every angle. Provide a thorough, expert-level breakdown with structured headings, step-by-step reasoning, and complete production-ready code."
    );

    companion object {
        fun fromId(id: String): SmftaTierMode =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: BALANCED
    }
}

enum class ProviderType(
    val id: String,
    val displayName: String,
    val defaultModel: String,
    val defaultBaseUrl: String,
    val requiresApiKey: Boolean,
    val suggestedModels: List<String>
) {
    SMFTA_BUILTIN(
        id = "smfta_cloud",
        displayName = "SMFTA Built-in Cloud (Keyless)",
        defaultModel = "openai",
        defaultBaseUrl = "https://text.pollinations.ai/openai",
        requiresApiKey = false,
        suggestedModels = listOf("openai", "mistral", "llama")
    ),
    GEMINI(
        id = "gemini_custom",
        displayName = "Google Gemini Direct",
        defaultModel = "gemini-2.5-flash",
        defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta",
        requiresApiKey = true,
        suggestedModels = listOf(
            "gemini-2.5-flash",
            "gemini-2.5-pro",
            "gemini-2.5-flash-lite",
            "gemini-2.0-flash"
        )
    ),
    GROQ(
        id = "groq",
        displayName = "Groq Cloud (Ultra-Fast LPU)",
        defaultModel = "llama-3.3-70b-versatile",
        defaultBaseUrl = "https://api.groq.com/openai/v1/chat/completions",
        requiresApiKey = true,
        suggestedModels = listOf(
            "llama-3.3-70b-versatile",
            "llama-3.1-8b-instant",
            "deepseek-r1-distill-llama-70b",
            "qwen-qwq-32b"
        )
    ),
    OPENAI_COMPATIBLE(
        id = "custom",
        displayName = "OpenAI / OpenRouter / Custom API",
        defaultModel = "gpt-4o-mini",
        defaultBaseUrl = "https://api.openai.com/v1/chat/completions",
        requiresApiKey = true,
        suggestedModels = listOf(
            "gpt-4o-mini",
            "gpt-4o",
            "claude-3-5-sonnet",
            "deepseek-chat"
        )
    );

    companion object {
        fun fromId(id: String): ProviderType =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: SMFTA_BUILTIN
    }
}

enum class AccentOption(val id: String, val label: String, val color: Color) {
    INDIGO("indigo", "Indigo", SmftaIndigo),
    EMERALD("emerald", "Emerald", SmftaEmerald),
    ROSE("rose", "Rose", Color(0xFFE11D48)),
    AMBER("amber", "Amber", SmftaAmber),
    SKY("sky", "Sky", SmftaSky);

    companion object {
        fun fromId(id: String): AccentOption =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: INDIGO
    }
}

data class ProviderProfile(
    val id: String,
    val name: String,
    val type: ProviderType,
    val apiKey: String = "",
    val model: String = type.defaultModel,
    val baseUrl: String = type.defaultBaseUrl,
    val customHeadersJson: String = ""
)

data class ExtractedCodeBlock(
    val language: String,
    val code: String,
    val suggestedFileName: String
)

data class ChatMessage(
    val id: String,
    val role: String, // "user" or "ai"
    val text: String,
    val thinking: String = "",
    val timestamp: Long = System.currentTimeMillis(),
    val modelLabel: String = "SMFTA PRO",
    val isStreaming: Boolean = false,
    val isError: Boolean = false
)

data class ChatSession(
    val id: String,
    val title: String,
    val messages: List<ChatMessage>,
    val isPinned: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

data class CodeArtifactFile(
    val id: String,
    val fileName: String,
    val language: String,
    val content: String,
    val updatedAt: Long = System.currentTimeMillis()
)

data class NotebookNote(
    val id: String,
    val title: String,
    val content: String,
    val tag: String = "General",
    val isPinned: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

data class MemoryFact(
    val id: String,
    val content: String,
    val source: String = "Chat",
    val createdAt: Long = System.currentTimeMillis()
)

data class SmftaSettings(
    val activeProfileId: String = "builtin_default",
    val tierMode: SmftaTierMode = SmftaTierMode.BALANCED,
    val accentId: String = AccentOption.INDIGO.id,
    val fontSizeScale: Float = 1.0f,
    val replyLang: String = "auto", // "auto", "bn", "en"
    val showThinking: Boolean = true,
    val autoSpeakReplies: Boolean = false,
    val customSystemPrompt: String = "",
    val memoryEnabled: Boolean = true,
    val backgroundAssistantEnabled: Boolean = true,
    val wakeWordEnabled: Boolean = true,
    val smftWakeWordEnabled: Boolean = true,
    val myAgentWakeWordEnabled: Boolean = true,
    val voiceResponseEnabled: Boolean = true
)

data class ProviderTestResult(
    val ok: Boolean,
    val message: String,
    val latencyMs: Long = 0L,
    val testedModel: String = ""
)
