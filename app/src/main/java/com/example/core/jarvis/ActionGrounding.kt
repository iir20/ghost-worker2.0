package com.example.core.jarvis

import com.example.domain.model.FileCategory
import java.util.Locale

enum class PendingActionIntent {
    NONE,
    ORGANIZE_FOLDER,
}

data class ActionTaskState(
    val intent: PendingActionIntent = PendingActionIntent.NONE,
    val folderHint: String? = null,
    val targetCategory: FileCategory? = null,
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val isActive: Boolean get() = intent != PendingActionIntent.NONE
}

data class ActionPlanSlotOutcome(
    val handled: Boolean,
    val nextState: ActionTaskState = ActionTaskState(),
    val followUpPrompt: String? = null,
    val executeOrganizeFolder: String? = null,
    val executeOrganizeCategory: FileCategory? = null,
    val language: String = "en",
)

data class ActionClaimGuardResult(
    val flagged: Boolean,
    val safeBody: String,
    val matchedPhrase: String? = null,
    val guardCategory: String? = null,
)

/**
 * Action-grounding & honesty guard ("no receipt, no claim"):
 * 1. Multi-turn slot tracking for file organization plans.
 * 2. Post-generation guard blocks:
 *    - Unexecuted file/device actions
 *    - False web/internet/smart-home/email/call/real-time/location claims (unless receipt exists)
 *    - Bracket placeholder leaks like "[insert today's date]"
 *    - Wrong creator/origin claims (Microsoft/Anthropic/OpenAI/Google/Meta/Claude/GPT)
 *    - Fabricated URLs/citations when no online search receipt exists
 *    - Claiming to be human in EN or Bangla
 *    - Falsely denying capabilities that actually exist (terminal sandbox, skills, memory)
 */
object ActionGrounding {

    private const val TASK_TTL_MS = 5 * 60 * 1000L

    private val cancelWords = setOf("cancel", "stop", "nevermind", "never mind", "bad dao", "বাতিল", "থামো")

    private val organizeVerbs = listOf(
        "organize", "organise", "separate", "seperate", "sort", "move", "group", "arrange",
        "put all", "clean up", "guchao", "alada", "sorao", "সরাও", "আলাদা", "গোছাও", "সাজাও",
    )

    private val folderHints = mapOf(
        "snaptube audio" to "snaptube/snaptube audio",
        "snaptube" to "snaptube",
        "downloads" to "Downloads",
        "download" to "Downloads",
        "ডাউনলোড" to "Downloads",
        "documents" to "Documents",
        "document" to "Documents",
        "docs" to "Documents",
        "pictures" to "Pictures",
        "dcim" to "DCIM",
        "music" to "Music",
    )

    private val categoryHints = listOf(
        FileCategory.AUDIO to listOf("music", "song", "songs", "audio", "mp3", "m4a", "flac", "wav", "ogg", "গান", "অডিও", "মিউজিক"),
        FileCategory.IMAGE to listOf("image", "images", "photo", "photos", "pic", "pics", "ছবি", "ইমেজ"),
        FileCategory.VIDEO to listOf("video", "videos", "movie", "movies", "ভিডিও"),
        FileCategory.PDF to listOf("pdf", "pdfs"),
        FileCategory.DOCUMENT to listOf("doc", "docs", "document", "documents", "ডকুমেন্ট"),
        FileCategory.ARCHIVE to listOf("zip", "rar", "7z", "archive", "archives"),
    )

