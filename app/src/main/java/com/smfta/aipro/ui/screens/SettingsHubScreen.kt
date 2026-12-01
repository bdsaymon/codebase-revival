package com.smfta.aipro.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.smfta.aipro.BuildConfig
import com.smfta.aipro.bridge.SmftaApkBridge
import com.smfta.aipro.model.AccentOption
import com.smfta.aipro.model.ProviderProfile
import com.smfta.aipro.model.SmftaTierMode
import com.smfta.aipro.ui.theme.JetBrainsMonoFamily
import com.smfta.aipro.ui.theme.SmftaEmerald
import com.smfta.aipro.ui.theme.SmftaSky
import com.smfta.aipro.viewmodel.SmftaUiState

@Composable
fun SettingsHubScreen(
    uiState: SmftaUiState,
    bridge: SmftaApkBridge,
    onSelectProfile: (String) -> Unit,
    onSaveProfile: (ProviderProfile) -> Unit,
    onTestConnection: () -> Unit,
    onSelectTier: (SmftaTierMode) -> Unit,
    onSelectAccent: (AccentOption) -> Unit,
    onSelectReplyLang: (String) -> Unit,
    onToggleShowThinking: (Boolean) -> Unit,
    onToggleAutoSpeak: (Boolean) -> Unit,
    onSaveCustomPrompt: (String) -> Unit,
    onToggleBackgroundAssistant: (Boolean) -> Unit = {},
    onToggleWakeWord: (Boolean) -> Unit = {},
    onToggleSmftWakeWord: (Boolean) -> Unit = {},
    onToggleMyAgentWakeWord: (Boolean) -> Unit = {},
    onToggleVoiceResponse: (Boolean) -> Unit = {}
) {
    val activeProfile = uiState.activeProfile
    val accentColor = uiState.accentOption.color

    var editedApiKey by remember(activeProfile.id) { mutableStateOf(activeProfile.apiKey) }
    var editedModel by remember(activeProfile.id) { mutableStateOf(activeProfile.model) }
    var editedBaseUrl by remember(activeProfile.id) { mutableStateOf(activeProfile.baseUrl) }
    var editedHeadersJson by remember(activeProfile.id) { mutableStateOf(activeProfile.customHeadersJson) }
    var showApiKey by remember { mutableStateOf(false) }

    var customPromptDraft by remember(uiState.settings.customSystemPrompt) {
        mutableStateOf(uiState.settings.customSystemPrompt)
    }

    LaunchedEffect(activeProfile) {
        editedApiKey = activeProfile.apiKey
        editedModel = activeProfile.model
        editedBaseUrl = activeProfile.baseUrl
        editedHeadersJson = activeProfile.customHeadersJson
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("native_settings_hub_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column {
                Text(
                    text = "SMFTA AI Pro • নেটিভ সেটিংস হাব",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "প্রোভাইডার, মডেল, কাস্টম নির্দেশনা, থিম ও ভয়েস নিয়ন্ত্রণ করুন",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // 1. Provider Profiles & API Keys Card
        item {
            SettingsCard(
                title = "১. AI প্রোভাইডার ও API কী (Providers & Gateway)",
                subtitle = "যেকোনো প্রোভাইডার বেছে নিন এবং লাইভ সংযোগ পরীক্ষা করুন"
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    uiState.profiles.forEach { profile ->
                        val selected = profile.id == activeProfile.id
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectProfile(profile.id) },
                            label = { Text(profile.name) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = accentColor.copy(alpha = 0.25f)
                            ),
                            modifier = Modifier.testTag("provider_chip_${profile.id}")
                        )
                    }
                }

                if (activeProfile.type.requiresApiKey) {
                    OutlinedTextField(
                        value = editedApiKey,
                        onValueChange = { editedApiKey = it },
                        label = { Text("${activeProfile.name} API Key") },
                        placeholder = { Text("AIza... বা gsk_... বা sk-...") },
                        singleLine = true,
                        visualTransformation = if (showApiKey) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        leadingIcon = {
                            Icon(imageVector = Icons.Default.Key, contentDescription = null)
                        },
                        trailingIcon = {
                            IconButton(onClick = { showApiKey = !showApiKey }) {
                                Icon(
                                    imageVector = if (showApiKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = "Toggle Key Visibility"
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("provider_api_key_input")
                    )
                } else {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = SmftaEmerald.copy(alpha = 0.14f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "✓ এই প্রোভাইডারটি কী-বিহীন (Keyless Built-in Cloud) — কোনো API কী ছাড়াই সরাসরি কাজ করে।",
                            style = MaterialTheme.typography.bodyMedium,
                            color = SmftaEmerald,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = editedModel,
                    onValueChange = { editedModel = it },
                    label = { Text("মডেল আইডি (Model ID)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("provider_model_input")
                )

                // Suggested models quick picker
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    activeProfile.type.suggestedModels.forEach { suggested ->
                        AssistChip(
                            onClick = { editedModel = suggested },
                            label = {
                                Text(
                                    text = suggested,
                                    fontFamily = JetBrainsMonoFamily
                                )
                            }
                        )
                    }
                }

                OutlinedTextField(
                    value = editedBaseUrl,
                    onValueChange = { editedBaseUrl = it },
                    label = { Text("এন্ডপয়েন্ট URL (Base URL)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("provider_base_url_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            onSaveProfile(
                                activeProfile.copy(
                                    apiKey = editedApiKey.trim(),
                                    model = editedModel.trim().ifEmpty { activeProfile.type.defaultModel },
                                    baseUrl = editedBaseUrl.trim().ifEmpty { activeProfile.type.defaultBaseUrl },
                                    customHeadersJson = editedHeadersJson.trim()
                                )
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("save_provider_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Save,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("সংরক্ষণ করুন")
                    }

                    OutlinedButton(
                        onClick = {
                            onSaveProfile(
                                activeProfile.copy(
                                    apiKey = editedApiKey.trim(),
                                    model = editedModel.trim().ifEmpty { activeProfile.type.defaultModel },
                                    baseUrl = editedBaseUrl.trim().ifEmpty { activeProfile.type.defaultBaseUrl },
                                    customHeadersJson = editedHeadersJson.trim()
                                )
                            )
                            onTestConnection()
                        },
                        enabled = !uiState.isTestingProvider,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("test_provider_connection_button")
                    ) {
                        if (uiState.isTestingProvider) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.NetworkCheck,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("সংযোগ পরীক্ষা")
                    }
                }

                uiState.providerTestResult?.let { testRes ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (testRes.ok) {
                            SmftaEmerald.copy(alpha = 0.16f)
                        } else {
                            Color(0xFFE11D48).copy(alpha = 0.16f)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (testRes.ok) Icons.Default.CheckCircle else Icons.Default.Error,
                                contentDescription = null,
                                tint = if (testRes.ok) SmftaEmerald else Color(0xFFE11D48)
                            )
                            Text(
                                text = testRes.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (testRes.ok) SmftaEmerald else Color(0xFFFDA4AF)
                            )
                        }
                    }
                }
            }
        }

        // 2. Intelligence Tier & Thinking Settings
        item {
            SettingsCard(
                title = "২. বুদ্ধিমত্তা মোড ও চিন্তা (Intelligence & Thinking)",
                subtitle = "উত্তরের গভীরতা এবং রিজনিং প্রদর্শন নিয়ন্ত্রণ করুন"
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SmftaTierMode.entries.forEach { tier ->
                        FilterChip(
                            selected = uiState.settings.tierMode == tier,
                            onClick = { onSelectTier(tier) },
                            label = { Text("${tier.title} (${tier.badgeBn})") }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("AI চিন্তা ও বিশ্লেষণ (<think>) দেখান", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "রিজনিং মডেলের চিন্তার ধাপগুলো আলাদা কার্ডে দেখাবে",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = uiState.settings.showThinking,
                        onCheckedChange = onToggleShowThinking
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("স্বয়ংক্রিয় ভয়েস উত্তর (Auto-TTS)", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "উত্তর শেষ হলে নেটিভ বাংলা/ইংরেজি ভয়েসে পড়ে শোনাবে",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = uiState.settings.autoSpeakReplies,
                        onCheckedChange = onToggleAutoSpeak
                    )
                }
            }
        }

        // 3. Appearance, Accent Color & Reply Language
        item {
            SettingsCard(
                title = "৩. থিম অ্যাকসেন্ট ও ভাষা (Appearance & Language)",
                subtitle = "আপনার পছন্দের রঙ ও উত্তরের ভাষা নির্বাচন করুন"
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Palette,
                        contentDescription = null,
                        tint = accentColor
                    )
                    Text("অ্যাকসেন্ট রঙ:", style = MaterialTheme.typography.bodyLarge)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AccentOption.entries.forEach { option ->
                        val isSelected = option.id == uiState.settings.accentId
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(option.color)
                                .border(
                                    width = if (isSelected) 3.dp else 1.dp,
                                    color = if (isSelected) Color.White else Color.Transparent,
                                    shape = CircleShape
                                )
                                .clickable { onSelectAccent(option) }
                                .testTag("accent_circle_${option.id}"),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = option.label,
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                Text("উত্তরের ভাষা (Reply Language):", style = MaterialTheme.typography.bodyLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "auto" to "অটো (বাংলা/English)",
                        "bn" to "শুধু বাংলা",
                        "en" to "English Only"
                    ).forEach { (code, label) ->
                        FilterChip(
                            selected = uiState.settings.replyLang == code,
                            onClick = { onSelectReplyLang(code) },
                            label = { Text(label) }
                        )
                    }
                }
            }
        }

        // 4. Custom System Instructions
        item {
            SettingsCard(
                title = "৪. কাস্টম সিস্টেম নির্দেশনা (Custom Instructions)",
                subtitle = "AI কীভাবে কথা বলবে বা কোড লিখবে তার স্থায়ী নির্দেশনা দিন"
            ) {
                OutlinedTextField(
                    value = customPromptDraft,
                    onValueChange = { customPromptDraft = it },
                    placeholder = {
                        Text("যেমন: সব কোড Kotlin ও Jetpack Compose-এ লিখবে এবং সহজ বাংলায় ব্যাখ্যা দেবে...")
                    },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("custom_system_prompt_input")
                )
                Button(
                    onClick = {
                        onSaveCustomPrompt(customPromptDraft)
                        bridge.showToast("কাস্টম নির্দেশনা সংরক্ষিত হয়েছে")
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = accentColor)
                ) {
                    Text("নির্দেশনা সংরক্ষণ করুন")
                }
            }
        }

        // 5. Native Android Integration — Background AI Agent (9 Required Controls)
        item {
            val statusJson = remember(
                uiState.settings.backgroundAssistantEnabled,
                uiState.settings.wakeWordEnabled,
                uiState.settings.smftWakeWordEnabled,
                uiState.settings.myAgentWakeWordEnabled,
                uiState.settings.voiceResponseEnabled
            ) {
                runCatching { org.json.JSONObject(bridge.getBackgroundAgentStatus()) }.getOrNull()
            }
            val micGranted = statusJson?.optBoolean("micPermissionGranted", false) ?: false
            val accessibilityEnabled = statusJson?.optBoolean("accessibilityEnabled", false) ?: false
            val serviceRunning = statusJson?.optBoolean("serviceRunning", false) ?: false
            val batteryIgnored = statusJson?.optBoolean("batteryOptimizationIgnored", false) ?: false

            SettingsCard(
                title = "৫. Native Android Integration — Background AI Agent",
                subtitle = "ফোন Unlock ও ব্যাকগ্রাউন্ডে \"Hello SMFT\" এবং \"Hello My Agent\" Wake Word ও Phone Automation নিয়ন্ত্রণ করুন"
            ) {
                // 1. Background Assistant ON/OFF
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Background Assistant ON/OFF", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "ফোন Unlock করার পর অ্যাপের বাইরে ব্যাকগ্রাউন্ডেও Assistant প্রস্তুত রাখুন",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = uiState.settings.backgroundAssistantEnabled,
                        onCheckedChange = onToggleBackgroundAssistant,
                        modifier = Modifier.testTag("native_bg_assistant_switch")
                    )
                }

                // 2. Wake Word ON/OFF
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Wake Word ON/OFF", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "নির্দিষ্ট Wake Word শুনে স্বয়ংক্রিয়ভাবে Assistant সক্রিয় করুন",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = uiState.settings.wakeWordEnabled,
                        onCheckedChange = onToggleWakeWord,
                        modifier = Modifier.testTag("native_wake_word_switch")
                    )
                }

                // 3. SMFT Wake Word
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("SMFT Wake Word", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "\"Hello SMFT\" বললে Assistant সাড়া দেবে",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = uiState.settings.smftWakeWordEnabled,
                        onCheckedChange = onToggleSmftWakeWord,
                        enabled = uiState.settings.wakeWordEnabled,
                        modifier = Modifier.testTag("native_wake_smft_switch")
                    )
                }

                // 4. My Agent Wake Word
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("My Agent Wake Word", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "\"Hello My Agent\" বললে Assistant সাড়া দেবে",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = uiState.settings.myAgentWakeWordEnabled,
                        onCheckedChange = onToggleMyAgentWakeWord,
                        enabled = uiState.settings.wakeWordEnabled,
                        modifier = Modifier.testTag("native_wake_my_agent_switch")
                    )
                }

                // 5. Voice Response ON/OFF
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Voice Response ON/OFF", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Wake Word ও ব্যাকগ্রাউন্ড কমান্ডের উত্তর ভয়েসে (TTS) শোনাবে",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = uiState.settings.voiceResponseEnabled,
                        onCheckedChange = onToggleVoiceResponse,
                        modifier = Modifier.testTag("native_voice_response_switch")
                    )
                }

                // 6. Background Microphone Permission
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Background Microphone Permission", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            if (micGranted) "Granted (ব্যাকগ্রাউন্ড মাইক্রোফোন সক্রিয়)" else "Permission Required",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (micGranted) SmftaEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = { bridge.requestMicrophonePermission() },
                        modifier = Modifier.testTag("native_mic_permission_button")
                    ) {
                        Text(if (micGranted) "Granted" else "Allow Mic")
                    }
                }

                // 7. Accessibility Permission
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Accessibility Permission", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            if (accessibilityEnabled) {
                                "Enabled (Phone Automation সক্রিয়)"
                            } else {
                                "অ্যাপ খোলা, ক্লিক, স্ক্রল ও মাল্টি-স্টেপ অটোমেশনের জন্য প্রয়োজন"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (accessibilityEnabled) SmftaEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = { bridge.openAccessibilitySettings() },
                        modifier = Modifier.testTag("native_accessibility_button")
                    ) {
                        Text(if (accessibilityEnabled) "Active" else "Enable")
                    }
                }

                // 8. Background Service Status
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Background Service Status", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            if (serviceRunning) {
                                "Active • Listening after Unlock"
                            } else if (uiState.settings.backgroundAssistantEnabled) {
                                "Standby • Ready on Unlock"
                            } else {
                                "Paused"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (serviceRunning || uiState.settings.backgroundAssistantEnabled) {
                                SmftaEmerald
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }

                // 9. Battery Optimization Guidance
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Battery Optimization Guidance", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            if (batteryIgnored) {
                                "Unrestricted (ব্যাকগ্রাউন্ড সার্ভিস বাধাহীন)"
                            } else {
                                "ব্যাকগ্রাউন্ডে Wake Word চালু রাখতে Battery Unrestricted করুন"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (batteryIgnored) SmftaEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = { bridge.requestIgnoreBatteryOptimizations() },
                        modifier = Modifier.testTag("native_battery_guidance_button")
                    ) {
                        Text(if (batteryIgnored) "Unrestricted" else "Configure")
                    }
                }
            }
        }

        // 6. System Diagnostics & Native Audio Test
        item {
            SettingsCard(
                title = "৬. অ্যান্ড্রয়েড নেটিভ সিস্টেম ডায়াগনস্টিকস",
                subtitle = "SMFTA AI Pro v${BuildConfig.VERSION_NAME} • Kotlin + Jetpack Compose ইঞ্জিন"
            ) {
                Text(
                    text = "• রানটাইম: Native Jetpack Compose + Coroutines StateFlow\n• ওয়েব স্টুডিও ব্রিজ: window.SMFTAApkBridge সক্রিয়\n• অন-ডিভাইস স্টোরেজ: চ্যাট, নোট, কোড ফাইল ও মেমোরি ব্যাংক সুরক্ষিত",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = {
                        bridge.speakText(
                            "SMFTA AI Pro সম্পূর্ণ নেটিভ কটলিন এবং জেটপ্যাক কম্পোজ সংস্করণে সচল আছে।",
                            "bn-BD"
                        )
                    },
                    modifier = Modifier.testTag("settings_test_tts_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.VolumeUp,
                        contentDescription = null,
                        tint = SmftaSky,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("নেটিভ বাংলা TTS ভয়েস পরীক্ষা করুন")
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    subtitle: String,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                shape = RoundedCornerShape(18.dp)
            )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            content()
        }
    }
}
