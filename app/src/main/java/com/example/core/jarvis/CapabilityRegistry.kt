package com.example.core.jarvis

import com.example.domain.model.JarvisToolRegistry
import java.util.Locale

data class CapabilityEntry(
    val id: String,
    val title: String,
    val description: String,
    val requiresApproval: Boolean,
    val status: String = "ACTIVE",
    val requiredTool: String? = null,
)

data class CapabilityActionButton(
    val label: String,
    val actionId: String,
)

data class CapabilityAnswer(
    val capabilityId: String,
    val title: String,
    val body: String,
    val citation: String,
    val actionTool: String? = null,
    val actions: List<CapabilityActionButton> = emptyList(),
    val isIdentity: Boolean = false,
)

/**
 * Deterministic single source of truth for GHOST//WORKER's real capabilities and identity.
 * Auto-derived from JarvisToolRegistry — a capability with no real tool is never listed as CAN.
 */
object CapabilityRegistry {

    private val baseDefinitions: List<CapabilityEntry> = listOf(
        CapabilityEntry("chat", "Offline Local Chat", "Streams conversational replies from local GGUF (Qwen2.5-1.5B via llama.cpp).", false),
        CapabilityEntry("memory", "Confirmed Local Memory", "Saves and recalls owner facts/preferences in Room with source & date.", false, requiredTool = "recall_memory"),
        CapabilityEntry("device", "Device Controls & Facts", "Battery/health, storage, RAM, device model, date/time, Bangla date, prayer times, torch/SOS, open apps, alarms, sensors.", false, requiredTool = "device_status"),
        CapabilityEntry("productivity", "Offline Productivity Pack", "Calculator, unit converter, notes, to-do list, taka expense tracker, habits, clipboard vault, reminders.", false, requiredTool = "calculator"),
        CapabilityEntry("file_organize", "File Intelligence & Organize", "Authorizes folders via SAF, auto-organize plans, Storage X-ray, smart rename preview, music language playlists, APK finder, zip/unzip with approval+receipt.", true, requiredTool = "storage_xray"),
        CapabilityEntry("duplicates", "SHA-256 Duplicate Detection", "Finds exact duplicate files by hash and queues L4 double-confirmed delete proposals.", true, requiredTool = "duplicate_report"),
        CapabilityEntry("terminal", "Sandbox Terminal", "Runs allow-listed read/inspection commands inside app sandbox (no root); queues mutating commands for approval.", true, requiredTool = "terminal_command"),
        CapabilityEntry("app_automation", "App Automation (Approval-Gated)", "Owner-enabled Accessibility & STOP overlay for Facebook posts, WhatsApp/Messenger drafts, and YouTube search with sensitive-screen auto-stop.", true, status = "NEEDS_PERMISSION", requiredTool = "app_automation"),
        CapabilityEntry("self_improve", "Approval-Gated Self-Improvement", "Reflects on logs & blocked claims, drafts Lane A skill edits with unified diffs & sandbox tests, rollback supported. Never silently rewrites core code.", true, requiredTool = "propose_skill_edit"),
        CapabilityEntry("voice", "Voice (TTS + Push-to-Talk STT)", "Reads replies aloud with Android TTS and accepts push-to-talk STT when on-device recognition is available.", false),
        CapabilityEntry("web_search", "Opt-In Online Search", "Owner-controlled Online Search toggle (OFF by default). Real keyless providers + optional encrypted API key, citations, ONLINE SOURCE label.", false, requiredTool = "web_search"),
    )

    /** Dynamically derives live capabilities strictly from real registered tools and live permissions. */
    fun capabilities(
        onlineModeEnabled: Boolean = false,
        accessibilityEnabled: Boolean = false,
    ): List<CapabilityEntry> {
        val activeTools = JarvisToolRegistry.activeTools(onlineModeEnabled).map { it.name }.toSet()
        return baseDefinitions
            .filter { entry -> entry.requiredTool == null || entry.requiredTool in activeTools }
            .map { entry ->
                when (entry.id) {
                    "app_automation" -> entry.copy(
                        status = if (accessibilityEnabled) "ACTIVE" else "NEEDS_PERMISSION",
                    )
                    "web_search" -> entry.copy(
                        status = if (onlineModeEnabled) "ACTIVE" else "NEEDS_ONLINE",
                    )
                    else -> entry
                }
            }
    }

