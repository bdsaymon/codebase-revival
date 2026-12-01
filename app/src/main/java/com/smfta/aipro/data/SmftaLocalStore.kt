package com.smfta.aipro.data

import android.content.Context
import com.smfta.aipro.model.ChatMessage
import com.smfta.aipro.model.ChatSession
import com.smfta.aipro.model.CodeArtifactFile
import com.smfta.aipro.model.MemoryFact
import com.smfta.aipro.model.NotebookNote
import com.smfta.aipro.model.ProviderProfile
import com.smfta.aipro.model.ProviderType
import com.smfta.aipro.model.SmftaSettings
import com.smfta.aipro.model.SmftaTierMode
import org.json.JSONArray
import org.json.JSONObject

class SmftaLocalStore(context: Context) {
    private val prefs = context.getSharedPreferences("smfta_native_store_v19", Context.MODE_PRIVATE)

    fun loadSettings(): SmftaSettings {
        val raw = prefs.getString(KEY_SETTINGS, null) ?: return SmftaSettings()
        return try {
            val obj = JSONObject(raw)
            SmftaSettings(
                activeProfileId = obj.optString("activeProfileId", "builtin_default"),
                tierMode = SmftaTierMode.fromId(obj.optString("tierMode", "balanced")),
                accentId = obj.optString("accentId", "indigo"),
                fontSizeScale = obj.optDouble("fontSizeScale", 1.0).toFloat().coerceIn(0.85f, 1.25f),
                replyLang = obj.optString("replyLang", "auto"),
                showThinking = obj.optBoolean("showThinking", true),
                autoSpeakReplies = obj.optBoolean("autoSpeakReplies", false),
                customSystemPrompt = obj.optString("customSystemPrompt", ""),
                memoryEnabled = obj.optBoolean("memoryEnabled", true),
                backgroundAssistantEnabled = obj.optBoolean("backgroundAssistantEnabled", true),
                wakeWordEnabled = obj.optBoolean("wakeWordEnabled", true),
                smftWakeWordEnabled = obj.optBoolean("smftWakeWordEnabled", true),
                myAgentWakeWordEnabled = obj.optBoolean("myAgentWakeWordEnabled", true),
                voiceResponseEnabled = obj.optBoolean("voiceResponseEnabled", true)
            )
        } catch (_: Throwable) {
            SmftaSettings()
        }
    }

    fun saveSettings(settings: SmftaSettings) {
        val obj = JSONObject().apply {
            put("activeProfileId", settings.activeProfileId)
            put("tierMode", settings.tierMode.id)
            put("accentId", settings.accentId)
            put("fontSizeScale", settings.fontSizeScale.toDouble())
            put("replyLang", settings.replyLang)
            put("showThinking", settings.showThinking)
            put("autoSpeakReplies", settings.autoSpeakReplies)
            put("customSystemPrompt", settings.customSystemPrompt)
            put("memoryEnabled", settings.memoryEnabled)
            put("backgroundAssistantEnabled", settings.backgroundAssistantEnabled)
            put("wakeWordEnabled", settings.wakeWordEnabled)
            put("smftWakeWordEnabled", settings.smftWakeWordEnabled)
            put("myAgentWakeWordEnabled", settings.myAgentWakeWordEnabled)
            put("voiceResponseEnabled", settings.voiceResponseEnabled)
        }
        prefs.edit().putString(KEY_SETTINGS, obj.toString()).apply()
    }

