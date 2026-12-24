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
    CHROME("com.android.chrome", "Chrome", true),
    CAPCUT("com.lemon.lvoverseas", "CapCut", true),
    FREE_FIRE("com.dts.freefireth", "Free Fire (Menu Only)", false),
    GENERIC("generic", "Installed App", true),
}

enum class AutomationStepStatus {
    PENDING,
    AWAITING_APPROVAL,
    VERIFIED,
    STOPPED_SENSITIVE,
    STOPPED_OWNER,
    FAILED,
}

enum class AutomationFollowUp {
    CONFIRM,
    PLAY_REQUEST,
    CHOICE_PICK,
    MEDIA_PAUSE,
    MEDIA_NEXT,
    MEDIA_PLAY,
    STOP_AUTOMATION,
    STATUS_QUERY,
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
    val action: String, // OPEN_APP, FIND_NODE, TYPE_DRAFT, WAIT_APPROVAL, TAP_CONFIRM, TAP_RESULT, WATCH_LOOP, VERIFY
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
    val playFirstResult: Boolean = false,
    val targetPackageOverride: String? = null,
    val recipeType: String = RECIPE_STANDARD, // STANDARD, YT_SHORTS_WATCHER, CAPCUT_SLIDESHOW, GAME_MENU_ONLY, GENERIC, CUSTOM_RECIPE
    val repeatCount: Int = 0,
    val intervalSeconds: Int = 15,
    val choices: List<String> = emptyList(),
) {
    val effectivePackageName: String
        get() = targetPackageOverride?.takeIf { it.isNotBlank() } ?: targetApp.packageName

    companion object {
        const val RECIPE_STANDARD = "STANDARD"
        const val RECIPE_YT_SHORTS_WATCHER = "YT_SHORTS_WATCHER"
        const val RECIPE_CAPCUT_SLIDESHOW = "CAPCUT_SLIDESHOW"
        const val RECIPE_GAME_MENU_ONLY = "GAME_MENU_ONLY"
        const val RECIPE_GENERIC = "GENERIC"
        const val RECIPE_CUSTOM = "CUSTOM_RECIPE"
    }
}