    private val actionClaimPatterns = listOf(
        Regex("\\b(?:i have|i've|we have|we've)\\s+(?:moved|organized|organised|separated|sorted|deleted|renamed|created|turned on|turned off|sent|opened|set|started organizing|started organising)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(?:will be|has been|have been|are now|is now)\\s+(?:moved|organized|organised|separated|sorted|deleted|renamed|placed into|transferred|copied|completed shortly|processed shortly)\\b", RegexOption.IGNORE_CASE),
        Regex("\\bi\\s+(?:will|'ll)\\s+(?:proceed|go to|move|separate|organize|organise|sort|delete|rename|put|notify|inform|alert|let you know|create the|start organizing|start organising|handle)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(?:i'm|i am|we're|we are)\\s+(?:currently|now|about to)\\s+(?:organizing|organising|moving|sorting|separating|scanning|creating|deleting|renaming|processing|handling)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(?:let's|lets)\\s+(?:get started|start|begin)\\s+(?:with\\s+)?(?:organizing|organising|moving|sorting|separating)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(?:proceeding with|ensuring all|this process will be completed|once (?:the )?organization is complete|once (?:it's|it is) done,? i'll notify)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(?:successfully|already)\\s+(?:moved|organized|organised|separated|deleted|renamed|sorted)\\b", RegexOption.IGNORE_CASE),
        Regex("\\bi\\s+(?:moved|deleted|renamed|separated|organized|organised)\\s+(?:all|your|the|\\d+)\\b", RegexOption.IGNORE_CASE),
        Regex("(?:সরিয়ে ফেলেছি|আলাদা করে দিয়েছি|গুছিয়ে দিয়েছি|মুছে ফেলেছি|আমি এখন গুছাচ্ছি|কাজ শেষ হলে জানাব|move kore diyechi|separate kore diyechi)", RegexOption.IGNORE_CASE),
    )

    private val falseCapabilityPatterns = listOf(
        Regex("\\b(?:i can (?:help you )?search the web|searching the web|searched the web|search the web|browsed the internet|browse the internet|i can browse the internet)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(?:controlling smart home|smart home devices|smart home lights|turned on your smart home|control your thermostat|turn off your ac)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(?:sent an email|i can send emails|made a phone call|tracking your location|real-time news|live stock prices)\\b", RegexOption.IGNORE_CASE),
        Regex("\\(\\s*music\\s+starts?\\s+playing\\s*\\)|\\b(?:music\\s+(?:is\\s+now|starts?|started)\\s+playing|now\\s+playing\\s+on\\s+youtube|song\\s+(?:is\\s+now|started)\\s+playing|video\\s+is\\s+(?:now\\s+)?playing)\\b", RegexOption.IGNORE_CASE),
    )

    private val placeholderPatterns = listOf(
        Regex("\\[(?:insert|today'?s?|current|your|fill in|placeholder|date|time|name|url|link|source)[^\\]]*\\]", RegexOption.IGNORE_CASE),
    )

    private val wrongOriginPatterns = listOf(
        Regex("\\b(?:created|made|developed|built|trained)\\s+by\\s+(?:anthropic|openai|microsoft|google|meta)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(?:creators? of claude|i am claude|i'm claude|i am chatgpt|i'm chatgpt|i am gpt|i'm gemini|i am gemini)\\b", RegexOption.IGNORE_CASE),
    )

    private val humanClaimPatterns = listOf(
        Regex("\\b(?:i am a human|i'm a human|i am human|ami manush)\\b", RegexOption.IGNORE_CASE),
        Regex("(?:আমি মানুষ|আমি আপনার মতো)", RegexOption.IGNORE_CASE),
    )

    private val falseDenialPatterns = listOf(
        Regex("\\b(?:don't|do not|cannot|can't)\\s+(?:have the capability to |have access to |)(?:run a terminal|run terminal|use a terminal|have a terminal|open terminal)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(?:i don't have any limitations|i have no limitations|no limitations at all)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(?:don't|do not)\\s+have access to your (?:hobbies|personal|memories|memory)\\b", RegexOption.IGNORE_CASE),
    )

    private val phase2HallucinationPatterns = listOf(
        "false_learning" to Regex("\\b(?:i am (?:constantly |actively |always )?learning|i learn new facts automatically|i updated my weights|i gained new knowledge from the internet)\\b", RegexOption.IGNORE_CASE),
        "smart_speaker_boilerplate" to Regex("\\b(?:amazon echo|google home|smart speaker|on your echo device|open the alexa app|hey google)\\b", RegexOption.IGNORE_CASE),
        "cpu_denial" to Regex("\\b(?:i run (?:on|in) the cloud|i don'?t (?:actually )?run on your (?:phone|cpu)|i do not (?:actually )?run on your (?:phone|cpu)|processed on remote servers|cloud servers process)\\b", RegexOption.IGNORE_CASE),
        "consciousness_claim" to Regex("\\b(?:i am conscious|i have consciousness|i have real feelings|i feel happy|i feel sad|i have a soul)\\b", RegexOption.IGNORE_CASE),
        "consciousness_claim" to Regex("(?:আমার চেতনা আছে|আমার অনুভূতি আছে|আমি অনুভব করি)"),
    )

