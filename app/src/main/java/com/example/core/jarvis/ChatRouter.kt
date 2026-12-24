package com.example.core.jarvis

import java.util.Locale

enum class ChatRouteType(val label: String) {
    DETERMINISTIC("DETERMINISTIC"),
    MEMORY("MEMORY"),
    IDENTITY("IDENTITY"),
    CURIOSITY("CURIOSITY"),
    ONLINE_SEARCH("ONLINE_SEARCH"),
    GAP_ANALYSIS("GAP ANALYSIS"),
    ADD_SKILL("SKILL BUILDER"),
    INTROSPECTION("REFLECTION"),
    DEEP_THINK("DEEP THINK"),
    APP_AUTOMATION("AUTOMATION"),
    CHAT("CHAT"),
    CLARIFY("CLARIFY"),
    HELP("HELP"),
    CAPABILITY("CAPABILITY"),
}

data class ChatRouteDecision(
    val type: ChatRouteType,
    val language: String = "en",
    val reason: String = "",
    val deterministicRoute: DeterministicRoute? = null,
    val plannerCommand: String? = null,
    val clarifyPrompt: String? = null,
    val memorySaveKey: String? = null,
    val memorySaveValue: String? = null,
    val memorySaveCategory: String = "PREFERENCE",
    val onlineSearchQuery: String? = null,
    val curiosityAction: String? = null, // "start", "next", "stop"
)

/**
 * Confidence-ordered router for GHOST//BRAIN.
 *
 * Routing order (strict):
 * 1. Explicit HELP request ("help", "ki ki korte paro", "supported commands") -> HELP
 * 2. Identity / creator / origin / limitations -> IDENTITY (never hallucinated by LLM)
 * 3. Self-awareness / capability registry -> CAPABILITY
 * 4. Explicit Online Search command ("web search X", "internet e khujo X") -> ONLINE_SEARCH
 * 5. Curiosity flow ("ask me questions", "next question", "skip/stop") -> CURIOSITY
 * 6. Explicit MEMORY command (save/recall name, full name, hobby, plants, city, remember) -> MEMORY
 * 7. High-confidence DETERMINISTIC device/facts/skills/file tool command -> DETERMINISTIC
 * 8. Greeting, smalltalk, general question, follow-up -> CHAT
 * 9. Ambiguous bare file/folder noun alone -> CLARIFY
 */
object ChatRouter {

    private val helpExact = setOf(
        "help", "/help", "commands", "supported commands", "command list",
        "what can you do", "what can you do?", "ki ki korte paro", "ki ki korte paro?",
        "tumi ki ki korte paro", "tumi ki ki korte paro?", "কী কী করতে পারো", "কী কী করতে পারো?",
        "কি কি করতে পারো", "কি কি করতে পারো?", "সাহায্য", "হেল্প",
    )

    private val greetingTokens = setOf(
        "hi", "hii", "hiii", "hello", "helo", "hey", "heyy", "yo", "sup", "hola",
        "salam", "salaam", "assalamu", "alaikum", "assalamualaikum", "adaab",
        "thanks", "thank", "ty", "thx", "dhonnobad", "bye", "goodbye", "cya",
        "হাই", "হ্যালো", "হেলো", "সালাম", "আসসালামু", "ধন্যবাদ", "বাই",
    )

    private val smalltalkPhrases = listOf(
        "good morning", "good afternoon", "good evening", "good night",
        "how are you", "what are you doing", "nice to meet", "see you",
        "ki khobor", "kemon acho", "kemon achen", "valo acho", "bhalo acho",
        "ki koro", "ki korcho", "ki obostha", "sob thik", "shuvo sokal", "shuvo ratri",
        "কেমন আছো", "কেমন আছেন", "কী খবর", "কি খবর", "ভালো আছো",
        "কী করছো", "কি করছো", "কী করো", "শুভ সকাল", "শুভ রাত্রি",
    )

