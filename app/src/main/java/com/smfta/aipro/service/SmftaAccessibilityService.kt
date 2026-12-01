package com.smfta.aipro.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Path
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray
import org.json.JSONObject

class SmftaAccessibilityService : AccessibilityService() {

    private var unlockReceiverRegistered = false

    private val accessibilityUnlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (action == Intent.ACTION_USER_PRESENT || action == Intent.ACTION_SCREEN_ON) {
                SmftaBackgroundAssistantService.syncServiceLifecycle(
                    applicationContext,
                    SmftaBackgroundAssistantService.ACTION_UNLOCK_READY
                )
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        registerDynamicUnlockReceiver()
        // When AccessibilityService is connected, Android 14-16 grants this process
        // background ForegroundService start eligibility.
        SmftaBackgroundAssistantService.syncServiceLifecycle(
            applicationContext,
            SmftaBackgroundAssistantService.ACTION_ACCESSIBILITY_CONNECTED
        )
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val evType = event.eventType
        if (
            evType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            evType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
            evType == AccessibilityEvent.TYPE_WINDOWS_CHANGED
        ) {
            lastWindowEventTimestamp = System.currentTimeMillis()
            val pkg = event.packageName?.toString().orEmpty()
            if (pkg.isNotEmpty()) {
                lastObservedPackageName = pkg
            }
        }
    }

    override fun onInterrupt() {
        // Required override
    }

    override fun onDestroy() {
        unregisterDynamicUnlockReceiver()
        if (instance === this) {
            instance = null
        }
        super.onDestroy()
    }

