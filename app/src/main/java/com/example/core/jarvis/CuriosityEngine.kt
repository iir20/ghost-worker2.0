package com.example.core.jarvis

import com.example.data.local.database.JarvisMemoryEntity
import com.example.domain.model.CuriosityQuestion
import com.example.domain.model.JarvisMemoryCategory
import java.util.Locale

data class ExtractedPersonalFact(
    val key: String,
    val value: String,
    val category: JarvisMemoryCategory,
)

/**
 * Warm, non-intrusive curiosity engine that learns owner preferences & life facts
 * one question at a time, skips already-known topics, and extracts facts stated in chat.
 */
object CuriosityEngine {

    // Core 5 onboarding topics kept intact for backward compatibility with CuriosityCoreTest
    private val coreQuestions = listOf(
        CuriosityQuestion(
            memoryKey = "preferred_language",
            category = JarvisMemoryCategory.PREFERENCE,
            promptEn = "Which reply language do you prefer by default?",
            promptBn = "আপনি ডিফল্টভাবে কোন ভাষায় উত্তর পছন্দ করেন?",
            quickOptions = listOf("English", "বাংলা (Bangla)", "Banglish"),
        ),
        CuriosityQuestion(
            memoryKey = "primary_focus",
            category = JarvisMemoryCategory.PROJECT,
            promptEn = "What main project or goal should I prioritize helping you with?",
            promptBn = "কোন মূল প্রজেক্ট বা কাজে আমি সবচেয়ে বেশি সাহায্য করবো?",
            quickOptions = listOf("Coding / Dev", "Content / YouTube", "Study / Notes", "File Organization"),
        ),
        CuriosityQuestion(
            memoryKey = "brief_priority",
            category = JarvisMemoryCategory.PREFERENCE,
            promptEn = "What matters most in your Daily Brief?",
            promptBn = "ডেইলি ব্রিফে কোন তথ্যটি আপনার কাছে সবচেয়ে জরুরি?",
            quickOptions = listOf("Approvals", "Battery & RAM", "Storage & Dupes", "Reminders"),
        ),
        CuriosityQuestion(
            memoryKey = "owner_name",
            category = JarvisMemoryCategory.PERSON,
            promptEn = "What name would you like me to call you?",
            promptBn = "আমি আপনাকে কী নামে ডাকবো?",
            quickOptions = emptyList(),
        ),
        CuriosityQuestion(
            memoryKey = "work_style",
            category = JarvisMemoryCategory.PREFERENCE,
            promptEn = "Should my replies be short bullet summaries or detailed explanations?",
            promptBn = "উত্তরগুলো সংক্ষিপ্ত বুলেট আকারে নাকি বিস্তারিত হলে ভালো হয়?",
            quickOptions = listOf("Short & crisp", "Detailed"),
        ),
    )

