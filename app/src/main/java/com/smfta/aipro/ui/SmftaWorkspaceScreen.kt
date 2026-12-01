package com.smfta.aipro.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.smfta.aipro.BuildConfig
import com.smfta.aipro.R
import com.smfta.aipro.bridge.SmftaApkBridge
import com.smfta.aipro.bridge.SmftaWebAssetServer
import com.smfta.aipro.service.SmftaBackgroundAssistantService
import com.smfta.aipro.ui.theme.SmftaEmerald
import com.smfta.aipro.ui.theme.SmftaIndigo
import com.smfta.aipro.ui.theme.SmftaSky
import org.json.JSONObject

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SmftaWorkspaceScreen() {
    val context = LocalContext.current
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var isPageLoading by remember { mutableStateOf(true) }
    var loadProgress by remember { mutableIntStateOf(15) }
    var canGoBackInWebView by remember { mutableStateOf(false) }
    var showNativeSheet by remember { mutableStateOf(false) }
    var lastBridgeStatus by remember {
        mutableStateOf("SMFTAApkBridge attached • Android Native WebView")
    }
    val consoleLogs = remember { mutableStateListOf<String>() }

    var pendingFileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    var pendingWebPermissionRequest by remember { mutableStateOf<PermissionRequest?>(null) }

    val bridge = remember(context) {
        SmftaApkBridge(context) { event ->
            lastBridgeStatus = event
        }
    }

    DisposableEffect(bridge, webViewRef) {
        SmftaBackgroundAssistantService.webWakeCallback = { payloadJson: String ->
            val view = webViewRef
            if (view != null) {
                view.post {
                    view.evaluateJavascript(
                        "window.__onSmftaNativeWakeCommand && window.__onSmftaNativeWakeCommand(${JSONObject.quote(payloadJson)});",
                        null
                    )
                }
                true
            } else {
                false
            }
        }
        onDispose {
            SmftaBackgroundAssistantService.webWakeCallback = null
            bridge.shutdown()
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        val callback = pendingFileCallback
        pendingFileCallback = null
        callback?.onReceiveValue(uris.toTypedArray())
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted: Boolean ->
        val req = pendingWebPermissionRequest
        pendingWebPermissionRequest = null
        if (granted) {
            req?.grant(req.resources)
            lastBridgeStatus = context.getString(R.string.mic_permission_granted)
        } else {
            req?.deny()
            lastBridgeStatus = context.getString(R.string.mic_permission_denied)
        }
    }

    BackHandler(enabled = showNativeSheet || canGoBackInWebView) {
        if (showNativeSheet) {
            showNativeSheet = false
        } else if (webViewRef?.canGoBack() == true) {
            webViewRef?.goBack()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .testTag("smfta_workspace_root")
    ) {
        AndroidView(
            modifier = Modifier
                .fillMaxSize()
                .testTag("smfta_webview"),
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    setBackgroundColor(android.graphics.Color.parseColor("#0F172A"))

                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        databaseEnabled = true
                        allowFileAccess = true
                        allowContentAccess = true
                        mediaPlaybackRequiresUserGesture = false
                        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        cacheMode = WebSettings.LOAD_DEFAULT
                        setSupportZoom(false)
                        builtInZoomControls = false
                        displayZoomControls = false
                    }

                    addJavascriptInterface(bridge, "SMFTAApkBridge")

                    webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(
                            view: WebView,
                            request: WebResourceRequest
                        ): WebResourceResponse? {
                            return SmftaWebAssetServer.intercept(ctx, request)
                                ?: super.shouldInterceptRequest(view, request)
                        }

                        override fun shouldOverrideUrlLoading(
                            view: WebView,
                            request: WebResourceRequest
                        ): Boolean {
                            val url = request.url ?: return false
                            val host = url.host.orEmpty()
                            if (host.equals(SmftaWebAssetServer.APP_HOST, ignoreCase = true)) {
                                return false
                            }
                            return try {
                                val externalIntent = Intent(Intent.ACTION_VIEW, url).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                ctx.startActivity(externalIntent)
                                true
                            } catch (_: Throwable) {
                                false
                            }
                        }

                        override fun onPageFinished(view: WebView, url: String?) {
                            super.onPageFinished(view, url)
                            isPageLoading = false
                            canGoBackInWebView = view.canGoBack()
                        }
                    }

                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                            loadProgress = newProgress
                            if (newProgress >= 95) {
                                isPageLoading = false
                            }
                        }

                        override fun onPermissionRequest(request: PermissionRequest?) {
                            if (request == null) return
                            val wantsAudio = request.resources.contains(
                                PermissionRequest.RESOURCE_AUDIO_CAPTURE
                            )
                            if (wantsAudio) {
                                val hasMicPerm = ContextCompat.checkSelfPermission(
                                    ctx,
                                    Manifest.permission.RECORD_AUDIO
                                ) == PackageManager.PERMISSION_GRANTED
                                if (hasMicPerm) {
                                    request.grant(request.resources)
                                } else {
                                    pendingWebPermissionRequest = request
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            } else {
                                request.grant(request.resources)
                            }
                        }

                        override fun onShowFileChooser(
                            webView: WebView?,
                            filePathCallback: ValueCallback<Array<Uri>>?,
                            fileChooserParams: FileChooserParams?
                        ): Boolean {
                            pendingFileCallback?.onReceiveValue(null)
                            pendingFileCallback = filePathCallback
                            return try {
                                filePickerLauncher.launch("*/*")
                                true
                            } catch (_: Throwable) {
                                pendingFileCallback = null
                                false
                            }
                        }

                        override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                            if (consoleMessage != null) {
                                val entry = "[${consoleMessage.messageLevel()}] ${consoleMessage.message()}"
                                if (consoleLogs.size >= 25) {
                                    consoleLogs.removeAt(0)
                                }
                                consoleLogs.add(entry)
                            }
                            return super.onConsoleMessage(consoleMessage)
                        }
                    }

                    loadUrl(SmftaWebAssetServer.ENTRY_URL)
                    webViewRef = this
                }
            },
            update = { view ->
                webViewRef = view
            }
        )

        // Subtle Native Android Bridge status pill in bottom-end corner for quick diagnostics access
        Surface(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 12.dp, bottom = 76.dp)
                .clip(RoundedCornerShape(50))
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(50)
                )
                .clickable { showNativeSheet = true }
                .testTag("native_bridge_pill"),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
            tonalElevation = 6.dp
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(SmftaEmerald)
                )
                Icon(
                    imageVector = Icons.Default.Memory,
                    contentDescription = stringResource(R.string.action_native_diagnostics),
                    tint = SmftaSky,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = "APK v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        // Initial launch splash indicator while WebView hydrates bundle
        AnimatedVisibility(
            visible = isPageLoading,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                tonalElevation = 8.dp,
                modifier = Modifier
                    .padding(24.dp)
                    .border(
                        width = 1.dp,
                        color = SmftaIndigo.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(20.dp)
                    )
                    .testTag("loading_overlay")
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 28.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(
                        color = SmftaIndigo,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(36.dp)
                    )
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${stringResource(R.string.app_subtitle)} ($loadProgress%)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    if (showNativeSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showNativeSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .testTag("native_diagnostics_sheet"),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = SmftaEmerald
                        )
                        Column {
                            Text(
                                text = "${stringResource(R.string.app_name)} • Android Native Runtime",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Version ${BuildConfig.VERSION_NAME} • window.SMFTAApkBridge Connected",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(
                        onClick = { showNativeSheet = false },
                        modifier = Modifier.testTag("close_diagnostics_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.action_close)
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "ACTIVE NATIVE CAPABILITIES",
                            style = MaterialTheme.typography.labelMedium,
                            color = SmftaSky
                        )
                        Text(
                            text = "• Asset Origin: ${SmftaWebAssetServer.ENTRY_URL}",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = "• Client Direct AI Engine: Gemini, Groq, OpenAI, Anthropic, Custom JSON & Keyless Fallback",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = "• Latest Bridge Event: $lastBridgeStatus",
                            style = MaterialTheme.typography.bodyMedium,
                            color = SmftaEmerald,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            val sample = context.getString(R.string.tts_sample_text)
                            bridge.speakText(sample, "bn-BD")
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("test_tts_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.VolumeUp,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = stringResource(R.string.action_test_tts))
                    }

                    OutlinedButton(
                        onClick = { bridge.stopSpeech() },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("stop_tts_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Stop,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = stringResource(R.string.action_stop_tts))
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("request_mic_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Mic,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = "Enable Mic")
                    }

                    Button(
                        onClick = {
                            showNativeSheet = false
                            isPageLoading = true
                            webViewRef?.reload()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = SmftaIndigo),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("reload_workspace_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = stringResource(R.string.action_reload_workspace))
                    }
                }

                if (consoleLogs.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.GraphicEq,
                                    contentDescription = null,
                                    tint = SmftaSky,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "RECENT WEBVIEW TELEMETRY",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = SmftaSky
                                )
                            }
                            consoleLogs.takeLast(4).forEach { line ->
                                Text(
                                    text = line,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }
}
