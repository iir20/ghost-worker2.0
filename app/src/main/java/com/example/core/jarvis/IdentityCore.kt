package com.example.core.jarvis

import java.util.Locale

data class GapAnalysisResult(
    val requestedFeature: String,
    val status: String,
    val missingItems: List<String>,
    val lane: String, // "LANE_A" or "LANE_B"
    val risk: String,
    val testPhrases: List<String>,
    val summary: String,
)

/**
 * PHASE 0 — Single source of truth for Jarvis's identity, body, brain, purpose,
 * limitations, and "what thing add to do that" gap analysis.
 * Used by ChatPromptBuilder, CapabilityRegistry, ActionGrounding, ChatRouter, and README.
 */
object IdentityCore {

    const val ASSISTANT_NAME = "Jarvis"
    const val APP_NAME = "GHOST//WORKER"
    const val DEFAULT_OWNER = "Ratul"
    const val MODEL_NAME = "Qwen2.5-1.5B-Instruct"
    const val MODEL_QUANT = "Q4_K_M GGUF"
    const val ENGINE_NAME = "llama.cpp"
    const val DEFAULT_DEVICE = "Nothing Phone 3a"
    const val NOT_CREATED_BY = "Anthropic, OpenAI, Microsoft, or Google"

    const val PURPOSE_SUMMARY =
        "Help Ratul locally on-device, learn his preferences with permission, organize and protect his files, execute honest verified actions, stay curious, and self-improve only with owner approval."

    /**
     * Compact, grounded persona anchor injected into every chat system prompt.
     * Kept intentionally short (~55 tokens) so prompt prefill stays fast on mobile CPU.
     */
    fun buildCompactSystemPrompt(
        ownerName: String? = null,
        deviceLabel: String = DEFAULT_DEVICE,
        onlineModeEnabled: Boolean = false,
    ): String {
        val owner = ownerName?.takeIf { it.isNotBlank() } ?: DEFAULT_OWNER
        val netClause = if (onlineModeEnabled) "search via tool only" else "offline by default"
        return "You are $ASSISTANT_NAME in $APP_NAME on $owner's $deviceLabel. Local Qwen2.5-1.5B, $netClause. Built by $owner, not human/Claude/GPT. No smart-home, web, Echo boilerplate, or fake feelings. Short EN/BN/Banglish."
    }

    /** Backwards-compatible canonical baseline prompt constant (<60 tokens). */
    const val CANONICAL_BASE_SYSTEM_PROMPT =
        "You are Jarvis in GHOST//WORKER on Ratul's Nothing Phone 3a. Local Qwen2.5-1.5B, offline by default. Built by Ratul, not human/Claude/GPT. No smart-home, web, Echo boilerplate, or fake feelings. Short EN/BN/Banglish."

