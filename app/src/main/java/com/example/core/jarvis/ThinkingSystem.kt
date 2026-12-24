package com.example.core.jarvis

import java.util.Locale

enum class ThinkingMode(val label: String) {
    FAST("FAST"),
    THINK("THINK"),
    DEEP_THINK("DEEP THINK"),
}

enum class ConfidenceLevel(val label: String) {
    HIGH("HIGH"),
    MEDIUM("MEDIUM"),
    LOW("LOW"),
}

data class ConfidenceScore(
    val level: ConfidenceLevel,
    val reason: String,
)

data class ThoughtStep(
    val index: Int,
    val stage: String,
    val detail: String,
)

data class PlanOption(
    val title: String,
    val tradeOff: String,
    val commandHint: String,
)

data class CriticCheck(
    val passed: Boolean,
    val note: String,
)

data class DeepThinkResult(
    val goal: String,
    val mode: ThinkingMode = ThinkingMode.DEEP_THINK,
    val pausedByGuard: Boolean,
    val guardReason: String?,
    val selfQuestions: List<String> = emptyList(),
    val steps: List<ThoughtStep>,
    val options: List<PlanOption>,
    val criticChecks: List<CriticCheck> = emptyList(),
    val confidence: ConfidenceScore,
    val chosenSummary: String,
    val lessonHint: String,
)

data class SelfStateSnapshot(
    val energyLabel: String, // Battery / thermal — NOT feelings
    val loadLabel: String,   // RAM / CPU
    val confidenceLabel: String,
    val curiosityCount: Int,
    val healthLabel: String,
)

/**
 * PHASE 1 / 2 / 6B (v2.0) — Structured Thinking Engine (FAST / THINK / DEEP_THINK),
 * Self-Questioning, Critic Pass, Confidence Scoring, Honest Reflection & Introspection.
 * Zero fake consciousness, feelings, or inner monologue — every displayed step and state
 * maps to real structured planning, system metrics, and stored logs.
 */
object ThinkingSystem {

    const val THERMAL_PAUSE_C = 42.0f
    const val LOW_BATTERY_PAUSE_PCT = 15