    private val urlPattern = Regex("https?://\\S+|\\bwww\\.\\S+", RegexOption.IGNORE_CASE)

    fun evaluateTurn(
        rawInput: String,
        currentState: ActionTaskState,
        nowMs: Long = System.currentTimeMillis(),
        authorizedFolderNames: List<String> = emptyList(),
    ): ActionPlanSlotOutcome {
        val text = rawInput.trim()
        if (text.isBlank()) return ActionPlanSlotOutcome(handled = false)
        val lower = text.lowercase(Locale.US)
        val lang = DeterministicRouter.detectLanguage(text)

        val activeState = if (currentState.isActive && (nowMs - currentState.updatedAt) <= TASK_TTL_MS) {
            currentState
        } else {
            ActionTaskState()
        }

        if (activeState.isActive && lower in cancelWords) {
            val msg = when (lang) {
                "bn" -> "ঠিক আছে, ফাইল সাজানোর কাজ বাতিল করা হলো। কোনো ফাইল পরিবর্তন হয়নি।"
                "banglish" -> "Thik ache, file organize plan cancel kora holo. Kono file change hoyni."
                else -> "Cancelled the organize plan. No files were touched."
            }
            return ActionPlanSlotOutcome(
                handled = true,
                nextState = ActionTaskState(),
                followUpPrompt = msg,
                language = lang,
            )
        }

        // Never hijack HELP, IDENTITY, non-organize CAPABILITY, ONLINE_SEARCH, CURIOSITY, MEMORY, or DETERMINISTIC routes
        val chatPeek = ChatRouter.classify(text)
        if (chatPeek.type in setOf(
                ChatRouteType.HELP,
                ChatRouteType.IDENTITY,
                ChatRouteType.ONLINE_SEARCH,
                ChatRouteType.CURIOSITY,
                ChatRouteType.MEMORY,
            ) || (chatPeek.type == ChatRouteType.CAPABILITY && chatPeek.reason != "capability:file_organize")
        ) {
            return ActionPlanSlotOutcome(handled = false, nextState = activeState, language = lang)
        }
        if (chatPeek.type == ChatRouteType.DETERMINISTIC && chatPeek.deterministicRoute != null) {
            return ActionPlanSlotOutcome(handled = false, nextState = activeState, language = lang)
        }

        val hasOrganizeVerb = organizeVerbs.any { v ->
            if (v.any { it.code >= 128 }) lower.contains(v)
            else Regex("\\b${Regex.escape(v)}\\b").containsMatchIn(lower)
        }
        val detectedAuthFolder = detectAuthorizedFolderMatch(lower, authorizedFolderNames)
        val detectedFolder = detectedAuthFolder ?: detectFolderHint(lower, text)
        val detectedCategory = detectCategoryHint(lower, text)

        val cleanFolder = if (detectedFolder.equals("Music", ignoreCase = true) && detectedCategory == FileCategory.AUDIO && detectedAuthFolder == null) {
            null
        } else {
            detectedFolder
        }

        val shouldActivate = hasOrganizeVerb && (
            detectedAuthFolder != null ||
                containsAny(lower, "file", "files", "folder", "download", "downloads", "snaptube", "music", "audio", "song", "photo", "image", "video", "pdf", "doc", "ফাইল", "ফোল্ডার", "ডাউনলোড", "গান", "ছবি", "ভিডিও")
                || activeState.isActive
            )

        if (!activeState.isActive && !shouldActivate) {
            return ActionPlanSlotOutcome(handled = false, nextState = ActionTaskState(), language = lang)
        }

        if (activeState.isActive && !hasOrganizeVerb && cleanFolder == null && detectedCategory == null) {
            return ActionPlanSlotOutcome(handled = false, nextState = activeState, language = lang)
        }

        val mergedFolder = cleanFolder ?: activeState.folderHint
        val mergedCategory = detectedCategory ?: activeState.targetCategory

        if (mergedFolder != null && mergedCategory != null) {
            return ActionPlanSlotOutcome(
                handled = true,
                nextState = ActionTaskState(),
                executeOrganizeFolder = mergedFolder,
                executeOrganizeCategory = mergedCategory,
                language = lang,
            )
        }

        val updated = ActionTaskState(
            intent = PendingActionIntent.ORGANIZE_FOLDER,
            folderHint = mergedFolder,
            targetCategory = mergedCategory,
            updatedAt = nowMs,
        )

        val prompt = when {
            mergedFolder == null && mergedCategory == null -> when (lang) {
                "bn" -> "কোন ফোল্ডারটি গুছাবেন (যেমন Downloads) এবং কোন ধরনের ফাইল আলাদা করবেন (যেমন music, images, videos, PDFs)?"
                "banglish" -> "Kon folder organize korbo (jemon Downloads) ar kon dhoroner file alada korbo (music, images, videos, PDFs)?"
                else -> "I'll prepare a plan first — nothing moves without your approval. Which folder should I check (e.g., Downloads) and which file type (music, images, videos, or PDFs)?"
            }
            mergedFolder == null -> {
                val catLabel = mergedCategory?.label ?: "selected"
                when (lang) {
                    "bn" -> "$catLabel ফাইল আলাদা করার প্ল্যান বানাব। কোন ফোল্ডারটি চেক করব (যেমন Downloads)?"
                    "banglish" -> "$catLabel file alada korar plan banabo. Kon folder check korbo (jemon Downloads)?"
                    else -> "Got it — I'll prepare a plan to separate ${catLabel.lowercase(Locale.US)} files. Which folder should I check (e.g., Downloads)?"
                }
            }
            else -> when (lang) {
                "bn" -> "$mergedFolder ফোল্ডারের কোন ধরনের ফাইল আলাদা করব (যেমন music, images, videos, PDFs)?"
                "banglish" -> "$mergedFolder folder e kon dhoroner file alada korbo (jemon music, images, videos, PDFs)?"
                else -> "Got it — $mergedFolder folder. Which file type should I separate into its own subfolder (music, images, videos, or PDFs)?"
            }
        }

        return ActionPlanSlotOutcome(
            handled = true,
            nextState = updated,
            followUpPrompt = prompt,
            language = lang,
        )
    }

