package com.example.core.jarvis

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Owner-enabled, strictly local AccessibilityService for Phase 3 App Automation.
 * - Never sends screen content off-device.
 * - Immediately stops if a password/OTP/PIN/banking screen is detected.
 * - Never performs Post/Send without explicit owner approval via AppAutomationEngine.
 */
class GhostAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        serviceInfo = AccessibilityServiceInfo().apply {
            eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            flags = AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            notificationTimeout = 150L
        }
        _connected.value = true
        _emergencyStop.value = false
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || _emergencyStop.value) return
        val pkg = event.packageName?.toString().orEmpty()
        if (pkg.isBlank()) return
        _activePackage.value = pkg

        val root = rootInActiveWindow ?: return
        val nodes = mutableListOf<ScreenNodeSnapshot>()
        collectNodes(root, pkg, nodes, maxNodes = 80)

        val sensitiveReason = AppAutomationEngine.detectSensitiveScreen(pkg, nodes)
        if (sensitiveReason != null) {
            _lastSensitiveStop.value = sensitiveReason
            _activePlan.value = _activePlan.value?.copy(
                status = "STOPPED_SENSITIVE",
                sensitiveReason = sensitiveReason,
                receiptSummary = sensitiveReason,
            )
            _lastScreenSummary.value = listOf("STOPPED: $sensitiveReason")
            return
        }
        _lastScreenSummary.value = AppAutomationEngine.summarizeScreenNodes(nodes)
        _lastNodes.value = nodes
    }

    override fun onInterrupt() {
        _emergencyStop.value = true
    }

    override fun onDestroy() {
        _connected.value = false
        super.onDestroy()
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

    companion object {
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

        fun setPendingPlan(plan: AutomationPlan?) {
            _activePlan.value = plan
            if (plan != null) _emergencyStop.value = false
        }

        fun triggerEmergencyStop() {
            _emergencyStop.value = true
            _activePlan.value = _activePlan.value?.copy(
                status = "STOPPED_OWNER",
                receiptSummary = "Stopped immediately by owner STOP button.",
            )
        }

        fun openAccessibilitySettings(context: Context): Boolean = runCatching {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)

        fun openOverlaySettings(context: Context): Boolean = runCatching {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                android.net.Uri.parse("package:${context.packageName}"),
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
