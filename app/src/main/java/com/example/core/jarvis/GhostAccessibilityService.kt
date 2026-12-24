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
import android.graphics.drawable.GradientDrawable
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
 * Owner-enabled, strictly local AccessibilityService for v3.0 App Automation.
 * - Proven specific flows FIRST: Facebook, YouTube Search+Play, YouTube Shorts Watcher,
 *   WhatsApp/Messenger recipient search+draft, Chrome Search, CapCut Slideshow, Free Fire Menu-Only.
 * - Generic any-app fallback SECOND with live node choices + scroll self-heal (max 2 retries).
 * - Teach-a-Flow Recipe Recorder (skips own app and password/sensitive fields).
 * - Optional compact floating Jarvis orb + STOP overlay (owner-enabled SYSTEM_ALERT_WINDOW).
 * - NEVER posts/sends/exports/likes without explicit owner approval.
 */
class GhostAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var executionJob: Job? = null
    private var lastContentScanMs: Long = 0L

    private var overlayView: LinearLayout? = null
    private var overlayStatusText: TextView? = null
    private var lastOverlayLabel: String = ""

    private var orbView: TextView? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        serviceInfo = AccessibilityServiceInfo().apply {
            eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
                AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or
                AccessibilityEvent.TYPE_VIEW_CLICKED or
                AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED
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

        // NEVER scan GHOST//WORKER's own UI or system/IME keyboards
        if (pkg == packageName || pkg == "com.android.systemui" || pkg.startsWith("com.android.inputmethod") || pkg.contains("gboard")) {
            return
        }

        // Teach-a-Flow Recipe Recorder: capture taps & non-sensitive text events
        if (_isRecordingRecipe.value) {
            recordEventIfSafe(event, pkg)
        }

        val isWindowChange = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        val now = System.currentTimeMillis()
        if (!isWindowChange && (now - lastContentScanMs < 400L || _activePlan.value == null)) {
            return
        }
        lastContentScanMs = now
        _activePackage.value = pkg

        if (_emergencyStop.value) return

        val root = rootInActiveWindow ?: return
        val nodes = mutableListOf<ScreenNodeSnapshot>()
        collectNodes(root, pkg, nodes, maxNodes = 70)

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
            _orbState.value = "IDLE"
            return
        }

        _lastScreenSummary.value = AppAutomationEngine.summarizeScreenNodes(nodes)
        _lastNodes.value = nodes
    }

    private fun recordEventIfSafe(event: AccessibilityEvent, pkg: String) {
        if (event.isPassword) return
        val src = event.source
        if (src?.isPassword == true) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                val label = event.text?.joinToString(" ").orEmpty()
                    .ifBlank { event.contentDescription?.toString().orEmpty() }
                    .ifBlank { src?.viewIdResourceName?.substringAfterLast("/") ?: "element" }
                    .trim()
                    .take(40)
                if (label.isNotBlank()) {
                    val step = "TAP|$pkg|$label"
                    if (_recordedSteps.value.lastOrNull() != step) {
                        _recordedSteps.value = (_recordedSteps.value + step).takeLast(30)
                        appendDebug("RECORDER", "Recorded $step")
                    }
                }
            }
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> {
                val typed = event.text?.joinToString(" ").orEmpty().trim().take(40)
                if (typed.length >= 2 && !typed.contains("password", ignoreCase = true)) {
                    val step = "TYPE|$pkg|$typed"
                    val prev = _recordedSteps.value
                    _recordedSteps.value = if (prev.lastOrNull()?.startsWith("TYPE|$pkg|") == true) {
                        prev.dropLast(1) + step
                    } else {
                        (prev + step).takeLast(30)
                    }
                }
            }
            else -> Unit
        }
    }

    override fun onInterrupt() {
        triggerEmergencyStop()
    }

    override fun onDestroy() {
        executionJob?.cancel()
        serviceScope.cancel()
        hideOverlay()
        hideFloatingOrb()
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
        _detectedChoices.value = emptyList()
        _orbState.value = "WORKING"

        val targetPkg = plan.effectivePackageName
        executionJob = serviceScope.launch {
            fun pushState(
                status: String,
                summary: String,
                stepIndex: Int = -1,
                stepStatus: AutomationStepStatus = AutomationStepStatus.VERIFIED,
                note: String = "",
                choices: List<String>? = null,
            ): AutomationPlan {
                val updatedSteps = _activePlan.value?.steps?.map { s ->
                    if (s.index == stepIndex) s.copy(status = stepStatus, note = note) else s
                } ?: plan.steps
                val next = (_activePlan.value ?: plan).copy(
                    status = status,
                    receiptSummary = summary,
                    steps = updatedSteps,
                    choices = choices ?: (_activePlan.value?.choices ?: plan.choices),
                )
                _activePlan.value = next
                if (choices != null) _detectedChoices.value = choices
                appendDebug(status, summary)
                updateOverlay("$status · ${plan.targetApp.displayName}")
                return next
            }

            fun finish(finalPlan: AutomationPlan) {
                _activePlan.value = finalPlan
                _orbState.value = if (finalPlan.status == AppAutomationEngine.STATE_WATCHING) "WORKING" else "IDLE"
                appendDebug(finalPlan.status, finalPlan.receiptSummary)
                updateOverlay("${finalPlan.status}: ${plan.targetApp.displayName}")
                onPersist?.invoke(finalPlan)
                serviceScope.launch {
                    delay(2800L)
                    if (_activePlan.value?.status in setOf("DONE", "FAILED", "STOPPED_OWNER", "STOPPED_SENSITIVE")) {
                        hideOverlay()
                    }
                }
            }

            showOverlay("${AppAutomationEngine.STATE_LAUNCHING} · ${plan.targetApp.displayName}")
            pushState(AppAutomationEngine.STATE_APPROVED, "Approved by owner — starting live execution.")

            if (targetPkg == "generic" || targetPkg.isBlank()) {
                val failed = pushState(
                    AppAutomationEngine.STATE_FAILED,
                    "No installed package matched '${plan.taskTitle}'. Open the target app manually or pick a supported app.",
                    stepIndex = 1,
                    stepStatus = AutomationStepStatus.FAILED,
                )
                finish(failed)
                return@launch
            }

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

            // Proven specific flows FIRST, generic fallback SECOND
            when {
                plan.recipeType == AutomationPlan.RECIPE_YT_SHORTS_WATCHER ->
                    executeYouTubeShortsWatcher(plan, ::pushState, ::finish)
                plan.recipeType == AutomationPlan.RECIPE_CAPCUT_SLIDESHOW ->
                    executeCapCutSlideshow(plan, isFinalConfirm, ::pushState, ::finish)
                plan.recipeType == AutomationPlan.RECIPE_GAME_MENU_ONLY ->
                    executeGameMenuFlow(plan, ::pushState, ::finish)
                plan.recipeType == AutomationPlan.RECIPE_CUSTOM ->
                    executeCustomRecipeFlow(plan, ::pushState, ::finish)
                plan.targetApp == AutomationApp.FACEBOOK ->
                    executeFacebookFlow(plan, isFinalConfirm, ::pushState, ::finish)
                plan.targetApp == AutomationApp.YOUTUBE ->
                    executeYouTubeFlow(plan, ::pushState, ::finish)
                plan.targetApp == AutomationApp.WHATSAPP || plan.targetApp == AutomationApp.MESSENGER ->
                    executeMessageFlow(plan, isFinalConfirm, ::pushState, ::finish)
                plan.targetApp == AutomationApp.CHROME ->
                    executeChromeSearchFlow(plan, ::pushState, ::finish)
                else ->
                    executeGenericAppFlow(plan, ::pushState, ::finish)
            }
        }
    }

    private suspend fun executeFacebookFlow(
        plan: AutomationPlan,
        isFinalConfirm: Boolean,
        pushState: (String, String, Int, AutomationStepStatus, String, List<String>?) -> AutomationPlan,
        finish: (AutomationPlan) -> Unit,
    ) {
        if (isFinalConfirm) {
            pushState(AppAutomationEngine.STATE_TAPPING_FINAL, "Looking for Facebook 'Post' button...", 5, AutomationStepStatus.PENDING, "", null)
            val postBtn = waitForNode(timeoutMs = 3000L) {
                findNodeByHints(listOf("post", "পোস্ট", "প্রকাশ করুন", "publish"), exactOnly = true, mustBeClickable = true)
            }
            if (postBtn == null) {
                val fail = pushState(
                    AppAutomationEngine.STATE_FAILED,
                    "Post button not found on current Facebook screen. Please tap Post manually (draft preserved).",
                    5, AutomationStepStatus.FAILED, "node missing", null,
                )
                finish(fail)
                return
            }
            val tapped = performClickWithFallback(postBtn)
            delay(1400L)
            if (!tapped) {
                val fail = pushState(AppAutomationEngine.STATE_FAILED, "Could not tap Facebook Post button.", 5, AutomationStepStatus.FAILED, "", null)
                finish(fail)
                return
            }
            pushState(AppAutomationEngine.STATE_VERIFYING, "Verifying composer closed...", 6, AutomationStepStatus.PENDING, "", null)
            val stillEditing = findEditableNode() != null
            val done = pushState(
                AppAutomationEngine.STATE_DONE,
                if (!stillEditing) "Posted! Composer closed & verified receipt recorded." else "Tapped Post button — please verify on Facebook screen.",
                6, AutomationStepStatus.VERIFIED, if (!stillEditing) "composer closed" else "verify visually", null,
            )
            finish(done)
            return
        }

        var editNode = findEditableNode()
        if (editNode == null) {
            val composerTrigger = waitForNode(timeoutMs = 4000L) {
                findNodeByHints(
                    hints = listOf("what's on your mind", "whats on your mind", "write something", "create post", "আপনার মনে কী আছে", "পোস্ট করুন"),
                    viewIdHints = listOf("composer", "feed_composer", "status"),
                    exactOnly = false,
                    mustBeClickable = false,
                )
            }
            if (composerTrigger == null) {
                val fail = pushState(
                    AppAutomationEngine.STATE_FAILED,
                    "Facebook composer ('What's on your mind?') not found. Scroll to top of Home feed and retry.",
                    2, AutomationStepStatus.FAILED, "node missing", null,
                )
                finish(fail)
                return
            }
            performClickWithFallback(composerTrigger)
            editNode = waitForNode(timeoutMs = 3500L) { findEditableNode() }
        }

        if (editNode == null) {
            val fail = pushState(
                AppAutomationEngine.STATE_FAILED,
                "Facebook post input box did not open after clicking composer.",
                2, AutomationStepStatus.FAILED, "editable missing", null,
            )
            finish(fail)
            return
        }

        pushState(AppAutomationEngine.STATE_TYPING, "Typing exact draft into Facebook composer...", 3, AutomationStepStatus.PENDING, "", null)
        val typed = setNodeText(editNode, plan.draftText)
        if (!typed) {
            val fail = pushState(AppAutomationEngine.STATE_FAILED, "Facebook rejected ACTION_SET_TEXT for draft.", 3, AutomationStepStatus.FAILED, "", null)
            finish(fail)
            return
        }
        val waiting = pushState(
            AppAutomationEngine.STATE_WAIT_APPROVAL,
            "Draft typed! STOPPED before Post. Say \"approve\" / \"post it\" or tap APPROVE & TAP POST to publish.",
            4, AutomationStepStatus.AWAITING_APPROVAL, "draft verified in composer", null,
        )
        finish(waiting)
    }

    private suspend fun executeYouTubeFlow(
        plan: AutomationPlan,
        pushState: (String, String, Int, AutomationStepStatus, String, List<String>?) -> AutomationPlan,
        finish: (AutomationPlan) -> Unit,
    ) {
        var searchBox = findEditableNode(viewIdHints = listOf("search_edit_text", "search_src_text"))
        if (searchBox == null) {
            val searchBtn = waitForNode(timeoutMs = 4500L) {
                findNodeByHints(
                    hints = listOf("search youtube", "search", "খুঁজুন", "সার্চ"),
                    viewIdHints = listOf("menu_item_search", "search_button", "search_action"),
                    exactOnly = false,
                    mustBeClickable = false,
                )
            }
            if (searchBtn == null) {
                val fail = pushState(AppAutomationEngine.STATE_FAILED, "YouTube Search icon not found on current screen.", 2, AutomationStepStatus.FAILED, "node missing", null)
                finish(fail)
                return
            }
            performClickWithFallback(searchBtn)
            searchBox = waitForNode(timeoutMs = 3500L) { findEditableNode(viewIdHints = listOf("search_edit_text", "search_src_text")) }
        }

        if (searchBox == null) {
            val fail = pushState(AppAutomationEngine.STATE_FAILED, "YouTube search text input did not appear.", 2, AutomationStepStatus.FAILED, "editable missing", null)
            finish(fail)
            return
        }

        pushState(AppAutomationEngine.STATE_TYPING, "Typing clean query '${plan.queryText}' into YouTube...", 2, AutomationStepStatus.PENDING, "", null)
        if (!setNodeText(searchBox, plan.queryText)) {
            val fail = pushState(AppAutomationEngine.STATE_FAILED, "YouTube rejected ACTION_SET_TEXT for query.", 2, AutomationStepStatus.FAILED, "", null)
            finish(fail)
            return
        }

        delay(450L)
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

        // Wait for real video result nodes (skip ads/Shorts labels honestly)
        delay(1200L)
        val candidates = collectVideoResultNodes(maxItems = 5)
        val choiceLabels = candidates.map { it.first }
        if (choiceLabels.isNotEmpty()) {
            _detectedChoices.value = choiceLabels
        }

        if (plan.playFirstResult) {
            val firstVideo = candidates.firstOrNull()
            if (firstVideo == null) {
                val scrolled = performScrollDown()
                if (scrolled) delay(900L)
                val retryCandidates = collectVideoResultNodes(maxItems = 5)
                val retryFirst = retryCandidates.firstOrNull()
                if (retryFirst == null) {
                    val fail = pushState(
                        AppAutomationEngine.STATE_FAILED,
                        "Searched '${plan.queryText}', but no playable video node found (only ads/Shorts or screen still loading). Visible: ${_lastScreenSummary.value.take(4).joinToString(", ")}",
                        3, AutomationStepStatus.FAILED, "no video node", retryCandidates.map { it.first },
                    )
                    finish(fail)
                    return
                }
                val tapped = performClickWithFallback(retryFirst.second)
                delay(1600L)
                _activePlayerState.value = if (tapped) "YouTube: ${retryFirst.first}" else "none"
                val done = pushState(
                    if (tapped) AppAutomationEngine.STATE_DONE else AppAutomationEngine.STATE_FAILED,
                    if (tapped) "Playing first matching video on YouTube: \"${retryFirst.first}\". Say \"pause\" or \"next\" to control." else "Could not tap video result '${retryFirst.first}'.",
                    4, if (tapped) AutomationStepStatus.VERIFIED else AutomationStepStatus.FAILED, "tapped=$tapped", retryCandidates.map { it.first },
                )
                finish(done)
                return
            }

            pushState(AppAutomationEngine.STATE_TAPPING_FINAL, "Opening first result: \"${firstVideo.first}\"...", 3, AutomationStepStatus.PENDING, "", choiceLabels)
            val tapped = performClickWithFallback(firstVideo.second)
            delay(1600L)
            val playerVisible = findNodeByHints(listOf("pause", "play video", "minimize", "share", "like"), exactOnly = false, mustBeClickable = false) != null
            if (tapped) {
                _activePlayerState.value = "YouTube: ${firstVideo.first}"
            }
            val done = pushState(
                if (tapped) AppAutomationEngine.STATE_DONE else AppAutomationEngine.STATE_FAILED,
                if (tapped) {
                    "Opened YouTube video: \"${firstVideo.first}\" (playerVerified=$playerVisible). Say \"pause\", \"next\", or \"where music plays\"."
                } else {
                    "Failed to tap first video result '${firstVideo.first}'."
                },
                4,
                if (tapped) AutomationStepStatus.VERIFIED else AutomationStepStatus.FAILED,
                "tapped=$tapped player=$playerVisible",
                choiceLabels,
            )
            finish(done)
            return
        }

        val status = if (choiceLabels.isNotEmpty()) AppAutomationEngine.STATE_CHOICES_READY else AppAutomationEngine.STATE_DONE
        val done = pushState(
            status,
            if (choiceLabels.isNotEmpty()) {
                "YouTube search submitted for '${plan.queryText}'. Pick an option (say \"first one\" or tap below): ${choiceLabels.take(3).mapIndexed { i, t -> "${i + 1}. $t" }.joinToString(" · ")}"
            } else if (submitted) {
                "YouTube search submitted for '${plan.queryText}'. Pick a video to play."
            } else {
                "Typed '${plan.queryText}' in YouTube search — tap Enter to view results."
            },
            3, AutomationStepStatus.VERIFIED, "submitted=$submitted choices=${choiceLabels.size}", choiceLabels,
        )
        finish(done)
    }

    private suspend fun executeYouTubeShortsWatcher(
        plan: AutomationPlan,
        pushState: (String, String, Int, AutomationStepStatus, String, List<String>?) -> AutomationPlan,
        finish: (AutomationPlan) -> Unit,
    ) {
        val shortsTab = waitForNode(timeoutMs = 4500L) {
            findNodeByHints(listOf("shorts", "শর্টস"), viewIdHints = listOf("pivot_shorts", "shorts"), exactOnly = false, mustBeClickable = false)
        }
        if (shortsTab == null) {
            val fail = pushState(AppAutomationEngine.STATE_FAILED, "YouTube 'Shorts' tab not found on screen.", 2, AutomationStepStatus.FAILED, "tab missing", null)
            finish(fail)
            return
        }
        performClickWithFallback(shortsTab)
        delay(1200L)

        _shortsWatchedCount.value = 0
        val total = plan.repeatCount.coerceIn(1, 30)
        val waitMs = (plan.intervalSeconds.coerceIn(5, 90)) * 1000L

        pushState(AppAutomationEngine.STATE_WATCHING, "Watching Shorts 1/$total (~${plan.intervalSeconds}s each). Tap STOP anytime. No auto-likes/comments.", 3, AutomationStepStatus.PENDING, "", null)
        var watched = 0
        for (i in 1..total) {
            if (_emergencyStop.value) break
            val startSnap = _lastScreenSummary.value.joinToString("|")
            val deadline = System.currentTimeMillis() + waitMs
            while (System.currentTimeMillis() < deadline && !_emergencyStop.value) {
                delay(1000L)
                // If YouTube auto-advanced/looped or user swiped, detect change honestly
                val nowSnap = _lastScreenSummary.value.joinToString("|")
                if (nowSnap.isNotBlank() && startSnap.isNotBlank() && nowSnap != startSnap && (deadline - System.currentTimeMillis()) < waitMs / 2) {
                    break
                }
            }
            if (_emergencyStop.value) break
            watched++
            _shortsWatchedCount.value = watched
            _activePlayerState.value = "YouTube Shorts ($watched/$total)"
            if (i < total) {
                val swiped = performSwipeUp()
                pushState(AppAutomationEngine.STATE_WATCHING, "Watched $watched/$total Shorts → swiped next (ok=$swiped).", 3, AutomationStepStatus.PENDING, "watched=$watched", null)
                delay(900L)
            }
        }
        val finalStatus = if (_emergencyStop.value) "STOPPED_OWNER" else AppAutomationEngine.STATE_DONE
        val done = pushState(
            finalStatus,
            "YouTube Shorts session finished. Receipt: $watched/$total Shorts watched (zero likes/comments/subscribes made).",
            4,
            if (_emergencyStop.value) AutomationStepStatus.STOPPED_OWNER else AutomationStepStatus.VERIFIED,
            "watched=$watched/$total",
            null,
        )
        finish(done)
    }

    private suspend fun executeMessageFlow(
        plan: AutomationPlan,
        isFinalConfirm: Boolean,
        pushState: (String, String, Int, AutomationStepStatus, String, List<String>?) -> AutomationPlan,
        finish: (AutomationPlan) -> Unit,
    ) {
        if (isFinalConfirm) {
            val sendBtn = waitForNode(timeoutMs = 3000L) {
                findNodeByHints(listOf("send", "পাঠান"), viewIdHints = listOf("send"), exactOnly = false, mustBeClickable = true)
            }
            if (sendBtn == null) {
                val fail = pushState(AppAutomationEngine.STATE_FAILED, "${plan.targetApp.displayName} Send button not found.", 5, AutomationStepStatus.FAILED, "", null)
                finish(fail)
                return
            }
            val tapped = performClickWithFallback(sendBtn)
            val done = pushState(
                if (tapped) AppAutomationEngine.STATE_DONE else AppAutomationEngine.STATE_FAILED,
                if (tapped) "Sent message to '${plan.queryText}' in ${plan.targetApp.displayName} (verified tap)." else "Failed to tap Send button.",
                6,
                if (tapped) AutomationStepStatus.VERIFIED else AutomationStepStatus.FAILED,
                "", null,
            )
            finish(done)
            return
        }

        // First check if a chat input box is already open
        var inputNode = findEditableNode(viewIdHints = listOf("entry", "composer", "message_input"))
        val recipient = plan.queryText.trim()

        if (inputNode == null && recipient.isNotBlank() && !recipient.equals("selected chat", ignoreCase = true)) {
            // Try finding recipient directly in chat list OR using the Search icon
            val directMatch = findContactNode(recipient)
            if (directMatch != null) {
                pushState(AppAutomationEngine.STATE_FINDING_NODE, "Opening chat matching '$recipient'...", 2, AutomationStepStatus.PENDING, "", null)
                performClickWithFallback(directMatch)
                inputNode = waitForNode(timeoutMs = 3500L) { findEditableNode(viewIdHints = listOf("entry", "composer", "message_input")) }
            } else {
                val searchBtn = findNodeByHints(listOf("search", "খুঁজুন"), viewIdHints = listOf("menuitem_search", "search"), exactOnly = false, mustBeClickable = false)
                if (searchBtn != null) {
                    performClickWithFallback(searchBtn)
                    delay(700L)
                    val searchEdit = findEditableNode(viewIdHints = listOf("search_src_text", "search_input"))
                    if (searchEdit != null) {
                        setNodeText(searchEdit, recipient)
                        delay(1000L)
                        val matchAfterSearch = findContactNode(recipient)
                        if (matchAfterSearch != null) {
                            performClickWithFallback(matchAfterSearch)
                            inputNode = waitForNode(timeoutMs = 3500L) { findEditableNode(viewIdHints = listOf("entry", "composer", "message_input")) }
                        } else {
                            val visibleChats = collectClickableLabels(maxItems = 5)
                            val fail = pushState(
                                if (visibleChats.isNotEmpty()) AppAutomationEngine.STATE_CHOICES_READY else AppAutomationEngine.STATE_FAILED,
                                "Could not uniquely match contact '$recipient' in ${plan.targetApp.displayName}. Pick a chat below or open it manually.",
                                2, AutomationStepStatus.FAILED, "recipient unresolved", visibleChats,
                            )
                            finish(fail)
                            return
                        }
                    }
                }
            }
        }

        if (inputNode == null) {
            val choices = collectClickableLabels(maxItems = 5)
            val fail = pushState(
                AppAutomationEngine.STATE_FAILED,
                "Open chat for '$recipient' in ${plan.targetApp.displayName} first — message box not found. Draft '${plan.draftText.take(40)}' is preserved.",
                2, AutomationStepStatus.FAILED, "chat box missing", choices,
            )
            finish(fail)
            return
        }

        pushState(AppAutomationEngine.STATE_TYPING, "Inserting draft for '$recipient' (NOT sending yet)...", 3, AutomationStepStatus.PENDING, "", null)
        if (!setNodeText(inputNode, plan.draftText)) {
            val fail = pushState(AppAutomationEngine.STATE_FAILED, "Could not insert draft text into message box.", 3, AutomationStepStatus.FAILED, "", null)
            finish(fail)
            return
        }
        val waiting = pushState(
            AppAutomationEngine.STATE_WAIT_APPROVAL,
            "Draft placed for '$recipient': \"${plan.draftText}\". STOPPED before Send. Say \"approve\" / \"send it\" or tap APPROVE & SEND.",
            4, AutomationStepStatus.AWAITING_APPROVAL, "draft typed", null,
        )
        finish(waiting)
    }

    private suspend fun executeChromeSearchFlow(
        plan: AutomationPlan,
        pushState: (String, String, Int, AutomationStepStatus, String, List<String>?) -> AutomationPlan,
        finish: (AutomationPlan) -> Unit,
    ) {
        val bar = waitForNode(timeoutMs = 4500L) {
            findNodeByHints(
                hints = listOf("search or type web address", "search or type url", "address bar", "search"),
                viewIdHints = listOf("url_bar", "search_box_text", "omnibox"),
                exactOnly = false,
                mustBeClickable = false,
            )
        }
        if (bar == null) {
            val fail = pushState(AppAutomationEngine.STATE_FAILED, "Chrome address/search bar not found.", 2, AutomationStepStatus.FAILED, "bar missing", null)
            finish(fail)
            return
        }
        performClickWithFallback(bar)
        val edit = waitForNode(timeoutMs = 2500L) {
            findEditableNode(viewIdHints = listOf("url_bar", "search_box_text"))
        } ?: bar
        pushState(AppAutomationEngine.STATE_TYPING, "Typing '${plan.queryText}' in Chrome...", 2, AutomationStepStatus.PENDING, "", null)
        if (!setNodeText(edit, plan.queryText)) {
            val fail = pushState(AppAutomationEngine.STATE_FAILED, "Chrome rejected ACTION_SET_TEXT for search.", 2, AutomationStepStatus.FAILED, "", null)
            finish(fail)
            return
        }
        delay(400L)
        var submitted = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            submitted = edit.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
        delay(1200L)
        val done = pushState(
            AppAutomationEngine.STATE_DONE,
            if (submitted) "Chrome search submitted for '${plan.queryText}'." else "Typed '${plan.queryText}' in Chrome — tap Go/Enter to view results.",
            3, AutomationStepStatus.VERIFIED, "submitted=$submitted", null,
        )
        finish(done)
    }

    private suspend fun executeCapCutSlideshow(
        plan: AutomationPlan,
        isFinalConfirm: Boolean,
        pushState: (String, String, Int, AutomationStepStatus, String, List<String>?) -> AutomationPlan,
        finish: (AutomationPlan) -> Unit,
    ) {
        if (isFinalConfirm) {
            val exportBtn = findNodeByHints(listOf("export", "এক্সপোর্ট"), exactOnly = false, mustBeClickable = true)
            if (exportBtn == null) {
                val fail = pushState(AppAutomationEngine.STATE_FAILED, "CapCut 'Export' button not found on screen. Finish selecting photos/template first.", 4, AutomationStepStatus.FAILED, "", null)
                finish(fail)
                return
            }
            val tapped = performClickWithFallback(exportBtn)
            val done = pushState(
                if (tapped) AppAutomationEngine.STATE_DONE else AppAutomationEngine.STATE_FAILED,
                if (tapped) "Export tapped in CapCut (owner approved)." else "Could not tap CapCut Export button.",
                5, if (tapped) AutomationStepStatus.VERIFIED else AutomationStepStatus.FAILED, "", null,
            )
            finish(done)
            return
        }

        val newProj = waitForNode(timeoutMs = 4500L) {
            findNodeByHints(listOf("new project", "create", "add"), exactOnly = false, mustBeClickable = false)
        }
        if (newProj != null) performClickWithFallback(newProj)
        delay(1000L)
        val waiting = pushState(
            AppAutomationEngine.STATE_WAIT_APPROVAL,
            "CapCut opened${if (newProj != null) " & tapped New Project" else ""}. Privacy: please pick your ${plan.queryText} + template/duration/music manually. Tap APPROVE & EXPORT only when ready.",
            3, AutomationStepStatus.AWAITING_APPROVAL, "awaiting owner gallery pick", null,
        )
        finish(waiting)
    }

    private suspend fun executeGameMenuFlow(
        plan: AutomationPlan,
        pushState: (String, String, Int, AutomationStepStatus, String, List<String>?) -> AutomationPlan,
        finish: (AutomationPlan) -> Unit,
    ) {
        delay(1500L)
        val summary = _lastScreenSummary.value
        if (summary.isEmpty()) {
            val fail = pushState(
                AppAutomationEngine.STATE_FAILED,
                "Honesty limit: Free Fire renders on a game canvas with 0 readable accessibility nodes. Jarvis cannot auto-aim, play, or bot (ToS/anti-cheat safe). Launch completed for manual play.",
                2, AutomationStepStatus.FAILED, "canvas-only (0 nodes)", null,
            )
            finish(fail)
            return
        }
        val waiting = pushState(
            AppAutomationEngine.STATE_WAIT_APPROVAL,
            "Free Fire opened (menu-only mode; NO playing/aiming/botting). Visible nodes: ${summary.take(5).joinToString(", ")}",
            3, AutomationStepStatus.AWAITING_APPROVAL, "menu nodes=${summary.size}", summary.take(5),
        )
        finish(waiting)
    }

    private suspend fun executeCustomRecipeFlow(
        plan: AutomationPlan,
        pushState: (String, String, Int, AutomationStepStatus, String, List<String>?) -> AutomationPlan,
        finish: (AutomationPlan) -> Unit,
    ) {
        var executed = 0
        for (step in plan.steps) {
            if (_emergencyStop.value) break
            if (step.action == "OPEN_APP") {
                executed++
                continue
            }
            if (step.requiresApproval) {
                val wait = pushState(
                    AppAutomationEngine.STATE_WAIT_APPROVAL,
                    "Recipe paused at step ${step.index} ('${step.targetLabel}') awaiting approval.",
                    step.index, AutomationStepStatus.AWAITING_APPROVAL, "", null,
                )
                finish(wait)
                return
            }
            val ok = if (step.action == "TAP") {
                val n = waitForNode(timeoutMs = 3000L) {
                    findNodeByHints(listOf(step.targetLabel.lowercase(Locale.US)), exactOnly = false, mustBeClickable = false)
                }
                if (n != null) performClickWithFallback(n) else false
            } else if (step.action == "TYPE") {
                val e = findEditableNode()
                if (e != null) setNodeText(e, step.targetLabel) else false
            } else true
            pushState(AppAutomationEngine.STATE_FINDING_NODE, "Step ${step.index} (${step.action}): ok=$ok", step.index, if (ok) AutomationStepStatus.VERIFIED else AutomationStepStatus.FAILED, "ok=$ok", null)
            if (ok) executed++
            delay(700L)
        }
        val done = pushState(AppAutomationEngine.STATE_DONE, "Recipe completed ($executed/${plan.steps.size} steps verified).", -1, AutomationStepStatus.VERIFIED, "", null)
        finish(done)
    }

    private suspend fun executeGenericAppFlow(
        plan: AutomationPlan,
        pushState: (String, String, Int, AutomationStepStatus, String, List<String>?) -> AutomationPlan,
        finish: (AutomationPlan) -> Unit,
    ) {
        val goalLower = plan.queryText.lowercase(Locale.US)
        var found: AccessibilityNodeInfo? = null
        // Self-heal retry: scan, then scroll down up to 2 times
        repeat(3) { attempt ->
            found = findNodeByHints(listOf(goalLower), exactOnly = false, mustBeClickable = false)
            if (found != null) return@repeat
            if (attempt < 2) {
                performScrollDown()
                delay(800L)
            }
        }
        if (found != null) {
            val tapped = performClickWithFallback(found!!)
            delay(900L)
            val done = pushState(
                if (tapped) AppAutomationEngine.STATE_DONE else AppAutomationEngine.STATE_FAILED,
                "Generic planner matched '${plan.queryText}' (tapped=$tapped).",
                3, if (tapped) AutomationStepStatus.VERIFIED else AutomationStepStatus.FAILED, "tapped=$tapped", collectClickableLabels(5),
            )
            finish(done)
            return
        }
        val choices = collectClickableLabels(5)
        val fail = pushState(
            if (choices.isNotEmpty()) AppAutomationEngine.STATE_CHOICES_READY else AppAutomationEngine.STATE_FAILED,
            if (choices.isNotEmpty()) {
                "Could not auto-match '${plan.queryText}'. Pick one of the visible screen options: ${choices.mapIndexed { i, c -> "${i + 1}. $c" }.joinToString(" · ")}"
            } else {
                "No readable nodes matched '${plan.queryText}'. Screen summary: ${_lastScreenSummary.value.take(4).joinToString(", ")}"
            },
            3, AutomationStepStatus.FAILED, "fallback node summary", choices,
        )
        finish(fail)
    }

    private fun collectVideoResultNodes(maxItems: Int): List<Pair<String, AccessibilityNodeInfo>> {
        val root = rootInActiveWindow ?: return emptyList()
        val out = mutableListOf<Pair<String, AccessibilityNodeInfo>>()
        val seen = mutableSetOf<String>()
        val skipWords = listOf("sponsored", "ad ·", "ads", "shorts", "subscribe", "home", "subscriptions", "library", "you", "search", "filters", "back", "clear", "voice")
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null || out.size >= maxItems) return
            val label = (n.contentDescription?.toString()?.takeIf { it.isNotBlank() } ?: n.text?.toString()).orEmpty().trim()
            val lower = label.lowercase(Locale.US)
            if (label.length in 14..140 && (n.isClickable || n.parent?.isClickable == true) &&
                skipWords.none { lower == it || lower.startsWith("$it ") || lower.contains("sponsored") }
            ) {
                val clean = label.substringBefore(" - play").substringBefore(", ").take(64).trim()
                if (clean.length >= 10 && seen.add(clean.lowercase(Locale.US))) {
                    out.add(clean to n)
                }
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(root)
        return out
    }

    private fun collectClickableLabels(maxItems: Int): List<String> {
        val root = rootInActiveWindow ?: return emptyList()
        val out = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null || out.size >= maxItems) return
            if (n.isClickable) {
                val label = (n.text?.toString()?.takeIf { it.isNotBlank() } ?: n.contentDescription?.toString()).orEmpty().trim().take(48)
                if (label.length >= 2 && seen.add(label.lowercase(Locale.US))) out.add(label)
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(root)
        return out
    }

    private fun findContactNode(recipient: String): AccessibilityNodeInfo? {
        val rLower = recipient.trim().lowercase(Locale.US)
        return findNodeByHints(listOf(rLower), exactOnly = true, mustBeClickable = false)
            ?: findNodeByHints(listOf(rLower), exactOnly = false, mustBeClickable = false)
    }

    private suspend fun waitForNode(timeoutMs: Long, finder: () -> AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline && !_emergencyStop.value) {
            finder()?.let { return it }
            delay(250L)
        }
        return null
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
        collectNodes(root, targetPkg, nodes, maxNodes = 70)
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
        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (rect.width() <= 0 || rect.height() <= 0) return false
        val path = Path().apply { moveTo(rect.exactCenterX(), rect.exactCenterY()) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 80L))
            .build()
        return dispatchGesture(gesture, null, mainHandler)
    }

    private fun performSwipeUp(): Boolean {
        val metrics = resources.displayMetrics
        val x = metrics.widthPixels * 0.5f
        val startY = metrics.heightPixels * 0.78f
        val endY = metrics.heightPixels * 0.22f
        val path = Path().apply {
            moveTo(x, startY)
            lineTo(x, endY)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 260L))
            .build()
        return dispatchGesture(gesture, null, mainHandler)
    }

    private fun performScrollDown(): Boolean {
        val root = rootInActiveWindow ?: return false
        val scrollable = dfsFind(root) { it.isScrollable }
        if (scrollable != null && scrollable.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
            return true
        }
        return performSwipeUp()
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

    private fun showFloatingOrb() {
        if (!canDrawOverlays(this)) return
        mainHandler.post {
            runCatching {
                if (orbView != null) return@post
                val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
                val lpType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                } else {
                    @Suppress("DEPRECATION")
                    WindowManager.LayoutParams.TYPE_PHONE
                }
                val params = WindowManager.LayoutParams(
                    124, 124, lpType,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT,
                ).apply {
                    gravity = Gravity.END or Gravity.CENTER_VERTICAL
                    x = 18
                }
                val bubble = TextView(this).apply {
                    text = "J"
                    gravity = Gravity.CENTER
                    setTextColor(Color.parseColor("#FF00E5FF"))
                    textSize = 18f
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.parseColor("#DD0E131A"))
                        setStroke(3, Color.parseColor("#FF00E5FF"))
                    }
                    setOnClickListener {
                        packageManager.getLaunchIntentForPackage(packageName)?.apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            startActivity(this)
                        }
                    }
                }
                wm.addView(bubble, params)
                orbView = bubble
            }
        }
    }

    private fun hideFloatingOrb() {
        mainHandler.post {
            orbView?.let { v ->
                runCatching {
                    val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
                    wm.removeView(v)
                }
            }
            orbView = null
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

        private val _detectedChoices = MutableStateFlow<List<String>>(emptyList())
        val detectedChoices: StateFlow<List<String>> = _detectedChoices.asStateFlow()

        private val _activePlayerState = MutableStateFlow("none")
        val activePlayerState: StateFlow<String> = _activePlayerState.asStateFlow()

        private val _isRecordingRecipe = MutableStateFlow(false)
        val isRecordingRecipe: StateFlow<Boolean> = _isRecordingRecipe.asStateFlow()

        private val _recordedSteps = MutableStateFlow<List<String>>(emptyList())
        val recordedSteps: StateFlow<List<String>> = _recordedSteps.asStateFlow()

        private val _shortsWatchedCount = MutableStateFlow(0)
        val shortsWatchedCount: StateFlow<Int> = _shortsWatchedCount.asStateFlow()

        private val _orbEnabled = MutableStateFlow(false)
        val orbEnabled: StateFlow<Boolean> = _orbEnabled.asStateFlow()

        private val _orbState = MutableStateFlow("IDLE")
        val orbState: StateFlow<String> = _orbState.asStateFlow()

        private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

        fun appendDebug(stage: String, message: String) {
            val line = "[${timeFmt.format(Date())}] [$stage] $message"
            _debugLog.value = (_debugLog.value + line).takeLast(50)
        }

        fun clearDebugLog() {
            _debugLog.value = emptyList()
            _lastSensitiveStop.value = null
        }

        fun setPendingPlan(plan: AutomationPlan?) {
            _activePlan.value = plan
            if (plan != null) _emergencyStop.value = false
        }

        fun setOrbState(state: String) {
            _orbState.value = state
        }

        fun setFloatingOrbEnabled(enabled: Boolean): Boolean {
            val svc = instance
            if (enabled && (svc == null || !canDrawOverlays(svc))) {
                _orbEnabled.value = false
                return false
            }
            _orbEnabled.value = enabled
            if (enabled) svc?.showFloatingOrb() else svc?.hideFloatingOrb()
            return true
        }

        fun startRecipeRecording() {
            _recordedSteps.value = emptyList()
            _isRecordingRecipe.value = true
            appendDebug("RECORDER", "Started recording recipe steps (passwords/sensitive fields excluded).")
        }

        fun stopRecipeRecording(): List<String> {
            _isRecordingRecipe.value = false
            appendDebug("RECORDER", "Stopped recording (${_recordedSteps.value.size} steps).")
            return _recordedSteps.value
        }

        /** Taps one of the live screen-node choices by index (e.g. "first one" -> 0). */
        fun tapDetectedChoice(index: Int): String {
            val svc = instance ?: return "Accessibility Service is OFF."
            val label = _detectedChoices.value.getOrNull(index)
                ?: return "Choice #${index + 1} is not available (found ${_detectedChoices.value.size})."
            val node = svc.findNodeByHints(listOf(label.lowercase(Locale.US)), exactOnly = false, mustBeClickable = false)
                ?: return "Option \"$label\" is no longer visible on screen."
            val ok = svc.performClickWithFallback(node)
            if (ok) {
                _activePlayerState.value = "${_activePackage.value.ifBlank { "App" }}: $label"
                appendDebug("CHOICE_TAP", "Tapped choice #${index + 1}: $label")
                return "Tapped option #${index + 1}: \"$label\"."
            }
            return "Failed to tap option \"$label\"."
        }

        /** Real media control on the foreground app (never pretends if node isn't found). */
        fun controlMedia(action: String): String {
            val svc = instance ?: return "Accessibility Service is OFF — cannot control media."
            return when (action.lowercase(Locale.US)) {
                "pause" -> {
                    val btn = svc.findNodeByHints(listOf("pause", "pause video", "পজ"), exactOnly = false, mustBeClickable = false)
                    if (btn != null && svc.performClickWithFallback(btn)) {
                        "Paused media in foreground app."
                    } else "Pause button not visible on current screen."
                }
                "play" -> {
                    val btn = svc.findNodeByHints(listOf("play", "play video", "resume"), exactOnly = false, mustBeClickable = false)
                    if (btn != null && svc.performClickWithFallback(btn)) {
                        "Resumed media in foreground app."
                    } else "No active Play button found on current screen. Say \"open youtube play <song>\" to start a real video."
                }
                "next" -> {
                    val btn = svc.findNodeByHints(listOf("next", "next video", "skip"), exactOnly = false, mustBeClickable = false)
                    val ok = if (btn != null) svc.performClickWithFallback(btn) else svc.performSwipeUp()
                    if (ok) "Skipped to next video/short." else "Could not advance to next item."
                }
                else -> "Unknown media action '$action'."
            }
        }

        /** Triggers real live execution inside the connected AccessibilityService. */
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
            _isRecordingRecipe.value = false
            _orbState.value = "IDLE"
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
