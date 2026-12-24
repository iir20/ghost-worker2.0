package com.example.core.jarvis

import java.util.Locale

enum class AutomationApp(
    val packageName: String,
    val displayName: String,
    val defaultAllowed: Boolean,
) {
    FACEBOOK("com.facebook.katana", "Facebook", true),
    MESSENGER("com.facebook.orca", "Messenger", true),
    WHATSAPP("com.whatsapp", "WhatsApp", true),
    YOUTUBE("com.google.android.youtube", "YouTube", true),
    CHROME("com.android.chrome", "Chrome (Read-only)", false),
}

enum class AutomationStepStatus {
    PENDING,
    AWAITING_APPROVAL,
    VERIFIED,
    STOPPED_SENSITIVE,
    STOPPED_OWNER,
    FAILED,
}

data class ScreenNodeSnapshot(
    val packageName: String,
    val text: String = "",
    val contentDescription: String = "",
    val className: String = "",
    val isPassword: Boolean = false,
    val isClickable: Boolean = false,
    val isEditable: Boolean = false,
)

data class AutomationStep(
    val index: Int,
    val action: String, // OPEN_APP, FIND_NODE, TYPE_DRAFT, WAIT_APPROVAL, TAP_CONFIRM, VERIFY
    val targetLabel: String,
    val requiresApproval: Boolean = false,
    val status: AutomationStepStatus = AutomationStepStatus.PENDING,
    val note: String = "",
)

data class AutomationPlan(
    val id: String,
    val taskTitle: String,
    val targetApp: AutomationApp,
    val draftText: String,
    val queryText: String = "",
    val steps: List<AutomationStep>,
    val status: String = "AWAITING_APPROVAL", // AWAITING_APPROVAL, APPROVED, STOPPED_SENSITIVE, STOPPED_OWNER, COMPLETED, DENIED_APP
    val sensitiveReason: String? = null,
    val receiptSummary: String = "",
)

/**
 * PHASE 3 (v2.0) — App Automation Core (Accessibility + Overlay, privacy-local).
 * - Owner explicitly enables Accessibility Service & Overlay in Android Settings.
 * - Per-app Allow/Deny policy (banking/payment/password screens ALWAYS hard-blocked).
 * - Sensitive-screen detector stops automation immediately on password/OTP/PIN/banking screens.
 * - Every external post/message/send requires exact draft approval before final action.
 */
object AppAutomationEngine {

    private val sensitivePackages = setOf(
        "com.bkash.customerapp",
        "com.konasl.nagad",
        "com.dbbl.nexus.pay",
        "com.rocket",
        "com.google.android.apps.walletnfcrel",
        "com.paypal.android.p2pmobile",
        "com.android.vending",
        "com.android.settings",
    )

    private val sensitiveKeywords = listOf(
        "password", "passcode", "enter pin", "one-time password", "otp", "cvv",
        "card number", "bank account", "verify your identity", "2-step verification",
        "পাসওয়ার্ড", "ওটিপি", "পিন নম্বর", "ব্যাংক",
    )

