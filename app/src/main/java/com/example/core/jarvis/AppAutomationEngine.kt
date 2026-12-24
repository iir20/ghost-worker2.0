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

    // Strict auth-prompt phrases (never triggers on long explanatory sentences mentioning "password")
    private val sensitiveInputKeywords = listOf(
        "password", "passcode", "pin", "otp", "cvv",
        "পাসওয়ার্ড", "ওটিপি", "পিন",
    )
    private val sensitivePromptPhrases = listOf(
        "enter password", "current password", "new password", "verify password",
        "enter passcode", "enter pin", "one-time password", "enter otp", "verify otp",
        "verification code", "card number", "bank account", "verify your identity",
        "2-step verification", "two-factor", "পাসওয়ার্ড দিন", "ওটিপি দিন", "পিন নম্বর দিন",
    )

    val pendingFollowUpStatuses = setOf(
        "AWAITING_APPROVAL", "WAIT_APPROVAL", "NEEDS_ACCESSIBILITY", "APPROVED",
    )

    /** Active state machine status labels shown in UI & overlay. */
    const val STATE_APPROVED = "APPROVED"
    const val STATE_LAUNCHING = "LAUNCHING"
    const val STATE_FINDING_NODE = "FINDING_NODE"
    const val STATE_TYPING = "TYPING"
    const val STATE_WAIT_APPROVAL = "WAIT_APPROVAL"
    const val STATE_TAPPING_FINAL = "TAPPING_FINAL"
    const val STATE_VERIFYING = "VERIFYING"
    const val STATE_DONE = "DONE"
    const val STATE_FAILED = "FAILED"

    /**
     * Normalizes missing-space compound app-task phrases such as:
     * "open YouTubesearch music on YouTube bangla music" -> "open youtube search music on youtube bangla music"
     */
    fun normalizeFuzzyCompound(rawInput: String): String {
        var s = rawInput.trim()
        s = s.replace(Regex("(youtube)(search|play|find|open)", RegexOption.IGNORE_CASE), "$1 $2")
        s = s.replace(Regex("(facebook|fb)(post|write|create|draft|share|status)", RegexOption.IGNORE_CASE), "$1 $2")
        s = s.replace(Regex("(whatsapp|messenger)(send|write|draft|message|msg|chat)", RegexOption.IGNORE_CASE), "$1 $2")
        s = s.replace(Regex("(open|launch|start)(youtube|facebook|fb|whatsapp|messenger)", RegexOption.IGNORE_CASE), "$1 $2")
        s = s.replace(Regex("\\s+"), " ")
        return s.trim()
    }

    /** Matches owner follow-ups like "post it", "play it", "yes", "do it" for a pending automation plan. */
    fun isFollowUpConfirmation(rawInput: String): Boolean {
        val norm = rawInput.trim().lowercase(Locale.US).replace(Regex("[!?.,।]+$"), "").trim()
        if (norm.isBlank()) return false
        return norm in setOf(
            "post it", "post", "publish", "publish it", "send it", "send",
            "play it", "play", "yes", "yes do it", "yes post it", "yes play it",
            "do it", "go ahead", "continue", "run it", "execute", "execute it",
            "confirm", "confirm post", "confirm send", "approve", "approve it",
            "tap post", "tap send", "ok post", "ok post it", "ok do it",
            "পোস্ট করো", "পোস্ট দাও", "চালাও", "হ্যাঁ", "হ্যাঁ করো", "করে দাও", "পাঠাও",
        )
    }

    /** Detects compound commands so DeterministicRouter never passes the whole sentence to app launcher lookup. */
    fun isCompoundAppTask(rawInput: String): Boolean {
        val text = normalizeFuzzyCompound(rawInput)
        if (text.isBlank()) return false
        if (matchAutomationRequest(text) != null) return true
        return Regex(
            "^(?:open|launch|start)\\s+[a-z0-9._-]+\\s+(?:and\\s+|then\\s+)?(?:write|post|create|make|draft|send|message|type|search|find|play)\\b.+",
            RegexOption.IGNORE_CASE,
        ).matches(text)
    }

    /** Parses natural EN/Bangla/Banglish & missing-space automation requests into an approval-gated plan. */
    fun matchAutomationRequest(rawInput: String): AutomationPlan? {
        val text = normalizeFuzzyCompound(rawInput)
        if (text.isBlank()) return null

        // 0. Compound Facebook post:
        //    "open Facebook and write a Facebook post good evening"
        //    "open fb and post: good evening"
        //    "write a facebook post saying good evening"
        Regex(
            "^(?:(?:open|launch|start)\\s+(?:facebook|fb)\\s+(?:and|then|,)?\\s*)?(?:write|create|make|draft|post|type)\\s+(?:a\\s+)?(?:facebook|fb)?\\s*(?:post|status)(?:\\s+(?:saying|with|that|as))?[:\\s-]+(.+)$",
            RegexOption.IGNORE_CASE,
        ).find(text)?.let { m ->
            val draft = cleanDraft(m.groupValues[1])
            if (draft.isNotBlank()) return buildFacebookPostPlan(draft)
        }
        Regex(
            "^(?:open|launch|start)\\s+(?:facebook|fb)\\s+(?:and|then|,)?\\s*(?:post|write|share)(?:\\s+(?:saying|that))?[:\\s-]+(.+)$",
            RegexOption.IGNORE_CASE,
        ).find(text)?.let { m ->
            val draft = cleanDraft(m.groupValues[1])
            if (draft.isNotBlank()) return buildFacebookPostPlan(draft)
        }

        // 1. Direct Facebook Post: "post on facebook: Hello" / "facebook post Hello"
        Regex("^(?:post\\s+on\\s+facebook|facebook\\s+post|fb\\s+post)[:\\s-]+(.+)$", RegexOption.IGNORE_CASE)
            .find(text)?.let { m ->
                val draft = cleanDraft(m.groupValues[1])
                if (draft.isNotBlank()) return buildFacebookPostPlan(draft)
            }

        // 2. Compound & direct WhatsApp draft/message:
        //    "open WhatsApp and send message to Rahim: Hi"
        //    "open WhatsApp and write hi to Rahim"
        //    "whatsapp draft to Rahim: Hi"
        Regex(
            "^(?:open|launch|start)\\s+whatsapp\\s+(?:and|then|,)?\\s*(?:write|send|draft|message|type)(?:\\s+(?:a\\s+)?(?:message|msg|draft|text))?(?:\\s+to\\s+([^:,-]+))?[:\\s-]+(.+)$",
            RegexOption.IGNORE_CASE,
        ).find(text)?.let { m ->
            val recipient = m.groupValues[1].trim().ifBlank { "selected chat" }
            val draft = cleanDraft(m.groupValues[2])
            if (draft.isNotBlank()) return buildMessageDraftPlan(AutomationApp.WHATSAPP, recipient, draft)
        }
        Regex("^(?:whatsapp\\s+(?:draft|message)|draft\\s+whatsapp)(?:\\s+to\\s+([^:]+))?[:\\s-]+(.+)$", RegexOption.IGNORE_CASE)
            .find(text)?.let { m ->
                val recipient = m.groupValues[1].trim().ifBlank { "selected chat" }
                val draft = cleanDraft(m.groupValues[2])
                if (draft.isNotBlank()) return buildMessageDraftPlan(AutomationApp.WHATSAPP, recipient, draft)
            }

        // 3. Compound & direct Messenger draft/message:
        Regex(
            "^(?:open|launch|start)\\s+messenger\\s+(?:and|then|,)?\\s*(?:write|send|draft|message|type)(?:\\s+(?:a\\s+)?(?:message|msg|draft|text))?(?:\\s+to\\s+([^:,-]+))?[:\\s-]+(.+)$",
            RegexOption.IGNORE_CASE,
        ).find(text)?.let { m ->
            val recipient = m.groupValues[1].trim().ifBlank { "selected chat" }
            val draft = cleanDraft(m.groupValues[2])
            if (draft.isNotBlank()) return buildMessageDraftPlan(AutomationApp.MESSENGER, recipient, draft)
        }
        Regex("^(?:messenger\\s+(?:draft|message)|draft\\s+messenger)(?:\\s+to\\s+([^:]+))?[:\\s-]+(.+)$", RegexOption.IGNORE_CASE)
            .find(text)?.let { m ->
                val recipient = m.groupValues[1].trim().ifBlank { "selected chat" }
                val draft = cleanDraft(m.groupValues[2])
                if (draft.isNotBlank()) return buildMessageDraftPlan(AutomationApp.MESSENGER, recipient, draft)
            }

        // 4. Compound, fuzzy missing-space, multilingual & direct YouTube search/play:
        //    e.g. "open YouTubesearch music on YouTube bangla music"
        //    e.g. "মামা from miner play this song on YouTube"
        //    e.g. "ইউটিউবে বাংলা গান চালাও" / "youtube e lofi chalao"
        Regex(
            "^(?:open|launch|start)\\s+youtube\\s+(?:and\\s+|then\\s+|,\\s*)?(?:search|find|play)(?:\\s+(?:music|song|video))?(?:\\s+(?:on|in)\\s+youtube)?(?:\\s+for)?[:\\s-]+(.+)$",
            RegexOption.IGNORE_CASE,
        ).find(text)?.let { m ->
            val q = cleanDraft(m.groupValues[1])
            if (q.isNotBlank()) return buildYouTubeSearchPlan(q)
        }
        Regex(
            "^(.+?)\\s+(?:play|search|find)(?:\\s+(?:this\\s+)?(?:song|music|video|track|gan|gaan))?\\s+(?:on|in)\\s+(?:youtube|yt)$",
            RegexOption.IGNORE_CASE,
        ).find(text)?.let { m ->
            val q = cleanDraft(m.groupValues[1])
            if (q.isNotBlank()) return buildYouTubeSearchPlan(q)
        }
        Regex(
            "^(?:ইউটিউবে|youtube\\s*e|yt\\s*e)\\s+(.+?)\\s+(?:চালাও|খোঁজো|সার্চ করো|প্লে করো|chalao|khujo|search\\s*koro|play\\s*koro)$",
            RegexOption.IGNORE_CASE,
        ).find(text)?.let { m ->
            val q = cleanDraft(m.groupValues[1])
            if (q.isNotBlank()) return buildYouTubeSearchPlan(q)
        }
        Regex("^(?:youtube\\s+(?:search|play)|play\\s+on\\s+youtube|search\\s+(?:on|in)\\s+youtube)[:\\s-]+(.+)$", RegexOption.IGNORE_CASE)
            .find(text)?.let { m ->
                val q = cleanDraft(m.groupValues[1])
                if (q.isNotBlank()) return buildYouTubeSearchPlan(q)
            }

        return null
    }

    private fun cleanDraft(raw: String): String =
        raw.trim().removeSurrounding("\"").removeSurrounding("'").removeSuffix(".").trim()

    fun buildEnableInstructions(
        app: AutomationApp,
        accessibilityEnabled: Boolean,
        overlayEnabled: Boolean,
    ): String = buildString {
        val accState = if (accessibilityEnabled) "ON" else "OFF"
        val ovState = if (overlayEnabled) "ON" else "OFF"
        appendLine("Permissions status: Accessibility=$accState · STOP Overlay=$ovState")
        appendLine("To let Jarvis run steps inside ${app.displayName} (never auto-posts):")
        if (!accessibilityEnabled) {
            appendLine("1. If Android shows 'Restricted setting' / no confirm button:")
            appendLine("   Open App info > ⋮ (top-right) > Allow restricted settings.")
            appendLine("2. Tap 'Open Automation' > 'Enable Accessibility' > turn ON 'GHOST//WORKER Automation'.")
        }
        if (!overlayEnabled) {
            appendLine("${if (!accessibilityEnabled) "3" else "1"}. (Optional) Enable STOP Overlay for live status + emergency halt.")
        }
        append("Then return and approve the exact draft (0 taps performed so far).")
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

    /**
     * Hard stop ONLY for real banking/payment/settings packages, password input fields,
     * or real OTP/PIN/password auth prompts — ignores own app package and explanatory UI text.
     */
    fun detectSensitiveScreen(
        packageName: String,
        nodes: List<ScreenNodeSnapshot>,
        ownPackageName: String? = null,
    ): String? {
        val pkgLower = packageName.trim().lowercase(Locale.US)
        if (!ownPackageName.isNullOrBlank() && pkgLower == ownPackageName.trim().lowercase(Locale.US)) {
            return null
        }
        if (pkgLower in sensitivePackages) {
            return "Blocked sensitive app/settings package: $packageName"
        }
        if (nodes.any { it.isPassword }) {
            return "Detected password input field on screen — automation stopped immediately."
        }
        val hasEditableField = nodes.any { it.isEditable }
        for (node in nodes) {
            val raw = "${node.text} ${node.contentDescription}".trim()
            if (raw.isBlank() || raw.length > 72) continue // Ignore long paragraphs / disclaimers
            val lower = raw.lowercase(Locale.US)
            val promptHit = sensitivePromptPhrases.firstOrNull { lower.contains(it) }
            if (promptHit != null) {
                return "Detected sensitive auth prompt ('$promptHit') — automation stopped for privacy."
            }
            if (hasEditableField || node.isEditable) {
                val inputHit = sensitiveInputKeywords.firstOrNull { kw ->
                    Regex("\\b${Regex.escape(kw)}\\b").containsMatchIn(lower) ||
                        (kw.any { it in '\u0980'..'\u09FF' } && lower.contains(kw))
                }
                if (inputHit != null) {
                    return "Detected sensitive input field ('$inputHit') — automation stopped for privacy."
                }
            }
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
        ownPackageName: String? = null,
    ): AutomationPlan {
        if (!isAppAllowed(plan.targetApp, allowedPackages)) {
            return plan.copy(
                status = "DENIED_APP",
                receiptSummary = "Blocked: ${plan.targetApp.displayName} is set to DENY in your Automation Policy.",
            )
        }
        val sensitive = detectSensitiveScreen(plan.targetApp.packageName, screenNodes, ownPackageName)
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
                receiptSummary = "Accessibility Service is OFF. If Android blocks enabling it: App info > ⋮ > Allow restricted settings > Accessibility ON. 0 screen taps performed.",
            )
        }
        if (!ownerApproved) {
            return plan.copy(
                status = "AWAITING_APPROVAL",
                receiptSummary = "Waiting for owner approval of exact draft/steps. 0 actions executed.",
            )
        }
        return plan.copy(
            status = STATE_APPROVED,
            receiptSummary = "Approved — launching ${plan.targetApp.displayName} now to execute steps live with STOP guard active.",
        )
    }
}