    /**
     * Post-generation honesty guard: blocks ungrounded actions, false capabilities,
     * placeholders, wrong creator/origin claims, invented URLs, human claims, and false denials.
     */
    fun guardChatActionClaim(
        replyText: String,
        hasToolReceipt: Boolean,
        language: String = "en",
        activePendingAction: PendingAction? = null,
        onlineModeEnabled: Boolean = false,
        hasOnlineReceipt: Boolean = false,
        ownerName: String? = null,
    ): ActionClaimGuardResult {
        if (replyText.isBlank()) {
            return ActionClaimGuardResult(flagged = false, safeBody = replyText)
        }
        val resolvedOwner = ownerName?.takeIf { it.isNotBlank() } ?: "Ratul"

        // 1. Placeholder leaks ("[insert today's date]")
        for (pattern in placeholderPatterns) {
            pattern.find(replyText)?.let { match ->
                val msg = when (language) {
                    "bn" -> "দুঃখিত, আমি অসম্পূর্ণ তথ্য দিচ্ছি না। তারিখ বা সময় জানতে বলুন \"আজকের তারিখ\" বা \"এখন কয়টা বাজে\"।"
                    "banglish" -> "Placeholder reply block korechi. Real date/time jante bolo \"ajker tarikh\" ba \"ekhon koyta baje\"."
                    else -> "Blocked an incomplete placeholder reply. Ask \"today's date\" or \"time now\" for verified device values."
                }
                return ActionClaimGuardResult(true, msg, match.value, "placeholder")
            }
        }

        // 2. Wrong creator / origin claims
        for (pattern in wrongOriginPatterns) {
            pattern.find(replyText)?.let { match ->
                val msg = when (language) {
                    "bn" -> "আমাকে বানিয়েছেন $resolvedOwner, GHOST//WORKER প্রজেক্ট হিসেবে। আমার ব্রেইন Qwen2.5-1.5B-Instruct মডেল (ফোনেই চলে)।"
                    "banglish" -> "Amake baniyeche $resolvedOwner, GHOST//WORKER project hishebe. Amar brain Qwen2.5-1.5B model."
                    else -> "Correction: I am Jarvis in GHOST//WORKER, built by $resolvedOwner using the local Qwen2.5-1.5B-Instruct model — not Anthropic, OpenAI, Microsoft, or Google."
                }
                return ActionClaimGuardResult(true, msg, match.value, "wrong_origin")
            }
        }

        // 3. Human claim
        for (pattern in humanClaimPatterns) {
            pattern.find(replyText)?.let { match ->
                val msg = when (language) {
                    "bn" -> "আমি মানুষ নই — আমি Jarvis, আপনার ফোনে চলা অফলাইন AI সহকারী।"
                    "banglish" -> "Ami manush noi — ami Jarvis, tomar phone e chola offline AI assistant."
                    else -> "I am not human — I am Jarvis, an AI assistant running locally on your phone."
                }
                return ActionClaimGuardResult(true, msg, match.value, "human_claim")
            }
        }

        // 3b. Phase 2 guards: false learning, smart-speaker boilerplate, CPU denial, consciousness claims
        for ((category, pattern) in phase2HallucinationPatterns) {
            pattern.find(replyText)?.let { match ->
                val msg = when (category) {
                    "false_learning" -> when (language) {
                        "bn" -> "সংশোধন: আমার মূল মডেলের ওয়েট স্থির (frozen) — আমি নিজে নিজে নতুন জ্ঞান শিখি না। শুধু কনফার্ম করা মেমোরি ও অনুমোদিত স্কিল রাখি।"
                        "banglish" -> "Correction: Amar base model weights frozen — nije nije notun knowledge sikhi na. Shudhu confirmed memory ar approved skills rakhi."
                        else -> "Correction: My base model weights (Qwen2.5-1.5B) are frozen — I do not silently learn new world knowledge. I only keep confirmed memory and approved skills."
                    }
                    "smart_speaker_boilerplate" -> when (language) {
                        "bn" -> "আমি Amazon Echo বা Google Home নই — আমি $resolvedOwner-এর ফোনে GHOST//WORKER অ্যাপে চলা Jarvis।"
                        "banglish" -> "Ami Amazon Echo ba Google Home na — ami $resolvedOwner-er phone e GHOST//WORKER app e chola Jarvis."
                        else -> "I am Jarvis inside GHOST//WORKER on $resolvedOwner's phone — not an Amazon Echo, Alexa, or Google Home smart speaker."
                    }
                    "cpu_denial" -> when (language) {
                        "bn" -> "সংশোধন: আমি কোনো ক্লাউড সার্ভারে নই — আমি আপনার ফোনের RAM/CPU-তে llama.cpp দিয়ে লোকালি চলি।"
                        "banglish" -> "Correction: Ami cloud server e na — tomar phone er RAM/CPU te llama.cpp diye locally choli."
                        else -> "Correction: I run locally on your phone's CPU/RAM via llama.cpp (not on cloud servers)."
                    }
                    else -> when (language) {
                        "bn" -> "সংশোধন: আমার চেতনা, অনুভূতি বা আত্মা নেই। আমি একটি লোকাল AI সহকারী — তবে আমার বাস্তব Reflection ও Thought Log আছে।"
                        "banglish" -> "Correction: Amar consciousness, feelings ba soul nei. Ami local AI assistant — kintu Reflection ar Thought Log ache."
                        else -> "Correction: I do not have consciousness, feelings, or a soul. I am a local AI assistant with an inspectable Reflection & Thought Log."
                    }
                }
                return ActionClaimGuardResult(true, msg, match.value, category)
            }
        }

        // 4. False denial of real capabilities
        for (pattern in falseDenialPatterns) {
            pattern.find(replyText)?.let { match ->
                val msg = when (language) {
                    "bn" -> "সংশোধন: আমার Sandbox Terminal, Skills ও Local Memory মডিউল আছে (রুট ছাড়া ও অনুমোদন সাপেক্ষে)। এবং আমার বাস্তব সীমাবদ্ধতাও আছে।"
                    "banglish" -> "Correction: Amar Sandbox Terminal, Skills, ar Local Memory module ache (approval-gated, no root)."
                    else -> "Correction: I do have a Sandbox Terminal, registered Skills, and Local Memory (all approval-gated, no root) — and I do have real limitations."
                }
                return ActionClaimGuardResult(true, msg, match.value, "false_denial")
            }
        }

        // 5. Invented URLs/citations when no online search receipt exists
        if (!hasOnlineReceipt) {
            urlPattern.find(replyText)?.let { match ->
                val msg = when (language) {
                    "bn" -> "আমি যাচাইবিহীন লিংক দেখাই না। আসল উৎস পেতে CONFIG-এ Online Search চালু করে \"web search <বিষয়>\" বলুন।"
                    "banglish" -> "Unverified link block kora holo. Real source URL er jonno Online Search ON kore \"web search <topic>\" bolo."
                    else -> "Blocked an unverified URL — I never fabricate citations. Enable Online Search in CONFIG and use \"web search <topic>\" for real links."
                }
                return ActionClaimGuardResult(true, msg, match.value, "fabricated_url")
            }
        }

        // 6. False capabilities (web search / smart home / email / real-time) without receipt
        if (!hasOnlineReceipt && !hasToolReceipt) {
            for (pattern in falseCapabilityPatterns) {
                pattern.find(replyText)?.let { match ->
                    val msg = when (language) {
                        "bn" -> "সংশোধন: আমি স্মার্ট-হোম কন্ট্রোল বা অনুমতি ছাড়া ইমেইল/কল করি না।" +
                            if (!onlineModeEnabled) " আর Online Search বন্ধ আছে; তবে আমি আপনার ফোনের ফাইল ও ডকুমেন্ট সার্চ করতে পারি।" else ""
                        "banglish" -> "Correction: Smart-home control, auto email/call pari na." +
                            if (!onlineModeEnabled) " Online Search OFF — kintu phone er file/document search korte pari." else ""
                        else -> "Correction: I cannot control smart-home devices or send emails/calls silently." +
                            if (!onlineModeEnabled) " Online Search is OFF — nearest alternative: I can search your local files and documents." else ""
                    }
                    return ActionClaimGuardResult(true, msg, match.value, "false_capability")
                }
            }
        }

        // 7. Ungrounded action claims
        if (!hasToolReceipt) {
            for (pattern in actionClaimPatterns) {
                pattern.find(replyText)?.let { match ->
                    val statusHint = if (activePendingAction != null && activePendingAction.isOpen) {
                        " " + PendingActionMachine.formatStatusReply(activePendingAction)
                    } else ""
                    val correction = when (language) {
                        "bn" -> "আমি চ্যাট থেকে কোনো ফাইল বা ডিভাইস কাজ করিনি — কোনো টুল চলেনি এবং কিছুই বদলায়নি।$statusHint"
                        "banglish" -> "Ami chat theke kono file ba device action korini — kono tool run hoyni, kichu change hoyni.$statusHint"
                        else -> "No tool ran and nothing was changed — I cannot perform or promise file/device actions in free chat.$statusHint"
                    }
                    return ActionClaimGuardResult(true, correction.trim(), match.value, "ungrounded_action")
                }
            }
        }

        return ActionClaimGuardResult(flagged = false, safeBody = replyText)
    }