    /** Parses natural EN/Bangla/Banglish automation requests into an approval-gated plan. */
    fun matchAutomationRequest(rawInput: String): AutomationPlan? {
        val text = rawInput.trim()
        if (text.isBlank()) return null

        // 1. Facebook Post: "post on facebook: Hello" / "facebook post Hello"
        Regex("^(?:post\\s+on\\s+facebook|facebook\\s+post|fb\\s+post)[:\\s-]+(.+)$", RegexOption.IGNORE_CASE)
            .find(text)?.let { m ->
                val draft = m.groupValues[1].trim()
                if (draft.isNotBlank()) return buildFacebookPostPlan(draft)
            }

        // 2. WhatsApp draft: "whatsapp draft to Rahim: Hi" / "draft whatsapp Hi"
        Regex("^(?:whatsapp\\s+(?:draft|message)|draft\\s+whatsapp)(?:\\s+to\\s+([^:]+))?[:\\s-]+(.+)$", RegexOption.IGNORE_CASE)
            .find(text)?.let { m ->
                val recipient = m.groupValues[1].trim().ifBlank { "selected chat" }
                val draft = m.groupValues[2].trim()
                if (draft.isNotBlank()) return buildMessageDraftPlan(AutomationApp.WHATSAPP, recipient, draft)
            }

        // 3. Messenger draft: "messenger draft to Karim: Hello"
        Regex("^(?:messenger\\s+(?:draft|message)|draft\\s+messenger)(?:\\s+to\\s+([^:]+))?[:\\s-]+(.+)$", RegexOption.IGNORE_CASE)
            .find(text)?.let { m ->
                val recipient = m.groupValues[1].trim().ifBlank { "selected chat" }
                val draft = m.groupValues[2].trim()
                if (draft.isNotBlank()) return buildMessageDraftPlan(AutomationApp.MESSENGER, recipient, draft)
            }

        // 4. YouTube search/play: "youtube search lofi" / "play on youtube lofi"
        Regex("^(?:youtube\\s+(?:search|play)|play\\s+on\\s+youtube)[:\\s-]+(.+)$", RegexOption.IGNORE_CASE)
            .find(text)?.let { m ->
                val q = m.groupValues[1].trim()
                if (q.isNotBlank()) return buildYouTubeSearchPlan(q)
            }

        return null
    }

    fun buildFacebookPostPlan(draftText: String): AutomationPlan {
        val clean = draftText.trim()
        return AutomationPlan(
            id = "fb_${System.currentTimeMillis()}",
            taskTitle = "Facebook Post (Approval Required)",
            targetApp = AutomationApp.FACEBOOK,
            draftText = clean,
            steps = listOf(
                AutomationStep(1, "OPEN_APP", "Open Facebook (${AutomationApp.FACEBOOK.packageName})"),
                AutomationStep(2, "FIND_NODE", "Locate \"What's on your mind?\" composer node"),
                AutomationStep(3, "TYPE_DRAFT", "Insert exact draft: \"${clean.take(120)}\""),
                AutomationStep(4, "WAIT_APPROVAL", "HOLD: Owner reviews exact post text on screen", requiresApproval = true, status = AutomationStepStatus.AWAITING_APPROVAL),
                AutomationStep(5, "TAP_CONFIRM", "Tap \"Post\" only after owner approves", requiresApproval = true),
                AutomationStep(6, "VERIFY", "Verify composer closed & record receipt"),
            ),
        )
    }

    fun buildMessageDraftPlan(app: AutomationApp, recipient: String, draftText: String): AutomationPlan {
        val clean = draftText.trim()
        return AutomationPlan(
            id = "msg_${app.name.lowercase(Locale.US)}_${System.currentTimeMillis()}",
            taskTitle = "${app.displayName} Draft → $recipient",
            targetApp = app,
            draftText = clean,
            queryText = recipient,
            steps = listOf(
                AutomationStep(1, "OPEN_APP", "Open ${app.displayName} (${app.packageName})"),
                AutomationStep(2, "FIND_NODE", "Find chat for '$recipient' (never auto-pick wrong contact)"),
                AutomationStep(3, "TYPE_DRAFT", "Place draft text (DO NOT send yet): \"${clean.take(120)}\""),
                AutomationStep(4, "WAIT_APPROVAL", "HOLD: Owner confirms recipient + exact text", requiresApproval = true, status = AutomationStepStatus.AWAITING_APPROVAL),
                AutomationStep(5, "TAP_CONFIRM", "Tap Send only after explicit approval", requiresApproval = true),
                AutomationStep(6, "VERIFY", "Confirm message bubble & record receipt"),
            ),
        )
    }

    fun buildYouTubeSearchPlan(query: String): AutomationPlan {
        val clean = query.trim()
        return AutomationPlan(
            id = "yt_${System.currentTimeMillis()}",
            taskTitle = "YouTube Search: $clean",
            targetApp = AutomationApp.YOUTUBE,
            draftText = "",
            queryText = clean,
            steps = listOf(
                AutomationStep(1, "OPEN_APP", "Open YouTube (${AutomationApp.YOUTUBE.packageName})"),
                AutomationStep(2, "FIND_NODE", "Tap Search icon & type '$clean'"),
                AutomationStep(3, "VERIFY", "Confirm results list visible (read-only; owner picks video)"),
            ),
        )
    }

