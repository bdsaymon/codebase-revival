package com.smfta.aipro.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.NoteAlt
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.smfta.aipro.bridge.SmftaApkBridge
import com.smfta.aipro.model.SmftaTab
import com.smfta.aipro.ui.screens.ChatScreen
import com.smfta.aipro.ui.screens.CodeStudioScreen
import com.smfta.aipro.ui.screens.NotebookMemoryScreen
import com.smfta.aipro.ui.screens.SettingsHubScreen
import com.smfta.aipro.viewmodel.SmftaViewModel

@Composable
fun SmftaMainApp(
    viewModel: SmftaViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val accentColor = uiState.accentOption.color

    val bridge = remember(context) {
        SmftaApkBridge(context)
    }

    DisposableEffect(bridge) {
        onDispose {
            bridge.shutdown()
        }
    }

    LaunchedEffect(uiState.statusBanner) {
        val msg = uiState.statusBanner
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.dismissBanner()
        }
    }

    // BackHandler returns to primary CHAT tab from secondary native tabs
    BackHandler(enabled = uiState.activeTab != SmftaTab.CHAT && uiState.activeTab != SmftaTab.WEB_ENGINE) {
        viewModel.selectTab(SmftaTab.CHAT)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWideScreen = maxWidth >= 640.dp

        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .testTag("smfta_native_scaffold"),
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!isWideScreen) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = WindowInsets.navigationBars,
                        modifier = Modifier.testTag("smfta_bottom_nav")
                    ) {
                        SmftaTab.entries.forEach { tab ->
                            val selected = uiState.activeTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(tab) },
                                icon = {
                                    Icon(
                                        imageVector = tab.icon(),
                                        contentDescription = tab.labelEn
                                    )
                                },
                                label = {
                                    Text(
                                        text = tab.labelBn,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = accentColor,
                                    selectedTextColor = accentColor,
                                    indicatorColor = accentColor.copy(alpha = 0.16f)
                                ),
                                modifier = Modifier.testTag("nav_tab_${tab.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (isWideScreen) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.testTag("smfta_nav_rail")
                    ) {
                        SmftaTab.entries.forEach { tab ->
                            val selected = uiState.activeTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(tab) },
                                icon = {
                                    Icon(
                                        imageVector = tab.icon(),
                                        contentDescription = tab.labelEn
                                    )
                                },
                                label = {
                                    Text(
                                        text = tab.labelBn,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                },
                                modifier = Modifier.testTag("rail_tab_${tab.route}")
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    when (uiState.activeTab) {
                        SmftaTab.CHAT -> {
                            ChatScreen(
                                uiState = uiState,
                                bridge = bridge,
                                onSendMessage = { prompt ->
                                    viewModel.sendMessage(prompt) { completedText ->
                                        val hasBengali = completedText.any { it in '\u0980'..'\u09FF' }
                                        bridge.speakText(completedText, if (hasBengali) "bn-BD" else "en-US")
                                    }
                                },
                                onStopGeneration = viewModel::stopGeneration,
                                onNewSession = viewModel::createNewSession,
                                onSelectSession = viewModel::selectSession,
                                onTogglePinSession = viewModel::togglePinSession,
                                onDeleteSession = viewModel::deleteSession,
                                onSelectTier = viewModel::setTierMode,
                                onOpenCodeInStudio = viewModel::openCodeBlockInStudio
                            )
                        }

                        SmftaTab.CODE_STUDIO -> {
                            CodeStudioScreen(
                                uiState = uiState,
                                bridge = bridge,
                                onSelectFile = viewModel::selectCodeFile,
                                onUpdateCode = viewModel::updateActiveCodeContent,
                                onCreateFile = { name, lang ->
                                    viewModel.createCodeFile(name, lang)
                                },
                                onDeleteFile = viewModel::deleteCodeFile,
                                onTogglePreview = viewModel::toggleLiveHtmlPreview,
                                onGenerateWithAi = viewModel::generateCodeInStudio
                            )
                        }

                        SmftaTab.NOTEBOOK -> {
                            NotebookMemoryScreen(
                                uiState = uiState,
                                bridge = bridge,
                                onSaveNote = viewModel::addOrUpdateNote,
                                onDeleteNote = viewModel::deleteNote,
                                onAddMemory = { fact -> viewModel.addMemoryFact(fact, "Manual") },
                                onDeleteMemory = viewModel::deleteMemoryFact,
                                onToggleMemoryEnabled = viewModel::setMemoryEnabled,
                                onAskAiAboutNote = { prompt ->
                                    viewModel.selectTab(SmftaTab.CHAT)
                                    viewModel.sendMessage(prompt)
                                }
                            )
                        }

                        SmftaTab.WEB_ENGINE -> {
                            // Full Legacy Web Workspace preserved intact so nothing is ever lost
                            SmftaWorkspaceScreen()
                        }

                        SmftaTab.SETTINGS -> {
                            SettingsHubScreen(
                                uiState = uiState,
                                bridge = bridge,
                                onSelectProfile = viewModel::selectProviderProfile,
                                onSaveProfile = viewModel::saveProviderProfile,
                                onTestConnection = viewModel::testActiveProvider,
                                onSelectTier = viewModel::setTierMode,
                                onSelectAccent = viewModel::setAccent,
                                onSelectReplyLang = viewModel::setReplyLang,
                                onToggleShowThinking = viewModel::setShowThinking,
                                onToggleAutoSpeak = viewModel::setAutoSpeakReplies,
                                onSaveCustomPrompt = viewModel::setCustomSystemPrompt,
                                onToggleBackgroundAssistant = viewModel::setBackgroundAssistantEnabled,
                                onToggleWakeWord = viewModel::setWakeWordEnabled,
                                onToggleSmftWakeWord = viewModel::setSmftWakeWordEnabled,
                                onToggleMyAgentWakeWord = viewModel::setMyAgentWakeWordEnabled,
                                onToggleVoiceResponse = viewModel::setVoiceResponseEnabled
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun SmftaTab.icon(): ImageVector = when (this) {
    SmftaTab.CHAT -> Icons.AutoMirrored.Filled.Chat
    SmftaTab.CODE_STUDIO -> Icons.Default.Code
    SmftaTab.NOTEBOOK -> Icons.Default.NoteAlt
    SmftaTab.WEB_ENGINE -> Icons.Default.Language
    SmftaTab.SETTINGS -> Icons.Default.Settings
}
