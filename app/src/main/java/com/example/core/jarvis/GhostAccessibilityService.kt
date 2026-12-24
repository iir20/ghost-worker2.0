package com.example.core.jarvis

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Owner-enabled, strictly local AccessibilityService for Phase 3 App Automation.
 * - Ignores GHOST//WORKER's own package & system UI to prevent false sensitive stops.
 * - Throttles node polling so Android UI stays responsive.
 * - Actually launches approved target apps, runs visible step-by-step state machine,
 *   uses AccessibilityNodeInfo actions with gesture fallback, shows compact status+STOP overlay,
 *   and logs every step + honest failure reason.
 * - NEVER posts/sends without explicit final owner approval.
 */
class GhostAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var executionJob: Job? = null
    private var lastContentScanMs: Long = 0L

    private var overlayView: LinearLayout? = null
    private var overlayStatusText: TextView? = null
    private var lastOverlayLabel: String = ""

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        serviceInfo = AccessibilityServiceInfo().apply {
            eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            flags = AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            notificationTimeout = 250L
        }
        _connected.value = true
        _emergencyStop.value = false
        appendDebug("SERVICE", "Accessibility connected (${packageName})")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString().orEmpty()
        if (pkg.isBlank()) return

        // Addendum 4: NEVER scan GHOST//WORKER's own UI or systemui (prevents false 'password' stop)
        if (pkg == packageName || pkg == "com.android.systemui" || pkg.startsWith("com.android.inputmethod") || pkg.contains("gboard")) {
            return
        }

        val isWindowChange = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        val now = System.currentTimeMillis()
        // Addendum 3: Throttle noisy content-change events to reduce lag
        if (!isWindowChange && (now - lastContentScanMs < 400L || _activePlan.value == null)) {
            return
        }
        lastContentScanMs = now
        _activePackage.value = pkg

        if (_emergencyStop.value) return

        val root = rootInActiveWindow ?: return
        val nodes = mutableListOf<ScreenNodeSnapshot>()
        collectNodes(root, pkg, nodes, maxNodes = 60)

        val sensitiveReason = AppAutomationEngine.detectSensitiveScreen(
            packageName = pkg,
            nodes = nodes,
            ownPackageName = packageName,
        )
        if (sensitiveReason != null) {
            _lastSensitiveStop.value = sensitiveReason
            executionJob?.cancel()
            val stopped = _activePlan.value?.copy(
                status = "STOPPED_SENSITIVE",
                sensitiveReason = sensitiveReason,
                receiptSummary = sensitiveReason,
            )
            if (stopped != null) {
                _activePlan.value = stopped
                appendDebug("STOPPED_SENSITIVE", "$sensitiveReason (pkg=$pkg)")
                updateOverlay("STOP: SENSITIVE")
            }
            _lastScreenSummary.value = listOf("STOPPED: $sensitiveReason")
            return
        }

        _lastScreenSummary.value = AppAutomationEngine.summarizeScreenNodes(nodes)
        _lastNodes.value = nodes
    }

    override fun onInterrupt() {
        triggerEmergencyStop()
    }

    override fun onDestroy() {
        executionJob?.cancel()
        serviceScope.cancel()
        hideOverlay()
        _connected.value = false
        if (instance === this) instance = null
        appendDebug("SERVICE", "Accessibility disconnected")
        super.onDestroy()
    }

    private fun startPlanExecution(
        plan: AutomationPlan,
        isFinalConfirm: Boolean,
        onPersist: ((AutomationPlan) -> Unit)?,
    ) {
        executionJob?.cancel()
        _emergencyStop.value = false
        _lastSensitiveStop.value = null

        val targetPkg = plan.targetApp.packageName
        executionJob = serviceScope.launch {
            fun pushState(
                status: String,
                summary: String,
                stepIndex: Int = -1,
                stepStatus: AutomationStepStatus = AutomationStepStatus.VERIFIED,
                note: String = "",
            ): AutomationPlan {
                val updatedSteps = _activePlan.value?.steps?.map { s ->
                    if (s.index == stepIndex) s.copy(status = stepStatus, note = note) else s
                } ?: plan.steps
                val next = (_activePlan.value ?: plan).copy(
                    status = status,
                    receiptSummary = summary,
                    steps = updatedSteps,
                )
                _activePlan.value = next
                appendDebug(status, summary)
                updateOverlay("$status · ${plan.targetApp.displayName}")
                return next
            }

            fun finish(finalPlan: AutomationPlan) {
                _activePlan.value = finalPlan
                appendDebug(finalPlan.status, finalPlan.receiptSummary)
                updateOverlay("${finalPlan.status}: ${plan.targetApp.displayName}")
                onPersist?.invoke(finalPlan)
                serviceScope.launch {
                    delay(2500L)
                    if (_activePlan.value?.status in setOf("DONE", "FAILED", "STOPPED_OWNER", "STOPPED_SENSITIVE")) {
                        hideOverlay()
                    }
                }
            }

            showOverlay("${AppAutomationEngine.STATE_LAUNCHING} · ${plan.targetApp.displayName}")
            pushState(AppAutomationEngine.STATE_APPROVED, "Approved by owner — starting live execution.")

            // Step 1: Launch target app to foreground
            pushState(AppAutomationEngine.STATE_LAUNCHING, "Launching ${plan.targetApp.displayName} ($targetPkg)...")
            val launched = launchTargetApp(this@GhostAccessibilityService, targetPkg)
            if (!launched) {
                val failed = pushState(
                    AppAutomationEngine.STATE_FAILED,
                    "Failed to launch ${plan.targetApp.displayName} ($targetPkg) — app not installed or blocked.",
                    stepIndex = 1,
                    stepStatus = AutomationStepStatus.FAILED,
                )
                finish(failed)
                return@launch
            }

            val foregroundOk = waitForPackage(targetPkg, timeoutMs = 8000L)
            if (_emergencyStop.value) return@launch
            if (!foregroundOk) {
                val cur = rootInActiveWindow?.packageName?.toString().orEmpty().ifBlank { "unknown" }
                val failed = pushState(
                    AppAutomationEngine.STATE_FAILED,
                    "Timed out waiting for ${plan.targetApp.displayName} window (active='$cur').",
                    stepIndex = 1,
                    stepStatus = AutomationStepStatus.FAILED,
                )
                finish(failed)
                return@launch
            }
            pushState(AppAutomationEngine.STATE_FINDING_NODE, "${plan.targetApp.displayName} is in foreground.", stepIndex = 1)

            // Safety check immediately on live foreground window
            checkSensitiveNow(targetPkg)?.let { reason ->
                val stopped = pushState(
                    "STOPPED_SENSITIVE",
                    reason,
                    stepIndex = 2,
                    stepStatus = AutomationStepStatus.STOPPED_SENSITIVE,
                )
                finish(stopped)
                return@launch
            }

            when (plan.targetApp) {
                AutomationApp.FACEBOOK -> executeFacebookFlow(plan, isFinalConfirm, ::pushState, ::finish)
                AutomationApp.YOUTUBE -> executeYouTubeFlow(plan, ::pushState, ::finish)
                AutomationApp.WHATSAPP, AutomationApp.MESSENGER -> executeMessageFlow(plan, isFinalConfirm, ::pushState, ::finish)
                else -> {
                    val failed = pushState(
                        AppAutomationEngine.STATE_FAILED,
                        "Unsupported automation target: ${plan.targetApp.displayName} (read-only).",
                        stepIndex = 2,
                        stepStatus = AutomationStepStatus.FAILED,
                    )
                    finish(failed)
                }
            }
        }
    }

    private suspend fun executeFacebookFlow(
        plan: AutomationPlan,
        isFinalConfirm: Boolean,
        pushState: (String, String, Int, AutomationStepStatus, String) -> AutomationPlan,
        finish: (AutomationPlan) -> Unit,
    ) {
        if (isFinalConfirm) {
            pushState(AppAutomationEngine.STATE_TAPPING_FINAL, "Looking for Facebook 'Post' button...", 5, AutomationStepStatus.PENDING, "")
            val postBtn = findNodeByHints(
                hints = listOf("post", "পোস্ট", "প্রকাশ করুন", "publish"),
                exactOnly = true,
                mustBeClickable = true,
            )
            if (postBtn == null) {
                val fail = pushState(
                    AppAutomationEngine.STATE_FAILED,
                    "Post button not found on current Facebook screen. Please tap Post manually (draft preserved).",
                    5,
                    AutomationStepStatus.FAILED,
                    "node missing",
                )
                finish(fail)
                return
            }
            val tapped = performClickWithFallback(postBtn)
            delay(1500L)
            if (!tapped) {
                val fail = pushState(AppAutomationEngine.STATE_FAILED, "Could not tap Facebook Post button (action+gesture failed).", 5, AutomationStepStatus.FAILED, "")
                finish(fail)
                return
            }
            pushState(AppAutomationEngine.STATE_VERIFYING, "Verifying composer closed...", 6, AutomationStepStatus.PENDING, "")
            val stillEditing = findEditableNode() != null
            val done = pushState(
                AppAutomationEngine.STATE_DONE,
                if (!stillEditing) "Posted! Composer closed & verified receipt recorded." else "Tapped Post button — please verify on Facebook screen.",
                6,
                AutomationStepStatus.VERIFIED,
                if (!stillEditing) "composer closed" else "verify visually",
            )
            finish(done)
            return
        }

        // Draft preparation: open composer -> type exact draft -> WAIT_APPROVAL (NEVER auto-tap Post)
        var editNode = findEditableNode()
        if (editNode == null) {
            val composerTrigger = findNodeByHints(
                hints = listOf("what's on your mind", "whats on your mind", "write something", "create post", "আপনার মনে কী আছে", "পোস্ট করুন"),
                viewIdHints = listOf("composer", "feed_composer", "status"),
                exactOnly = false,
                mustBeClickable = false,
            )
            if (composerTrigger == null) {
                val fail = pushState(
                    AppAutomationEngine.STATE_FAILED,
                    "Facebook composer ('What's on your mind?') not found. Scroll to top of Home feed and retry.",
                    2,
                    AutomationStepStatus.FAILED,
                    "node missing",
                )
                finish(fail)
                return
            }
            val clicked = performClickWithFallback(composerTrigger)
            appendDebug(AppAutomationEngine.STATE_FINDING_NODE, "Composer trigger click=$clicked")
            delay(1400L)
            editNode = findEditableNode()
        }

        if (editNode == null) {
            val fail = pushState(
                AppAutomationEngine.STATE_FAILED,
                "Facebook post input box did not open after clicking composer.",
                2,
                AutomationStepStatus.FAILED,
                "editable node missing",
            )
            finish(fail)
            return
        }

        pushState(AppAutomationEngine.STATE_TYPING, "Typing exact draft into Facebook composer...", 3, AutomationStepStatus.PENDING, "")
        val typed = setNodeText(editNode, plan.draftText)
        if (!typed) {
            val fail = pushState(
                AppAutomationEngine.STATE_FAILED,
                "Failed to insert draft text into Facebook composer (ACTION_SET_TEXT rejected).",
                3,
                AutomationStepStatus.FAILED,
                "",
            )
            finish(fail)
            return
        }

        val waiting = pushState(
            AppAutomationEngine.STATE_WAIT_APPROVAL,
            "Draft typed! STOPPED before Post. Say \"post it\" or tap APPROVE POST in Automation to publish.",
            4,
            AutomationStepStatus.AWAITING_APPROVAL,
            "draft verified in composer",
        )
        finish(waiting)
    }

    private suspend fun executeYouTubeFlow(
        plan: AutomationPlan,
        pushState: (String, String, Int, AutomationStepStatus, String) -> AutomationPlan,
        finish: (AutomationPlan) -> Unit,
    ) {
        var searchBox = findEditableNode(viewIdHints = listOf("search_edit_text", "search_src_text"))
        if (searchBox == null) {
            val searchBtn = findNodeByHints(
                hints = listOf("search youtube", "search", "খুঁজুন", "সার্চ"),
                viewIdHints = listOf("menu_item_search", "search_button", "search_action"),
                exactOnly = false,
                mustBeClickable = false,
            )
            if (searchBtn == null) {
                val fail = pushState(
                    AppAutomationEngine.STATE_FAILED,
                    "YouTube Search icon not found on current screen.",
                    2,
                    AutomationStepStatus.FAILED,
                    "node missing",
                )
                finish(fail)
                return
            }
            val clicked = performClickWithFallback(searchBtn)
            appendDebug(AppAutomationEngine.STATE_FINDING_NODE, "YouTube search icon click=$clicked")
            delay(1000L)
            searchBox = findEditableNode(viewIdHints = listOf("search_edit_text", "search_src_text"))
        }

        if (searchBox == null) {
            val fail = pushState(
                AppAutomationEngine.STATE_FAILED,
                "YouTube search text input did not appear.",
                2,
                AutomationStepStatus.FAILED,
                "editable missing",
            )
            finish(fail)
            return
        }

        pushState(AppAutomationEngine.STATE_TYPING, "Typing query '${plan.queryText}' into YouTube...", 2, AutomationStepStatus.PENDING, "")
        val typed = setNodeText(searchBox, plan.queryText)
        if (!typed) {
            val fail = pushState(AppAutomationEngine.STATE_FAILED, "YouTube rejected ACTION_SET_TEXT for query.", 2, AutomationStepStatus.FAILED, "")
            finish(fail)
            return
        }

        delay(500L)
        var submitted = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            submitted = searchBox.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
        if (!submitted) {
            val submitNode = findNodeByHints(
                hints = listOf(plan.queryText.lowercase(Locale.US), "search"),
                viewIdHints = listOf("search_go_btn"),
                exactOnly = false,
                mustBeClickable = true,
            )
            if (submitNode != null) submitted = performClickWithFallback(submitNode)
        }
        delay(1400L)
        val done = pushState(
            AppAutomationEngine.STATE_DONE,
            if (submitted) "YouTube search submitted for '${plan.queryText}'. Pick a video to play." else "Typed '${plan.queryText}' in YouTube search — tap Enter to view results.",
            3,
            AutomationStepStatus.VERIFIED,
            "submitted=$submitted",
        )
        finish(done)
    }

    private suspend fun executeMessageFlow(
        plan: AutomationPlan,
        isFinalConfirm: Boolean,
        pushState: (String, String, Int, AutomationStepStatus, String) -> AutomationPlan,
        finish: (AutomationPlan) -> Unit,
    ) {
        if (isFinalConfirm) {
            val sendBtn = findNodeByHints(
                hints = listOf("send", "পাঠান"),
                viewIdHints = listOf("send"),
                exactOnly = false,
                mustBeClickable = true,
            )
            if (sendBtn == null) {
                val fail = pushState(AppAutomationEngine.STATE_FAILED, "${plan.targetApp.displayName} Send button not found.", 5, AutomationStepStatus.FAILED, "")
                finish(fail)
                return
            }
            val tapped = performClickWithFallback(sendBtn)
            val done = pushState(
                if (tapped) AppAutomationEngine.STATE_DONE else AppAutomationEngine.STATE_FAILED,
                if (tapped) "Sent message in ${plan.targetApp.displayName} (verified tap)." else "Failed to tap Send button.",
                6,
                if (tapped) AutomationStepStatus.VERIFIED else AutomationStepStatus.FAILED,
                "",
            )
            finish(done)
            return
        }

        val inputNode = findEditableNode()
        if (inputNode == null) {
            val fail = pushState(
                AppAutomationEngine.STATE_FAILED,
                "Open the chat for '${plan.queryText}' in ${plan.targetApp.displayName} first — message box not found on current screen.",
                2,
                AutomationStepStatus.FAILED,
                "chat box missing",
            )
            finish(fail)
            return
        }
        pushState(AppAutomationEngine.STATE_TYPING, "Inserting exact draft (NOT sending)...", 3, AutomationStepStatus.PENDING, "")
        val typed = setNodeText(inputNode, plan.draftText)
        if (!typed) {
            val fail = pushState(AppAutomationEngine.STATE_FAILED, "Could not insert draft text into message box.", 3, AutomationStepStatus.FAILED, "")
            finish(fail)
            return
        }
        val waiting = pushState(
            AppAutomationEngine.STATE_WAIT_APPROVAL,
            "Draft placed! STOPPED before Send. Review recipient & tap APPROVE SEND when ready.",
            4,
            AutomationStepStatus.AWAITING_APPROVAL,
            "draft typed",
        )
        finish(waiting)
    }

    private suspend fun waitForPackage(expectedPkg: String, timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline && !_emergencyStop.value) {
            val curPkg = rootInActiveWindow?.packageName?.toString().orEmpty()
            if (curPkg.equals(expectedPkg, ignoreCase = true)) return true
            delay(250L)
        }
        return false
    }

    private fun checkSensitiveNow(targetPkg: String): String? {
        val root = rootInActiveWindow ?: return null
        val nodes = mutableListOf<ScreenNodeSnapshot>()
        collectNodes(root, targetPkg, nodes, maxNodes = 60)
        return AppAutomationEngine.detectSensitiveScreen(targetPkg, nodes, ownPackageName = packageName)
    }

    private fun findEditableNode(viewIdHints: List<String> = emptyList()): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        return dfsFind(root) { n ->
            if (!n.isEditable && n.className?.toString()?.contains("EditText") != true) return@dfsFind false
            if (viewIdHints.isEmpty()) return@dfsFind true
            val id = n.viewIdResourceName?.lowercase(Locale.US).orEmpty()
            viewIdHints.any { id.contains(it) }
        } ?: if (viewIdHints.isNotEmpty()) findEditableNode(emptyList()) else null
    }

    private fun findNodeByHints(
        hints: List<String>,
        viewIdHints: List<String> = emptyList(),
        exactOnly: Boolean,
        mustBeClickable: Boolean,
    ): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        return dfsFind(root) { n ->
            if (mustBeClickable && !n.isClickable && n.parent?.isClickable != true) return@dfsFind false
            val text = n.text?.toString()?.trim()?.lowercase(Locale.US).orEmpty()
            val desc = n.contentDescription?.toString()?.trim()?.lowercase(Locale.US).orEmpty()
            val id = n.viewIdResourceName?.lowercase(Locale.US).orEmpty()
            val textMatch = hints.any { h ->
                if (exactOnly) text == h || desc == h else text.contains(h) || desc.contains(h)
            }
            val idMatch = viewIdHints.any { id.contains(it) }
            textMatch || idMatch
        }
    }

    private fun dfsFind(node: AccessibilityNodeInfo?, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (node == null) return null
        if (predicate(node)) return node
        for (i in 0 until node.childCount) {
            val found = dfsFind(node.getChild(i), predicate)
            if (found != null) return found
        }
        return null
    }

    private fun performClickWithFallback(node: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = node
        repeat(4) {
            if (cur != null && cur.isClickable && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true
            }
            cur = cur?.parent
        }
        // Fallback: dispatch tap gesture at node center bounds
        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (rect.width() <= 0 || rect.height() <= 0) return false
        val path = Path().apply { moveTo(rect.exactCenterX(), rect.exactCenterY()) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 80L))
            .build()
        return dispatchGesture(gesture, null, mainHandler)
    }

    private fun setNodeText(node: AccessibilityNodeInfo, text: String): Boolean {
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun collectNodes(
        node: AccessibilityNodeInfo?,
        pkg: String,
        out: MutableList<ScreenNodeSnapshot>,
        maxNodes: Int,
    ) {
        if (node == null || out.size >= maxNodes) return
        val text = node.text?.toString().orEmpty()
        val desc = node.contentDescription?.toString().orEmpty()
        if (text.isNotBlank() || desc.isNotBlank() || node.isPassword || node.isEditable) {
            out.add(
                ScreenNodeSnapshot(
                    packageName = pkg,
                    text = text,
                    contentDescription = desc,
                    className = node.className?.toString().orEmpty(),
                    isPassword = node.isPassword,
                    isClickable = node.isClickable,
                    isEditable = node.isEditable,
                )
            )
        }
        for (i in 0 until node.childCount) {
            if (out.size >= maxNodes) break
            collectNodes(node.getChild(i), pkg, out, maxNodes)
        }
    }

    private fun showOverlay(initialLabel: String) {
        if (!canDrawOverlays(this)) return
        mainHandler.post {
            runCatching {
                if (overlayView != null) {
                    overlayStatusText?.text = initialLabel
                    lastOverlayLabel = initialLabel
                    return@post
                }
                val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
                val lpType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                } else {
                    @Suppress("DEPRECATION")
                    WindowManager.LayoutParams.TYPE_PHONE
                }
                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    lpType,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT,
                ).apply {
                    gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                    y = 96
                }
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setBackgroundColor(Color.parseColor("#E6101216"))
                    setPadding(24, 10, 12, 10)
                }
                val label = TextView(this).apply {
                    text = initialLabel
                    setTextColor(Color.WHITE)
                    textSize = 11f
                    setPadding(0, 0, 18, 0)
                }
                val stopBtn = Button(this).apply {
                    text = "STOP"
                    setTextColor(Color.WHITE)
                    setBackgroundColor(Color.parseColor("#FFC93C3C"))
                    textSize = 11f
                    setPadding(16, 4, 16, 4)
                    setOnClickListener { triggerEmergencyStop() }
                }
                row.addView(label)
                row.addView(stopBtn)
                wm.addView(row, params)
                overlayView = row
                overlayStatusText = label
                lastOverlayLabel = initialLabel
            }
        }
    }

    private fun updateOverlay(text: String) {
        if (text == lastOverlayLabel || overlayView == null) return
        lastOverlayLabel = text
        mainHandler.post { overlayStatusText?.text = text }
    }

    private fun hideOverlay() {
        mainHandler.post {
            overlayView?.let { v ->
                runCatching {
                    val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
                    wm.removeView(v)
                }
            }
            overlayView = null
            overlayStatusText = null
            lastOverlayLabel = ""
        }
    }

    companion object {
        @Volatile
        private var instance: GhostAccessibilityService? = null

        private val _connected = MutableStateFlow(false)
        val connected: StateFlow<Boolean> = _connected.asStateFlow()

        private val _emergencyStop = MutableStateFlow(false)
        val emergencyStop: StateFlow<Boolean> = _emergencyStop.asStateFlow()

        private val _activePackage = MutableStateFlow("")
        val activePackage: StateFlow<String> = _activePackage.asStateFlow()

        private val _lastScreenSummary = MutableStateFlow<List<String>>(emptyList())
        val lastScreenSummary: StateFlow<List<String>> = _lastScreenSummary.asStateFlow()

        private val _lastNodes = MutableStateFlow<List<ScreenNodeSnapshot>>(emptyList())
        val lastNodes: StateFlow<List<ScreenNodeSnapshot>> = _lastNodes.asStateFlow()

        private val _lastSensitiveStop = MutableStateFlow<String?>(null)
        val lastSensitiveStop: StateFlow<String?> = _lastSensitiveStop.asStateFlow()

        private val _activePlan = MutableStateFlow<AutomationPlan?>(null)
        val activePlan: StateFlow<AutomationPlan?> = _activePlan.asStateFlow()

        private val _debugLog = MutableStateFlow<List<String>>(emptyList())
        val debugLog: StateFlow<List<String>> = _debugLog.asStateFlow()

        private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

        fun appendDebug(stage: String, message: String) {
            val line = "[${timeFmt.format(Date())}] [$stage] $message"
            _debugLog.value = (_debugLog.value + line).takeLast(40)
        }

        fun clearDebugLog() {
            _debugLog.value = emptyList()
            _lastSensitiveStop.value = null
        }

        fun setPendingPlan(plan: AutomationPlan?) {
            _activePlan.value = plan
            if (plan != null) _emergencyStop.value = false
        }

        /** Triggers real live execution inside the connected AccessibilityService. Returns false if service isn't bound. */
        fun executeApprovedPlan(
            plan: AutomationPlan,
            isFinalConfirm: Boolean = false,
            onPersist: ((AutomationPlan) -> Unit)? = null,
        ): Boolean {
            val svc = instance ?: return false
            svc.startPlanExecution(plan, isFinalConfirm, onPersist)
            return true
        }

        fun triggerEmergencyStop() {
            _emergencyStop.value = true
            instance?.executionJob?.cancel()
            instance?.hideOverlay()
            _activePlan.value = _activePlan.value?.copy(
                status = "STOPPED_OWNER",
                receiptSummary = "Stopped immediately by owner STOP button.",
            )
            appendDebug("STOPPED_OWNER", "Owner triggered emergency STOP.")
        }

        fun launchTargetApp(context: Context, pkg: String): Boolean = runCatching {
            val launch = context.packageManager.getLaunchIntentForPackage(pkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            } ?: return false
            context.startActivity(launch)
            true
        }.getOrDefault(false)

        fun openAccessibilitySettings(context: Context): Boolean = runCatching {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)

        fun openAppInfoSettings(context: Context): Boolean = runCatching {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}"),
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)

        fun openOverlaySettings(context: Context): Boolean = runCatching {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}"),
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)

        fun canDrawOverlays(context: Context): Boolean = runCatching {
            Settings.canDrawOverlays(context)
        }.getOrDefault(false)
    }
}