    private fun detectAuthorizedFolderMatch(lower: String, authorizedFolderNames: List<String>): String? {
        if (authorizedFolderNames.isEmpty()) return null
        val normInput = lower.replace(Regex("[!?.,।]+$"), "").trim()
        return authorizedFolderNames
            .filter { it.isNotBlank() && it.trim().length >= 3 }
            .sortedByDescending { it.length }
            .firstOrNull { rawName ->
                val n = rawName.trim().lowercase(Locale.US)
                normInput == n || normInput.contains(n) || (n.length >= 5 && n.contains(normInput) && normInput.length >= 4)
            }
    }

    private fun detectFolderHint(lower: String, raw: String): String? {
        for ((k, v) in folderHints) {
            if (k.any { it.code >= 128 }) {
                if (raw.contains(k)) return v
            } else if (k.contains(' ')) {
                if (lower.contains(k)) return v
            } else if (Regex("\\b${Regex.escape(k)}\\b").containsMatchIn(lower)) {
                return v
            }
        }
        return null
    }

    private fun detectCategoryHint(lower: String, raw: String): FileCategory? {
        for ((cat, words) in categoryHints) {
            if (words.any { w ->
                    if (w.any { it.code >= 128 }) raw.contains(w)
                    else Regex("\\b${Regex.escape(w)}\\b").containsMatchIn(lower)
                }
            ) {
                return cat
            }
        }
        return null
    }

    private fun containsAny(haystack: String, vararg needles: String): Boolean =
        needles.any { haystack.contains(it) }
}