    /**
     * Deterministic EN/Bangla/Banglish self-knowledge & identity router.
     * Covers: who, creator, model/brain, body/device/where-are-you, how-you-run/CPU,
     * which APK, purpose, learning claims, knowledge limits, and previous-messages review trigger.
     */
    fun matchIdentityOrSelfQuery(
        rawInput: String,
        ownerName: String? = null,
        deviceLabel: String = DEFAULT_DEVICE,
        appVersion: String = "1.1.0",
        onlineModeEnabled: Boolean = false,
        skillCount: Int = 2,
    ): CapabilityAnswer? {
        val text = rawInput.trim()
        if (text.isBlank()) return null
        val lower = normalize(text.lowercase(Locale.US))
        val lang = DeterministicRouter.detectLanguage(text)
        val owner = ownerName?.takeIf { it.isNotBlank() } ?: DEFAULT_OWNER

        // 1. Creator / maker
        if (containsAny(
                lower,
                "who created you", "who made you", "who developed you", "who built you",
                "who is your creator", "who is your maker", "who is your developer", "who is your owner",
                "your creator", "tomar creator ke", "ke baniyeche", "ke toiri koreche",
                "tomake ke baniyeche", "tomake ke toiri", "তোমাকে কে বানিয়েছে", "তোমাকে কে বানিয়েছে",
                "তোমাকে কে তৈরি করেছে", "তোমার ক্রিয়েটর কে", "কে বানিয়েছে", "কে বানিয়েছে",
                "created by me", "i am your creator", "i'm your creator", "i created you", "i made you",
                "ami tomake baniyechi",
            )
        ) {
            val body = when (lang) {
                "bn" -> "আমাকে বানিয়েছেন $owner, $APP_NAME প্রজেক্ট হিসেবে। আমার ব্রেইন $MODEL_NAME ($MODEL_QUANT), যেটি আপনার $deviceLabel ফোনে $ENGINE_NAME দিয়ে চলে — $NOT_CREATED_BY আমাকে বানায়নি।"
                "banglish" -> "Amake baniyeche $owner, $APP_NAME project hishebe. Amar brain $MODEL_NAME model, tomar $deviceLabel phone ei chole — $NOT_CREATED_BY na."
                else -> "I was built by $owner as the $APP_NAME project. My brain is the local $MODEL_NAME ($MODEL_QUANT) model running via $ENGINE_NAME on your $deviceLabel — not created by $NOT_CREATED_BY."
            }
            return CapabilityAnswer("identity_creator", "IDENTITY // CREATOR", body, "IdentityCore (Verified)", isIdentity = true)
        }

        // 1b. Update brain / how to update brain (deterministic SELF-EXPLAIN)
        if (containsAny(
                lower,
                "update your brain", "update brain", "upgrade your brain", "upgrade brain",
                "how to update brain", "how to update your brain", "how do i update your brain",
                "how can i update your brain", "change your brain", "replace your brain",
                "new brain", "bigger brain", "brain update", "update model", "upgrade model",
                "ব্রেইন আপডেট", "মডেল আপডেট",
            )
        ) {
            val body = when (lang) {
                "bn" -> "আমার ব্রেইন হলো লোকাল $MODEL_NAME ($MODEL_QUANT), যা $ENGINE_NAME দিয়ে চলে। এটি আপডেট করার ৩টি বাস্তব উপায় আছে:\n" +
                    "১. নতুন/বড় GGUF মডেল: Model Setup থেকে নতুন বা বড় কোয়ান্টাইজড GGUF ফাইল ইমপোর্ট করুন (ফোনের RAM/তাপমাত্রা সাপেক্ষে)।\n" +
                    "২. Lane A (APK ছাড়াই): Skills, প্রম্পট ও রুট আপডেট — ডিফ + স্যান্ডবক্স টেস্ট + আপনার Approve + Rollback সহ।\n" +
                    "৩. Lane B (কোর কোড): কোড প্যাচ → GitHub Actions CI বিল্ড → আপনার ম্যানুয়াল APK ইনস্টল (কখনো চুপিসারে হয় না)।"
                "banglish" -> "Amar brain holo local $MODEL_NAME ($MODEL_QUANT), $ENGINE_NAME diye chole. Update korar 3ta real path:\n" +
                    "1. Bigger/new GGUF model: Model Setup theke notun GGUF import koro (RAM/thermal bujhe).\n" +
                    "2. Lane A (no APK rebuild): skills, prompts, routes — diff + test + tomar Approve + rollback.\n" +
                    "3. Lane B (core code): patch → CI build → tomar install (silent rewrite kokhono na)."
                else -> "My brain is the local $MODEL_NAME ($MODEL_QUANT) model running via $ENGINE_NAME. There are 3 real ways to update it:\n" +
                    "1. Bigger / new GGUF model: import a newer or larger GGUF file in Model Setup (stays local; bounded by RAM & thermals).\n" +
                    "2. Lane A (no APK rebuild): approve new skills, prompts, and routes with unified diffs, sandbox tests, and rollback.\n" +
                    "3. Lane B (core code): code patch → GitHub Actions CI build → owner APK install (never silent self-rewrite)."
            }
            return CapabilityAnswer(
                capabilityId = "identity_brain_update",
                title = "SELF-EXPLAIN // BRAIN UPDATE PATHS",
                body = body,
                citation = "IdentityCore (Local GGUF + Lane A/B)",
                actions = listOf(
                    CapabilityActionButton("Open Model Setup", "open_model_setup"),
                    CapabilityActionButton("Open Skills", "open_skills"),
                ),
                isIdentity = true,
            )
        }

        // 1c. Programming / code stack / architecture (deterministic SELF-EXPLAIN)
        if (containsAny(
                lower,
                "what is your programming", "whats your programming", "what's your programming",
                "your programming", "how are you programmed", "what language are you written",
                "what programming language", "which programming language", "your architecture",
                "what is your architecture", "your code stack", "tech stack", "how are you coded",
                "built with what", "tomar programming", "তোমার প্রোগ্রামিং", "কোন ভাষায় তৈরি",
                "কোন ভাষায় তৈরি",
            )
        ) {
            val body = when (lang) {
                "bn" -> "$APP_NAME v$appVersion-এর প্রোগ্রামিং ও আর্কিটেকচার:\n" +
                    "• অ্যাপ ও UI: Kotlin + Jetpack Compose (Material 3), MVVM/StateFlow, Room SQLite ও DataStore।\n" +
                    "• লোকাল AI ইঞ্জিন: C++ $ENGINE_NAME (ARM64 JNI ব্রিজ ghost_llama_jni.cpp) দিয়ে $MODEL_NAME ($MODEL_QUANT) চলে।\n" +
                    "• কোর মডিউল: IdentityCore, CapabilityRegistry v${CapabilityUpdatesEngine.CURRENT_REGISTRY_VERSION}, ThinkingSystem (FAST/THINK/DEEP_THINK + Critic), ActionGrounding, AppAutomationEngine ও GuardianSecurity (L0–L4)।"
                "banglish" -> "$APP_NAME v$appVersion er programming o architecture:\n" +
                    "• App & UI: Kotlin + Jetpack Compose (M3), MVVM/StateFlow, Room SQLite, DataStore.\n" +
                    "• Native AI engine: C++ $ENGINE_NAME (ARM64 JNI ghost_llama_jni.cpp) diye $MODEL_NAME ($MODEL_QUANT).\n" +
                    "• Core modules: IdentityCore, CapabilityRegistry v${CapabilityUpdatesEngine.CURRENT_REGISTRY_VERSION}, ThinkingSystem (FAST/THINK/DEEP_THINK + Critic), ActionGrounding, AppAutomationEngine, GuardianSecurity (L0–L4)."
                else -> "$APP_NAME v$appVersion programming & architecture:\n" +
                    "• App & UI: Kotlin + Jetpack Compose (Material 3), MVVM + StateFlow, local Room SQLite, DataStore.\n" +
                    "• Native AI Engine: C++ $ENGINE_NAME (ARM64 JNI bridge `ghost_llama_jni.cpp` / `libghost_llama.so`) running $MODEL_NAME ($MODEL_QUANT).\n" +
                    "• Core Architecture: IdentityCore (single source of truth), CapabilityRegistry v${CapabilityUpdatesEngine.CURRENT_REGISTRY_VERSION}, ThinkingSystem (FAST/THINK/DEEP_THINK + Critic Pass), ActionGrounding (honesty guards), AppAutomationEngine (Accessibility + STOP + sensitive guard), and GuardianSecurity (L0–L4 approval gates)."
            }
            return CapabilityAnswer(
                capabilityId = "identity_programming",
                title = "SELF-EXPLAIN // PROGRAMMING & ARCHITECTURE",
                body = body,
                citation = "IdentityCore (Kotlin/Compose + llama.cpp)",
                actions = listOf(
                    CapabilityActionButton("Open Capabilities", "open_capabilities"),
                    CapabilityActionButton("Open Thoughts", "open_thoughts"),
                ),
                isIdentity = true,
            )
        }

        // 2. Model / brain / training origin
        if (containsAny(
                lower,
                "who trained you", "where were you trained", "what model are you", "which model",
                "what llm", "are you claude", "are you chatgpt", "are you gpt", "are you gemini",
                "trained by", "কোন মডেল", "কে ট্রেন করেছে", "tomar model ki", "what is your brain",
            )
        ) {
            val body = when (lang) {
                "bn" -> "আমি $ASSISTANT_NAME, $APP_NAME অ্যাপের সহকারী। আমার লোকাল ব্রেইন $MODEL_NAME (Alibaba Qwen ওপেন মডেল), যা আপনার ফোনে $ENGINE_NAME দিয়ে চলে। আমি Claude, ChatGPT বা Gemini নই।"
                "banglish" -> "Ami $ASSISTANT_NAME, $APP_NAME app er assistant. Amar brain $MODEL_NAME ($MODEL_QUANT), $ENGINE_NAME diye phone e chole. Ami Claude, ChatGPT ba Gemini na."
                else -> "I am $ASSISTANT_NAME in $APP_NAME. My local brain is $MODEL_NAME ($MODEL_QUANT, an open Alibaba Qwen model) running on-device via $ENGINE_NAME. I am not Claude, ChatGPT, or Gemini."
            }
            return CapabilityAnswer("identity_model", "IDENTITY // BRAIN & MODEL", body, "IdentityCore (Local GGUF)", isIdentity = true)
        }

        // 3. How you run / CPU processing / where are you / which APK
        if (containsAny(
                lower,
                "how you running", "how do you run", "how are you running", "in cpu how you process",
                "how you process", "how do you work", "kivabe cholo", "কিভাবে চলো", "cpu te kivabe",
                "where are you now", "where are you", "tumi kothay", "তুমি কোথায়", "তুমি কোথায়",
                "which apk", "what apk", "kon apk", "কোন এপিকে",
            )
        ) {
            val netState = if (onlineModeEnabled) "Online Search ON (owner-enabled)" else "strictly offline (Online Search OFF)"
            val body = when (lang) {
                "bn" -> "আমি এখন $APP_NAME v$appVersion Android APK-এর ভেতরে, $owner-এর $deviceLabel ফোনে চলছি ($netState)।\n" +
                    "• CPU প্রসেসিং: $ENGINE_NAME (ARM64 JNI) দিয়ে $MODEL_NAME ($MODEL_QUANT) কোয়ান্টাইজড ওয়েট ফোনের RAM/CPU থ্রেডে (thr=4, ctx=1024, b/ub=16/16, fa=AUTO) প্রম্পট প্রিফিল করে একে একে টোকেন জেনারেট করে।\n" +
                    "• ফাইল, মেমোরি ও লগ থাকে লোকাল Room ডাটাবেসে — কোনো ক্লাউড সার্ভার নেই।"
                "banglish" -> "Ami ekhon $APP_NAME v$appVersion Android APK er bhitore, $owner-er $deviceLabel phone e cholchi ($netState).\n" +
                    "• CPU processing: $ENGINE_NAME (ARM64) diye $MODEL_NAME ($MODEL_QUANT) RAM/CPU threads (thr=4, ctx=1024, b/ub=16/16, fa=AUTO) e token-by-token generate kore.\n" +
                    "• Sob memory/logs local Room DB te — kono cloud server nei."
                else -> "I am running locally inside the $APP_NAME v$appVersion Android APK on $owner's $deviceLabel ($netState).\n" +
                    "• CPU processing: $ENGINE_NAME (ARM64 native library) loads quantized $MODEL_NAME ($MODEL_QUANT) weights into RAM and runs matrix math across CPU threads (thr=4, ctx=1024, b/ub=16/16, fa=AUTO) to emit tokens sequentially.\n" +
                    "• Memory, skills, thoughts, and file index live in local Room storage — no cloud server runs my brain."
            }
            return CapabilityAnswer("identity_runtime", "IDENTITY // RUNTIME & BODY", body, "IdentityCore + RuntimeConfig", isIdentity = true)
        }

        // 4. Purpose
        if (containsAny(
                lower,
                "what is your purpose", "your purpose", "why do you exist", "tomar uddeshho",
                "তোমার উদ্দেশ্য",
            )
        ) {
            val body = when (lang) {
                "bn" -> "আমার উদ্দেশ্য: $owner-কে ফোনেই সাহায্য করা, অনুমতি নিয়ে তার পছন্দ জানা, ফাইল নিরাপদ রাখা ও সাজানো, যাচাইকৃত সত্য উত্তর দেওয়া এবং অনুমোদন সাপেক্ষে নিজেকে উন্নত করা।"
                "banglish" -> "Amar purpose: $owner-ke phone ei help kora, permission niye oke jana, files safe/organize rakha, honest verified action kora, ar approval niye improve kora."
                else -> "My purpose: $PURPOSE_SUMMARY"
            }
            return CapabilityAnswer("identity_purpose", "IDENTITY // PURPOSE", body, "IdentityCore (Verified)", isIdentity = true)
        }

        // 5. Gaining any knowledge / learning / what you know
        if (containsAny(
                lower,
                "gaining any knowledge", "gaining knowledge", "are you learning", "do you learn automatically",
                "learning anything", "new knowledge", "notun kichu sikhcho", "কী শিখছো", "নতুন জ্ঞান",
                "what do you know in general", "what you know",
            )
        ) {
            val netLine = if (onlineModeEnabled) {
                "Online Search is ON so I can fetch current facts when you ask."
            } else {
                "Online Search is OFF so I have NO live/current world knowledge — my model weights are frozen from training."
            }
            val body = when (lang) {
                "bn" -> "আমার মূল মডেলের ওয়েট স্থির (frozen) — আমি নিজে নিজে ইন্টারনেট থেকে নতুন জ্ঞান শিখি না। তবে আমি যা মনে রাখতে পারি তা হলো:\n" +
                    "• আপনার কনফার্ম করা মেমোরি (Room DB)\n" +
                    "• অনুমোদিত স্কিল ও লগ থেকে পাওয়া লেসন ($skillCount টি স্কিল)\n" +
                    "• $netLine"
                "banglish" -> "Amar base model weights frozen — ami nije nije internet theke notun knowledge sikhi na. Ami shudhu egulo rakhi:\n" +
                    "• Tomar confirmed local memory (Room DB)\n" +
                    "• Approved skills & reflection lessons ($skillCount skills)\n" +
                    "• $netLine"
                else -> "My base model weights ($MODEL_NAME) are frozen — I do NOT silently train or gain new world knowledge on my own. What I genuinely keep:\n" +
                    "• Owner-confirmed facts in local Room memory\n" +
                    "• Lessons & approved Lane A skills ($skillCount registered)\n" +
                    "• $netLine"
            }
            return CapabilityAnswer(
                "identity_learning",
                "IDENTITY // KNOWLEDGE & LEARNING",
                body,
                "IdentityCore (Frozen Weights + Local Memory)",
                actions = listOf(
                    CapabilityActionButton("What do you know about me", "ask_about_me"),
                    CapabilityActionButton("View Thoughts", "open_thoughts"),
                ),
                isIdentity = true,
            )
        }

        // 6. Limitations
        if (containsAny(
                lower,
                "any limitations", "your limitations", "what are your limitations",
                "do you have limitations", "ki ki paro na", "what can you not do", "what cant you do",
                "tomar limit ki", "সীমাবদ্ধতা", "কী পারো না", "কি পারো না",
            )
        ) {
            val body = when (lang) {
                "bn" -> "হ্যাঁ, আমার বাস্তব সীমাবদ্ধতা আছে:\n• ডিফল্টভাবে অফলাইন — Online Search বন্ধ থাকলে লাইভ খবর/বর্তমান তথ্য জানি না।\n• স্মার্ট-হোম কন্ট্রোল, চুপিসারে কল/মেসেজ বা সচেতনতা/অনুভূতি (consciousness) নেই।\n• অনুমোদন ছাড়া ফাইল মুছা/সরানো বা কোর কোড বদলানো সম্ভব নয়।\n• ছোট ১.৫বি মডেল হওয়ায় জটিল বাংলা চ্যাটে ভুল হতে পারে।"
                "banglish" -> "Hya, amar real limitation ache:\n• Default offline — Online Search OFF thakle live news/current facts jani na.\n• Smart-home, silent calls/messages, ba consciousness/feelings nei.\n• Approval chara file delete/move ba core code rewrite pari na.\n• Choto 1.5B model tai kichu Bangla chat e bhul hote pare."
                else -> "Yes, I have real limitations:\n• Offline by default — no current/live world knowledge unless you turn ON Online Search in CONFIG.\n• No smart-home control, no silent calls/messages, and NO consciousness or feelings.\n• Cannot delete/move files or rewrite core code without owner approval.\n• Small 1.5B local model can occasionally err, especially on complex Bangla."
            }
            return CapabilityAnswer("identity_limitations", "IDENTITY // LIMITATIONS", body, "IdentityCore (Verified Constraints)", isIdentity = true)
        }

        // 7. Are you human?
        if (containsAny(
                lower,
                "are you human", "are you a human", "are you real", "tumi ki manush",
                "তুমি কি মানুষ", "আপনি কি মানুষ", "tumi manush",
            )
        ) {
            val body = when (lang) {
                "bn" -> "না, আমি মানুষ নই। আমি $ASSISTANT_NAME, আপনার ফোনে চলা একটি AI সহকারী — আমার অনুভূতি বা চেতনা নেই।"
                "banglish" -> "Na, ami manush noi. Ami $ASSISTANT_NAME, tomar phone e chola AI assistant — amar feelings ba consciousness nei."
                else -> "No, I am not human. I am $ASSISTANT_NAME, a local AI assistant inside $APP_NAME with no feelings or consciousness."
            }
            return CapabilityAnswer("identity_human", "IDENTITY // AI ASSISTANT", body, "IdentityCore (Verified)", isIdentity = true)
        }

        // 8. Who are you / name
        if (containsAny(
                lower,
                "who are you", "what is your name", "whats your name", "what's your name",
                "who is jarvis", "tumi ke", "tomar nam ki", "tomar name ki", "jarvis ke",
                "তুমি কে", "তোমার নাম কী", "তোমার নাম কি", "জার্ভিস কে", "আপনি কে",
                "write about yourself", "describe yourself", "about yourself", "tomar somporke bolo",
            )
        ) {
            val body = when (lang) {
                "bn" -> "আমি $ASSISTANT_NAME, $APP_NAME অ্যাপের লোকাল AI সহকারী (তৈরি করেছেন $owner)। আমার ব্রেইন $MODEL_NAME, চলে আপনার $deviceLabel ফোনে — আমি মানুষ নই, ক্লাউড বটও নই।"
                "banglish" -> "Ami $ASSISTANT_NAME, $APP_NAME er local AI assistant ($owner baniyeche). Amar brain $MODEL_NAME, chole $deviceLabel phone e — ami manush noi."
                else -> "I am $ASSISTANT_NAME, a local AI assistant inside $APP_NAME built by $owner. My brain is $MODEL_NAME running on your $deviceLabel (offline by default). I am not human, and not Claude, ChatGPT, or Gemini."
            }
            return CapabilityAnswer("identity_name", "IDENTITY // JARVIS", body, "IdentityCore (Verified)", isIdentity = true)
        }

        return null
    }

