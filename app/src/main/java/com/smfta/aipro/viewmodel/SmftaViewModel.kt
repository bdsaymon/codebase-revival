package com.smfta.aipro.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.smfta.aipro.data.SmftaLocalStore
import com.smfta.aipro.model.AccentOption
import com.smfta.aipro.model.ChatMessage
import com.smfta.aipro.model.ChatSession
import com.smfta.aipro.model.CodeArtifactFile
import com.smfta.aipro.model.ExtractedCodeBlock
import com.smfta.aipro.model.MemoryFact
import com.smfta.aipro.model.NotebookNote
import com.smfta.aipro.model.ProviderProfile
import com.smfta.aipro.model.ProviderTestResult
import com.smfta.aipro.model.SmftaSettings
import com.smfta.aipro.model.SmftaTab
import com.smfta.aipro.model.SmftaTierMode
import com.smfta.aipro.network.SmftaAiClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SmftaUiState(
    val activeTab: SmftaTab = SmftaTab.CHAT,
    val settings: SmftaSettings = SmftaSettings(),
    val profiles: List<ProviderProfile> = emptyList(),
    val sessions: List<ChatSession> = emptyList(),
    val activeSessionId: String = "",
    val isGenerating: Boolean = false,
    val codeFiles: List<CodeArtifactFile> = emptyList(),
    val activeCodeFileId: String = "",
    val showLiveHtmlPreview: Boolean = false,
    val notes: List<NotebookNote> = emptyList(),
    val memories: List<MemoryFact> = emptyList(),
    val isTestingProvider: Boolean = false,
    val providerTestResult: ProviderTestResult? = null,
    val statusBanner: String? = null
) {
    val activeProfile: ProviderProfile
        get() = profiles.firstOrNull { it.id == settings.activeProfileId }
            ?: profiles.firstOrNull()
            ?: ProviderProfile(
                id = "builtin_default",
                name = "SMFTA Built-in Cloud",
                type = com.smfta.aipro.model.ProviderType.SMFTA_BUILTIN
            )

    val activeSession: ChatSession?
        get() = sessions.firstOrNull { it.id == activeSessionId } ?: sessions.firstOrNull()

    val activeCodeFile: CodeArtifactFile?
        get() = codeFiles.firstOrNull { it.id == activeCodeFileId } ?: codeFiles.firstOrNull()

    val accentOption: AccentOption
        get() = AccentOption.fromId(settings.accentId)
}

class SmftaViewModel(application: Application) : AndroidViewModel(application) {

    private val store = SmftaLocalStore(application.applicationContext)
    private var activeGenerationJob: Job? = null

    private val _uiState = MutableStateFlow(loadInitialState())
    val uiState: StateFlow<SmftaUiState> = _uiState.asStateFlow()

    private fun loadInitialState(): SmftaUiState {
        val settings = store.loadSettings()
        val profiles = store.loadProfiles()
        val sessions = store.loadSessions()
        val codeFiles = store.loadCodeFiles()
        val notes = store.loadNotes()
        val memories = store.loadMemories()

        return SmftaUiState(
            activeTab = SmftaTab.CHAT,
            settings = settings,
            profiles = profiles,
            sessions = sessions,
            activeSessionId = sessions.firstOrNull()?.id.orEmpty(),
            codeFiles = codeFiles,
            activeCodeFileId = codeFiles.firstOrNull()?.id.orEmpty(),
            notes = notes,
            memories = memories
        )
    }