    // Deep profile topics for interactive Curiosity Flow (Addendums 5 & 6)
    val deepProfileQuestions = listOf(
        CuriosityQuestion(
            memoryKey = "city",
            category = JarvisMemoryCategory.FACT,
            promptEn = "Which city do you live in right now?",
            promptBn = "আপনি এখন কোন শহরে থাকেন?",
        ),
        CuriosityQuestion(
            memoryKey = "hobby",
            category = JarvisMemoryCategory.PREFERENCE,
            promptEn = "What is your favourite hobby when you have free time?",
            promptBn = "অবসর সময়ে আপনার সবচেয়ে প্রিয় শখ কী?",
        ),
        CuriosityQuestion(
            memoryKey = "plants_garden",
            category = JarvisMemoryCategory.FACT,
            promptEn = "Do you keep any plants or a garden? Which plant is your favourite?",
            promptBn = "আপনার কি কোনো গাছ বা বাগান আছে? কোন গাছটি আপনার সবচেয়ে প্রিয়?",
        ),
        CuriosityQuestion(
            memoryKey = "favourite_books",
            category = JarvisMemoryCategory.PREFERENCE,
            promptEn = "Who is your favourite writer or what book do you love?",
            promptBn = "আপনার প্রিয় লেখক বা প্রিয় বই কোনটি?",
        ),
        CuriosityQuestion(
            memoryKey = "music_taste",
            category = JarvisMemoryCategory.PREFERENCE,
            promptEn = "What kind of music do you enjoy most (Bangla, Hindi, English, lo-fi)?",
            promptBn = "আপনি কোন ধরনের গান বেশি পছন্দ করেন (বাংলা, হিন্দি, ইংলিশ)?",
        ),
        CuriosityQuestion(
            memoryKey = "daily_routine",
            category = JarvisMemoryCategory.FACT,
            promptEn = "What does a normal day look like for you — morning person or night owl?",
            promptBn = "আপনার দৈনন্দিন রুটিন কেমন — সকালে কাজ করেন নাকি রাতে?",
        ),
        CuriosityQuestion(
            memoryKey = "work_study",
            category = JarvisMemoryCategory.PROJECT,
            promptEn = "What do you study or work on day-to-day?",
            promptBn = "আপনি বর্তমানে কী পড়াশোনা বা কাজ করছেন?",
        ),
        CuriosityQuestion(
            memoryKey = "dreams_goals",
            category = JarvisMemoryCategory.PROJECT,
            promptEn = "What big goal or dream are you working toward this year?",
            promptBn = "এই বছর আপনার বড় কোন লক্ষ্য বা স্বপ্ন পূরণের চেষ্টা করছেন?",
        ),
        CuriosityQuestion(
            memoryKey = "food",
            category = JarvisMemoryCategory.PREFERENCE,
            promptEn = "What is your favourite comfort food or drink?",
            promptBn = "আপনার সবচেয়ে প্রিয় খাবার বা পানীয় কী?",
        ),
        CuriosityQuestion(
            memoryKey = "places",
            category = JarvisMemoryCategory.PREFERENCE,
            promptEn = "What is your favourite place to visit or relax?",
            promptBn = "ঘুরতে যাওয়ার বা আরামের জন্য আপনার সবচেয়ে প্রিয় জায়গা কোনটি?",
        ),
        CuriosityQuestion(
            memoryKey = "family",
            category = JarvisMemoryCategory.PERSON,
            promptEn = "Anyone in your family or close circle I should know about (only if you want)?",
            promptBn = "আপনার পরিবার বা কাছের কেউ সম্পর্কে কি কিছু মনে রাখতে চান (ঐচ্ছিক)?",
        ),
        CuriosityQuestion(
            memoryKey = "dislikes",
            category = JarvisMemoryCategory.PREFERENCE,
            promptEn = "Is there anything that annoys you or that you want me to avoid?",
            promptBn = "এমন কোনো কিছু আছে যা আপনি পছন্দ করেন না বা আমি এড়িয়ে চলবো?",
        ),
    )

    val allQuestions: List<CuriosityQuestion> = coreQuestions + deepProfileQuestions

    fun nextQuestion(knownMemoryKeys: Set<String>, skippedKeys: Set<String>): CuriosityQuestion? {
        return coreQuestions.firstOrNull { q ->
            q.memoryKey !in knownMemoryKeys && q.memoryKey !in skippedKeys
        }
    }

    /** Picks ONE unknown profile topic, always skipping known name/keys. */
    fun nextDeepQuestion(knownMemoryKeys: Set<String>, skippedKeys: Set<String>): CuriosityQuestion? {
        return allQuestions.firstOrNull { q ->
            q.memoryKey !in knownMemoryKeys && q.memoryKey !in skippedKeys
        }
    }