    private fun registerDynamicUnlockReceiver() {
        if (unlockReceiverRegistered) return
        try {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_SCREEN_ON)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(accessibilityUnlockReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(accessibilityUnlockReceiver, filter)
            }
            unlockReceiverRegistered = true
        } catch (_: Throwable) {
            unlockReceiverRegistered = false
        }
    }

    private fun unregisterDynamicUnlockReceiver() {
        if (!unlockReceiverRegistered) return
        try {
            unregisterReceiver(accessibilityUnlockReceiver)
        } catch (_: Throwable) {
            // Ignore
        } finally {
            unlockReceiverRegistered = false
        }
    }

    fun clickByTextOrViewId(target: String): JSONObject {
        val cleanTarget = target.trim()
        if (cleanTarget.isEmpty()) {
            return buildResult(false, "click", target, "No click target specified")
        }
        val root = rootInActiveWindow
            ?: return buildResult(false, "click", cleanTarget, "No active window available")

        val matchedNodes = mutableListOf<AccessibilityNodeInfo>()
        root.findAccessibilityNodeInfosByText(cleanTarget)?.let { matchedNodes.addAll(it) }
        if (matchedNodes.isEmpty() && cleanTarget.contains(":id/")) {
            root.findAccessibilityNodeInfosByViewId(cleanTarget)?.let { matchedNodes.addAll(it) }
        }
        if (matchedNodes.isEmpty()) {
            collectNodesByContentDescription(root, cleanTarget, matchedNodes)
        }

        for (node in matchedNodes) {
            val clickable = findClickableAncestor(node)
            if (clickable != null && clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return buildResult(
                    ok = true,
                    actionType = "click",
                    target = cleanTarget,
                    message = "Clicked '$cleanTarget'"
                )
            }
        }

        return buildResult(
            ok = false,
            actionType = "click",
            target = cleanTarget,
            message = "UI element '$cleanTarget' not found or not clickable on current screen"
        )
    }

    fun enterTextIntoField(target: String?, text: String): JSONObject {
        val root = rootInActiveWindow
            ?: return buildResult(false, "enter_text", target, "No active window available")

        var editableNode: AccessibilityNodeInfo? = null
        if (!target.isNullOrBlank()) {
            val candidates = root.findAccessibilityNodeInfosByText(target.trim()).orEmpty()
            editableNode = candidates.firstOrNull { it.isEditable }
                ?: candidates.firstNotNullOfOrNull { findEditableDescendant(it) }
        }
        if (editableNode == null) {
            editableNode = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable }
                ?: findEditableDescendant(root)
        }

        if (editableNode == null) {
            return buildResult(
                ok = false,
                actionType = "enter_text",
                target = target,
                message = "No editable input field found on current screen"
            )
        }

        editableNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        editableNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        val args = Bundle().apply {
            putCharSequence(
                AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                text
            )
        }
        val ok = editableNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        return buildResult(
            ok = ok,
            actionType = "enter_text",
            target = target ?: "focused_input",
            message = if (ok) "Entered text into input field" else "Failed to set text on input field"
        )
    }

    fun scrollActiveScreen(direction: String): JSONObject {
        val dir = direction.trim().lowercase().ifEmpty { "down" }
        val root = rootInActiveWindow
            ?: return buildResult(false, "scroll", dir, "No active window available")

        val scrollable = findScrollableNode(root)
        val action = when (dir) {
            "up", "left", "backward" -> AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            else -> AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        }

        if (scrollable != null && scrollable.performAction(action)) {
            return buildResult(
                ok = true,
                actionType = "scroll",
                target = dir,
                message = "Scrolled $dir"
            )
        }

        // Gesture fallback when standard scrollable container does not handle ACTION_SCROLL_*
        val dm = resources.displayMetrics
        val cx = dm.widthPixels / 2f
        val startY = if (dir == "up") dm.heightPixels * 0.28f else dm.heightPixels * 0.75f
        val endY = if (dir == "up") dm.heightPixels * 0.75f else dm.heightPixels * 0.28f
        val path = Path().apply {
            moveTo(cx, startY)
            lineTo(cx, endY)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 280L))
            .build()
        val dispatched = dispatchGesture(gesture, null, null)
        return buildResult(
            ok = dispatched,
            actionType = "scroll",
            target = dir,
            message = if (dispatched) "Scrolled $dir via gesture" else "Unable to scroll $dir on current screen"
        )
    }

    fun performBack(): JSONObject {
        val ok = performGlobalAction(GLOBAL_ACTION_BACK)
        return buildResult(
            ok = ok,
            actionType = "back",
            target = "back",
            message = if (ok) "Performed Back navigation" else "Back navigation failed"
        )
    }

    fun performNavigation(target: String): JSONObject {
        val clean = target.trim().lowercase()
        return when (clean) {
            "home" -> {
                val ok = performGlobalAction(GLOBAL_ACTION_HOME)
                buildResult(ok, "navigate", target, if (ok) "Navigated to Home screen" else "Home navigation failed")
            }
            "recents", "recent_apps" -> {
                val ok = performGlobalAction(GLOBAL_ACTION_RECENTS)
                buildResult(ok, "navigate", target, if (ok) "Opened Recent Apps" else "Recent Apps failed")
            }
            "notifications" -> {
                val ok = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
                buildResult(ok, "navigate", target, if (ok) "Opened Notifications shade" else "Notifications failed")
            }
            "quick_settings" -> {
                val ok = performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
                buildResult(ok, "navigate", target, if (ok) "Opened Quick Settings" else "Quick Settings failed")
            }
            else -> {
                try {
                    val uri = if (target.startsWith("http://") || target.startsWith("https://")) {
                        Uri.parse(target)
                    } else {
                        Uri.parse("https://${target.trim()}")
                    }
                    val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivity(intent)
                    buildResult(true, "navigate", target, "Opened URL $uri")
                } catch (e: Throwable) {
                    buildResult(false, "navigate", target, "Navigation failed: ${e.message}")
                }
            }
        }
    }

    fun readScreenUiSnapshot(): JSONObject {
        val root = rootInActiveWindow
        val visibleTexts = mutableListOf<String>()
        val clickableButtons = mutableListOf<String>()
        val editableFields = mutableListOf<String>()
        val activePkg = root?.packageName?.toString().orEmpty()

        if (root != null) {
            traverseUiTree(root, visibleTexts, clickableButtons, editableFields)
        }

        val snapshot = JSONObject().apply {
            put("activePackage", activePkg)
            put("screenTitle", visibleTexts.firstOrNull().orEmpty())
            put("visibleTexts", JSONArray(visibleTexts.distinct().take(30)))
            put("clickableButtons", JSONArray(clickableButtons.distinct().take(20)))
            put("editableFields", JSONArray(editableFields.distinct().take(10)))
        }

        return JSONObject().apply {
            put("ok", root != null)
            put("actionType", "read_ui")
            put("target", activePkg.ifEmpty { "screen" })
            put(
                "message",
                if (root != null) {
                    "Read ${visibleTexts.size} text items and ${clickableButtons.size} clickable controls from $activePkg"
                } else {
                    "No active window content available"
                }
            )
            put("uiSnapshot", snapshot)
            put("timestamp", System.currentTimeMillis())
        }
    }

    private fun traverseUiTree(
        node: AccessibilityNodeInfo?,
        visibleTexts: MutableList<String>,
        clickableButtons: MutableList<String>,
        editableFields: MutableList<String>
    ) {
        if (node == null || visibleTexts.size > 60) return
        val text = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val label = text.ifEmpty { desc }

        if (label.isNotEmpty()) {
            visibleTexts.add(label)
            if (node.isClickable) {
                clickableButtons.add(label)
            }
        }
        if (node.isEditable) {
            editableFields.add(label.ifEmpty { node.viewIdResourceName ?: "input_field" })
        }

        for (i in 0 until node.childCount) {
            traverseUiTree(node.getChild(i), visibleTexts, clickableButtons, editableFields)
        }
    }

    private fun findClickableAncestor(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        var curr = node
        var depth = 0
        while (curr != null && depth < 6) {
            if (curr.isClickable) return curr
            curr = curr.parent
            depth++
        }
        return null
    }

    private fun findEditableDescendant(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isEditable) return node
        for (i in 0 until node.childCount) {
            val found = findEditableDescendant(node.getChild(i))
            if (found != null) return found
        }
        return null
    }

    private fun findScrollableNode(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isScrollable) return node
        for (i in 0 until node.childCount) {
            val found = findScrollableNode(node.getChild(i))
            if (found != null) return found
        }
        return null
    }

    private fun collectNodesByContentDescription(
        node: AccessibilityNodeInfo?,
        query: String,
        out: MutableList<AccessibilityNodeInfo>
    ) {
        if (node == null) return
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        if (desc.contains(query, ignoreCase = true)) {
            out.add(node)
        }
        for (i in 0 until node.childCount) {
            collectNodesByContentDescription(node.getChild(i), query, out)
        }
    }

    companion object {
        @Volatile
        var instance: SmftaAccessibilityService? = null
            internal set

        @Volatile
        var lastWindowEventTimestamp: Long = 0L
            internal set

        @Volatile
        var lastObservedPackageName: String = ""
            internal set

        /**
         * Optional hook for unit tests to simulate window/UI-tree readiness transitions
         * without requiring a real system-bound AccessibilityWindow hierarchy.
         */
        @Volatile
        var testWindowReadinessProvider: ((
            prevStepType: String,
            prevStepTarget: String,
            nextStep: JSONObject?,
            previousPackage: String,
            attempt: Int
        ) -> WindowReadinessStatus)? = null

        data class WindowReadinessStatus(
            val ready: Boolean,
            val activePackage: String,
            val reason: String
        )

        data class WindowWaitOutcome(
            val ready: Boolean,
            val activePackage: String,
            val elapsedMs: Long,
            val reason: String
        )

        fun isAccessibilityServiceEnabled(context: Context): Boolean {
            if (instance != null) return true
            return try {
                val enabledServices = Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                ).orEmpty()
                enabledServices.contains(context.packageName, ignoreCase = true)
            } catch (_: Throwable) {
                false
            }
        }

        private fun getActiveWindowPackage(): String {
            val rootPkg = try {
                instance?.rootInActiveWindow?.packageName?.toString().orEmpty()
            } catch (_: Throwable) {
                ""
            }
            return rootPkg.ifEmpty { lastObservedPackageName }
        }

        /**
         * Executes any single or multi-step phone automation command JSON and returns
         * a structured JSON result to feed back into the AI Engine.
         */
        fun executeCommand(context: Context, command: JSONObject): JSONObject {
            val type = command.optString("type", "").trim().lowercase()
            val target = command.optString("target", "").trim()
            val text = command.optString("text", "")
            val direction = command.optString("direction", "down")

            if (type == "open_app") {
                return openApplicationByNameOrPackage(context, target)
            }

            if (type == "multi_step") {
                val steps = command.optJSONArray("steps") ?: JSONArray()
                if (steps.length() == 0) {
                    return buildResult(false, "multi_step", null, "No steps provided in multi_step command")
                }

                val defaultTimeoutMs = command.optLong("timeoutMs", 0L)
                val pollIntervalMs = command.optLong("pollIntervalMs", 90L).coerceIn(10L, 250L)
                val stepResults = JSONArray()
                var allOk = true
                var failureSummary: String? = null

                for (i in 0 until steps.length()) {
                    val stepObj = steps.optJSONObject(i) ?: continue
                    val stepType = stepObj.optString("type", "").trim().lowercase()
                    val stepTarget = stepObj.optString("target", "").trim()
                    val preStepPackage = getActiveWindowPackage()

                    val res = executeCommand(context, stepObj)
                    val stepOk = res.optBoolean("ok", false)

                    if (!stepOk) {
                        allOk = false
                        val failMsg = "Step ${i + 1} ($stepType) failed: ${res.optString("message")}"
                        failureSummary = failMsg
                        stepResults.put(
                            JSONObject().apply {
                                put("stepIndex", i)
                                put("actionType", stepType)
                                put("target", stepTarget.ifEmpty { stepObj.optString("text") })
                                put("ok", false)
                                put("windowReady", false)
                                put("message", res.optString("message"))
                            }
                        )
                        break
                    }

                    var transitionOutcome = WindowWaitOutcome(
                        ready = true,
                        activePackage = getActiveWindowPackage(),
                        elapsedMs = 0L,
                        reason = "final_step"
                    )

                    if (i < steps.length() - 1) {
                        val nextStepObj = steps.optJSONObject(i + 1)
                        val stepSpecificTimeout = when {
                            stepObj.has("timeoutMs") -> stepObj.optLong("timeoutMs", 2500L)
                            stepObj.has("delayMs") && stepObj.optLong("delayMs", 0L) > 0L ->
                                stepObj.optLong("delayMs", 1500L)
                            defaultTimeoutMs > 0L -> defaultTimeoutMs
                            stepType == "open_app" || stepType == "navigate" -> 3500L
                            else -> 1800L
                        }.coerceIn(50L, 6000L)

                        transitionOutcome = awaitWindowAndUiTreeReady(
                            prevStepType = stepType,
                            prevStepTarget = stepTarget,
                            nextStep = nextStepObj,
                            previousPackage = preStepPackage,
                            timeoutMs = stepSpecificTimeout,
                            pollIntervalMs = pollIntervalMs
                        )
                    }

                    stepResults.put(
                        JSONObject().apply {
                            put("stepIndex", i)
                            put("actionType", stepType)
                            put("target", stepTarget.ifEmpty { stepObj.optString("text") })
                            put("ok", true)
                            put("windowReady", transitionOutcome.ready)
                            put("activePackage", transitionOutcome.activePackage)
                            put("transitionElapsedMs", transitionOutcome.elapsedMs)
                            put("message", res.optString("message"))
                        }
                    )

                    if (!transitionOutcome.ready && i < steps.length() - 1) {
                        allOk = false
                        val nextStepObj = steps.optJSONObject(i + 1)
                        val nextType = nextStepObj?.optString("type", "unknown").orEmpty()
                        val nextTarget = nextStepObj?.optString("target", "").orEmpty()
                        val timeoutMsg =
                            "Timed out after ${transitionOutcome.elapsedMs}ms waiting for target window/UI tree before step ${i + 2} ($nextType${if (nextTarget.isNotEmpty()) " '$nextTarget'" else ""}): ${transitionOutcome.reason}"
                        failureSummary = timeoutMsg
                        stepResults.put(
                            JSONObject().apply {
                                put("stepIndex", i + 1)
                                put("actionType", nextType)
                                put("target", nextTarget)
                                put("ok", false)
                                put("windowReady", false)
                                put("activePackage", transitionOutcome.activePackage)
                                put("transitionElapsedMs", transitionOutcome.elapsedMs)
                                put("message", timeoutMsg)
                            }
                        )
                        break
                    }
                }

                return JSONObject().apply {
                    put("ok", allOk)
                    put("actionType", "multi_step")
                    put(
                        "message",
                        if (allOk) {
                            "Executed all ${steps.length()} automation steps successfully"
                        } else {
                            failureSummary ?: "Multi-step execution failed"
                        }
                    )
                    put("stepResults", stepResults)
                    put("timestamp", System.currentTimeMillis())
                }
            }

            val service = instance
                ?: return buildResult(
                    ok = false,
                    actionType = type.ifEmpty { "unknown" },
                    target = target,
                    message = "SMFTA Accessibility Service is not enabled. Enable Accessibility Permission in Settings."
                )

            return when (type) {
                "click" -> service.clickByTextOrViewId(target)
                "enter_text", "type_text" -> service.enterTextIntoField(target.ifEmpty { null }, text)
                "scroll" -> service.scrollActiveScreen(direction.ifEmpty { target.ifEmpty { "down" } })
                "back" -> service.performBack()
                "navigate" -> service.performNavigation(target)
                "read_ui", "read_screen" -> service.readScreenUiSnapshot()
                else -> buildResult(false, type, target, "Unsupported automation action type: $type")
            }
        }

        internal fun awaitWindowAndUiTreeReady(
            prevStepType: String,
            prevStepTarget: String,
            nextStep: JSONObject?,
            previousPackage: String,
            timeoutMs: Long,
            pollIntervalMs: Long = 90L
        ): WindowWaitOutcome {
            val startMs = System.currentTimeMillis()
            val boundedTimeout = timeoutMs.coerceIn(40L, 6000L)
            val isMainThread = Looper.myLooper() == Looper.getMainLooper()
            // Avoid long blocking on the main thread if invoked synchronously from UI
            val maxWaitMs = if (isMainThread && testWindowReadinessProvider == null) {
                boundedTimeout.coerceAtMost(350L)
            } else {
                boundedTimeout
            }

            var attempt = 0
            var lastStatus = WindowReadinessStatus(
                ready = false,
                activePackage = previousPackage,
                reason = "Waiting for Accessibility window hierarchy"
            )

            while (true) {
                attempt++
                val customProvider = testWindowReadinessProvider
                lastStatus = if (customProvider != null) {
                    customProvider(prevStepType, prevStepTarget, nextStep, previousPackage, attempt)
                } else {
                    evaluateLiveWindowReadiness(prevStepType, prevStepTarget, nextStep, previousPackage)
                }

                val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
                if (lastStatus.ready) {
                    return WindowWaitOutcome(
                        ready = true,
                        activePackage = lastStatus.activePackage,
                        elapsedMs = elapsed,
                        reason = lastStatus.reason
                    )
                }
                if (elapsed >= maxWaitMs) {
                    return WindowWaitOutcome(
                        ready = false,
                        activePackage = lastStatus.activePackage,
                        elapsedMs = elapsed,
                        reason = lastStatus.reason
                    )
                }
                try {
                    Thread.sleep(pollIntervalMs.coerceAtMost((maxWaitMs - elapsed).coerceAtLeast(10L)))
                } catch (_: InterruptedException) {
                    val interruptedElapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
                    return WindowWaitOutcome(
                        ready = false,
                        activePackage = lastStatus.activePackage,
                        elapsedMs = interruptedElapsed,
                        reason = "Interrupted while waiting for window transition"
                    )
                }
            }
        }

        private fun evaluateLiveWindowReadiness(
            prevStepType: String,
            prevStepTarget: String,
            nextStep: JSONObject?,
            previousPackage: String
        ): WindowReadinessStatus {
            val service = instance
                ?: return WindowReadinessStatus(
                    ready = false,
                    activePackage = "",
                    reason = "Accessibility Service is not connected"
                )

            val root = try {
                service.rootInActiveWindow
            } catch (_: Throwable) {
                null
            } ?: return WindowReadinessStatus(
                ready = false,
                activePackage = "",
                reason = "Active window root is null (window still transitioning)"
            )

            val activePkg = root.packageName?.toString().orEmpty()
            val hasUiNodes = root.childCount > 0 || !root.text.isNullOrBlank() || !root.contentDescription.isNullOrBlank()
            if (!hasUiNodes) {
                return WindowReadinessStatus(
                    ready = false,
                    activePackage = activePkg,
                    reason = "Active window '$activePkg' has empty UI tree"
                )
            }

            if (prevStepType == "open_app" && prevStepTarget.isNotBlank()) {
                val expectedPkgHint = resolveExpectedPackageHint(prevStepTarget)
                val packageChanged = previousPackage.isNotEmpty() && !activePkg.equals(previousPackage, ignoreCase = true)
                val matchesTargetHint = expectedPkgHint.isNotEmpty() && activePkg.contains(expectedPkgHint, ignoreCase = true)
                if (!packageChanged && !matchesTargetHint && previousPackage.isNotEmpty()) {
                    return WindowReadinessStatus(
                        ready = false,
                        activePackage = activePkg,
                        reason = "Waiting for app '$prevStepTarget' window to replace '$previousPackage' (current='$activePkg')"
                    )
                }
            }

            val nextType = nextStep?.optString("type", "")?.trim()?.lowercase().orEmpty()
            val nextTarget = nextStep?.optString("target", "")?.trim().orEmpty()

            if (nextType == "click" && nextTarget.isNotEmpty()) {
                val foundByText = !root.findAccessibilityNodeInfosByText(nextTarget).isNullOrEmpty()
                val foundById = nextTarget.contains(":id/") && !root.findAccessibilityNodeInfosByViewId(nextTarget).isNullOrEmpty()
                val descMatches = mutableListOf<AccessibilityNodeInfo>()
                if (!foundByText && !foundById) {
                    service.collectNodesByContentDescription(root, nextTarget, descMatches)
                }
                if (!foundByText && !foundById && descMatches.isEmpty()) {
                    return WindowReadinessStatus(
                        ready = false,
                        activePackage = activePkg,
                        reason = "Target UI element '$nextTarget' not yet present in '$activePkg'"
                    )
                }
            } else if ((nextType == "enter_text" || nextType == "type_text")) {
                val hasEditable = if (nextTarget.isNotEmpty()) {
                    val byText = root.findAccessibilityNodeInfosByText(nextTarget).orEmpty()
                    byText.any { it.isEditable } || service.findEditableDescendant(root) != null
                } else {
                    root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.isEditable == true ||
                        service.findEditableDescendant(root) != null
                }
                if (!hasEditable) {
                    return WindowReadinessStatus(
                        ready = false,
                        activePackage = activePkg,
                        reason = "No editable text field ready yet in '$activePkg'"
                    )
                }
            }

            return WindowReadinessStatus(
                ready = true,
                activePackage = activePkg,
                reason = "Window '$activePkg' and Accessibility UI tree ready"
            )
        }

        private fun resolveExpectedPackageHint(query: String): String {
            return when (query.trim().lowercase()) {
                "whatsapp" -> "com.whatsapp"
                "youtube" -> "com.google.android.youtube"
                "chrome" -> "com.android.chrome"
                "gmail" -> "com.google.android.gm"
                "maps" -> "com.google.android.apps.maps"
                "facebook" -> "com.facebook.katana"
                "messenger" -> "com.facebook.orca"
                "telegram" -> "org.telegram.messenger"
                "instagram" -> "com.instagram.android"
                "settings", "সেটিংস" -> "settings"
                else -> query.trim().lowercase()
            }
        }

        private fun openApplicationByNameOrPackage(context: Context, query: String): JSONObject {
            val cleanQuery = query.trim()
            if (cleanQuery.isEmpty()) {
                return buildResult(false, "open_app", query, "Application name or package is required")
            }

            return try {
                val pm = context.packageManager
                // 1. Direct package name launch check
                val directIntent = pm.getLaunchIntentForPackage(cleanQuery)
                if (directIntent != null) {
                    directIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(directIntent)
                    return buildResult(true, "open_app", cleanQuery, "Opened application $cleanQuery")
                }

                // 2. Common well-known system/popular app aliases
                val lower = cleanQuery.lowercase()
                val commonPackages = mapOf(
                    "whatsapp" to "com.whatsapp",
                    "youtube" to "com.google.android.youtube",
                    "chrome" to "com.android.chrome",
                    "gmail" to "com.google.android.gm",
                    "maps" to "com.google.android.apps.maps",
                    "facebook" to "com.facebook.katana",
                    "messenger" to "com.facebook.orca",
                    "telegram" to "org.telegram.messenger",
                    "instagram" to "com.instagram.android"
                )
                val mappedPkg = commonPackages[lower]
                if (mappedPkg != null) {
                    val mappedIntent = pm.getLaunchIntentForPackage(mappedPkg)
                    if (mappedIntent != null) {
                        mappedIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(mappedIntent)
                        return buildResult(true, "open_app", cleanQuery, "Opened $cleanQuery ($mappedPkg)")
                    }
                }

                if (lower == "settings" || lower == "সেটিংস") {
                    val settingsIntent = Intent(Settings.ACTION_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(settingsIntent)
                    return buildResult(true, "open_app", "Settings", "Opened Android System Settings")
                }

                // 3. Search installed launchable activities by app label
                val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                }
                val resolveInfos = pm.queryIntentActivities(mainIntent, 0)
                val matched = resolveInfos.firstOrNull { info ->
                    val label = info.loadLabel(pm)?.toString().orEmpty()
                    val pkg = info.activityInfo?.packageName.orEmpty()
                    label.equals(cleanQuery, ignoreCase = true) ||
                        label.contains(cleanQuery, ignoreCase = true) ||
                        pkg.contains(cleanQuery, ignoreCase = true)
                }

                if (matched != null) {
                    val pkgName = matched.activityInfo.packageName
                    val launchIntent = pm.getLaunchIntentForPackage(pkgName)
                    if (launchIntent != null) {
                        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(launchIntent)
                        val label = matched.loadLabel(pm)?.toString().orEmpty()
                        return buildResult(true, "open_app", cleanQuery, "Opened $label ($pkgName)")
                    }
                }

                buildResult(false, "open_app", cleanQuery, "App '$cleanQuery' is not installed on this device")
            } catch (e: Throwable) {
                buildResult(false, "open_app", cleanQuery, "Failed to open '$cleanQuery': ${e.message}")
            }
        }

        private fun buildResult(
            ok: Boolean,
            actionType: String,
            target: String?,
            message: String
        ): JSONObject {
            return JSONObject().apply {
                put("ok", ok)
                put("actionType", actionType)
                if (!target.isNullOrBlank()) put("target", target)
                put("message", message)
                put("timestamp", System.currentTimeMillis())
            }
        }
    }
}