    /**
     * Phase 0 — Deterministic Gap Analysis ("what thing add to do that").
     * When the owner asks for something Jarvis cannot currently do, returns an honest
     * breakdown: missing tool/permission/model/online access, Lane A/B path, risk, test phrases,
     * and a [Create capability proposal] button.
     */
    fun buildGapAnalysis(rawInput: String, onlineModeEnabled: Boolean = false): GapAnalysisResult? {
        val lower = rawInput.trim().lowercase(Locale.US)
        val asksGap = when {
            containsAny(lower, "video edit", "edit video", "render video", "cut video", "ভিডিও এডিট") -> GapAnalysisResult(
                requestedFeature = "Video Editing",
                status = "CANNOT YET (Missing Media Tool)",
                missingItems = listOf("FFmpeg/Media3 transformer tool", "SAF write permission for output folder", "Owner approval gate (L3)"),
                lane = "LANE_B",
                risk = "MEDIUM (high CPU/battery, large output files)",
                testPhrases = listOf("trim video to 10s", "extract audio from video"),
                summary = "I cannot edit videos yet. To add this safely, we need a Media3/FFmpeg tool, SAF output permission, and L3 approval via a Lane B APK update.",
            )
            containsAny(lower, "smart home", "turn on tv", "turn off ac", "control light", "alexa", "স্মার্ট হোম") -> GapAnalysisResult(
                requestedFeature = "Smart-Home Control",
                status = "CANNOT YET (No Integration)",
                missingItems = listOf("Home Assistant / MQTT / Matter SDK integration", "Local network/LAN or internet permission opt-in", "API token stored in SecureKeyStore"),
                lane = "LANE_B",
                risk = "HIGH (controls real physical appliances)",
                testPhrases = listOf("turn on bedroom light", "check AC temperature"),
                summary = "I have no smart-home integration. Adding it needs a Lane B Home Assistant/Matter connector, opt-in network permission, encrypted token, and L3 approval.",
            )
            containsAny(lower, "send whatsapp", "auto message", "send email", "auto sms", "make a call automatically", "হোয়াটসঅ্যাপ") -> GapAnalysisResult(
                requestedFeature = "Silent Messaging / Calling",
                status = "RESTRICTED BY GUARDIAN POLICY",
                missingItems = listOf("Explicit SEND_SMS/CALL_PHONE runtime permission (deliberately omitted)", "Guardian L4 double confirmation"),
                lane = "LANE_B",
                risk = "HIGH (external communication cannot be undone)",
                testPhrases = listOf("draft sms to X", "open dialer for X"),
                summary = "I do not send messages or place calls silently. Right now I can open approval-gated Dialer/SMS/Share intents so you tap Send yourself.",
            )
            containsAny(lower, "image generate", "generate image", "draw a picture", "create photo", "ছবি বানাও") -> GapAnalysisResult(
                requestedFeature = "Local Image Generation",
                status = "CANNOT YET (Model Missing)",
                missingItems = listOf("On-device diffusion runtime (e.g. stable-diffusion.cpp / NPU)", "Additional 1.5–4 GB storage & RAM budget"),
                lane = "LANE_B",
                risk = "MEDIUM (heavy thermal/memory impact on 8 GB phone)",
                testPhrases = listOf("generate sketch of a garden"),
                summary = "I only run Qwen2.5-1.5B text GGUF right now — no image generation model is bundled. Adding it needs a Lane B native runtime + diffusion model.",
            )
            containsAny(lower, "what thing add", "how to add", "what do you need to do") &&
                containsAny(lower, "can", "do that", "edit", "control", "generate", "automate") -> GapAnalysisResult(
                requestedFeature = "Custom Requested Capability",
                status = "GAP ANALYSIS REQUIRED",
                missingItems = listOf("Specific tool implementation or allow-listed script", "Required Android permission & Guardian level", "Test phrases in EN/Bangla/Banglish"),
                lane = "LANE_A",
                risk = "LOW–MEDIUM (depends on tool scope)",
                testPhrases = listOf("add a skill for <task>", "add capability <name>"),
                summary = "Tell me the exact task (e.g., 'add a skill for expense' or 'video edit korte paro?') and I will list the missing tool, permission, risk, and Lane A/B proposal.",
            )
            containsAny(lower, "face recognition", "recognize face", "camera identify", "scan face") -> GapAnalysisResult(
                requestedFeature = "Photo / Face Recognition",
                status = "CANNOT YET (Vision Model Missing)",
                missingItems = listOf("On-device vision model (ML Kit / mmproj CLIP/Qwen-VL)", "Android Photo Picker (zero broad media permission)"),
                lane = "LANE_B",
                risk = "MEDIUM (biometric privacy; must stay strictly local)",
                testPhrases = listOf("scan photo text", "describe selected image"),
                summary = "My text-only Qwen2.5-1.5B model cannot see images yet. Adding vision needs a Lane B on-device OCR/vision model (ML Kit or mmproj) + Photo Picker.",
            )
            containsAny(lower, "live currency", "stock price", "crypto price", "bitcoin price") && !onlineModeEnabled -> GapAnalysisResult(
                requestedFeature = "Live Market / Currency Rates",
                status = "NEEDS ONLINE SEARCH (Currently OFF)",
                missingItems = listOf("Enable Online Search toggle in CONFIG", "Optional verified API provider"),
                lane = "LANE_A",
                risk = "LOW (read-only query)",
                testPhrases = listOf("web search USD to BDT rate today"),
                summary = "Online Search is OFF, so I refuse to guess live prices or currency rates. Enable Online Search in CONFIG or ask me offline unit conversions.",
            )
            else -> null
        }
        return asksGap
    }

    private fun normalize(s: String): String = s
        .replace(Regex("\\bur\\b"), "your")
        .replace("kivabe", "how ")
        .replace("kothay", "where ")

    private fun containsAny(haystack: String, vararg needles: String): Boolean =
        needles.any { haystack.contains(it) }
}