    /** Backwards-compatible default snapshot (offline mode, Accessibility OFF). */
    val capabilities: List<CapabilityEntry>
        get() = capabilities(onlineModeEnabled = false, accessibilityEnabled = false)

    fun matchIdentityOrCreator(
        rawInput: String,
        ownerName: String? = null,
        deviceLabel: String = IdentityCore.DEFAULT_DEVICE,
        appVersion: String = "1.1.0",
        onlineModeEnabled: Boolean = false,
        skillCount: Int = SkillEngine.starterSkills().size,
    ): CapabilityAnswer? {
        return IdentityCore.matchIdentityOrSelfQuery(
            rawInput = rawInput,
            ownerName = ownerName,
            deviceLabel = deviceLabel,
            appVersion = appVersion,
            onlineModeEnabled = onlineModeEnabled,
            skillCount = skillCount,
        )
    }

    @Suppress("unused")
    private fun legacyIdentityUnused(
        rawInput: String,
        ownerName: String? = null,
    ): CapabilityAnswer? {
        val text = rawInput.trim()
        if (text.isBlank()) return null
        val lower = normalizeTypos(text.lowercase(Locale.US))
        val lang = DeterministicRouter.detectLanguage(text)
        val resolvedOwner = ownerName?.takeIf { it.isNotBlank() } ?: "Ratul"

        // 1. Creator / made / built / developed you
        val asksCreator = containsAny(
            lower,
            "who created you", "who made you", "who developed you", "who built you",
            "who is your creator", "who is your maker", "who is your developer", "who is your owner",
            "your creator", "tomar creator ke", "ke baniyeche", "ke toiri koreche",
            "tomake ke baniyeche", "tomake ke toiri", "তোমাকে কে বানিয়েছে", "তোমাকে কে বানিয়েছে",
            "তোমাকে কে তৈরি করেছে", "তোমার ক্রিয়েটর কে", "কে বানিয়েছে", "কে বানিয়েছে",
            "created by me", "i am your creator", "i'm your creator", "i created you", "i made you",
            "ami tomake baniyechi",
        )
        if (asksCreator) {
            val body = when (lang) {
                "bn" -> "আমাকে বানিয়েছেন $resolvedOwner, GHOST//WORKER প্রজেক্ট হিসেবে। আমার ব্রেইন Qwen2.5-1.5B-Instruct মডেল, যেটি আপনার ফোনেই চলে — কোনো কোম্পানি বা ক্লাউড সার্ভিস আমাকে চালায় না।"
                "banglish" -> "Amake baniyeche $resolvedOwner, GHOST//WORKER project hishebe. Amar brain Qwen2.5-1.5B model, phone ei chole."
                else -> "I was built by $resolvedOwner as the GHOST//WORKER project. My brain is the local Qwen2.5-1.5B-Instruct model running right on your phone — not created by Microsoft, Anthropic, OpenAI, or Google."
            }
            return CapabilityAnswer(
                capabilityId = "identity_creator",
                title = "IDENTITY // CREATOR",
                body = body,
                citation = "CapabilityRegistry (Verified App Identity)",
                isIdentity = true,
            )
        }

        // 2. Origin / training / model / limitations
        val asksTrainingOrModel = containsAny(
            lower,
            "who trained you", "where were you trained", "what model are you", "which model",
            "what llm", "are you claude", "are you chatgpt", "are you gpt", "are you gemini",
            "trained by", "কোন মডেল", "কে ট্রেন করেছে", "tomar model ki",
        )
        if (asksTrainingOrModel) {
            val body = when (lang) {
                "bn" -> "আমি Jarvis, GHOST//WORKER অ্যাপের সহকারী। আমার লোকাল ব্রেইন Qwen2.5-1.5B-Instruct (Alibaba Qwen ওপেন মডেল), যা আপনার ফোনে llama.cpp দিয়ে চলে। আমি Claude, ChatGPT বা Gemini নই।"
                "banglish" -> "Ami Jarvis, GHOST//WORKER app er assistant. Amar brain Qwen2.5-1.5B-Instruct model (Alibaba Qwen), phone ei chole. Ami Claude ba ChatGPT na."
                else -> "I am Jarvis in the GHOST//WORKER app. My local brain is Qwen2.5-1.5B-Instruct (an open Alibaba Qwen model) running on-device via llama.cpp. I am not Claude, ChatGPT, or Gemini."
            }
            return CapabilityAnswer(
                capabilityId = "identity_model",
                title = "IDENTITY // MODEL & ORIGIN",
                body = body,
                citation = "CapabilityRegistry (Local GGUF Runtime)",
                isIdentity = true,
            )
        }

        val asksLimitations = containsAny(
            lower,
            "any limitations", "your limitations", "what are your limitations",
            "do you have limitations", "ki ki paro na", "what can you not do", "what cant you do",
            "tomar limit ki", "সীমাবদ্ধতা", "কী পারো না", "কি পারো না",
        )
        if (asksLimitations) {
            val body = when (lang) {
                "bn" -> "হ্যাঁ, আমার বাস্তব সীমাবদ্ধতা আছে:\n• ডিফল্টভাবে অফলাইন — Online Search চালু না করলে ইন্টারনেট বা লাইভ তথ্য পারি না।\n• স্মার্ট-হোম কন্ট্রোল নেই।\n• আপনার অনুমোদন ছাড়া কোনো ফাইল মুছতে, সরাতে বা কোর কোড বদলাতে পারি না।\n• ছোট ১.৫বি লোকাল মডেল হওয়ায় জটিল বাংলা চ্যাটে মাঝে মাঝে ভুল হতে পারে।"
                "banglish" -> "Hya, amar real limitation ache:\n• Default offline — Online Search OFF thakle web search/live info pari na.\n• Smart-home control nei.\n• Approval chara file delete/move ba silent core code rewrite pari na.\n• Choto 1.5B model tai kichu Bangla chat e bhul hote pare."
                else -> "Yes, I have real limitations:\n• Offline by default — no web search or live news/weather unless you turn ON Online Search in CONFIG.\n• No smart-home control or silent background messaging/calls.\n• Cannot silently rewrite my own core code or delete files without approval.\n• Small 1.5B local model can occasionally make mistakes, especially in complex Bangla."
            }
            return CapabilityAnswer(
                capabilityId = "identity_limitations",
                title = "IDENTITY // LIMITATIONS",
                body = body,
                citation = "CapabilityRegistry (Verified Constraints)",
                isIdentity = true,
            )
        }

        // 3. Are you human?
        val asksHuman = containsAny(
            lower,
            "are you human", "are you a human", "are you real", "tumi ki manush",
            "তুমি কি মানুষ", "আপনি কি মানুষ", "tumi manush",
        )
        if (asksHuman) {
            val body = when (lang) {
                "bn" -> "না, আমি মানুষ নই। আমি Jarvis, আপনার ফোনে চলা একটি AI সহকারী।"
                "banglish" -> "Na, ami manush noi. Ami Jarvis, tomar phone e chola ekta AI assistant."
                else -> "No, I am not human. I am Jarvis, an AI assistant running locally on your phone inside GHOST//WORKER."
            }
            return CapabilityAnswer(
                capabilityId = "identity_human",
                title = "IDENTITY // AI ASSISTANT",
                body = body,
                citation = "CapabilityRegistry (Verified App Identity)",
                isIdentity = true,
            )
        }

        // 4. Who are you / what is your name (EN / BN / Banglish)
        val asksName = containsAny(
            lower,
            "who are you", "what is your name", "whats your name", "what's your name",
            "who is jarvis", "tumi ke", "tomar nam ki", "tomar name ki", "jarvis ke",
            "তুমি কে", "তোমার নাম কী", "তোমার নাম কি", "জার্ভিস কে", "আপনি কে",
        )
        if (asksName) {
            val body = when (lang) {
                "bn" -> "আমি Jarvis, আপনার অফলাইন AI সহকারী। আমি মানুষ নই — আমি আপনার ফোনেই চলি, ইন্টারনেট ছাড়া।"
                "banglish" -> "Ami Jarvis, GHOST//WORKER app er offline AI assistant. Ami manush noi — tomar phone ei choli."
                else -> "I am Jarvis, your local AI assistant inside GHOST//WORKER. I am not human — I run directly on your phone (offline by default)."
            }
            return CapabilityAnswer(
                capabilityId = "identity_name",
                title = "IDENTITY // JARVIS",
                body = body,
                citation = "CapabilityRegistry (Verified App Identity)",
                isIdentity = true,
            )
        }

        return null
    }