    /** Hard stop if the active screen contains password fields, OTP/PIN prompts, or banking apps. */
    fun detectSensitiveScreen(packageName: String, nodes: List<ScreenNodeSnapshot>): String? {
        val pkgLower = packageName.trim().lowercase(Locale.US)
        if (pkgLower in sensitivePackages) {
            return "Blocked sensitive app/settings package: $packageName"
        }
        if (nodes.any { it.isPassword }) {
            return "Detected password input field on screen — automation stopped immediately."
        }
        val combined = nodes.joinToString(" ") { "${it.text} ${it.contentDescription}" }.lowercase(Locale.US)
        val hit = sensitiveKeywords.firstOrNull { combined.contains(it) }
        if (hit != null) {
            return "Detected sensitive prompt ('$hit') on screen — automation stopped for privacy."
        }
        return null
    }

    /** Enforces per-app allow/deny list before executing any plan. */
    fun isAppAllowed(app: AutomationApp, allowedPackages: Set<String>): Boolean =
        app.packageName in allowedPackages

    /** Formats a compact readable summary of visible screen nodes for step verification (local only). */
    fun summarizeScreenNodes(nodes: List<ScreenNodeSnapshot>, maxItems: Int = 8): List<String> =
        nodes.asSequence()
            .filter { it.text.isNotBlank() || it.contentDescription.isNotBlank() }
            .map { n ->
                val label = n.text.ifBlank { n.contentDescription }.trim().take(48)
                val tag = buildString {
                    if (n.isClickable) append("[tap]")
                    if (n.isEditable) append("[input]")
                }
                if (tag.isNotEmpty()) "$tag $label" else label
            }
            .distinct()
            .take(maxItems)
            .toList()

    /** Advances a plan honestly only when Accessibility is active, app is allowed, and screen is safe. */
    fun evaluateExecutionGuard(
        plan: AutomationPlan,
        accessibilityEnabled: Boolean,
        allowedPackages: Set<String>,
        screenNodes: List<ScreenNodeSnapshot> = emptyList(),
        ownerApproved: Boolean = false,
    ): AutomationPlan {
        if (!isAppAllowed(plan.targetApp, allowedPackages)) {
            return plan.copy(
                status = "DENIED_APP",
                receiptSummary = "Blocked: ${plan.targetApp.displayName} is set to DENY in your Automation Policy.",
            )
        }
        val sensitive = detectSensitiveScreen(plan.targetApp.packageName, screenNodes)
        if (sensitive != null) {
            return plan.copy(
                status = "STOPPED_SENSITIVE",
                sensitiveReason = sensitive,
                receiptSummary = sensitive,
                steps = plan.steps.map {
                    if (it.status == AutomationStepStatus.PENDING || it.status == AutomationStepStatus.AWAITING_APPROVAL) {
                        it.copy(status = AutomationStepStatus.STOPPED_SENSITIVE, note = sensitive)
                    } else it
                },
            )
        }
        if (!accessibilityEnabled) {
            return plan.copy(
                status = "NEEDS_ACCESSIBILITY",
                receiptSummary = "Accessibility Service is OFF. Enable 'GHOST//WORKER Automation' in Android Settings to run screen steps (or copy draft manually). 0 screen taps performed.",
            )
        }
        if (!ownerApproved) {
            return plan.copy(
                status = "AWAITING_APPROVAL",
                receiptSummary = "Waiting for owner approval of exact draft/steps. 0 actions executed.",
            )
        }
        val updated = plan.steps.map { s ->
            if (s.index <= 3) s.copy(status = AutomationStepStatus.VERIFIED, note = "Ready / queued for active service")
            else s.copy(status = AutomationStepStatus.AWAITING_APPROVAL, note = "Confirmed by owner — verify receipt on screen")
        }
        return plan.copy(
            status = "APPROVED",
            steps = updated,
            receiptSummary = "Owner approved plan '${plan.taskTitle}'. Queued with STOP guard active (live taps happen only while target app is foregrounded & non-sensitive).",
        )
    }
}