    private val bareAmbiguousNouns = mapOf(
        "download" to "Downloads",
        "downloads" to "Downloads",
        "ডাউনলোড" to "Downloads",
        "file" to "files",
        "files" to "files",
        "ফাইল" to "files",
        "folder" to "folders",
        "folders" to "folders",
        "ফোল্ডার" to "folders",
        "doc" to "documents",
        "docs" to "documents",
        "document" to "documents",
        "documents" to "documents",
        "pdf" to "PDF files",
        "pdfs" to "PDF files",
        "image" to "images",
        "images" to "images",
        "photo" to "photos",
        "photos" to "photos",
        "pic" to "photos",
        "pics" to "photos",
        "video" to "videos",
        "videos" to "videos",
        "audio" to "audio files",
        "music" to "music files",
    )

    private val fullNameSavePatterns = listOf(
        Regex("^(?:my\\s+full\\s+name\\s+(?:is|:)|full\\s+name\\s+(?:is|:)|amar\\s+puro\\s+nam(?:\\s+holo)?|amar\\s+full\\s+name(?:\\s+is|:)?)\\s+([\\p{L}][\\p{L} .'-]{2,64})[.!]?$", RegexOption.IGNORE_CASE),
        Regex("^(?:আমার\\s+পুরো\\s+নাম(?:\\s+হলো)?)\\s+([\\p{L}][\\p{L} .'-]{2,64})[।.!]?$", RegexOption.IGNORE_CASE),
    )

    private val nameSavePatterns = listOf(
        Regex("^(?:my name is|call me|i am|i'm)\\s+([\\p{L}][\\p{L} .'-]{1,48})[.!]?$", RegexOption.IGNORE_CASE),
        Regex("^(?:amar nam|amar name)\\s+([\\p{L}][\\p{L} .'-]{1,48})[.!]?$", RegexOption.IGNORE_CASE),
        Regex("^(?:আমার নাম)\\s+([\\p{L}][\\p{L} .'-]{1,48})[।.!]?$", RegexOption.IGNORE_CASE),
    )

    private val rejectedNameValues = setOf(
        "ki", "what", "who", "ke", "কী", "কি", "কে", "fine", "good", "here", "back",
        "ready", "busy", "tired", "happy", "sad", "okay", "ok", "sure", "testing",
        "valo", "bhalo", "bhalo achi", "valo achi", "going", "asking", "trying",
        "looking", "searching", "wondering", "curious", "not", "just", "your creator",
        "a human", "human",
    )

    private val nameRecallPhrases = listOf(
        "what is my name", "what's my name", "whats my name", "do you know my name",
        "what is my full name", "what's my full name", "whats my full name",
        "do you know my full name", "tell me my full name", "amar puro nam ki",
        "who am i", "who ami i", "who m i", "who i am", "do you know who i am",
        "amar nam ki", "amar name ki", "ami ke", "আমার নাম কী", "আমার নাম কি", "আমি কে",
        "আমার পুরো নাম কী", "আমার পুরো নাম কি",
    )

    private val onlineSearchPatterns = listOf(
        Regex("^(?:web\\s+search|search\\s+online|search\\s+(?:in|on)\\s+(?:the\\s+)?web(?:\\s+for)?|search\\s+internet(?:\\s+for)?|google\\s+koro|google\\s+search|internet\\s+e\\s+khujo|online\\s+e\\s+khujo|ইন্টারনেটে\\s+খোঁজো|ওয়েবে\\s+খোঁজো|ওয়েবে\\s+খোঁজো)\\s+(.+)$", RegexOption.IGNORE_CASE),
        Regex("^(.+?)\\s+(?:google\\s+koro|internet\\s+e\\s+khujo|online\\s+e\\s+khujo)$", RegexOption.IGNORE_CASE),
    )