    fun matchQuestion(
        rawInput: String,
        onlineModeEnabled: Boolean = false,
        skillCount: Int = SkillEngine.starterSkills().size,
        ownerName: String? = null,
        accessibilityEnabled: Boolean = false,
    ): CapabilityAnswer? {
        val text = rawInput.trim()
        if (text.isBlank()) return null
        val lower = normalizeTypos(text.lowercase(Locale.US))
        val lang = DeterministicRouter.detectLanguage(text)

        // Check identity questions too when called directly
        matchIdentityOrCreator(text, ownerName)?.let { return it }

        // 1. Web search / internet capability questions
        val asksWebCapability = containsAny(
            lower,
            "can you search in web", "can you search web", "can you search the web",
            "can you search online", "can you browse", "can you use internet",
            "search in web", "tumi ki internet", "internet use korte paro",
            "web search korte paro", "online a khujte paro", "তুমি কি ইন্টারনেট",
            "ওয়েব সার্চ করতে পারো", "ওয়েব সার্চ করতে পারো",
        ) || (containsAny(lower, "can you", "do you", "tumi ki", "paro") &&
            containsAny(lower, "internet", "web", "google", "online search", "live news", "real-time", "weather"))

        if (asksWebCapability) {
            val body = if (!onlineModeEnabled) {
                when (lang) {
                    "bn" -> "এখন আমি অফলাইন মোডে আছি (Online Search বন্ধ), তাই ওয়েব সার্চ করছি না। CONFIG থেকে Online Search চালু করলে citations সহ সার্চ করা যাবে। বিকল্প: আমি আপনার ফোনের ফাইল, ডকুমেন্ট ও মেমোরি সার্চ করতে পারি।"
                    "banglish" -> "Ekhon ami offline mode e achi (Online Search OFF), tai web search pari na. CONFIG e Online Search ON korle real citations soho search korte parbo. Nearest alternative: phone er file/document search korte pari."
                    else -> "No — Online Search is currently OFF (offline mode), so I do not send queries to the internet. You can enable it in CONFIG after confirming the privacy notice. Nearest alternative: I can search your local files, documents, and memories right now."
                }
            } else {
                when (lang) {
                    "bn" -> "হ্যাঁ, Online Search চালু আছে! \"web search <বিষয়>\" বা \"internet e khujo <বিষয়>\" বলুন। ফলাফল ONLINE SOURCE লেবেল ও বাস্তব লিংকসহ দেখানো হবে।"
                    "banglish" -> "Hya, Online Search ON ache! Bolo \"web search <topic>\" ba \"internet e khujo <topic>\". Real source links ar ONLINE SOURCE label soho result dekhabo."
                    else -> "Yes — Online Search is currently ON. Say \"web search <topic>\" or \"search online <topic>\" and I'll fetch real results with citations and the ONLINE SOURCE label."
                }
            }
            return CapabilityAnswer(
                capabilityId = "web_search",
                title = if (onlineModeEnabled) "CAPABILITY // ONLINE SEARCH (ON)" else "CAPABILITY // WEB SEARCH (OFFLINE)",
                body = body,
                citation = if (onlineModeEnabled) "CapabilityRegistry (Online Mode Enabled)" else "CapabilityRegistry (Offline Default)",
                actionTool = if (!onlineModeEnabled) "open_settings" else null,
                actions = if (!onlineModeEnabled) listOf(CapabilityActionButton("Open Config", "open_settings")) else emptyList(),
            )
        }

        // 2. Self-update / self-improvement questions (Addendum 2)
        val asksSelfUpdate = containsAny(
            lower,
            "update yourself", "upgrade yourself", "improve yourself", "modify yourself",
            "edit yourself", "self update", "self-update", "self improve", "self-improve",
            "can you learn", "do you learn", "update your code", "change your code",
            "update your self code", "update by self", "add your capability", "add capability",
            "what you can di", "nijeke update", "nijeke improve", "update korte paro",
            "self improvement", "নিজেকে আপডেট", "নিজেকে উন্নত", "নিজের কোড",
        )
        if (asksSelfUpdate) {
            val body = when (lang) {
                "bn" -> "আমি নিজের কোর কোড নিজে বদলাতে পারি না। তবে স্কিল, প্রম্পট বা মেমোরি উন্নতির প্রস্তাব (proposal) তৈরি করতে পারি — আপনি অ্যাপ্রুভ করলে অ্যাপ্লাই হবে এবং রোলব্যাকও আছে। বড় কোড পরিবর্তনের জন্য প্যাচ প্রস্তাব + CI বিল্ড + আপনার ইনস্টল লাগবে।"
                "banglish" -> "Ami nijer core code nije bodlate pari na. Kintu skill/prompt/memory improvement propose korte pari — tumi approve korle apply hobe, rollback o ache. Boro code change hole patch proposal + CI build + tomar install lagbe."
                else -> "I cannot modify my own core code directly. However, I can propose skill, prompt, and memory improvements from real logs and failures — nothing applies without your approval, and rollback is built in. Bigger code changes require a patch proposal, CI build, and your install."
            }
            return CapabilityAnswer(
                capabilityId = "self_improve",
                title = "CAPABILITY // SELF-UPDATE",
                body = body,
                citation = "CapabilityRegistry (ReflectionEngine + SkillEngine)",
                actionTool = "open_skills",
                actions = listOf(
                    CapabilityActionButton("Propose a skill improvement", "action_propose_skill"),
                    CapabilityActionButton("Show my skills", "open_skills"),
                    CapabilityActionButton("Self-report", "open_self_report"),
                ),
            )
        }

        // 3. Terminal capability questions (Addendum 3)
        val asksTerminal = containsAny(
            lower,
            "run your terminal", "run terminal", "use terminal", "have a terminal",
            "terminal chalate paro", "terminal command", "sandbox terminal",
            "can you run terminal", "open terminal", "টার্মিনাল",
        )
        if (asksTerminal) {
            val body = when (lang) {
                "bn" -> "হ্যাঁ! আমার একটি Sandbox Terminal মডিউল আছে (রুট ছাড়া)। এটি allow-list করা কমান্ড (ls, pwd, hash, grep ইত্যাদি) চালায়, লগ রাখে এবং ঝুঁকিপূর্ণ কমান্ডের জন্য Approval Queue তৈরি করে।"
                "banglish" -> "Hya! Amar Sandbox Terminal module ache (no root). Allow-listed commands run kore, logs rakhe, ar mutating commands approval queue e pathay."
                else -> "Yes! I have a built-in Sandbox Terminal (no root). It runs allow-listed inspection commands (ls, pwd, hash, run-skill, test-skill), keeps logs, and queues mutating commands for your approval."
            }
            return CapabilityAnswer(
                capabilityId = "terminal",
                title = "CAPABILITY // SANDBOX TERMINAL",
                body = body,
                citation = "CapabilityRegistry (SandboxTerminalRunner)",
                actionTool = "open_terminal",
                actions = listOf(
                    CapabilityActionButton("Open Terminal", "open_terminal"),
                    CapabilityActionButton("Show Skills", "open_skills"),
                ),
            )
        }

        // 4. Skills questions (Addendum 3)
        val asksSkills = containsAny(
            lower,
            "show skills", "update your skills", "what skills", "list skills",
            "my skills", "skils gulo", "skill dekhaw", "স্কিল দেখাও", "স্কিল আপডেট",
        )
        if (asksSkills) {
            val body = when (lang) {
                "bn" -> "বর্তমানে আমার $skillCount টি স্কিল নিবন্ধিত আছে। স্কিল আপডেট করার নিয়ম হলো: Proposal → Diff ও Sandbox Test → আপনার Approve → Version bump (এবং Rollback)।"
                "banglish" -> "Ekhon amar $skillCount ti skill registered ache. Update flow holo: Proposal → Diff + Sandbox Test → tomar Approve → Version bump (rollback shoho)."
                else -> "I currently have $skillCount registered skill(s). Updates always follow: Proposal → unified diff + sandbox test → your Approval → version bump with Rollback support."
            }
            return CapabilityAnswer(
                capabilityId = "skills",
                title = "CAPABILITY // SKILLS ($skillCount)",
                body = body,
                citation = "CapabilityRegistry (SkillEngine · $skillCount active)",
                actionTool = "open_skills",
                actions = listOf(
                    CapabilityActionButton("Show Skills", "open_skills"),
                    CapabilityActionButton("Propose a skill improvement", "action_propose_skill"),
                    CapabilityActionButton("Open Terminal", "open_terminal"),
                ),
            )
        }

        // 5. File organize capability
        val asksOrganize = containsAny(
            lower,
            "organize files", "organise files", "organize file", "organise file",
            "file organize", "file organise", "separate files", "file alada",
            "fiel organize", "can you organize", "can you organise",
        )
        if (asksOrganize) {
            val body = when (lang) {
                "bn" -> "হ্যাঁ, আমি SAF ফোল্ডারে ফাইল অর্গানাইজ, Storage X-ray, স্মার্ট রিনেম প্রিভিউ, ডুপ্লিকেট ক্লিনআপ ও ভাষা-ভিত্তিক গান আলাদা করতে পারি। আপনার ট্যাপ অনুমোদন ছাড়া কোনো ফাইল মুভ বা ডিলিট হয় না।"
                "banglish" -> "Hya, SAF folder diye file organize, Storage X-ray, smart rename preview, duplicates, ar language-based music playlist korte pari. Tomar tap approval chara kichui move hoy na."
                else -> "Yes! I can organize SAF-authorized folders, run Storage X-ray, preview smart renames, find SHA-256 duplicates, and group music by language folder. Nothing moves or deletes without your tap approval and receipt."
            }
            return CapabilityAnswer(
                capabilityId = "file_organize",
                title = "CAPABILITY // FILE INTELLIGENCE",
                body = body,
                citation = "CapabilityRegistry (SafOrganizer + FileIntelligenceEngine)",
                actionTool = "open_files",
            )
        }

        // 6. Offline privacy capability
        val asksOffline = containsAny(
            lower,
            "are you offline", "offline mode", "private", "কোন ইন্টারনেট", "offline ki",
        )
        if (asksOffline) {
            val body = if (!onlineModeEnabled) {
                when (lang) {
                    "bn" -> "হ্যাঁ, আমি এখন ১০০% অফলাইন মোডে আছি (Online Search বন্ধ)। আপনার চ্যাট, মেমোরি ও ফাইল স্ক্যান সম্পূর্ণ ফোনের ভেতরেই থাকে।"
                    "banglish" -> "Hya, ami ekhon 100% offline mode e achi (Online Search OFF). Sob data phone er bhitore thake."
                    else -> "Yes — Online Search is OFF, so I am operating strictly offline. All chat, memory, and file scans stay on your device."
                }
            } else {
                when (lang) {
                    "bn" -> "এখন Online Search চালু আছে (আপনার অনুমতিতে)। লোকাল চ্যাট, মেমোরি ও ফাইল স্ক্যান এখনো সম্পূর্ণ অফলাইন; শুধু সার্চ কুয়েরি ইন্টারনেটে যায়।"
                    "banglish" -> "Ekhon Online Search ON ache (tomar permission e). Chat/memory/files ekhono offline; shudhu search query internet e jay."
                    else -> "Local chat, memory, and file scanning remain on-device, but Online Search is currently ON so explicit web search queries leave your phone."
                }
            }
            return CapabilityAnswer(
                capabilityId = "offline",
                title = if (onlineModeEnabled) "CAPABILITY // HYBRID (ONLINE SEARCH ON)" else "CAPABILITY // OFFLINE BY DEFAULT",
                body = body,
                citation = "CapabilityRegistry (PrivacyGuard)",
            )
        }

        // 7. Voice / speech questions
        val asksVoice = containsAny(
            lower,
            "can you speak", "can you talk", "do you have voice", "voice support",
            "read aloud", "can you listen", "hear me", "bangla bolte paro",
            "kotha bolte paro", "kotha shunte paro", "কথা বলতে পারো", "কথা শুনতে পারো",
        )
        if (asksVoice) {
            val body = when (lang) {
                "bn" -> "হ্যাঁ। Android TTS দিয়ে উত্তর পড়ে শোনাতে পারি (CONFIG-এ ভয়েস নির্বাচন, রেট ও পিচ আছে)। পুশ-টু-টক STT অন-ডিভাইস উপলব্ধ থাকলে কাজ করে।"
                "banglish" -> "Hya. Android TTS diye uttor pore shonate pari (CONFIG e voice audition, rate, pitch ache). Push-to-talk STT on-device available hole kaj kore."
                else -> "Yes. I speak replies via Android TTS (with voice audition, rate, and pitch controls in CONFIG) and support push-to-talk STT when on-device recognition is available."
            }
            return CapabilityAnswer(
                capabilityId = "voice",
                title = "CAPABILITY // VOICE",
                body = body,
                citation = "CapabilityRegistry (VoiceBridge TTS/STT)",
            )
        }

        // 8. General capabilities overview
        val asksGeneral = containsAny(
            lower,
            "what can you do", "what can you do for me", "ki ki korte paro", "tomar kaj ki",
            "what are your capabilities", "what can you really do", "your features",
            "tomar feature ki", "ki korte parbe", "কী কী করতে পারো", "কি কি করতে পারো",
            "features", "help",
        )
        if (asksGeneral) {
            return buildOverviewAnswer(lang, onlineModeEnabled, skillCount, accessibilityEnabled)
        }

        // 9. App automation capability check
        if (containsAny(lower, "can you automate", "app automation", "facebook post", "control apps", "accessibility")) {
            val statusWord = if (accessibilityEnabled) "ACTIVE (Accessibility ON)" else "NEEDS PERMISSION (Accessibility OFF)"
            val body = "App Automation status: $statusWord.\n" +
                "Supports approval-gated Facebook posts, WhatsApp/Messenger drafts, and YouTube search with STOP overlay and sensitive-screen auto-stop (password/OTP/PIN/banking). Enable Accessibility in the Automation screen to run live screen steps."
            return CapabilityAnswer(
                capabilityId = "app_automation",
                title = "CAPABILITY // APP AUTOMATION",
                body = body,
                citation = "CapabilityRegistry v${CapabilityUpdatesEngine.CURRENT_REGISTRY_VERSION} (AppAutomationEngine)",
                actionTool = "open_automation",
                actions = listOf(CapabilityActionButton("Open Automation", "open_automation")),
            )
        }

        return null
    }

