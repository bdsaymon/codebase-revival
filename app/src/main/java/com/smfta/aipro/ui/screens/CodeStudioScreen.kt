package com.smfta.aipro.ui.screens

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.smfta.aipro.bridge.SmftaApkBridge
import com.smfta.aipro.ui.theme.JetBrainsMonoFamily
import com.smfta.aipro.ui.theme.SmftaEmerald
import com.smfta.aipro.ui.theme.SmftaSky
import com.smfta.aipro.viewmodel.SmftaUiState

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun CodeStudioScreen(
    uiState: SmftaUiState,
    bridge: SmftaApkBridge,
    onSelectFile: (String) -> Unit,
    onUpdateCode: (String) -> Unit,
    onCreateFile: (String, String) -> Unit,
    onDeleteFile: (String) -> Unit,
    onTogglePreview: (Boolean) -> Unit,
    onGenerateWithAi: (String) -> Unit
) {
    val activeFile = uiState.activeCodeFile
    val accentColor = uiState.accentOption.color
    var aiCodePrompt by rememberSaveable { mutableStateOf("") }
    var showNewFileDialog by remember { mutableStateOf(false) }
    var newFileName by remember { mutableStateOf("") }
    var newFileLang by remember { mutableStateOf("kotlin") }

    val quickSymbols = listOf("{", "}", "(", ")", "<", ">", "=", ";", "\"", "/", "val ", "fun ")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(12.dp)
            .testTag("native_code_studio_screen"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Header + Editor/Preview Mode Toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "SMFTA নেটিভ কোড ল্যাব",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Kotlin, HTML/CSS/JS ও Python আর্টিফ্যাক্ট স্টুডিও",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !uiState.showLiveHtmlPreview,
                    onClick = { onTogglePreview(false) },
                    label = { Text("কোড এডিটর") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Code,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    modifier = Modifier.testTag("toggle_code_editor_chip")
                )
                FilterChip(
                    selected = uiState.showLiveHtmlPreview,
                    onClick = { onTogglePreview(true) },
                    label = { Text("লাইভ প্রিভিউ") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = SmftaEmerald.copy(alpha = 0.22f)
                    ),
                    modifier = Modifier.testTag("toggle_live_preview_chip")
                )
            }
        }

        // File Tabs Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            uiState.codeFiles.forEach { file ->
                val isSelected = file.id == activeFile?.id
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelectFile(file.id) },
                    label = {
                        Text(
                            text = file.fileName,
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 12.sp
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = accentColor.copy(alpha = 0.25f)
                    ),
                    modifier = Modifier.testTag("code_file_tab_${file.fileName}")
                )
            }

            OutlinedButton(
                onClick = { showNewFileDialog = true },
                modifier = Modifier.testTag("new_code_file_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "New File",
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("নতুন ফাইল", fontSize = 12.sp)
            }

            if (activeFile != null) {
                IconButton(
                    onClick = {
                        bridge.copyToClipboard(activeFile.content)
                        bridge.showToast("${activeFile.fileName} কপি করা হয়েছে")
                    }
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = "Copy Code",
                        tint = SmftaSky
                    )
                }
                if (uiState.codeFiles.size > 1) {
                    IconButton(onClick = { onDeleteFile(activeFile.id) }) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Delete File",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // AI Code Generation Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = aiCodePrompt,
                onValueChange = { aiCodePrompt = it },
                placeholder = {
                    Text(
                        text = "AI দিয়ে এই ফাইলে কোড তৈরি বা আপডেট করুন...",
                        style = MaterialTheme.typography.bodyMedium
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("ai_code_prompt_input")
            )
            Button(
                onClick = {
                    if (aiCodePrompt.isNotBlank()) {
                        onGenerateWithAi(aiCodePrompt)
                        aiCodePrompt = ""
                    }
                },
                enabled = aiCodePrompt.isNotBlank() && !uiState.isGenerating,
                colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                modifier = Modifier.testTag("ai_generate_code_button")
            ) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (uiState.isGenerating) "তৈরি হচ্ছে..." else "AI জেনারেট")
            }
        }

        if (uiState.showLiveHtmlPreview && activeFile != null) {
            // Live HTML / Code Artifact Sandbox Preview
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFF090D16),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outline,
                        shape = RoundedCornerShape(16.dp)
                    )
                    .testTag("live_html_preview_container")
            ) {
                val htmlToRender = remember(activeFile.content, activeFile.language) {
                    if (activeFile.language.equals("html", ignoreCase = true) ||
                        activeFile.content.contains("<html", ignoreCase = true)
                    ) {
                        activeFile.content
                    } else {
                        """
                        <!DOCTYPE html>
                        <html>
                        <head>
                          <meta charset="utf-8"/>
                          <style>
                            body { background:#090d16; color:#e2e8f0; font-family:monospace; padding:16px; white-space:pre-wrap; }
                            .hdr { color:#38bdf8; font-weight:bold; margin-bottom:12px; border-bottom:1px solid #334155; padding-bottom:8px; }
                          </style>
                        </head>
                        <body>
                          <div class="hdr">${activeFile.fileName} (${activeFile.language.uppercase()})</div>
                          <div>${activeFile.content.replace("<", "&lt;").replace(">", "&gt;")}</div>
                        </body>
                        </html>
                        """.trimIndent()
                    }
                }

                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            loadDataWithBaseURL(
                                "https://appassets.androidplatform.net/",
                                htmlToRender,
                                "text/html",
                                "UTF-8",
                                null
                            )
                        }
                    },
                    update = { view ->
                        view.loadDataWithBaseURL(
                            "https://appassets.androidplatform.net/",
                            htmlToRender,
                            "text/html",
                            "UTF-8",
                            null
                        )
                    }
                )
            }
        } else if (activeFile != null) {
            // Quick Coding Symbol Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                quickSymbols.forEach { sym ->
                    AssistChip(
                        onClick = { onUpdateCode(activeFile.content + sym) },
                        label = {
                            Text(
                                text = sym,
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 12.sp
                            )
                        }
                    )
                }
            }

            // Native Monospace Code Editor
            OutlinedTextField(
                value = activeFile.content,
                onValueChange = onUpdateCode,
                textStyle = TextStyle(
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = Color(0xFFF1F5F9)
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("code_studio_editor_input")
            )
        } else {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Text("কোনো ফাইল নির্বাচন করা হয়নি")
            }
        }
    }

    if (showNewFileDialog) {
        AlertDialog(
            onDismissRequest = { showNewFileDialog = false },
            title = { Text("নতুন কোড ফাইল তৈরি করুন") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newFileName,
                        onValueChange = { newFileName = it },
                        label = { Text("ফাইলের নাম (যেমন MainScreen.kt বা app.html)") },
                        singleLine = true
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("kotlin", "html", "javascript", "python").forEach { lang ->
                            FilterChip(
                                selected = newFileLang == lang,
                                onClick = { newFileLang = lang },
                                label = { Text(lang) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onCreateFile(newFileName.ifBlank { "NewFile.kt" }, newFileLang)
                        newFileName = ""
                        showNewFileDialog = false
                    }
                ) {
                    Text("তৈরি করুন")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewFileDialog = false }) {
                    Text("বাতিল")
                }
            }
        )
    }
}
