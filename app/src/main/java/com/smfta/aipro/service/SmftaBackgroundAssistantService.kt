package com.smfta.aipro.service

import android.Manifest
import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.smfta.aipro.MainActivity
import com.smfta.aipro.R
import com.smfta.aipro.data.SmftaLocalStore
import com.smfta.aipro.model.ChatMessage
import com.smfta.aipro.network.SmftaAiClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.Locale

class SmftaBackgroundAssistantService : Service(), TextToSpeech.OnInitListener {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var store: SmftaLocalStore
    private var receiverRegistered = false

    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    @Volatile
    private var ttsReady = false
    @Volatile
    private var isSpeaking = false
    @Volatile
    private var isListening = false
    @Volatile
    private var awaitingFollowUpForWakeWord: String? = null
    private var followUpExpiresAt: Long = 0L
    @Volatile
    private var lastPartialCandidates: List<String> = emptyList()
    @Volatile
    private var pendingUtterance: Pair<String, String>? = null

    // WebView active STT session state (when user taps Mic or opens Direct Live Voice in the Web UI)
    @Volatile
    private var webSttActive = false
    @Volatile
    private var webSttLang = "bn-BD"
    @Volatile
    private var webSttContinuous = false
    @Volatile
    private var webSttInterimResults = true

    private val unlockAndScreenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (action == Intent.ACTION_USER_PRESENT || action == Intent.ACTION_SCREEN_ON) {
                val settings = store.loadSettings()
                if (settings.backgroundAssistantEnabled && settings.wakeWordEnabled) {
                    serviceState = "running_listening"
                    updateForegroundNotification()
                    if (!webSttActive) {
                        scheduleListeningRestart(150L)
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        store = SmftaLocalStore(applicationContext)

        if (!hasMicPermission()) {
            isServiceRunning = false
            serviceState = "awaiting_mic_permission"
            lastLifecycleBlockReason = "Microphone permission (RECORD_AUDIO) not granted"
            stopSelf()
            return
        }

        isServiceRunning = true
        serviceState = "running_standby"
        lastLifecycleBlockReason = null

        createNotificationChannel()
        if (!startForegroundWithMicrophoneType(buildForegroundNotification())) {
            isServiceRunning = false
            serviceState = "awaiting_foreground_or_accessibility"
            stopSelf()
            return
        }

        try {
            tts = TextToSpeech(applicationContext, this)
        } catch (_: Throwable) {
            ttsReady = false
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(unlockAndScreenReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(unlockAndScreenReceiver, filter)
            }
            receiverRegistered = true
        } catch (_: Throwable) {
            receiverRegistered = false
        }

        scheduleListeningRestart(250L)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action.orEmpty()
        if (action == ACTION_STOP_BACKGROUND_AGENT) {
            stopSelf()
            return START_NOT_STICKY
        }

        val settings = store.loadSettings()
        if (!settings.backgroundAssistantEnabled) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (!hasMicPermission()) {
            serviceState = "awaiting_mic_permission"
            lastLifecycleBlockReason = "Microphone permission (RECORD_AUDIO) not granted"
            stopSelf()
            return START_NOT_STICKY
        }

        updateForegroundNotification()
        if (webSttActive) {
            if (!isListening && !isSpeaking) {
                startWebSpeechRecognitionInternal()
            }
            return START_STICKY
        }

        if (
            action == ACTION_UNLOCK_READY ||
            action == ACTION_RELOAD_CONFIG ||
            action == ACTION_ACCESSIBILITY_CONNECTED ||
            action == ACTION_BOOT_READY
        ) {
            scheduleListeningRestart(120L)
        } else if (!isListening && !isSpeaking) {
            scheduleListeningRestart(200L)
        }

        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onInit(status: Int) {
        ttsReady = (status == TextToSpeech.SUCCESS)
        if (ttsReady) {
            try {
                tts?.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
            } catch (_: Throwable) {
                // Ignore on older platforms
            }
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    isSpeaking = true
                    emitWebTtsEvent("start", utteranceId)
                }

                override fun onDone(utteranceId: String?) {
                    isSpeaking = false
                    emitWebTtsEvent("end", utteranceId)
                    serviceState = "running_listening"
                    if (webSttActive) {
                        mainHandler.postDelayed({ startWebSpeechRecognitionInternal() }, 180L)
                    } else {
                        scheduleListeningRestart(250L)
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    isSpeaking = false
                    emitWebTtsEvent("error", utteranceId)
                    serviceState = "running_listening"
                    if (webSttActive) {
                        mainHandler.postDelayed({ startWebSpeechRecognitionInternal() }, 250L)
                    } else {
                        scheduleListeningRestart(350L)
                    }
                }
            })

            val queued = pendingUtterance
            pendingUtterance = null
            if (queued != null) {
                mainHandler.post {
                    speakInBackground(queued.first, queued.second)
                }
            }
        }
    }

    private fun emitWebTtsEvent(type: String, utteranceId: String?) {
        try {
            webTtsCallback?.invoke(
                JSONObject().apply {
                    put("type", type)
                    put("utteranceId", utteranceId.orEmpty())
                }.toString()
            )
        } catch (_: Throwable) {
            // Ignore
        }
    }

    private fun emitWebSpeechEvent(
        type: String,
        transcript: String = "",
        isFinal: Boolean = false,
        error: String = ""
    ) {
        try {
            webSpeechCallback?.invoke(
                JSONObject().apply {
                    put("type", type)
                    if (transcript.isNotEmpty()) put("transcript", transcript)
                    put("isFinal", isFinal)
                    if (error.isNotEmpty()) put("error", error)
                }.toString()
            )
        } catch (_: Throwable) {
            // Ignore
        }
    }

    private fun hasMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            applicationContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun scheduleListeningRestart(delayMs: Long) {
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.postDelayed(restartRunnable, delayMs)
    }

    private val restartRunnable = Runnable {
        if (webSttActive) {
            startWebSpeechRecognitionInternal()
        } else {
            startContinuousWakeWordListening()
        }
    }

    fun startWebSpeechSession(lang: String, continuous: Boolean, interimResults: Boolean) {
        mainHandler.removeCallbacks(restartRunnable)
        webSttActive = true
        webSttLang = lang.ifBlank { "bn-BD" }
        webSttContinuous = continuous
        webSttInterimResults = interimResults
        startWebSpeechRecognitionInternal()
    }

    fun stopWebSpeechSession(abort: Boolean) {
        val wasActive = webSttActive
        webSttActive = false
        mainHandler.removeCallbacks(restartRunnable)
        stopListeningInternal()
        if (wasActive) {
            emitWebSpeechEvent(if (abort) "abort" else "end")
        }
        scheduleListeningRestart(300L)
    }

    private fun startWebSpeechRecognitionInternal() {
        if (!webSttActive) return
        if (!hasMicPermission()) {
            webSttActive = false
            emitWebSpeechEvent("error", error = "not-allowed")
            emitWebSpeechEvent("end")
            return
        }
        if (isSpeaking) {
            try {
                tts?.stop()
            } catch (_: Throwable) {
                // Ignore
            }
            isSpeaking = false
        }

        try {
            if (!SpeechRecognizer.isRecognitionAvailable(applicationContext)) {
                webSttActive = false
                emitWebSpeechEvent("error", error = "service-not-allowed")
                emitWebSpeechEvent("end")
                return
            }

            if (speechRecognizer == null) {
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(applicationContext).apply {
                    setRecognitionListener(recognitionListener)
                }
            }

            val recIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, webSttLang)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, webSttLang)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            }