    fun buildOverviewAnswer(
        lang: String,
        onlineModeEnabled: Boolean = false,
        skillCount: Int = SkillEngine.starterSkills().size,
        accessibilityEnabled: Boolean = false,
    ): CapabilityAnswer {
        val activeCaps = capabilities(onlineModeEnabled, accessibilityEnabled)
        val readyModules = activeCaps.count { it.status == "ACTIVE" }
        val activeToolsCount = JarvisToolRegistry.activeTools(onlineModeEnabled).size
        val autoLineEn = if (accessibilityEnabled) {
            "• App Automation (ACTIVE — Accessibility ON): approval-gated FB post, WA/MS drafts, YT search + STOP guard"
        } else {
            "• App Automation (NEEDS PERMISSION — Accessibility OFF): enable in Automation panel for FB/WA/MS/YT plans"
        }
        val onlineLineEn = if (onlineModeEnabled) {
            "• Online web search (ON): cited results labeled ONLINE SOURCE"
        } else {
            "• Web search / internet browsing (OFF — enable Online Search in CONFIG)"
        }
        val body = when (lang) {
            "bn" -> buildString {
                appendLine("আমি Jarvis (GHOST//WORKER · Registry v${CapabilityUpdatesEngine.CURRENT_REGISTRY_VERSION})। আমি যা করতে পারি:")
                appendLine("• অফলাইন লোকাল চ্যাট (Qwen2.5-1.5B) ও কনফার্মড মেমোরি")
                appendLine("• ডিভাইস তথ্য (মডেল, তারিখ, সময়, বাংলা তারিখ, ব্যাটারি হেলথ, স্টোরেজ, RAM, সেন্সর, নামাজের সময়)")
                appendLine("• টর্চ/SOS, অ্যাপ খোলা, অ্যালার্ম, টাইমার, রিমাইন্ডার")
                appendLine("• নোট, টু-ডু, খরচ হিসাব (৳), হ্যাবিট, ক্যালকুলেটর ও ক্লিপবোর্ড")
                appendLine("• ফাইল ইন্টেলিজেন্স: Storage X-ray, স্মার্ট রিনেম প্রিভিউ, ডুপ্লিকেট, ভাষা-ভিত্তিক গান, APK ফাইন্ডার (অনুমোদন+রিসিট)")
                appendLine("• Sandbox Terminal ও $skillCount টি স্কিল (প্রপোজাল + অ্যাপ্রুভাল + রোলব্যাক)")
                appendLine("• অ্যাপ অটোমেশন: ${if (accessibilityEnabled) "চালু (Accessibility ON)" else "অনুমতি প্রয়োজন (Accessibility OFF)"}")
                appendLine("• অনলাইন সার্চ: ${if (onlineModeEnabled) "চালু (ON)" else "বন্ধ (OFF)"}")
                appendLine("• ভয়েস TTS ও পুশ-টু-টক (ডিভাইস সাপেক্ষ)")
                appendLine()
                append("যা পারি না: ")
                if (!onlineModeEnabled) append("ওয়েব সার্চ/ইন্টারনেট (Online Search বন্ধ আছে), ")
                append("স্মার্ট-হোম কন্ট্রোল, অনুমতি ছাড়া কল/মেসেজ বা সাইলেন্ট সেল্ফ-রিরাইট।")
            }
            "banglish" -> buildString {
                appendLine("Ami Jarvis (GHOST//WORKER · Registry v${CapabilityUpdatesEngine.CURRENT_REGISTRY_VERSION}). Ja korte pari:")
                appendLine("• Offline local chat (Qwen2.5-1.5B) & confirmed memory")
                appendLine("• Device facts: model, date/time, Bangla date, prayer times, battery, RAM, storage, sensors")
                appendLine("• Torch/SOS, open apps, alarm, timer, reminders")
                appendLine("• Calculator, units, notes, todo, expense tracker (taka), habits, clipboard")
                appendLine("• File intelligence: organize (approval+receipt), Storage X-ray, smart rename, duplicates, music playlists, APK finder")
                appendLine("• Sandbox Terminal & $skillCount skills (proposal+approval+rollback)")
                appendLine("• App Automation: ${if (accessibilityEnabled) "ACTIVE (Accessibility ON)" else "NEEDS PERMISSION (Accessibility OFF)"}")
                appendLine("• Online Search: ${if (onlineModeEnabled) "ON" else "OFF"}")
                appendLine("• Voice TTS & push-to-talk STT (device-dependent)")
                appendLine()
                append("Ja pari na: ")
                if (!onlineModeEnabled) append("web search/internet (Online Search OFF — CONFIG e ON kora jay), ")
                append("smart-home control, silent calls/messages, silent self-rewrite.")
            }
            else -> buildString {
                appendLine("I am Jarvis (GHOST//WORKER · Registry v${CapabilityUpdatesEngine.CURRENT_REGISTRY_VERSION}). What I CAN do:")
                appendLine("• Offline local chat (Qwen2.5-1.5B) & confirmed local memory")
                appendLine("• Real device facts: model, date/time, Bangla date, prayer times, battery health, storage, RAM, sensors")
                appendLine("• Torch/SOS, open apps, alarm/timer, local reminders")
                appendLine("• Productivity: calculator, unit converter, notes, to-do, taka expense tracker, habits, clipboard")
                appendLine("• File intelligence: SAF organize (approval + receipt), Storage X-ray, smart rename preview, SHA-256 duplicates, music language playlists, APK finder")
                appendLine("• Sandbox Terminal & $skillCount registered skill(s) (proposal + approval + rollback)")
                appendLine(autoLineEn)
                appendLine("• Voice TTS & push-to-talk STT (device-dependent)")
                if (onlineModeEnabled) appendLine(onlineLineEn)
                appendLine()
                append("Live toggles: Online Search=${if (onlineModeEnabled) "ON" else "OFF"} · App Automation=${if (accessibilityEnabled) "ACTIVE" else "NEEDS PERMISSION"}")
                appendLine()
                appendLine()
                append("What I CANNOT do:")
                if (!onlineModeEnabled) append("\n• Web search / internet browsing (Online Search is OFF in CONFIG)")
                append("\n• Smart-home device control (no integration)")
                append("\n• Sending messages or placing calls silently (only approval-gated intents)")
                append("\n• Silent core self-rewrite")
            }
        }
        return CapabilityAnswer(
            capabilityId = "overview",
            title = "CAPABILITY // REGISTRY v${CapabilityUpdatesEngine.CURRENT_REGISTRY_VERSION}",
            body = body,
            citation = "CapabilityRegistry v${CapabilityUpdatesEngine.CURRENT_REGISTRY_VERSION} ($readyModules/${activeCaps.size} modules ready · $activeToolsCount tools)",
            actions = listOf(
                CapabilityActionButton("Open Automation", "open_automation"),
                CapabilityActionButton("Open Capabilities", "open_capabilities"),
                CapabilityActionButton("Open Terminal", "open_terminal"),
                CapabilityActionButton("Show Skills", "open_skills"),
            ),
        )
    }

    private fun normalizeTypos(input: String): String {
        return input
            .replace("what you can di", "what can you do")
            .replace("what u can do", "what can you do")
            .replace(Regex("\\burself\\b"), "yourself")
            .replace(Regex("\\byurself\\b"), "yourself")
            .replace("your self", "yourself")
            .replace("serch", "search")
            .replace("intrnet", "internet")
            .replace("skil ", "skill ")
            .replace("fev ", "favourite ")
            .replace("fav ", "favourite ")
            .replace("kno ", "why ")
    }

    private fun containsAny(haystack: String, vararg needles: String): Boolean =
        needles.any { haystack.contains(it) }
}