    /** Builds a warm contextual prompt that references already-known facts without re-asking them. */
    fun formatContextualPrompt(
        question: CuriosityQuestion,
        memories: List<JarvisMemoryEntity>,
        lang: String,
    ): String {
        val memMap = memories.associateBy({ it.memoryKey }, { it.value })
        val hobby = memMap["hobby"]
        val name = memMap["owner_name"] ?: memMap["owner_full_name"]

        if (question.memoryKey == "plants_garden" && !hobby.isNullOrBlank() && hobby.contains("garden", ignoreCase = true)) {
            return when (lang) {
                "bn" -> "$hobby ভালো লাগে জানি — আপনার কোন গাছটি সবচেয়ে প্রিয়?"
                "banglish" -> "$hobby bhalo lage jani — kon gach ta sobcheye priyo?"
                else -> "I know you love $hobby — which plant is your favourite?"
            }
        }
        val prefix = if (!name.isNullOrBlank() && lang == "banglish") "$name, " else ""
        return when (lang) {
            "bn" -> question.promptBn
            "banglish" -> "$prefix${question.promptEn}"
            else -> question.promptEn
        }
    }

    /** Automatically extracts personal facts stated naturally in chat (hobby, plants, city, food, etc.). */
    fun extractPersonalFact(rawInput: String): ExtractedPersonalFact? {
        val text = rawInput.trim()
        if (text.isBlank() || text.endsWith("?")) return null
        val lower = text.lowercase(Locale.US)
        if (containsAny(lower, "what is", "what are", "who is", "tell me", "ki ", "koto")) return null

        val patterns = listOf(
            Triple("hobby", JarvisMemoryCategory.PREFERENCE, listOf(
                Regex("(?:my\\s+(?:fav(?:ourite|orite|)?|fev)\\s+hobb(?:y|ies)\\s+(?:is|are)|my\\s+hobb(?:y|ies)\\s+(?:is|are))\\s+(.+?)[.!]?$", RegexOption.IGNORE_CASE),
                Regex("(?:amar\\s+(?:priyo\\s+)?shokh|আমার\\s+(?:প্রিয়\\s+|প্রিয়\\s+)?শখ)\\s+(?:holo\\s+|is\\s+|হলো\\s+)?(.+?)[।.!]?$", RegexOption.IGNORE_CASE),
            )),
            Triple("plants_garden", JarvisMemoryCategory.FACT, listOf(
                Regex("(?:my\\s+plants\\s+(?:are|include)|i\\s+have\\s+plants\\s+like|i\\s+grow)\\s+(.+?)[.!]?$", RegexOption.IGNORE_CASE),
                Regex("(?:amar\\s+gach|আমার\\s+গাছ)\\s+(?:holo\\s+|হলো\\s+)?(.+?)[।.!]?$", RegexOption.IGNORE_CASE),
            )),
            Triple("city", JarvisMemoryCategory.FACT, listOf(
                Regex("(?:i\\s+live\\s+in|my\\s+city\\s+is|i'm\\s+from|i\\s+am\\s+from)\\s+([\\p{L}0-9 ,.-]{2,40})[.!]?$", RegexOption.IGNORE_CASE),
                Regex("(?:ami\\s+thaki|amar\\s+basha|আমি\\s+থাকি)\\s+([\\p{L}0-9 ,.-]{2,40})[।.!]?$", RegexOption.IGNORE_CASE),
            )),
            Triple("favourite_books", JarvisMemoryCategory.PREFERENCE, listOf(
                Regex("(?:my\\s+(?:fav(?:ourite|orite)?|fev)\\s+(?:book|writer|author)\\s+is)\\s+(.+?)[.!]?$", RegexOption.IGNORE_CASE),
            )),
            Triple("music_taste", JarvisMemoryCategory.PREFERENCE, listOf(
                Regex("(?:i\\s+(?:like|love)\\s+listening\\s+to|my\\s+(?:fav(?:ourite|orite)?|fev)\\s+music\\s+is)\\s+(.+?)[.!]?$", RegexOption.IGNORE_CASE),
            )),
            Triple("food", JarvisMemoryCategory.PREFERENCE, listOf(
                Regex("(?:my\\s+(?:fav(?:ourite|orite)?|fev)\\s+(?:food|drink)\\s+is)\\s+(.+?)[.!]?$", RegexOption.IGNORE_CASE),
            )),
            Triple("likes", JarvisMemoryCategory.PREFERENCE, listOf(
                Regex("(?:ami\\s+)(.+?)\\s+(?:bhalobashi|valobashi|pochondo kori)[.!]?$", RegexOption.IGNORE_CASE),
                Regex("(?:আমি\\s+)(.+?)\\s+(?:ভালোবাসি|ভালবাসি|পছন্দ করি)[।.!]?$", RegexOption.IGNORE_CASE),
            )),
        )

        for ((key, cat, regexList) in patterns) {
            for (r in regexList) {
                val m = r.find(text)
                if (m != null) {
                    val v = m.groupValues[1].trim()
                    if (v.length in 2..120) {
                        return ExtractedPersonalFact(key, v, cat)
                    }
                }
            }
        }
        return null
    }

