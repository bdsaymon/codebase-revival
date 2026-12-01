package com.smfta.aipro.bridge

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import com.smfta.aipro.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets

object SmftaWebAssetServer {
    const val APP_HOST = "appassets.androidplatform.net"
    const val ENTRY_URL = "https://$APP_HOST/"

    private val defaultHeaders = mapOf(
        "Access-Control-Allow-Origin" to "*",
        "Access-Control-Allow-Methods" to "GET, POST, PUT, DELETE, OPTIONS",
        "Access-Control-Allow-Headers" to "Content-Type, Authorization, X-Custom-Provider, x-gemini-key",
        "Cache-Control" to "no-cache"
    )

    fun intercept(context: Context, request: WebResourceRequest): WebResourceResponse? {
        val url = request.url ?: return null
        if (!url.host.equals(APP_HOST, ignoreCase = true)) {
            return null
        }

        if (request.method.equals("OPTIONS", ignoreCase = true)) {
            return jsonResponse(200, "OK", "{}")
        }

        val rawPath = url.path?.trim().orEmpty()

        // Virtual /api/* responses for standalone Android APK diagnostics and quota checks
        if (rawPath.startsWith("/api/")) {
            return handleVirtualApiRequest(rawPath, url)
        }

        val assetPath = when {
            rawPath.isEmpty() || rawPath == "/" || rawPath == "/index.html" -> "index.html"
            else -> rawPath.removePrefix("/")
        }

        return try {
            val inputStream = context.assets.open(assetPath)
            val mimeType = guessMimeType(assetPath)
            val encoding = if (isTextMime(mimeType)) "UTF-8" else null
            WebResourceResponse(
                mimeType,
                encoding,
                200,
                "OK",
                defaultHeaders,
                inputStream
            )
        } catch (_: Throwable) {
            // SPA fallback to index.html for non-asset navigation paths
            if (!assetPath.contains('.')) {
                try {
                    val fallbackStream = context.assets.open("index.html")
                    return WebResourceResponse(
                        "text/html",
                        "UTF-8",
                        200,
                        "OK",
                        defaultHeaders,
                        fallbackStream
                    )
                } catch (_: Throwable) {
                    // Fall through to 404
                }
            }
            jsonResponse(404, "Not Found", """{"error":"Asset not found: $assetPath"}""")
        }
    }

    private fun handleVirtualApiRequest(path: String, uri: Uri): WebResourceResponse {
        return when {
            path == "/api/health" || path == "/api/health/live-check" -> {
                val payload = JSONObject().apply {
                    put("ok", true)
                    put("status", "ok")
                    put("apk", true)
                    put("engine", "SMFTA Android Native APK")
                    put("version", BuildConfig.VERSION_NAME)
                    put(
                        "env",
                        JSONObject().apply {
                            put("STANDALONE_APK", true)
                            put("CLIENT_DIRECT_GATEWAY", true)
                        }
                    )
                }
                jsonResponse(200, "OK", payload.toString())
            }

            path == "/api/system/status" -> {
                val payload = JSONObject().apply {
                    put("ok", true)
                    put("status", "online")
                    put("version", BuildConfig.VERSION_NAME)
                    put("runtime", "Android Native WebView + Client Direct Engine")
                }
                jsonResponse(200, "OK", payload.toString())
            }

            path.startsWith("/api/v2/quota") -> {
                val userId = uri.getQueryParameter("userId") ?: "default-user"
                val payload = JSONObject().apply {
                    put("ok", true)
                    put("userId", userId)
                    put("tier", "free")
                    put("dailyLimit", 25)
                    put("used", 0)
                    put("remaining", 25)
                }
                jsonResponse(200, "OK", payload.toString())
            }

            path.startsWith("/api/v2/memory") -> {
                val payload = JSONObject().apply {
                    put("ok", true)
                    put("items", JSONArray())
                }
                jsonResponse(200, "OK", payload.toString())
            }

            path.startsWith("/api/v2/rag/documents") -> {
                val payload = JSONObject().apply {
                    put("ok", true)
                    put("documents", JSONArray())
                }
                jsonResponse(200, "OK", payload.toString())
            }

            else -> {
                // Returning 404 instructs SMFTA AI Pro to use runStandaloneClientSideAI fallback
                jsonResponse(
                    404,
                    "Not Found",
                    """{"ok":false,"standaloneApk":true,"message":"Use standalone client-side AI fallback"}"""
                )
            }
        }
    }

    private fun jsonResponse(statusCode: Int, reason: String, body: String): WebResourceResponse {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        return WebResourceResponse(
            "application/json",
            "UTF-8",
            statusCode,
            reason,
            defaultHeaders,
            ByteArrayInputStream(bytes)
        )
    }

    fun guessMimeType(path: String): String {
        val lower = path.lowercase()
        return when {
            lower.endsWith(".html") || lower.endsWith(".htm") -> "text/html"
            lower.endsWith(".js") || lower.endsWith(".mjs") -> "application/javascript"
            lower.endsWith(".css") -> "text/css"
            lower.endsWith(".json") || lower.endsWith(".map") -> "application/json"
            lower.endsWith(".svg") -> "image/svg+xml"
            lower.endsWith(".png") -> "image/png"
            lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> "image/jpeg"
            lower.endsWith(".webp") -> "image/webp"
            lower.endsWith(".gif") -> "image/gif"
            lower.endsWith(".ico") -> "image/x-icon"
            lower.endsWith(".woff2") -> "font/woff2"
            lower.endsWith(".woff") -> "font/woff"
            lower.endsWith(".ttf") -> "font/ttf"
            lower.endsWith(".wasm") -> "application/wasm"
            lower.endsWith(".txt") || lower.endsWith(".md") -> "text/plain"
            else -> "application/octet-stream"
        }
    }

    private fun isTextMime(mime: String): Boolean {
        return mime.startsWith("text/") ||
            mime == "application/javascript" ||
            mime == "application/json" ||
            mime == "image/svg+xml"
    }
}