    fun loadProfiles(): List<ProviderProfile> {
        val defaults = listOf(
            ProviderProfile(
                id = "builtin_default",
                name = "SMFTA Built-in Cloud",
                type = ProviderType.SMFTA_BUILTIN,
                apiKey = "",
                model = ProviderType.SMFTA_BUILTIN.defaultModel,
                baseUrl = ProviderType.SMFTA_BUILTIN.defaultBaseUrl
            ),
            ProviderProfile(
                id = "gemini_direct",
                name = "Google Gemini Direct",
                type = ProviderType.GEMINI,
                apiKey = "",
                model = ProviderType.GEMINI.defaultModel,
                baseUrl = ProviderType.GEMINI.defaultBaseUrl
            ),
            ProviderProfile(
                id = "groq_cloud",
                name = "Groq LPU Fast",
                type = ProviderType.GROQ,
                apiKey = "",
                model = ProviderType.GROQ.defaultModel,
                baseUrl = ProviderType.GROQ.defaultBaseUrl
            ),
            ProviderProfile(
                id = "custom_gateway",
                name = "Custom OpenAI / JSON Gateway",
                type = ProviderType.OPENAI_COMPATIBLE,
                apiKey = "",
                model = ProviderType.OPENAI_COMPATIBLE.defaultModel,
                baseUrl = ProviderType.OPENAI_COMPATIBLE.defaultBaseUrl
            )
        )
        val raw = prefs.getString(KEY_PROFILES, null) ?: return defaults
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<ProviderProfile>()
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                val type = ProviderType.fromId(item.optString("type", "smfta_cloud"))
                list.add(
                    ProviderProfile(
                        id = item.optString("id", "profile_$i"),
                        name = item.optString("name", type.displayName),
                        type = type,
                        apiKey = item.optString("apiKey", ""),
                        model = item.optString("model", type.defaultModel),
                        baseUrl = item.optString("baseUrl", type.defaultBaseUrl),
                        customHeadersJson = item.optString("customHeadersJson", "")
                    )
                )
            }
            if (list.isEmpty()) defaults else list
        } catch (_: Throwable) {
            defaults
        }
    }

    fun saveProfiles(profiles: List<ProviderProfile>) {
        val arr = JSONArray()
        profiles.forEach { profile ->
            arr.put(
                JSONObject().apply {
                    put("id", profile.id)
                    put("name", profile.name)
                    put("type", profile.type.id)
                    put("apiKey", profile.apiKey)
                    put("model", profile.model)
                    put("baseUrl", profile.baseUrl)
                    put("customHeadersJson", profile.customHeadersJson)
                }
            )
        }
        prefs.edit().putString(KEY_PROFILES, arr.toString()).apply()
    }

    fun loadSessions(): List<ChatSession> {
        val raw = prefs.getString(KEY_SESSIONS, null)
        if (raw.isNullOrBlank()) {
            return listOf(createDefaultSession())
        }
        return try {
            val arr = JSONArray(raw)
            val sessions = mutableListOf<ChatSession>()
            for (i in 0 until arr.length()) {
                val sObj = arr.getJSONObject(i)
                val msgArr = sObj.optJSONArray("messages") ?: JSONArray()
                val messages = mutableListOf<ChatMessage>()
                for (j in 0 until msgArr.length()) {
                    val mObj = msgArr.getJSONObject(j)
                    messages.add(
                        ChatMessage(
                            id = mObj.optString("id", "msg_${i}_$j"),
                            role = mObj.optString("role", "ai"),
                            text = mObj.optString("text", ""),
                            thinking = mObj.optString("thinking", ""),
                            timestamp = mObj.optLong("timestamp", System.currentTimeMillis()),
                            modelLabel = mObj.optString("modelLabel", "SMFTA PRO"),
                            isStreaming = false,
                            isError = mObj.optBoolean("isError", false)
                        )
                    )
                }
                sessions.add(
                    ChatSession(
                        id = sObj.optString("id", "session_$i"),
                        title = sObj.optString("title", "নতুন কথোপকথন"),
                        messages = messages,
                        isPinned = sObj.optBoolean("isPinned", false),
                        updatedAt = sObj.optLong("updatedAt", System.currentTimeMillis())
                    )
                )
            }
            if (sessions.isEmpty()) listOf(createDefaultSession()) else sessions
        } catch (_: Throwable) {
            listOf(createDefaultSession())
        }
    }

    fun saveSessions(sessions: List<ChatSession>) {
        val arr = JSONArray()
        sessions.take(40).forEach { session ->
            val msgArr = JSONArray()
            session.messages.takeLast(80).forEach { msg ->
                msgArr.put(
                    JSONObject().apply {
                        put("id", msg.id)
                        put("role", msg.role)
                        put("text", msg.text)
                        put("thinking", msg.thinking)
                        put("timestamp", msg.timestamp)
                        put("modelLabel", msg.modelLabel)
                        put("isError", msg.isError)
                    }
                )
            }
            arr.put(
                JSONObject().apply {
                    put("id", session.id)
                    put("title", session.title)
                    put("isPinned", session.isPinned)
                    put("updatedAt", session.updatedAt)
                    put("messages", msgArr)
                }
            )
        }
        prefs.edit().putString(KEY_SESSIONS, arr.toString()).apply()
    }

    fun loadCodeFiles(): List<CodeArtifactFile> {
        val raw = prefs.getString(KEY_CODE_FILES, null)
        if (raw.isNullOrBlank()) return defaultCodeFiles()
        return try {
            val arr = JSONArray(raw)
            val files = mutableListOf<CodeArtifactFile>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                files.add(
                    CodeArtifactFile(
                        id = obj.optString("id", "file_$i"),
                        fileName = obj.optString("fileName", "index.html"),
                        language = obj.optString("language", "html"),
                        content = obj.optString("content", ""),
                        updatedAt = obj.optLong("updatedAt", System.currentTimeMillis())
                    )
                )
            }
            if (files.isEmpty()) defaultCodeFiles() else files
        } catch (_: Throwable) {
            defaultCodeFiles()
        }
    }

    fun saveCodeFiles(files: List<CodeArtifactFile>) {
        val arr = JSONArray()
        files.forEach { file ->
            arr.put(
                JSONObject().apply {
                    put("id", file.id)
                    put("fileName", file.fileName)
                    put("language", file.language)
                    put("content", file.content)
                    put("updatedAt", file.updatedAt)
                }
            )
        }
        prefs.edit().putString(KEY_CODE_FILES, arr.toString()).apply()
    }

    fun loadNotes(): List<NotebookNote> {
        val raw = prefs.getString(KEY_NOTES, null)
        if (raw.isNullOrBlank()) return defaultNotes()
        return try {
            val arr = JSONArray(raw)
            val notes = mutableListOf<NotebookNote>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                notes.add(
                    NotebookNote(
                        id = obj.optString("id", "note_$i"),
                        title = obj.optString("title", "Untitled"),
                        content = obj.optString("content", ""),
                        tag = obj.optString("tag", "General"),
                        isPinned = obj.optBoolean("isPinned", false),
                        updatedAt = obj.optLong("updatedAt", System.currentTimeMillis())
                    )
                )
            }
            notes
        } catch (_: Throwable) {
            defaultNotes()
        }
    }

    fun saveNotes(notes: List<NotebookNote>) {
        val arr = JSONArray()
        notes.forEach { note ->
            arr.put(
                JSONObject().apply {
                    put("id", note.id)
                    put("title", note.title)
                    put("content", note.content)
                    put("tag", note.tag)
                    put("isPinned", note.isPinned)
                    put("updatedAt", note.updatedAt)
                }
            )
        }
        prefs.edit().putString(KEY_NOTES, arr.toString()).apply()
    }

    fun loadMemories(): List<MemoryFact> {
        val raw = prefs.getString(KEY_MEMORIES, null)
        if (raw.isNullOrBlank()) {
            return listOf(
                MemoryFact(
                    id = "mem_1",
                    content = "ইউজার বাংলা এবং ইংরেজি উভয় ভাষায় স্পষ্ট ও সরাসরি উত্তর পছন্দ করেন।",
                    source = "System Default"
                )
            )
        }
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<MemoryFact>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    MemoryFact(
                        id = obj.optString("id", "mem_$i"),
                        content = obj.optString("content", ""),
                        source = obj.optString("source", "Chat"),
                        createdAt = obj.optLong("createdAt", System.currentTimeMillis())
                    )
                )
            }
            list
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun saveMemories(memories: List<MemoryFact>) {
        val arr = JSONArray()
        memories.forEach { mem ->
            arr.put(
                JSONObject().apply {
                    put("id", mem.id)
                    put("content", mem.content)
                    put("source", mem.source)
                    put("createdAt", mem.createdAt)
                }
            )
        }
        prefs.edit().putString(KEY_MEMORIES, arr.toString()).apply()
    }

    private fun createDefaultSession(): ChatSession {
        return ChatSession(
            id = "session_default",
            title = "নতুন কথোপকথন",
            messages = emptyList(),
            isPinned = true
        )
    }

    private fun defaultCodeFiles(): List<CodeArtifactFile> {
        val sampleHtml = """
<!DOCTYPE html>
<html lang="bn">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>SMFTA AI Pro Live Artifact</title>
  <style>
    body {
      margin: 0;
      font-family: system-ui, -apple-system, sans-serif;
      background: #0f172a;
      color: #f8fafc;
      display: flex;
      align-items: center;
      justify-content: center;
      min-height: 100vh;
      padding: 20px;
    }
    .card {
      background: #1e293b;
      border: 1px solid #334155;
      border-radius: 16px;
      padding: 24px;
      max-width: 420px;
      width: 100%;
      box-shadow: 0 12px 32px rgba(0,0,0,0.35);
      text-align: center;
    }
    .badge {
      display: inline-block;
      background: rgba(99, 102, 241, 0.2);
      color: #818cf8;
      border: 1px solid rgba(99, 102, 241, 0.45);
      padding: 4px 12px;
      border-radius: 999px;
      font-size: 12px;
      font-weight: 600;
      margin-bottom: 12px;
    }
    button {
      background: #6366f1;
      color: white;
      border: none;
      padding: 10px 18px;
      border-radius: 10px;
      font-weight: 600;
      cursor: pointer;
      margin-top: 14px;
    }
  </style>
</head>
<body>
  <div class="card">
    <span class="badge">SMFTA Native Code Studio</span>
    <h2>লাইভ প্রিভিউ ক্যানভাস</h2>
    <p id="status">যেকোনো HTML, CSS, JS বা Kotlin কোড এখানে এডিট ও রান করুন।</p>
    <button onclick="document.getElementById('status').innerText = 'নেটিভ ইঞ্জিন সফলভাবে কাজ করছে! 🚀'">
      টেস্ট ইন্টারঅ্যাকশন
    </button>
  </div>
</body>
</html>
        """.trimIndent()

        val sampleKotlin = """
package com.smfta.aipro.sample

// SMFTA AI Pro — Native Kotlin Coroutine Showcase
suspend fun calculateNeuralScore(inputs: List<Double>): Double {
    return inputs.fold(0.0) { acc, value -> acc + (value * 1.618) }
}
        """.trimIndent()

        return listOf(
            CodeArtifactFile(
                id = "file_index_html",
                fileName = "index.html",
                language = "html",
                content = sampleHtml
            ),
            CodeArtifactFile(
                id = "file_sample_kt",
                fileName = "NeuralEngine.kt",
                language = "kotlin",
                content = sampleKotlin
            )
        )
    }

    private fun defaultNotes(): List<NotebookNote> {
        return listOf(
            NotebookNote(
                id = "note_welcome",
                title = "SMFTA AI Pro নেটিভ অ্যান্ড্রয়েড গাইড",
                content = "• চ্যাট ট্যাব থেকে সরাসরি বাংলা বা ইংরেজিতে প্রশ্ন করুন।\n• কোড ল্যাব ট্যাবে যেকোনো কোড এডিট ও লাইভ HTML প্রিভিউ দেখুন।\n• সেটিংস থেকে Gemini, Groq বা Custom API কী যুক্ত করে লাইভ সংযোগ পরীক্ষা করুন।",
                tag = "Guide",
                isPinned = true
            )
        )
    }

    companion object {
        private const val KEY_SETTINGS = "settings_json"
        private const val KEY_PROFILES = "profiles_json"
        private const val KEY_SESSIONS = "sessions_json"
        private const val KEY_CODE_FILES = "code_files_json"
        private const val KEY_NOTES = "notes_json"
        private const val KEY_MEMORIES = "memories_json"
    }
}