    /** Detects recall questions for specific personal profile topics. */
    fun detectRecallTopicKey(rawInput: String): String? {
        val lower = rawInput.trim().lowercase(Locale.US)
        return when {
            containsAny(lower, "what is my hobby", "what are my hobbies", "my fev hobb", "my fav hobb", "my favourite hobb", "my favorite hobb", "amar shokh ki", "আমার শখ কি", "আমার শখ কী") -> "hobby"
            containsAny(lower, "my plants", "what plants", "kon gach", "amar gach", "আমার গাছ") -> "plants_garden"
            containsAny(lower, "where do i live", "my city", "ami kothay thaki", "আমি কোথায় থাকি", "আমি কোথায় থাকি") -> "city"
            containsAny(lower, "my favourite book", "my favorite book", "my favourite writer", "priyo lekhok", "priyo boi") -> "favourite_books"
            containsAny(lower, "my music taste", "what music do i like") -> "music_taste"
            containsAny(lower, "my favourite food", "my favorite food", "amar priyo khabar") -> "food"
            else -> null
        }
    }

    /** Builds a truthful profile summary from saved memories only, admitting unknown topics. */
    fun buildProfileSummary(memories: List<JarvisMemoryEntity>, lang: String): String {
        val saved = memories.filter { it.value.isNotBlank() }
        val knownKeys = saved.map { it.memoryKey }.toSet()
        val unknownLabels = allQuestions
            .filter { it.memoryKey !in knownKeys && it.memoryKey !in setOf("preferred_language", "brief_priority", "work_style", "primary_focus") }
            .map { it.memoryKey.replace('_', ' ') }
            .take(6)

        if (saved.isEmpty()) {
            return when (lang) {
                "bn" -> "আমি এখনো আপনার সম্পর্কে কিছু জানি না। \"amake proshno koro\" বললে আমি এক এক করে জেনে নেবো।"
                "banglish" -> "Ami ekhono tomar somporke kichu jani na. \"amake proshno koro\" bolo, ami ekta ekta kore jiggasha korbo."
                else -> "I don't know any personal facts about you yet. Say \"ask me questions\" and I'll learn one topic at a time."
            }
        }
        return buildString {
            appendLine(when (lang) {
                "bn" -> "মেমোরি থেকে যা জানি (${saved.size}):"
                "banglish" -> "Memory theke ja jani (${saved.size}):"
                else -> "What I know from confirmed memory (${saved.size}):"
            })
            saved.take(15).forEach { m ->
                appendLine("• ${m.memoryKey.replace('_', ' ')}: ${m.value} (${m.source})")
            }
            if (unknownLabels.isNotEmpty()) {
                appendLine()
                append(when (lang) {
                    "bn" -> "এখনো জানি না: ${unknownLabels.joinToString(", ")}।"
                    "banglish" -> "Ekhono jani na: ${unknownLabels.joinToString(", ")}."
                    else -> "Not yet known: ${unknownLabels.joinToString(", ")}."
                })
            }
        }.trim()
    }

    private fun containsAny(haystack: String, vararg needles: String): Boolean =
        needles.any { haystack.contains(it) }
}