            lastPartialCandidates = emptyList()
            speechRecognizer?.cancel()
            speechRecognizer?.startListening(recIntent)
            isListening = true
            emitWebSpeechEvent("start")
        } catch (_: Throwable) {
            isListening = false
            webSttActive = false
            emitWebSpeechEvent("error", error = "audio-capture")
            emitWebSpeechEvent("end")
            scheduleListeningRestart(400L)
        }
    }

    private fun startContinuousWakeWordListening() {
        if (webSttActive) return
        val settings = store.loadSettings()
        if (!settings.backgroundAssistantEnabled) {
            stopListeningInternal()
            serviceState = "stopped"
            return
        }
        if (!settings.wakeWordEnabled || (!settings.smftWakeWordEnabled && !settings.myAgentWakeWordEnabled)) {
            stopListeningInternal()
            serviceState = "running_standby"
            updateForegroundNotification()
            return
        }
        if (!hasMicPermission()) {
            stopListeningInternal()
            serviceState = "running_standby"
            updateForegroundNotification()
            return
        }
        if (isSpeaking) return

        try {
            if (!SpeechRecognizer.isRecognitionAvailable(applicationContext)) {
                serviceState = "running_standby"
                return
            }

            if (speechRecognizer == null) {
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(applicationContext).apply {
                    setRecognitionListener(recognitionListener)
                }
            }

            val inFollowUp =
                awaitingFollowUpForWakeWord != null && System.currentTimeMillis() <= followUpExpiresAt
            val langTag = when {
                settings.replyLang == "en" -> "en-US"
                settings.replyLang == "bn" -> "bn-BD"
                inFollowUp -> "bn-BD"
                else -> "en-US"
            }

            val recIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, langTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, langTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            }

            lastPartialCandidates = emptyList()
            speechRecognizer?.cancel()
            speechRecognizer?.startListening(recIntent)
            isListening = true
            serviceState = "running_listening"
            updateForegroundNotification()
        } catch (_: Throwable) {
            isListening = false
            serviceState = "running_standby"
        }
    }

    private fun stopListeningInternal() {
        isListening = false
        try {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Throwable) {
            // Ignore
        }
        speechRecognizer = null
    }

    private val recognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            isListening = true
            serviceState = "running_listening"
        }

        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {
            isListening = false
        }

        override fun onError(error: Int) {
            isListening = false
            val partials = lastPartialCandidates
            lastPartialCandidates = emptyList()

            if (webSttActive) {
                if (
                    (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) &&
                    partials.isNotEmpty()
                ) {
                    emitWebSpeechEvent("result", transcript = partials.first(), isFinal = true)
                    if (webSttContinuous && webSttActive) {
                        scheduleListeningRestart(220L)
                    } else {
                        webSttActive = false
                        emitWebSpeechEvent("end")
                        scheduleListeningRestart(350L)
                    }
                    return
                }

                if (
                    error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                    error == SpeechRecognizer.ERROR_CLIENT ||
                    error == SpeechRecognizer.ERROR_SERVER
                ) {
                    stopListeningInternal()
                }

                if (
                    webSttContinuous &&
                    webSttActive &&
                    (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                ) {
                    scheduleListeningRestart(250L)
                    return
                }

                val errCode = when (error) {
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "not-allowed"
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "network"
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "no-speech"
                    else -> "audio-capture"
                }
                webSttActive = false
                emitWebSpeechEvent("error", error = errCode)
                emitWebSpeechEvent("end")
                scheduleListeningRestart(400L)
                return
            }

            if (
                (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) &&
                partials.isNotEmpty()
            ) {
                handleRecognizedCandidates(partials)
                return
            }

            if (
                error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                error == SpeechRecognizer.ERROR_CLIENT ||
                error == SpeechRecognizer.ERROR_SERVER
            ) {
                stopListeningInternal()
            }

            val settings = store.loadSettings()
            if (settings.backgroundAssistantEnabled && settings.wakeWordEnabled && !isSpeaking) {
                scheduleListeningRestart(550L)
            }
        }

        override fun onResults(results: Bundle?) {
            isListening = false
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            val combined = (matches + lastPartialCandidates)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
            lastPartialCandidates = emptyList()

            if (webSttActive) {
                val best = combined.firstOrNull().orEmpty()
                if (best.isNotEmpty()) {
                    emitWebSpeechEvent("result", transcript = best, isFinal = true)
                }
                if (webSttContinuous && webSttActive) {
                    scheduleListeningRestart(200L)
                } else {
                    webSttActive = false
                    emitWebSpeechEvent("end")
                    scheduleListeningRestart(350L)
                }
                return
            }

            if (combined.isNotEmpty()) {
                handleRecognizedCandidates(combined)
            } else {
                scheduleListeningRestart(350L)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val partials = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                .orEmpty()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            if (partials.isNotEmpty()) {
                lastPartialCandidates = partials
                if (webSttActive && webSttInterimResults) {
                    emitWebSpeechEvent("result", transcript = partials.first(), isFinal = false)
                }
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    fun handleRecognizedSpeech(transcript: String) {
        handleRecognizedCandidates(listOf(transcript))
    }

    fun handleRecognizedCandidates(candidates: List<String>) {
        val settings = store.loadSettings()
        if (!settings.backgroundAssistantEnabled || !settings.wakeWordEnabled) {
            return
        }
        val cleanCandidates = candidates.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleanCandidates.isEmpty()) {
            scheduleListeningRestart(350L)
            return
        }

        val now = System.currentTimeMillis()
        val activeFollowUpWake = awaitingFollowUpForWakeWord
        if (activeFollowUpWake != null && now <= followUpExpiresAt) {
            awaitingFollowUpForWakeWord = null
            followUpExpiresAt = 0L
            lastWakeWordDetected = activeFollowUpWake
            val nestedMatch = SmftaWakeWordMatcher.matchCandidates(cleanCandidates, settings)
            val followUpCmd = if (nestedMatch.matched && nestedMatch.commandAfterWakeWord.isNotBlank()) {
                nestedMatch.commandAfterWakeWord
            } else {
                cleanCandidates.first()
            }
            processBackgroundUserCommand(activeFollowUpWake, followUpCmd)
            return
        }

        val match = SmftaWakeWordMatcher.matchCandidates(cleanCandidates, settings)
        if (!match.matched || match.wakeWord == null) {
            scheduleListeningRestart(300L)
            return
        }

        val detectedWake = match.wakeWord
        lastWakeWordDetected = detectedWake
        updateForegroundNotification()
        showWakeFeedbackToast("🎤 $detectedWake সক্রিয় হয়েছে")

        if (match.commandAfterWakeWord.isNotBlank()) {
            processBackgroundUserCommand(detectedWake, match.commandAfterWakeWord)
        } else {
            // Wake word spoken alone ("Hello SMFT" / "Hello My Agent"): enter 15s command window and respond out loud
            awaitingFollowUpForWakeWord = detectedWake
            followUpExpiresAt = System.currentTimeMillis() + 15_000L

            if (MainActivity.isActivityVisible) {
                webWakeCallback?.invoke(
                    JSONObject().apply {
                        put("wakeWord", detectedWake)
                        put("command", "")
                        put("fullTranscript", match.normalizedTranscript)
                        put("spokenByNativeService", true)
                    }.toString()
                )
            }

            if (settings.voiceResponseEnabled) {
                val greeting = if (settings.replyLang == "en") {
                    "Yes, $detectedWake is ready. How can I help?"
                } else {
                    "জি বলুন, আমি শুনছি। কী করতে পারি?"
                }
                speakInBackground(greeting, if (settings.replyLang == "en") "en-US" else "bn-BD")
            } else {
                scheduleListeningRestart(250L)
            }
        }
    }

    private fun showWakeFeedbackToast(msg: String) {
        mainHandler.post {
            try {
                Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
            } catch (_: Throwable) {
                // Ignore
            }
        }
    }

    private fun processBackgroundUserCommand(wakeWord: String, userCommand: String) {
        serviceState = "responding"
        updateForegroundNotification()

        // 1. If WebView is active in the foreground, forward to it so live UI and Web AI Engine handle the turn
        val forwardedToWeb = if (MainActivity.isActivityVisible) {
            webWakeCallback?.invoke(
                JSONObject().apply {
                    put("wakeWord", wakeWord)
                    put("command", userCommand)
                    put("fullTranscript", "$wakeWord $userCommand")
                }.toString()
            ) ?: false
        } else {
            false
        }

        if (forwardedToWeb) {
            scheduleListeningRestart(1200L)
            return
        }

        // 2. Execute in background via the synced SMFTA AI Engine and Accessibility Service on IO dispatcher
        serviceScope.launch {
            val directAction = SmftaWakeWordMatcher.inferDirectCommandFromSpeech(userCommand)
            var initialActionFeedback = ""
            if (directAction != null) {
                val actionRes = withContext(Dispatchers.IO) {
                    SmftaAccessibilityService.executeCommand(applicationContext, directAction)
                }
                lastActionSummary = "${actionRes.optString("actionType")}: ${actionRes.optString("message")}"
                initialActionFeedback = "\n\n[ANDROID_ACTION_RESULT] $actionRes"
            }

            val settings = store.loadSettings()
            val profiles = store.loadProfiles()
            val activeProfile = profiles.firstOrNull { it.id == settings.activeProfileId }
                ?: profiles.first()
            val memories = store.loadMemories()
            val sessions = store.loadSessions().toMutableList()
            val targetSession = sessions.firstOrNull()

            val promptForAi = buildString {
                append(userCommand)
                if (initialActionFeedback.isNotBlank()) {
                    append(initialActionFeedback)
                }
                append(
                    "\n\n[Background Android Voice Mode: Keep your spoken answer clear and natural. " +
                        "If phone automation is needed, include ⟦ANDROID_ACTION:{\"type\":\"...\"}⟧.]"
                )
            }

            val userMsg = ChatMessage(
                id = "bg_u_${System.currentTimeMillis()}",
                role = "user",
                text = userCommand
            )
            val history = (targetSession?.messages.orEmpty() + userMsg.copy(text = promptForAi))

            try {
                val aiOutput = SmftaAiClient.streamChatCompletion(
                    profile = activeProfile,
                    settings = settings,
                    history = history,
                    memories = memories,
                    onChunk = { _, _ -> }
                )

                val (cleanReply, aiCommands) = SmftaWakeWordMatcher.extractAutomationDirectives(aiOutput.cleanText)
                val stepOutcomes = mutableListOf<String>()
                for (cmd in aiCommands) {
                    val res = withContext(Dispatchers.IO) {
                        SmftaAccessibilityService.executeCommand(applicationContext, cmd)
                    }
                    val summary = "${res.optString("actionType")}: ${res.optString("message")}"
                    lastActionSummary = summary
                    stepOutcomes.add(summary)
                }

                val finalReplyText = buildString {
                    append(cleanReply)
                    if (stepOutcomes.isNotEmpty() && cleanReply.isBlank()) {
                        append(stepOutcomes.joinToString(". "))
                    }
                }.ifBlank { "আপনার নির্দেশ সম্পন্ন হয়েছে।" }

                if (targetSession != null) {
                    val aiMsg = ChatMessage(
                        id = "bg_a_${System.currentTimeMillis()}",
                        role = "ai",
                        text = finalReplyText,
                        thinking = aiOutput.thinkingText
                    )
                    sessions[0] = targetSession.copy(
                        messages = targetSession.messages + userMsg + aiMsg,
                        updatedAt = System.currentTimeMillis()
                    )
                    store.saveSessions(sessions)
                }

                if (settings.voiceResponseEnabled) {
                    val hasBengali = finalReplyText.any { it in '\u0980'..'\u09FF' }
                    speakInBackground(finalReplyText, if (hasBengali) "bn-BD" else "en-US")
                } else {
                    serviceState = "running_listening"
                    scheduleListeningRestart(400L)
                }
            } catch (_: Throwable) {
                val fallbackSpeak = if (directAction != null && lastActionSummary != null) {
                    lastActionSummary.orEmpty()
                } else {
                    "জি বলুন, আমি আপনার কথা শুনেছি। ইন্টারনেট বা এপিআই সংযোগটি একবার যাচাই করুন।"
                }
                if (settings.voiceResponseEnabled && fallbackSpeak.isNotBlank()) {
                    speakInBackground(fallbackSpeak, "bn-BD")
                } else {
                    serviceState = "running_listening"
                    scheduleListeningRestart(800L)
                }
            }
        }
    }

    fun speakInBackground(text: String, langTag: String) {
        val clean = text.trim()
        if (clean.isEmpty()) {
            emitWebTtsEvent("end", "")
            scheduleListeningRestart(350L)
            return
        }
        val engine = tts
        if (!ttsReady || engine == null) {
            pendingUtterance = clean to langTag
            scheduleListeningRestart(1000L)
            return
        }
        try {
            stopListeningInternal()
            isSpeaking = true
            applyBestTtsLanguage(engine, langTag)
            engine.setSpeechRate(1.0f)
            val utteranceId = "smfta_bg_tts_${System.currentTimeMillis()}"
            val result = engine.speak(
                clean.take(3500),
                TextToSpeech.QUEUE_FLUSH,
                null,
                utteranceId
            )
            if (result == TextToSpeech.ERROR) {
                isSpeaking = false
                emitWebTtsEvent("error", utteranceId)
                scheduleListeningRestart(400L)
            }
        } catch (_: Throwable) {
            isSpeaking = false
            emitWebTtsEvent("error", "")
            scheduleListeningRestart(400L)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "SMFTA Background AI Agent",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Background wake-word detection (SMFT / My Agent) and voice assistant"
                setShowBadge(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.createNotificationChannel(channel)
        }
    }

    private fun buildForegroundNotification(): Notification {
        val settings = store.loadSettings()
        val activeNames = mutableListOf<String>()
        if (settings.wakeWordEnabled) {
            if (settings.smftWakeWordEnabled) activeNames.add("\"Hello SMFT\"")
            if (settings.myAgentWakeWordEnabled) activeNames.add("\"Hello My Agent\"")
        }
        val subtitle = if (!settings.wakeWordEnabled || activeNames.isEmpty()) {
            "Background Agent Standby (Wake Word OFF)"
        } else {
            "Ready · Say ${activeNames.joinToString(" or ")}"
        }

        val launchIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val contentIntent = PendingIntent.getActivity(applicationContext, 0, launchIntent, pendingFlags)

        return NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("SMFTA AI Pro — Background Agent")
            .setContentText(subtitle)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(contentIntent)
            .build()
    }

    private fun updateForegroundNotification() {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.notify(NOTIFICATION_ID, buildForegroundNotification())
        } catch (_: Throwable) {
            // Ignore
        }
    }

    private fun startForegroundWithMicrophoneType(notification: Notification): Boolean {
        if (!hasMicPermission()) {
            lastLifecycleBlockReason = "Microphone permission (RECORD_AUDIO) not granted"
            return false
        }
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (e: Throwable) {
            lastLifecycleBlockReason = "startForeground(MICROPHONE) blocked by OS: ${e.javaClass.simpleName}"
            false
        }
    }

    override fun onDestroy() {
        if (activeInstance === this) {
            activeInstance = null
        }
        isServiceRunning = false
        if (serviceState != "awaiting_mic_permission" && serviceState != "awaiting_foreground_or_accessibility") {
            serviceState = "stopped"
        }
        mainHandler.removeCallbacksAndMessages(null)
        serviceScope.cancel()
        stopListeningInternal()
        if (receiverRegistered) {
            try {
                unregisterReceiver(unlockAndScreenReceiver)
            } catch (_: Throwable) {
                // Ignore
            } finally {
                receiverRegistered = false
            }
        }
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Throwable) {
            // Ignore
        }
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "smfta_bg_agent_channel"
        const val NOTIFICATION_ID = 1901
        const val ACTION_START_BACKGROUND_AGENT = "com.smfta.aipro.action.START_BG_AGENT"
        const val ACTION_STOP_BACKGROUND_AGENT = "com.smfta.aipro.action.STOP_BG_AGENT"
        const val ACTION_UNLOCK_READY = "com.smfta.aipro.action.UNLOCK_READY"
        const val ACTION_RELOAD_CONFIG = "com.smfta.aipro.action.RELOAD_CONFIG"
        const val ACTION_ACCESSIBILITY_CONNECTED = "com.smfta.aipro.action.ACCESSIBILITY_CONNECTED"
        const val ACTION_BOOT_READY = "com.smfta.aipro.action.BOOT_READY"

        @Volatile
        var activeInstance: SmftaBackgroundAssistantService? = null
            internal set

        @Volatile
        var isServiceRunning: Boolean = false
            internal set

        @Volatile
        var serviceState: String = "stopped"
            internal set

        @Volatile
        var lastWakeWordDetected: String? = null

        @Volatile
        var lastActionSummary: String? = null

        @Volatile
        var lastLifecycleBlockReason: String? = null
            internal set

        @Volatile
        var webWakeCallback: ((String) -> Boolean)? = null

        @Volatile
        var webSpeechCallback: ((String) -> Unit)? = null

        @Volatile
        var webTtsCallback: ((String) -> Unit)? = null

        fun applyBestTtsLanguage(engine: TextToSpeech, preferredTag: String) {
            val candidates = listOf(
                Locale.forLanguageTag(preferredTag.ifBlank { "bn-BD" }),
                Locale.forLanguageTag("bn-BD"),
                Locale.forLanguageTag("bn-IN"),
                Locale.US,
                Locale.getDefault()
            )
            for (loc in candidates) {
                try {
                    val res = engine.setLanguage(loc)
                    if (res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED) {
                        return
                    }
                } catch (_: Throwable) {
                    // Try next locale
                }
            }
        }

        fun speakFromBridge(text: String, langTag: String): Boolean {
            val svc = activeInstance ?: return false
            svc.mainHandler.post {
                svc.speakInBackground(text, langTag)
            }
            return true
        }

        fun stopSpeechFromBridge() {
            val svc = activeInstance ?: return
            svc.mainHandler.post {
                try {
                    svc.tts?.stop()
                } catch (_: Throwable) {
                    // Ignore
                }
                svc.isSpeaking = false
                svc.emitWebTtsEvent("end", "")
                svc.scheduleListeningRestart(250L)
            }
        }

        fun startWebSpeechFromBridge(
            context: Context,
            lang: String,
            continuous: Boolean,
            interimResults: Boolean
        ): Boolean {
            if (!hasRecordAudioPermission(context)) return false
            val svc = activeInstance
            if (svc != null) {
                svc.mainHandler.post {
                    svc.startWebSpeechSession(lang, continuous, interimResults)
                }
                return true
            }
            syncServiceLifecycle(context)
            Handler(Looper.getMainLooper()).postDelayed({
                activeInstance?.startWebSpeechSession(lang, continuous, interimResults)
            }, 350L)
            return true
        }

        fun stopWebSpeechFromBridge(abort: Boolean = false) {
            val svc = activeInstance ?: return
            svc.mainHandler.post {
                svc.stopWebSpeechSession(abort)
            }
        }

        fun hasRecordAudioPermission(context: Context): Boolean {
            return ContextCompat.checkSelfPermission(
                context.applicationContext,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        }

        fun isProcessInForeground(context: Context): Boolean {
            if (MainActivity.isActivityVisible) return true
            return try {
                val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                val running = am?.runningAppProcesses.orEmpty()
                val myPid = android.os.Process.myPid()
                running.any { proc ->
                    proc.pid == myPid &&
                        proc.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
                }
            } catch (_: Throwable) {
                false
            }
        }

        /**
         * Verifies whether Android 14, 15, and 16 allow starting or updating a
         * FOREGROUND_SERVICE_TYPE_MICROPHONE service right now.
         */
        fun canStartMicrophoneForegroundService(
            context: Context,
            sdkInt: Int = Build.VERSION.SDK_INT
        ): Boolean {
            if (!hasRecordAudioPermission(context)) {
                lastLifecycleBlockReason = "Microphone permission (RECORD_AUDIO) is not granted"
                return false
            }
            if (isServiceRunning) {
                return true
            }
            if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val eligibleOnAndroid14Plus =
                    isProcessInForeground(context) || SmftaAccessibilityService.instance != null
                if (!eligibleOnAndroid14Plus) {
                    lastLifecycleBlockReason =
                        "Android 14+ blocks background microphone FGS start without visible Activity or active AccessibilityService"
                    return false
                }
            }
            return true
        }

        fun syncServiceLifecycle(
            context: Context,
            action: String = ACTION_RELOAD_CONFIG,
            sdkInt: Int = Build.VERSION.SDK_INT
        ): Boolean {
            val appCtx = context.applicationContext
            val store = SmftaLocalStore(appCtx)
            val settings = store.loadSettings()
            val intent = Intent(appCtx, SmftaBackgroundAssistantService::class.java).apply {
                this.action = if (settings.backgroundAssistantEnabled) action else ACTION_STOP_BACKGROUND_AGENT
            }

            if (!settings.backgroundAssistantEnabled) {
                lastLifecycleBlockReason = null
                serviceState = "stopped"
                if (isServiceRunning) {
                    try {
                        appCtx.stopService(intent)
                    } catch (_: Throwable) {
                        // Ignore
                    }
                }
                return false
            }

            if (!hasRecordAudioPermission(appCtx)) {
                serviceState = "awaiting_mic_permission"
                lastLifecycleBlockReason = "Microphone permission (RECORD_AUDIO) is not granted"
                if (isServiceRunning) {
                    try {
                        appCtx.stopService(intent)
                    } catch (_: Throwable) {
                        // Ignore
                    }
                }
                return false
            }

            if (!canStartMicrophoneForegroundService(appCtx, sdkInt)) {
                serviceState = "awaiting_foreground_or_accessibility"
                return false
            }

            return try {
                lastLifecycleBlockReason = null
                if (sdkInt >= Build.VERSION_CODES.O) {
                    appCtx.startForegroundService(intent)
                } else {
                    appCtx.startService(intent)
                }
                true
            } catch (e: Throwable) {
                serviceState = "awaiting_foreground_or_accessibility"
                lastLifecycleBlockReason = "OS blocked ForegroundService start: ${e.javaClass.simpleName}"
                false
            }
        }
    }
}
