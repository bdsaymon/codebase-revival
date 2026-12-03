package com.smfta.aipro.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.view.ViewGroup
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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.smfta.aipro.MainActivity
import com.smfta.aipro.bridge.SmftaApkBridge
import com.smfta.aipro.bridge.SmftaWebAssetServer
import com.smfta.aipro.service.SmftaBackgroundAssistantService
import org.json.JSONObject

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SmftaWorkspaceScreen() {
    val context = LocalContext.current
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var isPageReady by remember { mutableStateOf(false) }
    var canGoBackInWebView by remember { mutableStateOf(false) }

    var pendingFileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    var pendingWebPermissionRequest by remember { mutableStateOf<PermissionRequest?>(null) }

    val bridge = remember(context) {
        SmftaApkBridge(context)
    }

    DisposableEffect(bridge, webViewRef, isPageReady) {
        SmftaBackgroundAssistantService.webWakeCallback = { payloadJson: String ->
            val view = webViewRef
            if (view != null && isPageReady && MainActivity.isActivityVisible) {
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
        SmftaBackgroundAssistantService.webSpeechCallback = { payloadJson: String ->
            val view = webViewRef
            if (view != null && isPageReady) {
                view.post {
                    view.evaluateJavascript(
                        "window.__onSmftaNativeSpeechEvent && window.__onSmftaNativeSpeechEvent(${JSONObject.quote(payloadJson)});",
                        null
                    )
                }
            }
        }
        SmftaBackgroundAssistantService.webTtsCallback = { payloadJson: String ->
            val view = webViewRef
            if (view != null && isPageReady) {
                view.post {
                    view.evaluateJavascript(
                        "window.__onSmftaNativeTtsEvent && window.__onSmftaNativeTtsEvent(${JSONObject.quote(payloadJson)});",
                        null
                    )
                }
            }
        }
        onDispose {
            SmftaBackgroundAssistantService.webWakeCallback = null
            SmftaBackgroundAssistantService.webSpeechCallback = null
            SmftaBackgroundAssistantService.webTtsCallback = null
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
            SmftaBackgroundAssistantService.syncServiceLifecycle(context)
        } else {
            req?.deny()
        }
    }

    BackHandler(enabled = canGoBackInWebView) {
        if (webViewRef?.canGoBack() == true) {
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
                            isPageReady = true
                            canGoBackInWebView = view.canGoBack()
                        }
                    }

                    webChromeClient = object : WebChromeClient() {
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
                    }

                    loadUrl(SmftaWebAssetServer.ENTRY_URL)
                    webViewRef = this
                }
            },
            update = { view ->
                webViewRef = view
            }
        )
    }
}