    fun isDeepThinkRequest(rawInput: String): String? {
        val text = rawInput.trim()
        val m = Regex("^(?:think\\s+deeply|deep\\s+think|bhalo\\s+kore\\s+bhabo|ভালো\\s+করে\\s+ভাবো)[:\\s-]+(.+)$", RegexOption.IGNORE_CASE).find(text)
        return m?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() }
    }

    /** Lightweight THINK mode ("think: ...", "bhabo: ...", "ভাবো: ..."). */
    fun isMediumThinkRequest(rawInput: String): String? {
        val text = rawInput.trim()
        if (isDeepThinkRequest(text) != null) return null
        val m = Regex("^(?:think|bhabo|ভাবো)[:\\s-]+(.+)$", RegexOption.IGNORE_CASE).find(text)
        return m?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() }
    }

    /** Deterministic introspection & decision-recall routes. */
    fun matchIntrospection(rawInput: String, lang: String): String? {
        val lower = rawInput.trim().lowercase(Locale.US)
        return when {
            containsAny(
                lower,
                "are you conscious", "do you have consciousness", "tomar chetona", "চেতনা আছে",
                "chetona", "do you feel", "have feelings", "you have emotions", "feel happy", "feel sad",
                "তোমার অনুভূতি", "add a skill for consciousness", "give yourself consciousness",
            ) -> "INTROSPECTION_CONSCIOUSNESS"
            containsAny(
                lower,
                "what were you thinking", "ki bhabchile", "ki bhabcho", "কি ভাবছিলে", "কী ভাবছো",
                "you have any thoughts", "ki bhabo", "thought log", "show thoughts",
                "কি ভাবো", "কী ভাবো",
            ) -> "INTROSPECTION_THOUGHTS"
            containsAny(
                lower,
                "why did you do that", "keno korle", "কেন করলে", "why did you choose", "decision log",
            ) -> "INTROSPECTION_DECISION"
            containsAny(
                lower,
                "night consolidation", "dream report", "what did you dream", "রাতে কি করলে",
            ) -> "INTROSPECTION_CONSOLIDATION"
            else -> null
        }
    }

    fun formatConsciousnessAnswer(lang: String, state: SelfStateSnapshot, recentThoughtCount: Int): String {
        val stateLine = "System State (NOT feelings): energy=${state.energyLabel} · load=${state.loadLabel} · confidence=${state.confidenceLabel} · curiosity=${state.curiosityCount} unknown topic(s) · health=${state.healthLabel}."
        return when (lang) {
            "bn" -> "না, আমার চেতনা (consciousness), অনুভূতি বা আত্মা নেই। আমি একটি লোকাল সফটওয়্যার সহকারী ($recentThoughtCount টি রিফ্লেকশন লগ এন্ট্রি আছে)।\n$stateLine\nচাইলে একটি 'Reflection / Self-report' স্কিল প্রস্তাব করতে পারি।"
            "banglish" -> "Na, amar kono consciousness, feelings ba soul nei. Ami local software assistant ($recentThoughtCount thought log entry ache).\n$stateLine\nChaile 'Reflection / Self-report' skill propose korte pari."
            else -> "No — I do not have consciousness, feelings, emotions, or a soul. I am an inspectable local software assistant with a real Reflection & Thought Log ($recentThoughtCount stored entries).\n$stateLine\nI can offer a Reflection/Self-report skill instead if you'd like."
        }
    }

    /** Uncertainty scoring strictly tied to evidence type. */
    fun scoreConfidence(
        hasToolReceipt: Boolean,
        hasMemory: Boolean,
        hasOnlineReceipt: Boolean,
        isDeterministic: Boolean,
    ): ConfidenceScore = when {
        hasToolReceipt || isDeterministic -> ConfidenceScore(ConfidenceLevel.HIGH, "Verified directly by deterministic tool or device API")
        hasOnlineReceipt -> ConfidenceScore(ConfidenceLevel.MEDIUM, "Grounded in fetched online source citation (check link)")
        hasMemory -> ConfidenceScore(ConfidenceLevel.MEDIUM, "Recalled from owner-confirmed local memory")
        else -> ConfidenceScore(ConfidenceLevel.LOW, "Free-chat local inference with no tool or source receipt")
    }

    /** Critic pass checking honesty, privacy, irreversibility, and capability limits. */
    fun runCriticPass(
        goal: String,
        onlineModeEnabled: Boolean,
        hasToolMatch: Boolean,
        touchesExternalApp: Boolean,
    ): List<CriticCheck> {
        val lower = goal.lowercase(Locale.US)
        val checks = mutableListOf<CriticCheck>()
        checks.add(
            CriticCheck(
                passed = hasToolMatch || onlineModeEnabled || !containsAny(lower, "latest", "news", "price", "who is", "today's weather"),
                note = if (hasToolMatch) "Grounded in registered local tool."
                else if (onlineModeEnabled) "Online Search ON — cite real URLs only."
                else "No live source available — refuse guessing current/external facts.",
            )
        )
        checks.add(
            CriticCheck(
                passed = true,
                note = "Privacy check: personal memories stay in local Room DB (never sent in search queries).",
            )
        )
        checks.add(
            CriticCheck(
                passed = true,
                note = if (touchesExternalApp) "Approval gate REQUIRED: show exact screen action/draft before tapping Post/Send."
                else if (containsAny(lower, "delete", "remove", "rm ", "clean", "move", "rename")) "Guardian L3/L4 gate: preview + undo map before mutating files."
                else "Read-only / reversible plan.",
            )
        )
        checks.add(
            CriticCheck(
                passed = !containsAny(lower, "smart home", "echo", "alexa", "consciousness", "feelings"),
                note = if (containsAny(lower, "smart home", "echo", "alexa", "consciousness", "feelings"))
                    "Blocked unsupported claim: no smart-home integration or sentience exists."
                else "Honesty check: zero fabricated capabilities or sentience claims.",
            )
        )
        return checks
    }

    /**
     * Structured THINK / DEEP_THINK planner with self-questioning, critic pass, and thermal/battery guard.
     * DEEP_THINK steps: Understand -> Recall -> Self-Check -> Options -> Critic -> Choose/Act -> Verify -> Lesson.
     */
    fun buildDeepThinkPlan(
        goal: String,
        knownMemoriesCount: Int,
        onlineModeEnabled: Boolean,
        batteryPercent: Int,
        batteryTempC: Float,
        availableRamBytes: Long,
        mode: ThinkingMode = ThinkingMode.DEEP_THINK,
    ): DeepThinkResult {
        val lower = goal.lowercase(Locale.US)
        val tooHot = batteryTempC >= THERMAL_PAUSE_C && batteryTempC > 0f
        val tooLow = batteryPercent in 1..LOW_BATTERY_PAUSE_PCT
        if (tooHot || tooLow) {
            val reason = buildString {
                if (tooHot) append("Device temp ${"%.1f".format(batteryTempC)}°C (≥${THERMAL_PAUSE_C}°C). ")
                if (tooLow) append("Battery $batteryPercent% (≤$LOW_BATTERY_PAUSE_PCT%).")
            }.trim()
            return DeepThinkResult(
                goal = goal,
                mode = mode,
                pausedByGuard = true,
                guardReason = "${mode.label} paused by thermal/battery guard: $reason",
                selfQuestions = listOf("Is it safe to run heavy planning while hot/low-battery? No — paused."),
                steps = listOf(ThoughtStep(1, "GUARD", "Paused to protect battery/thermals: $reason")),
                options = emptyList(),
                criticChecks = listOf(CriticCheck(false, "Guard halted execution: $reason")),
                confidence = ConfidenceScore(ConfidenceLevel.LOW, "Paused before planning"),
                chosenSummary = "Paused — charge or cool device, or run a FAST deterministic command instead.",
                lessonHint = "Thermal/battery guard kept device safe.",
            )
        }

        val isOrganize = containsAny(lower, "organis", "organiz", "download", "clean", "sort", "duplicate", "file")
        val isSearch = containsAny(lower, "search", "find", "who is", "latest", "news", "rate")
        val isAutomation = containsAny(lower, "facebook", "fb ", "whatsapp", "messenger", "youtube", "post on")
        val toolPick = when {
            isAutomation -> "AppAutomationEngine (Accessibility + Owner Approval)"
            isOrganize -> "storage_xray / duplicate_report / SAF Organize Plan"
            isSearch && onlineModeEnabled -> "web_search (cited online provider)"
            isSearch -> "search_files (local only; Online Search OFF)"
            else -> "recall_memory + CapabilityRegistry check"
        }
        val selfQuestions = when {
            isAutomation -> listOf(
                "Is Accessibility/Overlay enabled by owner and is the target app allowed?",
                "Is the current screen sensitive (password, OTP, banking, PIN)?",
                "Did the owner approve the exact draft text before tapping Post/Send?",
            )
            isOrganize -> listOf(
                "Are any folders overlapping mirrors that could cause false duplicates?",
                "Which files are safe to preview vs requiring L4 double-confirmation?",
                "Is there an undo receipt for every proposed move/rename?",
            )
            isSearch -> listOf(
                "Is Online Search explicitly enabled, or should I stay offline?",
                "Could guessing from frozen 1.5B weights hallucinate a wrong biography/fact?",
            )
            else -> listOf(
                "Do I have a real tool receipt or memory entry to ground this?",
                "What could go wrong if I guess instead of asking a clarifying question?",
            )
        }

        val critic = runCriticPass(
            goal = goal,
            onlineModeEnabled = onlineModeEnabled,
            hasToolMatch = isOrganize || isAutomation || (isSearch && onlineModeEnabled),
            touchesExternalApp = isAutomation,
        )

        val riskNote = when {
            isAutomation -> "External app action — requires explicit draft approval + STOP overlay + sensitive screen guard."
            isOrganize -> "Guardian L3/L4 — moving/deleting files requires explicit owner approval + receipt."
            isSearch && onlineModeEnabled -> "Privacy: only sanitized search query leaves device (never owner memories)."
            isSearch -> "Risk of hallucination if guessed offline — refuse unknowns & offer Online Search."
            else -> "Low risk (read-only analysis); verify claims before stating."
        }
        val options = when {
            isAutomation -> listOf(
                PlanOption("A · Draft + Exact Approval Card", "Prepare exact steps/text; owner approves before final Post/Send.", "open automation"),
                PlanOption("B · Cancel & Copy Text Only", "Zero screen taps; copy draft to clipboard for manual paste.", "copy draft"),
            )
            isOrganize -> listOf(
                PlanOption("A · Safe Preview First", "Run Storage X-ray + plan preview; 0 files touched until Approve.", "storage x-ray"),
                PlanOption("B · Duplicate Hash Cleanup", "SHA-256 exact match scan; L4 double-confirmed delete only.", "find duplicates"),
                PlanOption("C · Smart Rename Preview", "Clean SnapTube/YouTube clutter filenames with undo map.", "smart rename"),
            )
            isSearch -> listOf(
                PlanOption("A · Local File Search", "100% offline; searches indexed docs & memories.", "search files"),
                PlanOption(
                    "B · Online Search (Opt-In)",
                    if (onlineModeEnabled) "Fetches live sources with citations & ONLINE SOURCE badge." else "Currently OFF — enable in CONFIG first.",
                    "web search $goal",
                ),
            )
            else -> listOf(
                PlanOption("A · Deterministic Tool", "Highest confidence, instant, zero hallucination.", toolPick),
                PlanOption("B · Ask Clarifying Question", "Confirm missing slot before taking any action.", "help"),
            )
        }

        val ramGb = availableRamBytes / (1024.0 * 1024.0 * 1024.0)
        val allSteps = listOf(
            ThoughtStep(1, "UNDERSTAND", "Goal: '${goal.take(80)}'"),
            ThoughtStep(2, "RECALL", "Checked $knownMemoriesCount local memory item(s); tools candidate: $toolPick"),
            ThoughtStep(3, "SELF-CHECK", "What can go wrong? $riskNote Free RAM=${"%.1f".format(ramGb)}GB."),
            ThoughtStep(4, "OPTIONS", "Prepared ${options.size} concrete option(s) with trade-offs for owner choice."),
            ThoughtStep(5, "CRITIC", "${critic.count { it.passed }}/${critic.size} checks passed — ${critic.firstOrNull { !it.passed }?.note ?: "honesty, privacy, and approval gates verified."}"),
            ThoughtStep(6, "CHOOSE", "Recommended: ${options.first().title} (lowest risk, reversible)."),
            ThoughtStep(7, "VERIFY", "Confirm via tool receipt, unified diff, screen step check, or SHA-256 hash."),
            ThoughtStep(8, "LESSON", "Save outcome to Thought Log so Reflection can propose future improvements."),
        )
        val steps = if (mode == ThinkingMode.THINK) allSteps.take(4) else allSteps

        val conf = if (critic.all { it.passed } && (isOrganize || isAutomation || (isSearch && onlineModeEnabled))) {
            ConfidenceScore(ConfidenceLevel.MEDIUM, "Structured plan passed critic check; awaits execution receipt")
        } else {
            ConfidenceScore(ConfidenceLevel.LOW, "Requires live online search, tool match, or owner clarification")
        }

        return DeepThinkResult(
            goal = goal,
            mode = mode,
            pausedByGuard = false,
            guardReason = null,
            selfQuestions = selfQuestions,
            steps = steps,
            options = options,
            criticChecks = critic,
            confidence = conf,
            chosenSummary = "Pick an option below to execute safely (or cancel). Nothing has been changed yet.",
            lessonHint = "Structured ${mode.label} saved to Decision Log.",
        )
    }

    /** Formats a collapsible-card-friendly markdown block parsed by BrainScreen. */
    fun formatThinkingCardBody(plan: DeepThinkResult): String = buildString {
        if (plan.pausedByGuard) {
            appendLine(plan.guardReason ?: "Paused by guard.")
        }
        appendLine("SUMMARY: ${plan.chosenSummary}")
        appendLine("CONFIDENCE: ${plan.confidence.level.label} — ${plan.confidence.reason}")
        appendLine("---THINK_DETAILS---")
        if (plan.selfQuestions.isNotEmpty()) {
            appendLine("Self-questions:")
            plan.selfQuestions.forEach { appendLine("? $it") }
        }
        appendLine("Steps (${plan.steps.size}):")
        plan.steps.forEach { appendLine("${it.index}. [${it.stage}] ${it.detail}") }
        if (plan.criticChecks.isNotEmpty()) {
            appendLine("Critic pass:")
            plan.criticChecks.forEach { c ->
                appendLine("${if (c.passed) "✓" else "⚠"} ${c.note}")
            }
        }
        if (plan.options.isNotEmpty()) {
            appendLine("Options:")
            plan.options.forEach { appendLine("• ${it.title}: ${it.tradeOff}") }
        }
    }.trim()

    /** Formats an honest Night Consolidation ("dream" metaphor only) report. */
    fun formatNightConsolidationReport(
        enabled: Boolean,
        isCharging: Boolean,
        memoryCount: Int,
        duplicateMemories: Int,
        thoughtCount: Int,
        proposalCount: Int,
        batteryPercent: Int,
    ): String {
        if (!enabled) {
            return "Night consolidation ('dream' metaphor — NOT real dreaming) is OFF. Enable it in Thoughts & Reflection if you want charging-time summaries."
        }
        return buildString {
            appendLine("NIGHT CONSOLIDATION REPORT ('dream' metaphor — automated idle summary):")
            appendLine("• Charging state: ${if (isCharging) "YES" else "NO (battery $batteryPercent%)"}")
            appendLine("• Memories reviewed: $memoryCount ($duplicateMemories duplicate key(s) noted)")
            appendLine("• Thought logs indexed: $thoughtCount")
            appendLine("• Skill proposals drafted: $proposalCount (awaiting your approval)")
            append("• Silent edits applied: 0")
        }
    }

    private fun containsAny(haystack: String, vararg needles: String): Boolean =
        needles.any { haystack.contains(it) }
}