    fun selectTab(tab: SmftaTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun dismissBanner() {
        _uiState.update { it.copy(statusBanner = null) }
    }

    fun setTierMode(mode: SmftaTierMode) {
        updateSettings { it.copy(tierMode = mode) }
    }

    fun setAccent(accent: AccentOption) {
        updateSettings { it.copy(accentId = accent.id) }
    }

    fun setReplyLang(lang: String) {
        updateSettings { it.copy(replyLang = lang) }
    }

    fun setShowThinking(enabled: Boolean) {
        updateSettings { it.copy(showThinking = enabled) }
    }

    fun setAutoSpeakReplies(enabled: Boolean) {
        updateSettings { it.copy(autoSpeakReplies = enabled) }
    }

    fun setMemoryEnabled(enabled: Boolean) {
        updateSettings { it.copy(memoryEnabled = enabled) }
    }

    fun setCustomSystemPrompt(prompt: String) {
        updateSettings { it.copy(customSystemPrompt = prompt) }
    }

    fun setBackgroundAssistantEnabled(enabled: Boolean) {
        updateSettings { it.copy(backgroundAssistantEnabled = enabled) }
        com.smfta.aipro.service.SmftaBackgroundAssistantService.syncServiceLifecycle(
            getApplication<Application>().applicationContext
        )
    }

    fun setWakeWordEnabled(enabled: Boolean) {
        updateSettings { it.copy(wakeWordEnabled = enabled) }
        com.smfta.aipro.service.SmftaBackgroundAssistantService.syncServiceLifecycle(
            getApplication<Application>().applicationContext
        )
    }

    fun setSmftWakeWordEnabled(enabled: Boolean) {
        updateSettings { it.copy(smftWakeWordEnabled = enabled) }
        com.smfta.aipro.service.SmftaBackgroundAssistantService.syncServiceLifecycle(
            getApplication<Application>().applicationContext
        )
    }

    fun setMyAgentWakeWordEnabled(enabled: Boolean) {
        updateSettings { it.copy(myAgentWakeWordEnabled = enabled) }
        com.smfta.aipro.service.SmftaBackgroundAssistantService.syncServiceLifecycle(
            getApplication<Application>().applicationContext
        )
    }

    fun setVoiceResponseEnabled(enabled: Boolean) {
        updateSettings { it.copy(voiceResponseEnabled = enabled, autoSpeakReplies = enabled) }
        com.smfta.aipro.service.SmftaBackgroundAssistantService.syncServiceLifecycle(
            getApplication<Application>().applicationContext
        )
    }

    fun selectProviderProfile(profileId: String) {
        _uiState.update { it.copy(providerTestResult = null) }
        updateSettings { it.copy(activeProfileId = profileId) }
    }

    fun saveProviderProfile(updated: ProviderProfile) {
        val current = _uiState.value.profiles.toMutableList()
        val idx = current.indexOfFirst { it.id == updated.id }
        if (idx >= 0) {
            current[idx] = updated
        } else {
            current.add(updated)
        }
        store.saveProfiles(current)
        _uiState.update {
            it.copy(
                profiles = current,
                statusBanner = "${updated.name} সংরক্ষণ করা হয়েছে"
            )
        }
    }

    fun testActiveProvider() {
        val profile = _uiState.value.activeProfile
        _uiState.update { it.copy(isTestingProvider = true, providerTestResult = null) }
        viewModelScope.launch {
            val result = SmftaAiClient.testProviderConnection(profile)
            _uiState.update {
                it.copy(
                    isTestingProvider = false,
                    providerTestResult = result
                )
            }
        }
    }

    fun createNewSession() {
        stopGeneration()
        val newSession = ChatSession(
            id = "session_${System.currentTimeMillis()}",
            title = "নতুন কথোপকথন",
            messages = emptyList(),
            isPinned = false
        )
        val updated = listOf(newSession) + _uiState.value.sessions
        store.saveSessions(updated)
        _uiState.update {
            it.copy(
                sessions = updated,
                activeSessionId = newSession.id,
                activeTab = SmftaTab.CHAT
            )
        }
    }

    fun selectSession(sessionId: String) {
        _uiState.update { it.copy(activeSessionId = sessionId) }
    }

    fun togglePinSession(sessionId: String) {
        val updated = _uiState.value.sessions.map { s ->
            if (s.id == sessionId) s.copy(isPinned = !s.isPinned) else s
        }.sortedWith(compareByDescending<ChatSession> { it.isPinned }.thenByDescending { it.updatedAt })
        store.saveSessions(updated)
        _uiState.update { it.copy(sessions = updated) }
    }

    fun deleteSession(sessionId: String) {
        val remaining = _uiState.value.sessions.filterNot { it.id == sessionId }
        val finalSessions = if (remaining.isEmpty()) {
            listOf(
                ChatSession(
                    id = "session_${System.currentTimeMillis()}",
                    title = "নতুন কথোপকথন",
                    messages = emptyList()
                )
            )
        } else {
            remaining
        }
        store.saveSessions(finalSessions)
        _uiState.update { state ->
            val nextActive = if (state.activeSessionId == sessionId) {
                finalSessions.first().id
            } else {
                state.activeSessionId
            }
            state.copy(sessions = finalSessions, activeSessionId = nextActive)
        }
    }

    fun stopGeneration() {
        activeGenerationJob?.cancel()
        activeGenerationJob = null
        _uiState.update { state ->
            val updatedSessions = state.sessions.map { s ->
                if (s.id == state.activeSessionId) {
                    s.copy(messages = s.messages.map { m -> m.copy(isStreaming = false) })
                } else {
                    s
                }
            }
            state.copy(isGenerating = false, sessions = updatedSessions)
        }
    }

    fun sendMessage(
        userText: String,
        onCompletedReplyForSpeech: ((String) -> Unit)? = null
    ) {
        val cleanPrompt = userText.trim()
        if (cleanPrompt.isEmpty() || _uiState.value.isGenerating) return

        val stateSnapshot = _uiState.value
        val currentSession = stateSnapshot.activeSession ?: return
        val activeProfile = stateSnapshot.activeProfile
        val tierTitle = stateSnapshot.settings.tierMode.title
        val modelBadge = "$tierTitle • ${activeProfile.model.ifBlank { activeProfile.type.defaultModel }}"

        val userMsg = ChatMessage(
            id = "msg_u_${System.currentTimeMillis()}",
            role = "user",
            text = cleanPrompt
        )
        val aiMsgId = "msg_a_${System.currentTimeMillis() + 1}"
        val placeholderAiMsg = ChatMessage(
            id = aiMsgId,
            role = "ai",
            text = "",
            thinking = "",
            modelLabel = modelBadge,
            isStreaming = true
        )

        val updatedTitle = if (currentSession.messages.isEmpty()) {
            cleanPrompt.take(36).ifBlank { "নতুন কথোপকথন" }
        } else {
            currentSession.title
        }

        val historyWithUser = currentSession.messages + userMsg
        val messagesWithPlaceholder = historyWithUser + placeholderAiMsg

        updateSessionMessages(
            sessionId = currentSession.id,
            newTitle = updatedTitle,
            messages = messagesWithPlaceholder,
            persist = false
        )
        _uiState.update { it.copy(isGenerating = true) }

        activeGenerationJob = viewModelScope.launch {
            try {
                val parsed = SmftaAiClient.streamChatCompletion(
                    profile = activeProfile,
                    settings = _uiState.value.settings,
                    history = historyWithUser,
                    memories = _uiState.value.memories,
                    onChunk = { visibleText, thinkingText ->
                        val updatedList = historyWithUser + placeholderAiMsg.copy(
                            text = visibleText,
                            thinking = thinkingText,
                            isStreaming = true
                        )
                        updateSessionMessages(
                            sessionId = currentSession.id,
                            newTitle = updatedTitle,
                            messages = updatedList,
                            persist = false
                        )
                    }
                )

                val finalAiMsg = placeholderAiMsg.copy(
                    text = parsed.cleanText,
                    thinking = parsed.thinkingText,
                    isStreaming = false,
                    isError = false
                )
                val finalMessages = historyWithUser + finalAiMsg
                updateSessionMessages(
                    sessionId = currentSession.id,
                    newTitle = updatedTitle,
                    messages = finalMessages,
                    persist = true
                )

                if (parsed.extractedMemories.isNotEmpty()) {
                    parsed.extractedMemories.forEach { fact ->
                        addMemoryFact(fact, source = "Auto-Memory")
                    }
                }

                if (_uiState.value.settings.autoSpeakReplies && parsed.cleanText.isNotBlank()) {
                    onCompletedReplyForSpeech?.invoke(parsed.cleanText)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val errMsg = placeholderAiMsg.copy(
                    text = "⚠️ ত্রুটি: ${e.message ?: "উত্তর লোড করা যায়নি।"}",
                    isStreaming = false,
                    isError = true
                )
                updateSessionMessages(
                    sessionId = currentSession.id,
                    newTitle = updatedTitle,
                    messages = historyWithUser + errMsg,
                    persist = true
                )
            } finally {
                _uiState.update { it.copy(isGenerating = false) }
            }
        }
    }

    fun openCodeBlockInStudio(block: ExtractedCodeBlock, previewImmediately: Boolean) {
        val existing = _uiState.value.codeFiles.toMutableList()
        val matchIdx = existing.indexOfFirst {
            it.fileName.equals(block.suggestedFileName, ignoreCase = true)
        }
        val targetId: String
        if (matchIdx >= 0) {
            val updatedFile = existing[matchIdx].copy(
                content = block.code,
                language = block.language,
                updatedAt = System.currentTimeMillis()
            )
            existing[matchIdx] = updatedFile
            targetId = updatedFile.id
        } else {
            val newFile = CodeArtifactFile(
                id = "file_${System.currentTimeMillis()}",
                fileName = block.suggestedFileName,
                language = block.language,
                content = block.code
            )
            existing.add(0, newFile)
            targetId = newFile.id
        }
        store.saveCodeFiles(existing)
        _uiState.update {
            it.copy(
                codeFiles = existing,
                activeCodeFileId = targetId,
                showLiveHtmlPreview = previewImmediately,
                activeTab = SmftaTab.CODE_STUDIO
            )
        }
    }

    fun selectCodeFile(fileId: String) {
        _uiState.update { it.copy(activeCodeFileId = fileId) }
    }

    fun updateActiveCodeContent(newContent: String) {
        val activeId = _uiState.value.activeCodeFile?.id ?: return
        val updated = _uiState.value.codeFiles.map { file ->
            if (file.id == activeId) {
                file.copy(content = newContent, updatedAt = System.currentTimeMillis())
            } else {
                file
            }
        }
        store.saveCodeFiles(updated)
        _uiState.update { it.copy(codeFiles = updated) }
    }

    fun createCodeFile(fileName: String, language: String, initialContent: String = "") {
        val cleanName = fileName.trim().ifEmpty { "untitled.kt" }
        val newFile = CodeArtifactFile(
            id = "file_${System.currentTimeMillis()}",
            fileName = cleanName,
            language = language,
            content = initialContent
        )
        val updated = listOf(newFile) + _uiState.value.codeFiles
        store.saveCodeFiles(updated)
        _uiState.update {
            it.copy(
                codeFiles = updated,
                activeCodeFileId = newFile.id,
                showLiveHtmlPreview = false
            )
        }
    }

    fun deleteCodeFile(fileId: String) {
        val remaining = _uiState.value.codeFiles.filterNot { it.id == fileId }
        if (remaining.isEmpty()) return
        store.saveCodeFiles(remaining)
        _uiState.update {
            it.copy(
                codeFiles = remaining,
                activeCodeFileId = remaining.first().id
            )
        }
    }

    fun toggleLiveHtmlPreview(show: Boolean) {
        _uiState.update { it.copy(showLiveHtmlPreview = show) }
    }

    fun generateCodeInStudio(instruction: String) {
        val prompt = instruction.trim()
        if (prompt.isEmpty() || _uiState.value.isGenerating) return
        val activeFile = _uiState.value.activeCodeFile ?: return

        _uiState.update { it.copy(isGenerating = true, statusBanner = "AI কোড জেনারেট করছে...") }

        viewModelScope.launch {
            try {
                val aiPrompt = buildString {
                    append("Update or generate complete code for file `${activeFile.fileName}` (${activeFile.language}).\n")
                    append("User instruction: $prompt\n")
                    if (activeFile.content.isNotBlank()) {
                        append("\nCurrent file content:\n```\n${activeFile.content}\n```\n")
                    }
                    append("\nReply ONLY with the complete updated code inside a single fenced code block.")
                }

                val parsed = SmftaAiClient.streamChatCompletion(
                    profile = _uiState.value.activeProfile,
                    settings = _uiState.value.settings,
                    history = listOf(
                        ChatMessage(id = "code_gen", role = "user", text = aiPrompt)
                    ),
                    memories = _uiState.value.memories,
                    onChunk = { _, _ -> }
                )

                val codeBlock = SmftaAiClient.extractCodeBlocks(parsed.cleanText).firstOrNull()
                val newCode = codeBlock?.code ?: parsed.cleanText
                updateActiveCodeContent(newCode)
                _uiState.update {
                    it.copy(
                        isGenerating = false,
                        statusBanner = "${activeFile.fileName} সফলভাবে আপডেট হয়েছে!"
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _uiState.update {
                    it.copy(
                        isGenerating = false,
                        statusBanner = "কোড জেনারেশন ব্যর্থ: ${e.message}"
                    )
                }
            }
        }
    }

    fun addOrUpdateNote(id: String?, title: String, content: String, tag: String) {
        val cleanTitle = title.trim().ifEmpty { "নতুন নোট" }
        val existing = _uiState.value.notes.toMutableList()
        if (id != null) {
            val idx = existing.indexOfFirst { it.id == id }
            if (idx >= 0) {
                existing[idx] = existing[idx].copy(
                    title = cleanTitle,
                    content = content,
                    tag = tag.ifBlank { "General" },
                    updatedAt = System.currentTimeMillis()
                )
            }
        } else {
            existing.add(
                0,
                NotebookNote(
                    id = "note_${System.currentTimeMillis()}",
                    title = cleanTitle,
                    content = content,
                    tag = tag.ifBlank { "General" }
                )
            )
        }
        store.saveNotes(existing)
        _uiState.update { it.copy(notes = existing) }
    }

    fun deleteNote(noteId: String) {
        val updated = _uiState.value.notes.filterNot { it.id == noteId }
        store.saveNotes(updated)
        _uiState.update { it.copy(notes = updated) }
    }

    fun addMemoryFact(content: String, source: String = "Manual") {
        val clean = content.trim()
        if (clean.isEmpty()) return
        val current = _uiState.value.memories
        if (current.any { it.content.equals(clean, ignoreCase = true) }) return
        val updated = listOf(
            MemoryFact(
                id = "mem_${System.currentTimeMillis()}",
                content = clean,
                source = source
            )
        ) + current
        store.saveMemories(updated)
        _uiState.update { it.copy(memories = updated) }
    }

    fun deleteMemoryFact(memoryId: String) {
        val updated = _uiState.value.memories.filterNot { it.id == memoryId }
        store.saveMemories(updated)
        _uiState.update { it.copy(memories = updated) }
    }

    private fun updateSettings(transform: (SmftaSettings) -> SmftaSettings) {
        val next = transform(_uiState.value.settings)
        store.saveSettings(next)
        _uiState.update { it.copy(settings = next) }
    }

    private fun updateSessionMessages(
        sessionId: String,
        newTitle: String,
        messages: List<ChatMessage>,
        persist: Boolean
    ) {
        val updatedSessions = _uiState.value.sessions.map { session ->
            if (session.id == sessionId) {
                session.copy(
                    title = newTitle,
                    messages = messages,
                    updatedAt = System.currentTimeMillis()
                )
            } else {
                session
            }
        }
        if (persist) {
            store.saveSessions(updatedSessions)
        }
        _uiState.update { it.copy(sessions = updatedSessions) }
    }
}