/**
 * PHASE 1–6 (v3.0) — App Automation Core (Accessibility + Overlay, privacy-local).
 * - Proven specific flows FIRST (Facebook, YouTube Search+Play, YouTube Shorts, WhatsApp, Messenger, Chrome, CapCut, Free Fire menu-only).
 * - Generic any-app fallback SECOND.
 * - Fuzzy/typo-tolerant app-name parsing (crome→Chrome, youtub→YouTube, fb→Facebook, wp→WhatsApp, msg→Messenger).
 * - Fixed sensitive-screen guard: blocks real banking/payment/settings packages, password inputs,
 *   and real OTP/PIN auth input screens — NEVER false-stops on normal WhatsApp chat previews containing "verification code".
 * - Every external post/message/send/export requires explicit owner approval.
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

    private val messagingPackages = setOf(
        AutomationApp.WHATSAPP.packageName,
        AutomationApp.MESSENGER.packageName,
        "org.telegram.messenger",
        "com.google.android.apps.messaging",
    )

    // Strict auth-prompt phrases (never triggers on long explanatory text or passive chat bubbles)
    private val sensitiveInputKeywords = listOf(
        "password", "passcode", "pin", "otp", "cvv",
        "পাসওয়ার্ড", "ওটিপি", "পিন",
    )
    private val hardSensitivePromptPhrases = listOf(
        "enter password", "current password", "new password", "verify password",
        "enter passcode", "enter pin", "one-time password", "enter otp", "verify otp",
        "card number", "bank account", "verify your identity",
        "2-step verification", "two-factor authentication",
        "পাসওয়ার্ড দিন", "ওটিপি দিন", "পিন নম্বর দিন",
    )
    // Phrases that are only treated as auth screens when paired with an editable auth box (never read-only chat previews!)
    private val editableOnlyAuthPhrases = listOf(
        "verification code", "security code", "confirm code", "enter code",
        "ভেরিফিকেশন কোড",
    )

    val pendingFollowUpStatuses = setOf(
        "AWAITING_APPROVAL", "WAIT_APPROVAL", "NEEDS_ACCESSIBILITY", "APPROVED", "CHOICES_READY", "WATCHING",
    )

    /** Active state machine status labels shown in UI & overlay. */
    const val STATE_APPROVED = "APPROVED"
    const val STATE_LAUNCHING = "LAUNCHING"
    const val STATE_FINDING_NODE = "FINDING_NODE"
    const val STATE_TYPING = "TYPING"
    const val STATE_WAIT_APPROVAL = "WAIT_APPROVAL"
    const val STATE_CHOICES_READY = "CHOICES_READY"
    const val STATE_WATCHING = "WATCHING"
    const val STATE_TAPPING_FINAL = "TAPPING_FINAL"
    const val STATE_VERIFYING = "VERIFYING"
    const val STATE_DONE = "DONE"
    const val STATE_FAILED = "FAILED"

    /** Fuzzy alias map for common EN/Banglish typos in app names. */
    private val appAliases: List<Pair<Regex, String>> = listOf(
        Regex("\\b(?:crome|chrom|chorme|google\\s*chrome)\\b", RegexOption.IGNORE_CASE) to "chrome",
        Regex("\\b(?:youtub|youtbe|yotube|yutube|utube|yt)\\b", RegexOption.IGNORE_CASE) to "youtube",
        Regex("\\b(?:facebok|facbook|fecebook|fb)\\b", RegexOption.IGNORE_CASE) to "facebook",
        Regex("\\b(?:whtsapp|whatsap|whats\\s*app|watsapp|wp|wa)\\b", RegexOption.IGNORE_CASE) to "whatsapp",
        Regex("\\b(?:messnger|mesenger|msngr|fb\\s*messenger)\\b", RegexOption.IGNORE_CASE) to "messenger",
        Regex("\\b(?:cap\\s*cut|kapcut|capct)\\b", RegexOption.IGNORE_CASE) to "capcut",
        Regex("\\b(?:free\\s*fire|freefire|ff)\\b", RegexOption.IGNORE_CASE) to "free fire",
    )

    /**
     * Normalizes typos & missing-space compound app-task phrases such as:
     * "open YouTubesearch music on YouTube bangla music" -> "open youtube search music on youtube bangla music"
     * "open crome search sada by miner song" -> "open chrome search sada by miner song"
     */
    fun normalizeFuzzyCompound(rawInput: String): String {
        var s = rawInput.trim()
        // Expand missing spaces around app verbs BEFORE alias replacement
        s = s.replace(Regex("(youtube|youtub|yt)(search|play|find|open|shorts)", RegexOption.IGNORE_CASE), "$1 $2")
        s = s.replace(Regex("(facebook|fb)(post|write|create|draft|share|status)", RegexOption.IGNORE_CASE), "$1 $2")
        s = s.replace(Regex("(whatsapp|messenger|chrome|crome)(send|write|draft|message|msg|chat|search|find|open)", RegexOption.IGNORE_CASE), "$1 $2")
        s = s.replace(Regex("(open|launch|start)(youtube|youtub|facebook|fb|whatsapp|messenger|chrome|crome|capcut)", RegexOption.IGNORE_CASE), "$1 $2")
        for ((pattern, canonical) in appAliases) {
            s = pattern.replace(s, canonical)
        }
        s = s.replace(Regex("\\s+"), " ")
        return s.trim()
    }

    /** Resolves a free-text app name to a known AutomationApp (fuzzy/typo tolerant). */
    fun resolveFuzzyAppName(rawName: String): AutomationApp? {
        val norm = normalizeFuzzyCompound(rawName).lowercase(Locale.US).trim()
        return when {
            norm.contains("facebook") -> AutomationApp.FACEBOOK
            norm.contains("messenger") -> AutomationApp.MESSENGER
            norm.contains("whatsapp") -> AutomationApp.WHATSAPP
            norm.contains("youtube") -> AutomationApp.YOUTUBE
            norm.contains("chrome") -> AutomationApp.CHROME
            norm.contains("capcut") -> AutomationApp.CAPCUT
            norm.contains("free fire") -> AutomationApp.FREE_FIRE
            else -> null
        }
    }

    /** Matches owner follow-ups like "post it", "play it", "approve", "start", "first one", "where music plays". */
    fun isFollowUpConfirmation(rawInput: String): Boolean =
        classifyFollowUp(rawInput) != null

    /** Classifies any follow-up command so nothing leaks into free CHAT while automation is active. */
    fun classifyFollowUp(rawInput: String): AutomationFollowUp? {
        val norm = rawInput.trim().lowercase(Locale.US).replace(Regex("[!?.,।]+$"), "").trim()
        if (norm.isBlank()) return null

        if (isMusicStateQuestion(norm)) return AutomationFollowUp.STATUS_QUERY

        if (norm in setOf(
                "stop", "stop it", "stop watching", "stop automation", "cancel", "cancel it",
                "halt", "থামো", "বন্ধ করো", "বাতিল",
            )
        ) return AutomationFollowUp.STOP_AUTOMATION

        if (norm in setOf("pause", "pause it", "pause music", "pause video", "পজ", "পজ করো")) {
            return AutomationFollowUp.MEDIA_PAUSE
        }
        if (norm in setOf("next", "next one", "next video", "next short", "skip", "পরেরটা", "পরের ভিডিও")) {
            return AutomationFollowUp.MEDIA_NEXT
        }
        if (norm in setOf("resume", "resume music", "unpause", "play music", "start music", "play song", "গান চালাও", "মিউজিক চালাও")) {
            return AutomationFollowUp.MEDIA_PLAY
        }

        if (parseChoiceIndex(norm) != null) return AutomationFollowUp.CHOICE_PICK

        if (norm in setOf(
                "post it", "post", "publish", "publish it", "send it", "send",
                "yes", "yes do it", "yes post it", "yes play it", "yes send it",
                "do it", "go ahead", "go", "start", "start it", "continue", "run it",
                "execute", "execute it", "confirm", "confirm post", "confirm send",
                "approve", "approve it", "ok approve", "okay approve", "ok", "okay",
                "tap post", "tap send", "ok post", "ok post it", "ok do it", "ok start",
                "পোস্ট করো", "পোস্ট দাও", "চালাও", "চালু করো", "হ্যাঁ", "হ্যাঁ করো", "করে দাও", "পাঠাও", "শুরু করো",
            )
        ) return AutomationFollowUp.CONFIRM

        if (norm in setOf("play it", "play", "open it", "open first", "watch it", "প্লে করো")) {
            return AutomationFollowUp.PLAY_REQUEST
        }

        return null
    }

    /** Answers "where music plays" / "is music playing" deterministically from real state. */
    fun isMusicStateQuestion(rawInput: String): Boolean {
        val norm = rawInput.trim().lowercase(Locale.US).replace(Regex("[!?.,।]+$"), "").trim()
        return norm in setOf(
            "where music plays", "where is music playing", "where is the music playing",
            "where does music play", "is music playing", "what is playing", "whats playing",
            "which song is playing", "music status", "player status",
            "গান কোথায় চলছে", "মিউজিক কোথায় চলছে", "গান চলছে কি",
        ) || (norm.contains("where") && norm.contains("music") && norm.contains("play"))
    }

    /** Parses owner choice selections ("first", "first one", "1", "second", "2", "third", "3"). */
    fun parseChoiceIndex(rawInput: String): Int? {
        val norm = rawInput.trim().lowercase(Locale.US).replace(Regex("[!?.,।]+$"), "").trim()
        return when (norm) {
            "1", "first", "first one", "1st", "option 1", "number 1", "প্রথমটা", "১ম", "১" -> 0
            "2", "second", "second one", "2nd", "option 2", "number 2", "দ্বিতীয়টা", "২য়", "২" -> 1
            "3", "third", "third one", "3rd", "option 3", "number 3", "তৃতীয়টা", "৩য়", "৩" -> 2
            "4", "fourth", "fourth one", "4th", "option 4", "number 4", "৪" -> 3
            "5", "fifth", "fifth one", "5th", "option 5", "number 5", "৫" -> 4
            else -> null
        }
    }

    /** Detects compound commands so DeterministicRouter never passes the whole sentence to app launcher lookup. */
    fun isCompoundAppTask(rawInput: String): Boolean {
        val text = normalizeFuzzyCompound(rawInput)
        if (text.isBlank()) return false
        if (matchAutomationRequest(text) != null) return true
        return Regex(
            "^(?:open|launch|start)\\s+[a-z0-9._-]+\\s+(?:and\\s+|then\\s+)?(?:write|post|create|make|draft|send|message|type|search|find|play|select|watch|scroll)\\b.+",
            RegexOption.IGNORE_CASE,
        ).matches(text)
    }

    /** Parses natural EN/Bangla/Banglish, typo & compound automation requests into an approval-gated plan. */
    fun matchAutomationRequest(rawInput: String): AutomationPlan? {
        val text = normalizeFuzzyCompound(rawInput)
        if (text.isBlank()) return null

        // 0. YouTube Shorts Watcher recipe:
        //    "open YouTube select Shorts, watch one by one, scroll after one finishes, scroll another"
        val lower = text.lowercase(Locale.US)
        if (lower.contains("youtube") && lower.contains("short")) {
            val countMatch = Regex("(\\d+)\\s*(?:shorts?|videos?|times?)\\b").find(lower)
            val secMatch = Regex("(\\d+)\\s*(?:s|sec|secs|seconds?)\\b").find(lower)
            val count = countMatch?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(1, 30) ?: 5
            val secs = secMatch?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(5, 90) ?: 15
            return buildYouTubeShortsWatcherPlan(count = count, intervalSeconds = secs)
        }

        // 0b. CapCut Slideshow recipe:
        //     "open CapCut select some photo from gallery make slideshow"
        if (lower.contains("capcut") && (lower.contains("slideshow") || lower.contains("photo") || lower.contains("video") || lower.contains("gallery"))) {
            val countMatch = Regex("(\\d+)\\s*(?:photos?|pics?|images?)").find(lower)
            val count = countMatch?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(0, 50) ?: 0
            return buildCapCutSlideshowPlan(photoCount = count)
        }

        // 0c. Game Honesty Limit recipe (Free Fire — menu navigation only, zero botting/playing!)
        if (lower.contains("free fire") && Regex("\\b(?:open|launch|start|play|match|matchmaking|menu|lobby)\\b").containsMatchIn(lower)) {
            val goal = text.replace(Regex("^(?:open|launch|start)\\s+free\\s+fire\\s*(?:and|then|,)?\\s*", RegexOption.IGNORE_CASE), "").trim()
                .ifBlank { "open lobby menu" }
            return buildGameMenuPlan("Free Fire", goal)
        }

        // 1. Compound Facebook post:
        Regex(
            "^(?:(?:open|launch|start)\\s+facebook\\s+(?:and|then|,)?\\s*)?(?:write|create|make|draft|post|type)\\s+(?:a\\s+)?(?:facebook)?\\s*(?:post|status)(?:\\s+(?:saying|with|that|as))?[:\\s-]+(.+)$",
            RegexOption.IGNORE_CASE,
        ).find(text)?.let { m ->
            val draft = cleanDraft(m.groupValues[1])
            if (draft.isNotBlank()) return buildFacebookPostPlan(draft)
        }
        Regex(
            "^(?:open|launch|start)\\s+facebook\\s+(?:and|then|,)?\\s*(?:post|write|share)(?:\\s+(?:saying|that))?[:\\s-]+(.+)$",
            RegexOption.IGNORE_CASE,
        ).find(text)?.let { m ->
            val draft = cleanDraft(m.groupValues[1])
            if (draft.isNotBlank()) return buildFacebookPostPlan(draft)
        }
        Regex("^(?:post\\s+on\\s+facebook|facebook\\s+post)[:\\s-]+(.+)$", RegexOption.IGNORE_CASE)
            .find(text)?.let { m ->
                val draft = cleanDraft(m.groupValues[1])
                if (draft.isNotBlank()) return buildFacebookPostPlan(draft)
            }

        // 2. WhatsApp & Messenger — clean recipient + draft split!
        //    Handles:
        //    "message to ammu text is hello"
        //    "whatsapp message to ammu text is hello"
        //    "open whatsapp and send message to ammu saying hello"
        //    "whatsapp draft to Rahim: Hi"
        parseMessagingRequest(text, AutomationApp.WHATSAPP)?.let { (recipient, draft) ->
            return buildMessageDraftPlan(AutomationApp.WHATSAPP, recipient, draft)
        }
        parseMessagingRequest(text, AutomationApp.MESSENGER)?.let { (recipient, draft) ->
            return buildMessageDraftPlan(AutomationApp.MESSENGER, recipient, draft)
        }
        // Default bare "message to <recipient> text is <draft>" -> WhatsApp draft awaiting recipient confirmation
        Regex(
            "^(?:send\\s+(?:a\\s+)?)?(?:message|msg|text)\\s+to\\s+(.+?)\\s+(?:text\\s+is|message\\s+is|msg\\s+is|saying|text:|message:|[:,-])\\s*(.+)$",
            RegexOption.IGNORE_CASE,
        ).find(text)?.let { m ->
            val recipient = cleanRecipient(m.groupValues[1])
            val draft = cleanDraft(m.groupValues[2])
            if (recipient.isNotBlank() && draft.isNotBlank()) {
                return buildMessageDraftPlan(AutomationApp.WHATSAPP, recipient, draft)
            }
        }

        // 3. Chrome Search (including typo "open crome search sada by miner song"):
        Regex(
            "^(?:open|launch|start)\\s+chrome\\s+(?:and\\s+|then\\s+|,\\s*)?(?:search|find|google|look\\s+up)(?:\\s+(?:for|on\\s+chrome))?[:\\s-]+(.+)$",
            RegexOption.IGNORE_CASE,
        ).find(text)?.let { m ->
            val q = cleanDraft(m.groupValues[1])
            if (q.isNotBlank()) return buildChromeSearchPlan(q)
        }
        Regex(
            "^(?:search\\s+(?:on|in)\\s+chrome|chrome\\s+search)[:\\s-]+(.+)$",
            RegexOption.IGNORE_CASE,
        ).find(text)?.let { m ->
            val q = cleanDraft(m.groupValues[1])
            if (q.isNotBlank()) return buildChromeSearchPlan(q)
        }

        // 4. YouTube search / play — ALWAYS strip trailing "then play it" / "and play it" / "play it"!
        Regex(
            "^(?:open|launch|start)\\s+youtube\\s+(?:and\\s+|then\\s+|,\\s*)?(?:search|find|play)(?:\\s+(?:music|song|video))?(?:\\s+(?:on|in)\\s+youtube)?(?:\\s+for)?[:\\s-]+(.+)$",
            RegexOption.IGNORE_CASE,
        ).find(text)?.let { m ->
            val (q, playFlag) = stripYouTubePlayIntent(m.groupValues[1], defaultPlay = Regex("\\bplay\\b", RegexOption.IGNORE_CASE).containsMatchIn(text.substringBefore(m.groupValues[1])))
            if (q.isNotBlank()) return buildYouTubeSearchPlan(q, playFirstResult = playFlag)
        }
        Regex(
            "^(.+?)\\s+(?:play|search|find)(?:\\s+(?:this\\s+)?(?:song|music|video|track|gan|gaan))?\\s+(?:on|in)\\s+youtube$",
            RegexOption.IGNORE_CASE,
        ).find(text)?.let { m ->
            val wantsPlay = Regex("\\bplay\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)
            val (q, playFlag) = stripYouTubePlayIntent(m.groupValues[1], defaultPlay = wantsPlay)
            if (q.isNotBlank()) return buildYouTubeSearchPlan(q, playFirstResult = playFlag)
        }
        Regex(
            "^(?:ইউটিউবে|youtube\\s*e)\\s+(.+?)\\s+(?:চালাও|খোঁজো|সার্চ করো|প্লে করো|chalao|khujo|search\\s*koro|play\\s*koro)$",
            RegexOption.IGNORE_CASE,
        ).find(text)?.let { m ->
            val wantsPlay = Regex("চালাও|প্লে করো|chalao|play", RegexOption.IGNORE_CASE).containsMatchIn(text)
            val (q, playFlag) = stripYouTubePlayIntent(m.groupValues[1], defaultPlay = wantsPlay)
            if (q.isNotBlank()) return buildYouTubeSearchPlan(q, playFirstResult = playFlag)
        }
        Regex("^(?:youtube\\s+(?:search|play)|play\\s+on\\s+youtube|search\\s+(?:on|in)\\s+youtube)[:\\s-]+(.+)$", RegexOption.IGNORE_CASE)
            .find(text)?.let { m ->
                val wantsPlay = text.lowercase(Locale.US).startsWith("youtube play") || text.lowercase(Locale.US).startsWith("play on youtube")
                val (q, playFlag) = stripYouTubePlayIntent(m.groupValues[1], defaultPlay = wantsPlay)
                if (q.isNotBlank()) return buildYouTubeSearchPlan(q, playFirstResult = playFlag)
            }
        // Bare YouTube play phrase like "sada by minar then play it"
        Regex("^(.+?)\\s+(?:and\\s+)?then\\s+play(?:\\s+it|\\s+first|\\s+that)?$", RegexOption.IGNORE_CASE)
            .find(text)?.let { m ->
                val rawQuery = m.groupValues[1].trim()
                val (q, _) = stripYouTubePlayIntent(rawQuery, defaultPlay = true)
                if (q.isNotBlank() && !q.lowercase(Locale.US).startsWith("open ")) {
                    return buildYouTubeSearchPlan(q, playFirstResult = true)
                }
            }

        // 5. Generic any-app fallback planner (ALWAYS runs LAST after proven specific flows!)
        Regex(
            "^(?:open|launch|start)\\s+([a-z0-9._-]+)\\s+(?:and\\s+|then\\s+|,\\s*)?(search|find|write|type|tap|click|select|open|watch|check|scroll)(?:\\s+(?:for|on|in))?[:\\s-]+(.+)$",
            RegexOption.IGNORE_CASE,
        ).find(text)?.let { m ->
            val appName = m.groupValues[1].trim()
            val verb = m.groupValues[2].trim().lowercase(Locale.US)
            val detail = cleanDraft(m.groupValues[3])
            val known = resolveFuzzyAppName(appName)
            if (known != null && known == AutomationApp.CHROME && verb in setOf("search", "find")) {
                return buildChromeSearchPlan(detail)
            }
            if (known != null && known == AutomationApp.YOUTUBE && verb in setOf("search", "find")) {
                val (q, playFlag) = stripYouTubePlayIntent(detail, defaultPlay = false)
                return buildYouTubeSearchPlan(q, playFirstResult = playFlag)
            }
            if (detail.isNotBlank() && appName.lowercase(Locale.US) !in setOf("app", "automation", "settings")) {
                return buildGenericAppPlan(appName = appName, goal = "$verb $detail", queryText = detail)
            }
        }

        return null
    }

    private fun parseMessagingRequest(text: String, app: AutomationApp): Pair<String, String>? {
        val name = app.name.lowercase(Locale.US) // "whatsapp" or "messenger"
        // Pattern A: "(open whatsapp [and]) (send/write/draft/message) [a message] to <recipient> (text is|saying|message is|:|-) <draft>"
        Regex(
            "^(?:(?:open|launch|start)\\s+$name\\s+(?:and|then|,)?\\s*)?(?:write|send|draft|message|msg|type)(?:\\s+(?:a\\s+)?(?:$name\\s+)?(?:message|msg|draft|text))?\\s+to\\s+(.+?)\\s+(?:text\\s+is|message\\s+is|msg\\s+is|saying|text:|message:|[:,-])\\s*(.+)$",
            RegexOption.IGNORE_CASE,
        ).find(text)?.let { m ->
            val recipient = cleanRecipient(m.groupValues[1])
            val draft = cleanDraft(m.groupValues[2])
            if (recipient.isNotBlank() && draft.isNotBlank()) return recipient to draft
        }
        // Pattern B: "open whatsapp [and] (write|send|draft|message) to <recipient> <single_or_quoted>"
        Regex(
            "^(?:open|launch|start)\\s+$name\\s+(?:and|then|,)?\\s*(?:write|send|draft|message|type)(?:\\s+(?:a\\s+)?(?:message|msg|draft|text))?(?:\\s+to\\s+([^:,-]+))?[:\\s-]+(.+)$",
            RegexOption.IGNORE_CASE,
        ).find(text)?.let { m ->
            val recipient = cleanRecipient(m.groupValues[1]).ifBlank { "selected chat" }
            val draft = cleanDraft(m.groupValues[2])
            if (draft.isNotBlank()) return recipient to draft
        }
        // Pattern C: "whatsapp message to <recipient>: <draft>" / "whatsapp draft to <recipient> <draft>"
        Regex(
            "^(?:$name\\s+(?:draft|message|msg)|draft\\s+$name)(?:\\s+to\\s+([^:,-]+))?[:\\s-]+(.+)$",
            RegexOption.IGNORE_CASE,
        ).find(text)?.let { m ->
            val recipient = cleanRecipient(m.groupValues[1]).ifBlank { "selected chat" }
            val draft = cleanDraft(m.groupValues[2])
            if (draft.isNotBlank()) return recipient to draft
        }
        return null
    }

    /** Strips trailing "then play it" / "and play it" / "play it" / "search" / "open youtube" from YouTube queries. */
    fun stripYouTubePlayIntent(rawQuery: String, defaultPlay: Boolean = false): Pair<String, Boolean> {
        var q = rawQuery.trim()
        var playFlag = defaultPlay
        val trailingPlayRegex = Regex(
            "(?:,|\\s)+(?:and\\s+)?(?:then\\s+)?(?:play\\s+it|play\\s+that|play\\s+first(?:\\s+one|\\s+video)?|play\\s+the\\s+first(?:\\s+one|\\s+video)?|watch\\s+it|open\\s+it|play)\\s*$",
            RegexOption.IGNORE_CASE,
        )
        if (trailingPlayRegex.containsMatchIn(q)) {
            playFlag = true
            q = trailingPlayRegex.replace(q, "")
        }
        q = q.replace(Regex("^(?:open\\s+youtube\\s+|search\\s+(?:for\\s+)?|find\\s+)", RegexOption.IGNORE_CASE), "")
        return cleanDraft(q) to playFlag
    }

    private fun cleanRecipient(raw: String): String =
        raw.trim()
            .removePrefix("to ")
            .removeSuffix("text")
            .removeSuffix("message")
            .trim()
            .removeSurrounding("\"")
            .removeSurrounding("'")

    private fun cleanDraft(raw: String): String =
        raw.trim()
            .removePrefix("text is ")
            .removePrefix("message is ")
            .removeSurrounding("\"")
            .removeSurrounding("'")
            .removeSuffix(".")
            .trim()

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
        val cleanRecipient = recipient.trim().ifBlank { "selected chat" }
        val clean = draftText.trim()
        return AutomationPlan(
            id = "msg_${app.name.lowercase(Locale.US)}_${System.currentTimeMillis()}",
            taskTitle = "${app.displayName} Draft → $cleanRecipient",
            targetApp = app,
            draftText = clean,
            queryText = cleanRecipient,
            steps = listOf(
                AutomationStep(1, "OPEN_APP", "Open ${app.displayName} (${app.packageName})"),
                AutomationStep(2, "FIND_NODE", "Find chat for '$cleanRecipient' (show choices if ambiguous)"),
                AutomationStep(3, "TYPE_DRAFT", "Place draft text (DO NOT send yet): \"${clean.take(120)}\""),
                AutomationStep(4, "WAIT_APPROVAL", "HOLD: Owner confirms recipient '$cleanRecipient' + exact text", requiresApproval = true, status = AutomationStepStatus.AWAITING_APPROVAL),
                AutomationStep(5, "TAP_CONFIRM", "Tap Send only after explicit approval", requiresApproval = true),
                AutomationStep(6, "VERIFY", "Confirm message bubble & record receipt"),
            ),
        )
    }

    fun buildYouTubeSearchPlan(query: String, playFirstResult: Boolean = false): AutomationPlan {
        val clean = query.trim()
        val steps = buildList {
            add(AutomationStep(1, "OPEN_APP", "Open YouTube (${AutomationApp.YOUTUBE.packageName})"))
            add(AutomationStep(2, "FIND_NODE", "Tap Search icon & type '$clean'"))
            if (playFirstResult) {
                add(AutomationStep(3, "TAP_RESULT", "Open first relevant video (skip ads/Shorts labels honestly)"))
                add(AutomationStep(4, "VERIFY", "Verify player screen/title & expose real player status"))
            } else {
                add(AutomationStep(3, "VERIFY", "Confirm results & list tappable video choices"))
            }
        }
        return AutomationPlan(
            id = "yt_${System.currentTimeMillis()}",
            taskTitle = if (playFirstResult) "YouTube Play: $clean" else "YouTube Search: $clean",
            targetApp = AutomationApp.YOUTUBE,
            draftText = "",
            queryText = clean,
            playFirstResult = playFirstResult,
            steps = steps,
        )
    }

    fun buildYouTubeShortsWatcherPlan(count: Int = 5, intervalSeconds: Int = 15): AutomationPlan {
        val safeCount = count.coerceIn(1, 30)
        val safeSecs = intervalSeconds.coerceIn(5, 90)
        return AutomationPlan(
            id = "yt_shorts_${System.currentTimeMillis()}",
            taskTitle = "YouTube Shorts Watcher ($safeCount shorts, ~${safeSecs}s each)",
            targetApp = AutomationApp.YOUTUBE,
            draftText = "",
            queryText = "Shorts",
            recipeType = AutomationPlan.RECIPE_YT_SHORTS_WATCHER,
            repeatCount = safeCount,
            intervalSeconds = safeSecs,
            steps = listOf(
                AutomationStep(1, "OPEN_APP", "Open YouTube (${AutomationApp.YOUTUBE.packageName})"),
                AutomationStep(2, "FIND_NODE", "Tap Shorts tab"),
                AutomationStep(3, "WATCH_LOOP", "Watch $safeCount Shorts (swipe next after node/time change or ${safeSecs}s fallback). No auto-like/comment/subscribe."),
                AutomationStep(4, "VERIFY", "Stop via button/voice & record exact Shorts watched count"),
            ),
        )
    }

    fun buildChromeSearchPlan(query: String): AutomationPlan {
        val clean = query.trim()
        return AutomationPlan(
            id = "chrome_${System.currentTimeMillis()}",
            taskTitle = "Chrome Search: $clean",
            targetApp = AutomationApp.CHROME,
            draftText = "",
            queryText = clean,
            steps = listOf(
                AutomationStep(1, "OPEN_APP", "Open Chrome (${AutomationApp.CHROME.packageName})"),
                AutomationStep(2, "FIND_NODE", "Find address/search bar & type '$clean'"),
                AutomationStep(3, "VERIFY", "Submit search & confirm results loaded"),
            ),
        )
    }

    fun buildCapCutSlideshowPlan(photoCount: Int = 0): AutomationPlan {
        val label = if (photoCount > 0) "$photoCount photos" else "owner-selected photos"
        return AutomationPlan(
            id = "capcut_${System.currentTimeMillis()}",
            taskTitle = "CapCut Slideshow ($label — Export Approval Required)",
            targetApp = AutomationApp.CAPCUT,
            draftText = "",
            queryText = label,
            recipeType = AutomationPlan.RECIPE_CAPCUT_SLIDESHOW,
            repeatCount = photoCount,
            steps = listOf(
                AutomationStep(1, "OPEN_APP", "Open CapCut (${AutomationApp.CAPCUT.packageName})"),
                AutomationStep(2, "FIND_NODE", "Tap 'New project'"),
                AutomationStep(3, "WAIT_APPROVAL", "HOLD: Owner selects photos & template/duration/music (zero silent gallery upload)", requiresApproval = true, status = AutomationStepStatus.AWAITING_APPROVAL),
                AutomationStep(4, "TAP_CONFIRM", "Tap Export ONLY after explicit owner approval", requiresApproval = true),
                AutomationStep(5, "VERIFY", "Verify export started & record receipt"),
            ),
        )
    }

    fun buildGameMenuPlan(gameName: String, goal: String): AutomationPlan {
        return AutomationPlan(
            id = "game_${System.currentTimeMillis()}",
            taskTitle = "$gameName Menu Only (No Auto-Play/Bot)",
            targetApp = AutomationApp.FREE_FIRE,
            draftText = "",
            queryText = goal,
            recipeType = AutomationPlan.RECIPE_GAME_MENU_ONLY,
            steps = listOf(
                AutomationStep(1, "OPEN_APP", "Open $gameName (${AutomationApp.FREE_FIRE.packageName})"),
                AutomationStep(2, "FIND_NODE", "Check menu accessibility nodes for '$goal' (honest fail if canvas-only)"),
                AutomationStep(3, "WAIT_APPROVAL", "HOLD: Owner approves any menu tap. Zero aiming/playing/botting (ToS/anti-cheat safe).", requiresApproval = true, status = AutomationStepStatus.AWAITING_APPROVAL),
            ),
        )
    }

    fun buildGenericAppPlan(appName: String, goal: String, queryText: String = "", resolvedPkg: String? = null): AutomationPlan {
        val cleanName = appName.trim()
        val fuzzyKnown = resolveFuzzyAppName(cleanName)
        return AutomationPlan(
            id = "gen_${System.currentTimeMillis()}",
            taskTitle = "Generic App Task: $cleanName → $goal",
            targetApp = fuzzyKnown ?: AutomationApp.GENERIC,
            targetPackageOverride = resolvedPkg ?: fuzzyKnown?.packageName,
            draftText = "",
            queryText = queryText.ifBlank { goal },
            recipeType = AutomationPlan.RECIPE_GENERIC,
            steps = listOf(
                AutomationStep(1, "OPEN_APP", "Launch '$cleanName'"),
                AutomationStep(2, "FIND_NODE", "Inspect live accessibility nodes for '$goal' (max 2 scroll retries)"),
                AutomationStep(3, "VERIFY", "Verify screen change or show honest node summary + tappable choices"),
            ),
        )
    }

    /**
     * Hard stop ONLY for real banking/payment/settings packages, password input fields,
     * or real OTP/PIN/password auth prompts — ignores own app package, long paragraphs,
     * and normal read-only WhatsApp/Messenger chat previews containing "verification code".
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
        val isMessagingApp = pkgLower in messagingPackages
        val hasEditableField = nodes.any { it.isEditable }
        for (node in nodes) {
            val raw = "${node.text} ${node.contentDescription}".trim()
            if (raw.isBlank() || raw.length > 72) continue // Ignore long paragraphs / disclaimers
            val lower = raw.lowercase(Locale.US)

            // Hard auth prompt check (still requires non-chat-bubble length)
            val hardHit = hardSensitivePromptPhrases.firstOrNull { lower.contains(it) }
            if (hardHit != null && (!isMessagingApp || node.isEditable)) {
                return "Detected sensitive auth prompt ('$hardHit') — automation stopped for privacy."
            }

            // Editable-only auth phrases (e.g. "verification code" inside a WhatsApp chat preview NEVER false-stops!)
            if (node.isEditable) {
                val editAuthHit = editableOnlyAuthPhrases.firstOrNull { lower.contains(it) }
                if (editAuthHit != null) {
                    return "Detected auth code input field ('$editAuthHit') — automation stopped for privacy."
                }
            }

            if (hasEditableField || node.isEditable) {
                val inputHit = sensitiveInputKeywords.firstOrNull { kw ->
                    Regex("\\b${Regex.escape(kw)}\\b").containsMatchIn(lower) ||
                        (kw.any { it in '\u0980'..'\u09FF' } && lower.contains(kw))
                }
                if (inputHit != null && (!isMessagingApp || node.isEditable)) {
                    return "Detected sensitive input field ('$inputHit') — automation stopped for privacy."
                }
            }
        }
        return null
    }

    /** Enforces per-app allow/deny list before executing any plan. */
    fun isAppAllowed(app: AutomationApp, allowedPackages: Set<String>): Boolean =
        app == AutomationApp.GENERIC || app.packageName in allowedPackages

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
        val sensitive = detectSensitiveScreen(plan.effectivePackageName, screenNodes, ownPackageName)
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