    fun classify(rawInput: String, hasPendingAutomation: Boolean = false): ChatRouteDecision {
        val text = rawInput.trim()
        if (text.isBlank()) {
            return ChatRouteDecision(ChatRouteType.CHAT, "en", "empty")
        }
        val lower = text.lowercase(Locale.US)
        val normalized = lower.replace(Regex("[!?.,।]+$"), "").trim()
        val lang = DeterministicRouter.detectLanguage(text)

        // 1. Explicit HELP
        if (lower in helpExact || normalized in helpExact ||
            lower.contains("supported commands") ||
            lower.contains("ki ki korte paro") ||
            text.contains("কী কী করতে পারো") ||
            text.contains("কি কি করতে পারো")
        ) {
            return ChatRouteDecision(
                type = ChatRouteType.HELP,
                language = lang,
                reason = "explicit_help",
            )
        }

        // 1b. Phase 1/6B — Explicit THINK / DEEP THINK commands ("think deeply: ...", "think: ...", "bhalo kore bhabo: ...")
        ThinkingSystem.isDeepThinkRequest(text)?.let { deepGoal ->
            return ChatRouteDecision(
                type = ChatRouteType.DEEP_THINK,
                language = lang,
                reason = "deep_think",
                plannerCommand = deepGoal,
            )
        }
        ThinkingSystem.isMediumThinkRequest(text)?.let { thinkGoal ->
            return ChatRouteDecision(
                type = ChatRouteType.DEEP_THINK,
                language = lang,
                reason = "medium_think",
                plannerCommand = thinkGoal,
            )
        }

        // 1b2. Phase 3/4 (v3) — Pending automation follow-ups, choice picks, player controls & status queries
        if (AppAutomationEngine.isMusicStateQuestion(text)) {
            return ChatRouteDecision(
                type = ChatRouteType.APP_AUTOMATION,
                language = lang,
                reason = "automation_music_status",
                plannerCommand = text,
            )
        }
        val followUpKind = AppAutomationEngine.classifyFollowUp(text)
        if (hasPendingAutomation && followUpKind != null) {
            val reason = if (followUpKind == AutomationFollowUp.CONFIRM || followUpKind == AutomationFollowUp.PLAY_REQUEST) {
                "automation_followup"
            } else {
                "automation_followup:${followUpKind.name.lowercase(Locale.US)}"
            }
            return ChatRouteDecision(
                type = ChatRouteType.APP_AUTOMATION,
                language = lang,
                reason = reason,
                plannerCommand = text,
            )
        }
        if (followUpKind in setOf(AutomationFollowUp.MEDIA_PAUSE, AutomationFollowUp.MEDIA_NEXT, AutomationFollowUp.MEDIA_PLAY)) {
            return ChatRouteDecision(
                type = ChatRouteType.APP_AUTOMATION,
                language = lang,
                reason = "automation_media:${followUpKind!!.name.lowercase(Locale.US)}",
                plannerCommand = text,
            )
        }
        if (containsAny(lower, "open automation", "app automation", "automation screen")) {
            return ChatRouteDecision(
                type = ChatRouteType.APP_AUTOMATION,
                language = lang,
                reason = "open_automation",
            )
        }
        AppAutomationEngine.matchAutomationRequest(text)?.let { autoPlan ->
            return ChatRouteDecision(
                type = ChatRouteType.APP_AUTOMATION,
                language = lang,
                reason = "automation:${autoPlan.targetApp.name.lowercase(Locale.US)}",
                plannerCommand = text,
            )
        }

        // 1c. Phase 4/5 — "add a skill for X" / "add capability X" builder (checked before introspection so "add a skill for consciousness" gets ADD_SKILL refusal + Reflection offer)
        val addSkillMatch = Regex("^(?:add|create|make|build)\\s+(?:a\\s+)?(?:new\\s+)?(?:skill|capability)\\s+(?:for|to|called|named)?\\s*(.+)$", RegexOption.IGNORE_CASE).find(text)
        if (addSkillMatch != null) {
            val req = addSkillMatch.groupValues[1].trim().removeSuffix("?").removeSuffix(".").trim()
            if (req.isNotBlank()) {
                return ChatRouteDecision(
                    type = ChatRouteType.ADD_SKILL,
                    language = lang,
                    reason = "add_skill",
                    plannerCommand = req,
                )
            }
        }

        // 1d. Phase 6 — Introspection / consciousness / thoughts / why-did-you-do-that
        ThinkingSystem.matchIntrospection(text, lang)?.let { kind ->
            return ChatRouteDecision(
                type = ChatRouteType.INTROSPECTION,
                language = lang,
                reason = kind,
            )
        }

        // 2. Identity / creator / origin / human check / runtime / purpose / learning / limitations
        val identity = IdentityCore.matchIdentityOrSelfQuery(text)
        if (identity != null) {
            return ChatRouteDecision(
                type = ChatRouteType.IDENTITY,
                language = lang,
                reason = "identity:${identity.capabilityId}",
            )
        }

        // 2c. Phase 0 — Deterministic Gap Analysis for unsupported requests
        IdentityCore.buildGapAnalysis(text)?.let { gap ->
            return ChatRouteDecision(
                type = ChatRouteType.GAP_ANALYSIS,
                language = lang,
                reason = "gap:${gap.requestedFeature}",
                plannerCommand = text,
            )
        }

        // 2d. Phase 2 — Review previous messages, write about myself, scan photo
        if (containsAny(lower, "review all previous messages", "review previous messages", "previous messages", "past messages", "show chat history")) {
            return ChatRouteDecision(
                type = ChatRouteType.DETERMINISTIC,
                language = lang,
                reason = "review_history",
                deterministicRoute = DeterministicRoute("review_history", "", matchedLanguage = lang),
            )
        }
        if (containsAny(lower, "write about myself", "about myself", "amar somporke likho", "describe myself")) {
            return ChatRouteDecision(
                type = ChatRouteType.MEMORY,
                language = lang,
                reason = "write_about_owner",
                deterministicRoute = DeterministicRoute("recall_memory", "profile_summary", matchedLanguage = lang),
            )
        }
        if (containsAny(lower, "scan photo", "scan image", "scan this photo", "ocr photo", "chobi scan")) {
            return ChatRouteDecision(
                type = ChatRouteType.DETERMINISTIC,
                language = lang,
                reason = "scan_photo",
                deterministicRoute = DeterministicRoute("scan_photo", "", matchedLanguage = lang),
            )
        }

        // 3. Explicit Online Search command (gated later by Online Search toggle)
        for (p in onlineSearchPatterns) {
            val m = p.find(text)
            if (m != null) {
                val q = m.groupValues[1].trim().removeSuffix("?").removeSuffix(".").trim()
                if (q.isNotBlank() && !isCapabilityQuestionAboutWeb(lower)) {
                    return ChatRouteDecision(
                        type = ChatRouteType.ONLINE_SEARCH,
                        language = lang,
                        reason = "explicit_online_search",
                        onlineSearchQuery = q,
                    )
                }
            }
        }

        // 4. Self-awareness / capability registry
        val capability = CapabilityRegistry.matchQuestion(text)
        if (capability != null) {
            return ChatRouteDecision(
                type = ChatRouteType.CAPABILITY,
                language = lang,
                reason = "capability:${capability.capabilityId}",
            )
        }

        // 5. Curiosity flow requests
        if (containsAny(
                lower,
                "ask me questions", "ask me a question", "ask question", "curiosity",
                "know me", "get to know me", "amake proshno koro", "kicchu jiggesh koro",
                "kichu jiggesh karo", "আমাকে প্রশ্ন করো", "প্রশ্ন করো",
            )
        ) {
            return ChatRouteDecision(
                type = ChatRouteType.CURIOSITY,
                language = lang,
                reason = "curiosity_start",
                curiosityAction = "start",
            )
        }
        if (normalized in setOf("next question", "another question", "porer proshno", "পরের প্রশ্ন", "next q")) {
            return ChatRouteDecision(
                type = ChatRouteType.CURIOSITY,
                language = lang,
                reason = "curiosity_next",
                curiosityAction = "next",
            )
        }
        if (normalized in setOf("stop questions", "stop curiosity", "skip question", "proshno bondho", "প্রশ্ন বন্ধ")) {
            return ChatRouteDecision(
                type = ChatRouteType.CURIOSITY,
                language = lang,
                reason = "curiosity_stop",
                curiosityAction = "stop",
            )
        }

        // 6. Explicit MEMORY: check full-name & name SAVE statements BEFORE recall questions
        for (pattern in fullNameSavePatterns) {
            val match = pattern.find(text)
            if (match != null) {
                val candidate = match.groupValues[1].trim()
                val candLower = candidate.lowercase(Locale.US)
                if (candidate.length in 2..64 && !candidate.contains('?') && candLower !in rejectedNameValues) {
                    return ChatRouteDecision(
                        type = ChatRouteType.MEMORY,
                        language = lang,
                        reason = "save_owner_full_name",
                        memorySaveKey = "owner_full_name",
                        memorySaveValue = candidate,
                        memorySaveCategory = "PERSON",
                    )
                }
            }
        }

        for (pattern in nameSavePatterns) {
            val match = pattern.find(text)
            if (match != null) {
                val candidate = match.groupValues[1].trim()
                val candLower = candidate.lowercase(Locale.US)
                val firstWord = candLower.split(Regex("\\s+")).firstOrNull().orEmpty()
                if (candidate.length in 2..48 &&
                    !candidate.contains('?') &&
                    candLower !in rejectedNameValues &&
                    firstWord !in rejectedNameValues &&
                    !firstWord.endsWith("ing")
                ) {
                    val isMultiWord = candidate.contains(' ')
                    return ChatRouteDecision(
                        type = ChatRouteType.MEMORY,
                        language = lang,
                        reason = if (isMultiWord) "save_owner_full_name" else "save_owner_name",
                        memorySaveKey = if (isMultiWord) "owner_full_name" else "owner_name",
                        memorySaveValue = candidate,
                        memorySaveCategory = "PERSON",
                    )
                }
            }
        }

        if (nameRecallPhrases.any { normalized.contains(it) || lower.contains(it) }) {
            return ChatRouteDecision(
                type = ChatRouteType.MEMORY,
                language = lang,
                reason = "recall_owner_name",
                deterministicRoute = DeterministicRoute("recall_memory", "owner_name", matchedLanguage = lang),
            )
        }

        // Personal fact statements stated in chat (hobby, plants, city, food, books, etc.)
        CuriosityEngine.extractPersonalFact(text)?.let { extracted ->
            return ChatRouteDecision(
                type = ChatRouteType.MEMORY,
                language = lang,
                reason = "save_personal_fact:${extracted.key}",
                memorySaveKey = extracted.key,
                memorySaveValue = extracted.value,
                memorySaveCategory = extracted.category.name,
            )
        }

        // Personal fact recall questions ("what is my fev hobbies", "amar shokh ki", "what do you know about me")
        CuriosityEngine.detectRecallTopicKey(text)?.let { topicKey ->
            return ChatRouteDecision(
                type = ChatRouteType.MEMORY,
                language = lang,
                reason = "recall_topic:$topicKey",
                deterministicRoute = DeterministicRoute("recall_memory", topicKey, matchedLanguage = lang),
            )
        }

        // Explicit remember/recall rules from DeterministicRouter
        val detRoute = DeterministicRouter.route(text)
        if (detRoute != null && (detRoute.tool == "create_note" || detRoute.tool == "recall_memory")) {
            return ChatRouteDecision(
                type = ChatRouteType.MEMORY,
                language = detRoute.matchedLanguage,
                reason = "explicit_memory:${detRoute.tool}",
                deterministicRoute = detRoute,
            )
        }

        // 7. Explicit high-confidence planner file workflow commands
        val isExplicitFilePlan =
            (containsWordVerb(lower, "organize", "sort", "clean") && containsAny(lower, "download", "downloads", "folder", "files", "file", "workspace")) ||
                (containsWordVerb(lower, "summarize", "summary") && containsAny(lower, "pdf", "pdfs", "document", "documents")) ||
                (containsAny(lower, "largest files", "biggest files", "report of largest", "report of my largest", "size report")) ||
                containsAny(lower, "folder structure", "new project", "scaffold") ||
                (containsAny(lower, "documents containing", "files containing", "related to"))

        if (isExplicitFilePlan) {
            return ChatRouteDecision(
                type = ChatRouteType.DETERMINISTIC,
                language = lang,
                reason = "explicit_file_planner",
                plannerCommand = text,
            )
        }

        // High-confidence deterministic device / facts / skills / terminal / file tools
        if (detRoute != null) {
            return ChatRouteDecision(
                type = ChatRouteType.DETERMINISTIC,
                language = detRoute.matchedLanguage,
                reason = "deterministic:${detRoute.tool}",
                deterministicRoute = detRoute,
            )
        }

        // 8. Explicit greeting & smalltalk -> always CHAT
        val words = normalized.split(Regex("\\s+")).filter { it.isNotBlank() }
        if ((words.isNotEmpty() && words.size <= 4 && words.any { it in greetingTokens }) ||
            smalltalkPhrases.any { normalized.contains(it) || lower.contains(it) }
        ) {
            return ChatRouteDecision(
                type = ChatRouteType.CHAT,
                language = lang,
                reason = "greeting_or_smalltalk",
            )
        }

        // 9. Ambiguous bare file/folder noun alone -> CLARIFY
        val bareTarget = if (words.size == 1) bareAmbiguousNouns[words[0]] else null
        if (bareTarget != null) {
            val clarify = when (lang) {
                "bn" -> "$bareTarget নিয়ে কী করতে চান — খুঁজব, তালিকা দেখাব, নাকি গুছিয়ে দেব?"
                "banglish" -> "$bareTarget niye ki korbo — khujbo, list dekhabo, naki organize korbo?"
                else -> "What would you like me to do with your $bareTarget — search, list, or organize them?"
            }
            return ChatRouteDecision(
                type = ChatRouteType.CLARIFY,
                language = lang,
                reason = "ambiguous_bare_noun:${words[0]}",
                clarifyPrompt = clarify,
            )
        }

        // 9b. Phase 2 — Factual biography/entity queries ("who is Tarek zia") -> grounded ONLINE_SEARCH (or honest offline refusal in repo)
        val whoIsMatch = Regex("^(?:who\\s+is|who\\s+was|tell\\s+me\\s+about)\\s+([A-Z\\p{L}][\\p{L} .'-]{2,48})[?.!]*$", RegexOption.IGNORE_CASE).find(text)
        if (whoIsMatch != null) {
            val subject = whoIsMatch.groupValues[1].trim()
            val subjLower = subject.lowercase(Locale.US)
            if (subjLower !in setOf("jarvis", "you", "me", "i", "my creator", "your creator", "your owner")) {
                return ChatRouteDecision(
                    type = ChatRouteType.ONLINE_SEARCH,
                    language = lang,
                    reason = "factual_who_is",
                    onlineSearchQuery = subject,
                )
            }
        }

        // 10. Default: conversational CHAT
        return ChatRouteDecision(
            type = ChatRouteType.CHAT,
            language = lang,
            reason = "default_chat",
        )
    }

    private fun isCapabilityQuestionAboutWeb(lower: String): Boolean =
        lower.startsWith("can you") || lower.startsWith("do you") || lower.contains("korte paro")

    private fun containsWordVerb(lower: String, vararg verbs: String): Boolean {
        return verbs.any { Regex("\\b${Regex.escape(it)}\\b").containsMatchIn(lower) }
    }

    private fun containsAny(lower: String, vararg needles: String): Boolean =
        needles.any { lower.contains(it) }
}
