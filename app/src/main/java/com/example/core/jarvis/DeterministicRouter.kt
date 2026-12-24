package com.example.core.jarvis

import java.util.Locale

data class DeterministicRoute(
    val tool: String,
    val arg: String = "",
    val secondaryArg: String = "",
    val matchedLanguage: String = "en",
)

/**
 * Deterministic-first command router supporting English, Bangla (বাংলা), and Banglish.
 * Executes device facts, controls, skills pack, file intelligence, and memory commands
 * instantaneously with zero LLM latency.
 */
object DeterministicRouter {

    private val alarmTimeRegex = Regex("(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm|টা|ta)?", RegexOption.IGNORE_CASE)
    private val timerRegex = Regex("(\\d+)\\s*(s|sec|secs|second|seconds|m|min|mins|minute|minutes|h|hr|hour|hours|মিনিট|সেকেন্ড|ঘন্টা)", RegexOption.IGNORE_CASE)
    private val calcPrefixRegex = Regex("^(?:calc|calculate|math|solve|হিসাব)\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val pureMathRegex = Regex("^[\\d\\s+\\-*/^().%×÷]+$")
    private val unitConvertRegex = Regex("^(?:convert\\s+)?([0-9]+(?:\\.[0-9]+)?)\\s*([a-zA-Z°]+)\\s+(?:to|in|=)\\s*([a-zA-Z°]+)$", RegexOption.IGNORE_CASE)
    private val expenseAddRegex = Regex("^(?:expense|spent|khroch|khoroch|খরচ)(?:\\s+add)?\\s+([0-9]+(?:\\.[0-9]+)?)\\s*(?:tk|taka|bdt|৳)?\\s*(.*)$", RegexOption.IGNORE_CASE)
    private val todoAddRegex = Regex("^(?:todo|to-do|task)(?:\\s+add)?:?\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val todoDoneRegex = Regex("^(?:todo|task)\\s+done\\s+(\\d+)$", RegexOption.IGNORE_CASE)
    private val habitAddRegex = Regex("^(?:habit\\s+add|add\\s+habit):?\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val habitDoneRegex = Regex("^(?:habit\\s+done|done\\s+habit):?\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val noteAddRegex = Regex("^(?:note\\s+add|add\\s+note|save\\s+note|note):\\s*(.+)$", RegexOption.IGNORE_CASE)
    private val noteSearchRegex = Regex("^(?:search\\s+notes?|find\\s+notes?)\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val callRegex = Regex("^(?:call|dial|কল\\s+করো)\\s+([+0-9\\s-]{3,20})$", RegexOption.IGNORE_CASE)
    private val smsRegex = Regex("^(?:sms|text|message)\\s+([+0-9\\-]{3,16})\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val shareRegex = Regex("^(?:share)\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val clipSaveRegex = Regex("^(?:clipboard\\s+save|clip\\s+save)\\s+(.+)$", RegexOption.IGNORE_CASE)

    fun route(rawInput: String): DeterministicRoute? {
        val text = rawInput.trim()
        if (text.isBlank()) return null
        val lower = text.lowercase(Locale.US)
        val lang = detectLanguage(text)

        // 0. Real Device Facts (never hardcoded; resolved at runtime from Build / LocalDate / StatFs / BatteryManager)
        if (containsAny(
                lower,
                "device model", "phone model", "what phone", "which phone", "mobile model",
                "model ki", "phone er model", "kon phone", "my phone model",
            ) || containsAny(text, "কোন ফোন", "ফোনের মডেল")
        ) {
            return DeterministicRoute("device_model", "", matchedLanguage = lang)
        }

        if (containsAny(lower, "android version", "os version", "sdk version") ||
            containsAny(text, "অ্যান্ড্রয়েড ভার্সন", "অ্যান্ড্রয়েড ভার্সন")
        ) {
            return DeterministicRoute("android_version", "", matchedLanguage = lang)
        }

        if (containsAny(lower, "app version", "ghost worker version", "ghostworker version") ||
            containsAny(text, "অ্যাপ ভার্সন", "কোন ভার্সন")
        ) {
            return DeterministicRoute("app_version", "", matchedLanguage = lang)
        }

        if (containsAny(lower, "bangla date", "bengali date", "ajker bangla tarikh") ||
            containsAny(text, "বাংলা তারিখ")
        ) {
            return DeterministicRoute("bangla_date", "", matchedLanguage = lang)
        }

        if (containsAny(
                lower,
                "today's date", "todays date", "current date", "what is the date", "what date is it",
                "ajker date", "ajker tarikh", "aj koto tarikh",
            ) || containsAny(text, "আজকের তারিখ", "কত তারিখ")
        ) {
            return DeterministicRoute("current_date", "", matchedLanguage = lang)
        }

        if (containsAny(lower, "day today", "what day is it", "today day", "aj ki bar") ||
            containsAny(text, "আজ কি বার", "আজ কী বার")
        ) {
            return DeterministicRoute("current_day", "", matchedLanguage = lang)
        }

        if (containsAny(
                lower,
                "time now", "current time", "what time is it", "what's the time", "whats the time",
                "ekhon koyta baje", "koyta baje", "somoy koto",
            ) || containsAny(text, "এখন কয়টা বাজে", "এখন কয়টা বাজে", "সময় কত", "সময় কত")
        ) {
            return DeterministicRoute("current_time", "", matchedLanguage = lang)
        }

        if (containsAny(lower, "world clock", "time in london", "time in new york", "time in tokyo", "time in dubai")) {
            return DeterministicRoute("world_clock", "", matchedLanguage = lang)
        }

        if (containsAny(lower, "prayer time", "namaz time", "namaj", "salah time", "fajr", "maghrib") ||
            containsAny(text, "নামাজের সময়", "নামাজের সময়")
        ) {
            return DeterministicRoute("prayer_times", "", matchedLanguage = lang)
        }

        // Identity & curiosity (kept here too for direct callers/tests like CapabilityHonestyTest)
        if (containsAny(lower, "tumi ke", "who are you", "what is your name", "what's your name", "tomar nam ki") ||
            containsAny(text, "তোমার নাম কী", "তোমার নাম কি", "তুমি কে", "জার্ভিস কে")
        ) {
            return DeterministicRoute("assistant_identity", "", matchedLanguage = lang)
        }
        if (containsAny(lower, "ask me questions", "curiosity", "ask question", "kicchu jiggesh koro", "kichu jiggesh karo")) {
            return DeterministicRoute("curiosity_ask", "", matchedLanguage = lang)
        }

        // 1. Torch / Flashlight / SOS strobe
        if (containsAny(lower, "torch", "flashlight", "টর্চ", "ফ্ল্যাশলাইট", "লাইট")) {
            val isSos = containsAny(lower, "sos", "strobe", "blink")
            val turnOff = containsAny(lower, "off", "stop", "close", "বন্ধ", "অফ", "bondho", "niva")
            val turnOn = containsAny(lower, "on", "start", "open", "জ্বালাও", "চালু", "অন", "jalao", "chalu", "kholo")
            if (isSos) return DeterministicRoute("torch", "sos", matchedLanguage = lang)
            if (turnOff && !turnOn) return DeterministicRoute("torch", "off", matchedLanguage = lang)
            if (turnOn && !turnOff) return DeterministicRoute("torch", "on", matchedLanguage = lang)
            return DeterministicRoute("torch", "toggle", matchedLanguage = lang)
        }

        // 2. Open installed app (skip compound app-task phrases which belong to APP_AUTOMATION)
        if (!AppAutomationEngine.isCompoundAppTask(text)) {
            val openEn = Regex("^(?:open|launch|start)\\s+(.+)$", RegexOption.IGNORE_CASE).find(text)
            if (openEn != null) {
                val app = openEn.groupValues[1].trim().removeSuffix(".")
                if (app.isNotBlank() && !containsAny(app.lowercase(Locale.US), "model", "brain", "files", "download", "downloads", "folder", "terminal", "automation")) {
                    return DeterministicRoute("open_app", app, matchedLanguage = lang)
                }
            }
            val openBn = Regex("^(.+?)\\s+(?:খোলো|খুলে দাও|ওপেন করো|kholo|open koro)$", RegexOption.IGNORE_CASE).find(text)
            if (openBn != null) {
                val app = openBn.groupValues[1].trim()
                if (app.isNotBlank()) return DeterministicRoute("open_app", app, matchedLanguage = lang)
            }
        }

        // 3. Alarm & Timer
        if (containsAny(lower, "timer", "টাইমার")) {
            val norm = banglaDigitsToAscii(text)
            val m = timerRegex.find(norm)
            if (m != null) {
                val n = m.groupValues[1].toIntOrNull() ?: 60
                val unit = m.groupValues[2].lowercase(Locale.US)
                val secs = when {
                    unit.startsWith("h") || unit.contains("ঘন্টা") -> n * 3600
                    unit.startsWith("m") || unit.contains("মিনিট") -> n * 60
                    else -> n
                }.coerceIn(1, 86400)
                return DeterministicRoute("set_timer", secs.toString(), text.take(40), matchedLanguage = lang)
            }
        }

        if (containsAny(lower, "alarm", "অ্যালার্ম", "এলার্ম", "ঘড়ি")) {
            val normalized = banglaDigitsToAscii(text)
            val m = alarmTimeRegex.find(normalized)
            if (m != null) {
                var hour = m.groupValues[1].toIntOrNull() ?: 7
                val min = (m.groupValues[2].toIntOrNull() ?: 0).coerceIn(0, 59)
                val suffix = m.groupValues[3].lowercase(Locale.US)
                if (suffix == "pm" && hour in 1..11) hour += 12
                if (suffix == "am" && hour == 12) hour = 0
                hour = hour.coerceIn(0, 23)
                val hhmm = String.format(Locale.US, "%02d:%02d", hour, min)
                return DeterministicRoute("set_alarm", hhmm, text.take(40), matchedLanguage = lang)
            }
        }

        // 4. Reminder
        val remindEn = Regex("^(?:remind me(?: to)?|set reminder(?: for)?)\\s+(.+)$", RegexOption.IGNORE_CASE).find(text)
        if (remindEn != null) {
            val item = remindEn.groupValues[1].trim().removeSuffix(".")
            if (item.isNotBlank()) return DeterministicRoute("set_reminder", item, matchedLanguage = lang)
        }
        if (containsAny(text, "মনে করিয়ে দাও", "রিমাইন্ডার") || containsAny(lower, "mone koriye dao", "reminder dao")) {
            val cleaned = text
                .replace("মনে করিয়ে দাও", "")
                .replace("রিমাইন্ডার", "")
                .replace("mone koriye dao", "", ignoreCase = true)
                .replace("reminder dao", "", ignoreCase = true)
                .trim()
            if (cleaned.isNotBlank()) return DeterministicRoute("set_reminder", cleaned, matchedLanguage = lang)
        }

        // 5. Productivity Pack: Notes, To-do, Expense Tracker, Habits, Clipboard, Calculator, Unit Converter
        noteAddRegex.find(text)?.let {
            return DeterministicRoute("note_add", it.groupValues[1].trim(), matchedLanguage = lang)
        }
        noteSearchRegex.find(text)?.let {
            return DeterministicRoute("note_search", it.groupValues[1].trim(), matchedLanguage = lang)
        }
        if (lower in setOf("notes", "show notes", "my notes", "list notes")) {
            return DeterministicRoute("note_list", "", matchedLanguage = lang)
        }

        todoDoneRegex.find(text)?.let {
            return DeterministicRoute("todo_done", it.groupValues[1].trim(), matchedLanguage = lang)
        }
        todoAddRegex.find(text)?.let {
            return DeterministicRoute("todo_add", it.groupValues[1].trim(), matchedLanguage = lang)
        }
        if (containsAny(lower, "show todo", "list todo", "my todo", "todo list", "my tasks", "show tasks")) {
            return DeterministicRoute("todo_list", "", matchedLanguage = lang)
        }

        if (containsAny(lower, "expense summary", "monthly expense", "khoroch er hisab", "expense report", "total expense")) {
            return DeterministicRoute("expense_summary", "", matchedLanguage = lang)
        }
        expenseAddRegex.find(banglaDigitsToAscii(text))?.let { m ->
            val amt = m.groupValues[1].trim()
            val rest = m.groupValues[2].trim().ifBlank { "general" }
            return DeterministicRoute("expense_add", amt, rest, matchedLanguage = lang)
        }

        habitAddRegex.find(text)?.let {
            return DeterministicRoute("habit_add", it.groupValues[1].trim(), matchedLanguage = lang)
        }
        habitDoneRegex.find(text)?.let {
            return DeterministicRoute("habit_done", it.groupValues[1].trim(), matchedLanguage = lang)
        }
        if (containsAny(lower, "show habits", "habit list", "my habits", "habits")) {
            return DeterministicRoute("habit_list", "", matchedLanguage = lang)
        }

        clipSaveRegex.find(text)?.let {
            return DeterministicRoute("clipboard_save", it.groupValues[1].trim(), matchedLanguage = lang)
        }
        if (containsAny(lower, "clipboard recall", "show clipboard", "saved clipboard", "clip list")) {
            return DeterministicRoute("clipboard_recall", "", matchedLanguage = lang)
        }

        unitConvertRegex.find(text)?.let { m ->
            return DeterministicRoute("unit_convert", "${m.groupValues[1]} ${m.groupValues[2]} to ${m.groupValues[3]}", matchedLanguage = lang)
        }
        calcPrefixRegex.find(text)?.let { m ->
            return DeterministicRoute("calculator", m.groupValues[1].trim(), matchedLanguage = lang)
        }
        if (text.length >= 3 && pureMathRegex.matches(text) && text.any { it in "+-*/^×÷%" }) {
            return DeterministicRoute("calculator", text, matchedLanguage = lang)
        }

        // Phone intents (always approval-gated / chooser)
        callRegex.find(text)?.let {
            return DeterministicRoute("dial_intent", it.groupValues[1].trim(), matchedLanguage = lang)
        }
        smsRegex.find(text)?.let {
            return DeterministicRoute("sms_intent", it.groupValues[1].trim(), it.groupValues[2].trim(), matchedLanguage = lang)
        }
        shareRegex.find(text)?.let {
            return DeterministicRoute("share_intent", it.groupValues[1].trim(), matchedLanguage = lang)
        }
        if (containsAny(lower, "create calendar", "add calendar event", "calendar event")) {
            return DeterministicRoute("calendar_intent", text, matchedLanguage = lang)
        }

        // 6. Save explicit memory ("remember that X" / "মনে রাখো X")
        val rememberEn = Regex("^(?:remember(?: that)?|save memory|note that)\\s+(.+)$", RegexOption.IGNORE_CASE).find(text)
        if (rememberEn != null) {
            val fact = rememberEn.groupValues[1].trim().removeSuffix(".")
            if (fact.isNotBlank()) return DeterministicRoute("create_note", fact, "PREFERENCE", matchedLanguage = lang)
        }
        if (containsAny(text, "মনে রাখো", "সেভ রাখো") || containsAny(lower, "mone rakho")) {
            val fact = text
                .replace("মনে রাখো", "")
                .replace("সেভ রাখো", "")
                .replace("mone rakho", "", ignoreCase = true)
                .trim()
            if (fact.isNotBlank()) return DeterministicRoute("create_note", fact, "PREFERENCE", matchedLanguage = lang)
        }

        // 7. Recall memory
        if (containsAny(lower, "what is my name", "what's my name", "whats my name", "amar nam ki", "amar name ki") ||
            containsAny(text, "আমার নাম কী", "আমার নাম কি")
        ) {
            return DeterministicRoute("recall_memory", "owner_name", matchedLanguage = lang)
        }
        if (containsAny(lower, "what do you remember", "recall memory", "my preference", "know about me", "amar somporke") ||
            containsAny(text, "আমার সম্পর্কে কী জানো", "আমার সম্পর্কে কি জানো", "কী মনে আছে", "মেমোরি দেখাও")
        ) {
            return DeterministicRoute("recall_memory", "", matchedLanguage = lang)
        }

        // 8. Battery Health & Sensors
        if (containsAny(lower, "battery health", "battery temp", "battery voltage", "battery detail")) {
            return DeterministicRoute("battery_health", "", matchedLanguage = lang)
        }
        if (containsAny(lower, "compass", "sensor readout", "sensors", "light sensor")) {
            return DeterministicRoute("sensor_readout", "", matchedLanguage = lang)
        }

        // 9. Battery / Device status
        if (containsAny(lower, "battery", "device status", "system status", "ram status", "ram koto", "charge koto", "charge কত") ||
            containsAny(text, "ব্যাটারি", "র‍্যাম", "ডিভাইস স্ট্যাটাস", "চার্জ কত")
        ) {
            return DeterministicRoute("device_status", "", matchedLanguage = lang)
        }

        // 10. File Intelligence: Storage X-ray, Smart Rename, Music Playlist, APK Finder
        if (containsAny(lower, "storage x-ray", "storage xray", "xray storage", "clutter report", "biggest files", "empty folders")) {
            return DeterministicRoute("storage_xray", "", matchedLanguage = lang)
        }
        if (containsAny(lower, "smart rename", "clean filenames", "rename preview", "messy filenames")) {
            return DeterministicRoute("smart_rename", "", matchedLanguage = lang)
        }
        if (containsAny(lower, "music playlist", "bangla playlist", "playlist by language", "song playlist", "hindi playlist")) {
            return DeterministicRoute("music_playlist", text, matchedLanguage = lang)
        }
        if (containsAny(lower, "apk finder", "find apk", "old apk", "apk cleanup")) {
            return DeterministicRoute("apk_finder", "", matchedLanguage = lang)
        }

        // 11. Storage report
        if (containsAny(lower, "storage", "free space", "disk space", "jayga koto", "storage koto") ||
            containsAny(text, "স্টোরেজ", "জায়গা কত", "ফাঁকা জায়গা")
        ) {
            return DeterministicRoute("storage_report", "", matchedLanguage = lang)
        }

        // 12. Duplicate report
        if (containsAny(lower, "duplicate", "dupes", "same file") || containsAny(text, "ডুপ্লিকেট", "একই ফাইল")) {
            val scope = if (containsAny(lower, "image", "photo", "pic") || containsAny(text, "ছবি", "ইমেজ")) "images" else "all"
            return DeterministicRoute("duplicate_report", scope, matchedLanguage = lang)
        }

        // 13. Volume / Brightness guidance
        if (containsAny(lower, "volume", "sound", "brightness", "bright", "সাউন্ড", "ভলিউম", "আলো", "ব্রাইটনেস")) {
            val mode = when {
                containsAny(lower, "brightness", "bright", "আলো", "ব্রাইটনেস") -> "brightness"
                containsAny(lower, "up", "increase", "বাড়াও", "barao") -> "volume_up"
                containsAny(lower, "down", "decrease", "lower", "কমাও", "komao") -> "volume_down"
                containsAny(lower, "mute", "silent", "মিউট") -> "volume_mute"
                else -> "volume_status"
            }
            return DeterministicRoute("device_guidance", mode, matchedLanguage = lang)
        }

        // 14. Daily Brief / Health / Reflection
        if (containsAny(lower, "daily brief", "morning brief", "brief me", "today brief", "ajker report") ||
            containsAny(text, "আজকের রিপোর্ট", "ডেইলি ব্রিফ")
        ) {
            return DeterministicRoute("daily_brief", "", matchedLanguage = lang)
        }
        if (containsAny(lower, "health check", "self care", "self-care", "diagnostics") ||
            containsAny(text, "হেলথ চেক", "সেল্ফ কেয়ার", "স্বাস্থ্য")
        ) {
            return DeterministicRoute("health_check", "", matchedLanguage = lang)
        }
        if (containsAny(lower, "reflect", "self report", "self-report") ||
            containsAny(text, "নিজেকে বিশ্লেষণ", "সেল্ফ রিপোর্ট")
        ) {
            return DeterministicRoute("reflect_now", "", matchedLanguage = lang)
        }

        // 15. Search files
        val searchEn = Regex("^(?:search(?: for)?|find(?: file| files| document| documents)?(?: containing)?)\\s+(.+)$", RegexOption.IGNORE_CASE).find(text)
        if (searchEn != null) {
            val q = searchEn.groupValues[1].trim().removeSuffix(".")
            if (q.isNotBlank() && !containsAny(q.lowercase(Locale.US), "duplicate", "dupes", "apk")) {
                return DeterministicRoute("search_files", q, matchedLanguage = lang)
            }
        }
        if (containsAny(text, "খুঁজো", "ফাইল খুঁজো") || containsAny(lower, "khujo", "khuje dao")) {
            val q = text
                .replace("ফাইল খুঁজো", "")
                .replace("খুঁজো", "")
                .replace("khuje dao", "", ignoreCase = true)
                .replace("khujo", "", ignoreCase = true)
                .trim()
            if (q.isNotBlank()) return DeterministicRoute("search_files", q, matchedLanguage = lang)
        }

        // 16. Explicit sandbox terminal prefix ("open terminal", "terminal ls", "sh ls", "term pwd", bare "ls"/"pwd"/"env")
        if (containsAny(lower, "open terminal", "show terminal", "launch terminal", "terminal kholo", "টার্মিনাল খোলো")) {
            return DeterministicRoute("open_terminal", "", matchedLanguage = lang)
        }
        if (lower.startsWith("terminal ") || lower.startsWith("sh ") || lower.startsWith("term ") || lower in setOf("ls", "pwd", "env")) {
            val cmd = if (lower.startsWith("terminal ") || lower.startsWith("sh ") || lower.startsWith("term ")) {
                text.substringAfter(' ').trim()
            } else text
            return DeterministicRoute("terminal_command", cmd, matchedLanguage = lang)
        }

        return null
    }

    fun detectLanguage(text: String): String {
        if (text.any { it in '\u0980'..'\u09FF' }) return "bn"
        val lower = text.lowercase(Locale.US)
        val banglishWords = setOf(
            "koto", "kholo", "jalao", "bondho", "khujo", "khuje", "amar", "mone", "rakho",
            "dao", "barao", "komao", "ajker", "khobor", "kemon", "acho", "achen", "valo",
            "bhalo", "tumi", "tomar", "rajdhani", "koro", "korcho", "dhonnobad", "nam",
            "paro", "korte", "apni", "obostha", "achi", "ekhon", "koyta", "baje", "tarikh",
            "kno", "keno", "shokh", "gach", "jano", "somporke", "kon", "proshno", "khoroch",
        )
        val tokens = lower.split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }
        if (tokens.any { it in banglishWords }) return "banglish"
        if (tokens.contains("ki") && tokens.any { it in setOf("er", "hocche", "korbo", "somporke", "tai", "na", "bar") }) return "banglish"
        return "en"
    }

    private fun containsAny(haystack: String, vararg needles: String): Boolean =
        needles.any { haystack.contains(it) }

    private fun banglaDigitsToAscii(s: String): String {
        val sb = StringBuilder(s.length)
        for (ch in s) {
            if (ch in '০'..'৯') sb.append(('0'.code + (ch.code - '০'.code)).toChar())
            else sb.append(ch)
        }
        return sb.toString()
    }
}
