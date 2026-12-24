package com.example.core.jarvis

import android.content.Context
import android.os.Build
import com.example.BuildConfig
import com.example.core.common.Formatters
import com.example.data.local.database.ClipboardItemEntity
import com.example.data.local.database.CommandMessageEntity
import com.example.data.local.database.ExpenseEntity
import com.example.data.local.database.GhostDatabase
import com.example.data.local.database.HabitEntity
import com.example.data.local.database.IndexedFileEntity
import com.example.data.local.database.JarvisMemoryEntity
import com.example.data.local.database.MemoryNoteEntity
import com.example.data.local.database.PendingOperationEntity
import com.example.data.local.database.ReminderEntity
import com.example.data.local.database.SkillEntity
import com.example.data.local.database.SkillProposalEntity
import com.example.data.local.database.SkillVersionEntity
import com.example.data.local.database.TerminalLogEntity
import com.example.data.local.database.TodoItemEntity
import com.example.data.local.preferences.GhostPreferences
import com.example.domain.model.DailyBrief
import com.example.domain.model.DeviceHardwareSnapshot
import com.example.domain.model.DuplicateGroup
import com.example.domain.model.EngineType
import com.example.domain.model.HealthSnapshot
import com.example.domain.model.JarvisSandboxEntry
import com.example.domain.model.ModelRuntimeState
import com.example.domain.model.OperationStatus
import com.example.domain.model.OperationType
import com.example.domain.model.PermissionLevel
import com.example.domain.model.TruthEngine
import com.example.domain.model.TruthLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class JarvisCoordinator(
    private val context: Context,
    private val database: GhostDatabase,
    private val preferences: GhostPreferences,
) {
    val sandbox = SandboxWorkspace(context)
    val device = DeviceActionExecutor(context)
    val voice = VoiceBridge(context)

    private val memoryDao = database.jarvisMemoryDao()
    private val skillDao = database.skillDao()
    private val reportDao = database.selfReportDao()
    private val terminalDao = database.terminalLogDao()
    private val reminderDao = database.reminderDao()
    private val logDao = database.activityLogDao()
    private val opDao = database.operationDao()
    private val cmdDao = database.commandMessageDao()

    private val noteDao = database.memoryNoteDao()
    private val skillsPackDao = database.skillsPackDao()

    suspend fun ensureSeeded() = withContext(Dispatchers.IO) {
        SandboxWorkspace.ensureLayout(sandbox.rootDir)
        val existing = skillDao.getAll()
        if (existing.isEmpty()) {
            SkillEngine.starterSkills().forEach { starter ->
                val id = skillDao.upsert(starter)
                skillDao.insertVersion(
                    SkillVersionEntity(
                        skillId = id,
                        version = starter.version,
                        scriptContent = starter.scriptContent,
                        testSpecJson = starter.testSpecJson,
                        diffText = SkillEngine.generateUnifiedDiff("", starter.scriptContent, "skills/${starter.slug}/script.txt"),
                        testSummary = starter.lastTestSummary ?: "seeded",
                    )
                )
                SkillEngine.mirrorSkillToSandbox(sandbox.rootDir, starter)
            }
        } else {
            existing.forEach { SkillEngine.mirrorSkillToSandbox(sandbox.rootDir, it) }
        }
    }

    suspend fun tryDeterministicCommand(
        rawCommand: String,
        hardware: DeviceHardwareSnapshot,
        modelState: ModelRuntimeState,
        duplicateGroupCount: Int,
        duplicateWastedBytes: Long,
        fileCount: Int,
        overrideRoute: DeterministicRoute? = null,
        files: List<IndexedFileEntity> = emptyList(),
        duplicates: List<DuplicateGroup> = emptyList(),
        ownerName: String? = null,
        prayerLat: Double = 23.8103,
        prayerLon: Double = 90.4125,
        prayerLocationLabel: String = "Dhaka, BD",
    ): CommandMessageEntity? = withContext(Dispatchers.IO) {
        val route = overrideRoute ?: DeterministicRouter.route(rawCommand) ?: return@withContext null
        val isBn = route.matchedLanguage == "bn"
        val isBanglish = route.matchedLanguage == "banglish"
        val tz = TimeZone.getDefault()
        val nowDate = Date()
        val cal = Calendar.getInstance(tz).apply { time = nowDate }
        when (route.tool) {
            "device_model" -> {
                val mfr = Build.MANUFACTURER.orEmpty().replaceFirstChar { it.uppercase() }
                val model = Build.MODEL.orEmpty()
                val deviceCode = Build.DEVICE.orEmpty()
                val body = when {
                    isBn -> "আপনার ফোন: $mfr $model (codename: $deviceCode) · Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})।"
                    isBanglish -> "Tomar phone: $mfr $model (codename: $deviceCode) · Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})."
                    else -> "Device: $mfr $model (codename: $deviceCode) · Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})."
                }
                buildMsg(
                    title = "DEVICE MODEL",
                    body = body,
                    tool = "device_model",
                    truth = TruthLabel.VERIFIED,
                    citation = "android.os.Build (MANUFACTURER/MODEL/DEVICE)",
                    level = PermissionLevel.L0_READ,
                )
            }

            "android_version" -> {
                val body = "Android ${Build.VERSION.RELEASE} (API/SDK ${Build.VERSION.SDK_INT}) · Security patch: ${Build.VERSION.SECURITY_PATCH.ifBlank { "unknown" }}"
                buildMsg(
                    title = "ANDROID VERSION",
                    body = body,
                    tool = "android_version",
                    truth = TruthLabel.VERIFIED,
                    citation = "android.os.Build.VERSION",
                    level = PermissionLevel.L0_READ,
                )
            }

            "app_version" -> {
                buildMsg(
                    title = "APP VERSION",
                    body = "GHOST//WORKER v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                    tool = "app_version",
                    truth = TruthLabel.VERIFIED,
                    citation = "BuildConfig.VERSION_NAME",
                    level = PermissionLevel.L0_READ,
                )
            }

            "bangla_date" -> {
                val bnStr = SkillsPackEngine.toBanglaDate(cal, inBanglaScript = true)
                val enStr = SkillsPackEngine.toBanglaDate(cal, inBanglaScript = false)
                val body = if (isBn) "আজকের বাংলা তারিখ: $bnStr ($enStr)।"
                else "Today's Bangla date (Bongabdo): $enStr · $bnStr"
                buildMsg(
                    title = "BANGLA DATE",
                    body = body,
                    tool = "bangla_date",
                    truth = TruthLabel.VERIFIED,
                    citation = "SkillsPackEngine.toBanglaDate (${tz.id})",
                    level = PermissionLevel.L0_READ,
                )
            }

            "current_date" -> {
                val fmt = SimpleDateFormat("EEEE, d MMMM yyyy", Locale.US).apply { timeZone = tz }
                val dateEn = fmt.format(nowDate)
                val bnDate = SkillsPackEngine.toBanglaDate(cal, inBanglaScript = isBn)
                val body = when {
                    isBn -> "আজকের তারিখ: $dateEn ($bnDate) · টাইমজোন: ${tz.id}।"
                    isBanglish -> "Ajker tarikh: $dateEn ($bnDate) · timezone: ${tz.id}."
                    else -> "Today's date is $dateEn ($bnDate) · timezone: ${tz.id}."
                }
                buildMsg(
                    title = "TODAY'S DATE",
                    body = body,
                    tool = "current_date",
                    truth = TruthLabel.VERIFIED,
                    citation = "Device clock (${tz.id})",
                    level = PermissionLevel.L0_READ,
                )
            }

            "current_day" -> {
                val dayFmt = SimpleDateFormat("EEEE", Locale.US).apply { timeZone = tz }
                val dateFmt = SimpleDateFormat("d MMM yyyy", Locale.US).apply { timeZone = tz }
                val dayStr = dayFmt.format(nowDate)
                val body = when {
                    isBn -> "আজ $dayStr (${dateFmt.format(nowDate)})।"
                    isBanglish -> "Aj $dayStr (${dateFmt.format(nowDate)})."
                    else -> "Today is $dayStr (${dateFmt.format(nowDate)})."
                }
                buildMsg(
                    title = "DAY TODAY",
                    body = body,
                    tool = "current_day",
                    truth = TruthLabel.VERIFIED,
                    citation = "Device clock (${tz.id})",
                    level = PermissionLevel.L0_READ,
                )
            }

            "current_time" -> {
                val timeFmt = SimpleDateFormat("hh:mm a", Locale.US).apply { timeZone = tz }
                val timeStr = timeFmt.format(nowDate)
                val body = when {
                    isBn -> "এখন সময়: $timeStr (${tz.id})।"
                    isBanglish -> "Ekhon somoy: $timeStr (${tz.id})."
                    else -> "Current time: $timeStr (${tz.id})."
                }
                buildMsg(
                    title = "TIME NOW",
                    body = body,
                    tool = "current_time",
                    truth = TruthLabel.VERIFIED,
                    citation = "Device clock (${tz.id})",
                    level = PermissionLevel.L0_READ,
                )
            }

            "world_clock" -> {
                buildMsg(
                    title = "WORLD CLOCK",
                    body = SkillsPackEngine.formatWorldClock(nowDate),
                    tool = "world_clock",
                    truth = TruthLabel.VERIFIED,
                    citation = "java.util.TimeZone",
                    level = PermissionLevel.L0_READ,
                )
            }

            "prayer_times" -> {
                val body = SkillsPackEngine.calculatePrayerTimes(
                    lat = prayerLat,
                    lon = prayerLon,
                    locationLabel = prayerLocationLabel,
                    cal = cal,
                )
                buildMsg(
                    title = "PRAYER TIMES",
                    body = body + "\n\n(Approximate astronomical calc; adjust location in CONFIG.)",
                    tool = "prayer_times",
                    truth = TruthLabel.VERIFIED,
                    citation = "SkillsPackEngine solar calc ($prayerLocationLabel)",
                    level = PermissionLevel.L0_READ,
                )
            }

            "assistant_identity" -> {
                val idAns = CapabilityRegistry.matchIdentityOrCreator(rawCommand, ownerName)
                    ?: CapabilityRegistry.matchIdentityOrCreator("who are you", ownerName)!!
                buildMsg(
                    title = idAns.title,
                    body = idAns.body,
                    tool = idAns.capabilityId,
                    truth = TruthLabel.VERIFIED,
                    citation = idAns.citation,
                    level = PermissionLevel.L0_READ,
                    role = "IDENTITY",
                    engine = "CAPABILITY REGISTRY",
                )
            }

            "curiosity_ask" -> {
                val mems = memoryDao.getAll()
                val known = mems.map { it.memoryKey }.toSet()
                val next = CuriosityEngine.nextDeepQuestion(known, emptySet())
                val body = if (next != null) {
                    CuriosityEngine.formatContextualPrompt(next, mems, route.matchedLanguage)
                } else {
                    "I've already asked all my profile topics! Say 'what do you know about me' to review your saved memory."
                }
                buildMsg(
                    title = "CURIOSITY",
                    body = body,
                    tool = "curiosity_ask",
                    truth = TruthLabel.VERIFIED,
                    citation = "CuriosityEngine",
                    level = PermissionLevel.L0_READ,
                    role = "CURIOSITY",
                    engine = "CURIOSITY ENGINE",
                )
            }

            "torch" -> {
                val res = device.setTorch(route.arg)
                val body = res.getOrElse { "Torch error: ${it.message}" }
                buildMsg(
                    title = "TORCH",
                    body = if (isBn && res.isSuccess) {
                        if (route.arg == "off") "টর্চ বন্ধ করা হয়েছে।\n$body" else "টর্চ চালু করা হয়েছে।\n$body"
                    } else body,
                    tool = "torch",
                    truth = if (res.isSuccess) TruthLabel.VERIFIED else TruthLabel.DONT_KNOW,
                    citation = "CameraManager.setTorchMode",
                    level = PermissionLevel.L3_EXEC,
                )
            }

            "open_app" -> {
                val res = device.openAppByName(route.arg)
                val body = res.getOrElse { "Could not open '${route.arg}': ${it.message}" }
                buildMsg(
                    title = "OPEN APP",
                    body = body,
                    tool = "open_app",
                    truth = if (res.isSuccess) TruthLabel.VERIFIED else TruthLabel.DONT_KNOW,
                    citation = "PackageManager launcher lookup",
                    level = PermissionLevel.L3_EXEC,
                )
            }

            "set_alarm" -> {
                val res = device.setAlarm(route.arg, route.secondaryArg)
                val body = res.getOrElse { "Alarm error: ${it.message}" }
                buildMsg(
                    title = "SET ALARM",
                    body = body,
                    tool = "set_alarm",
                    truth = if (res.isSuccess) TruthLabel.VERIFIED else TruthLabel.DONT_KNOW,
                    citation = "AlarmClock.ACTION_SET_ALARM",
                    level = PermissionLevel.L3_EXEC,
                )
            }

            "set_reminder" -> {
                reminderDao.insert(ReminderEntity(title = route.arg, sourceCommand = rawCommand))
                buildMsg(
                    title = "REMINDER SAVED",
                    body = if (isBn) "রিমাইন্ডার সংরক্ষিত হয়েছে: \"${route.arg}\" (ডেইলি ব্রিফে দেখা যাবে)।"
                    else "Saved local reminder: \"${route.arg}\". It now appears in your Daily Brief.",
                    tool = "set_reminder",
                    truth = TruthLabel.VERIFIED,
                    citation = "Room jarvis_reminders",
                    level = PermissionLevel.L2_PROPOSE,
                )
            }

            "create_note" -> {
                val key = route.arg.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_").trim('_').take(28).ifBlank { "note_${System.currentTimeMillis() % 10000}" }
                memoryDao.upsert(
                    JarvisMemoryEntity(
                        category = route.secondaryArg.ifBlank { "FACT" },
                        memoryKey = key,
                        value = route.arg,
                        source = "owner command",
                        truthLabel = TruthLabel.MEMORY.code,
                    )
                )
                buildMsg(
                    title = "MEMORY SAVED",
                    body = if (isBn) "মেমোরিতে সংরক্ষিত: \"${route.arg}\" (উৎস: আপনার নির্দেশ)।"
                    else "Saved to local Jarvis Memory (source: owner command): \"${route.arg}\".",
                    tool = "create_note",
                    truth = TruthLabel.MEMORY,
                    citation = "Room jarvis_memories · key=$key",
                    level = PermissionLevel.L2_PROPOSE,
                    role = "MEMORY",
                    engine = "LOCAL MEMORY",
                )
            }

            "set_timer" -> {
                val secs = route.arg.toIntOrNull() ?: 60
                val res = device.setTimer(secs, route.secondaryArg)
                val body = res.getOrElse { "Timer error: ${it.message}" }
                buildMsg(
                    title = "SET TIMER",
                    body = body,
                    tool = "set_timer",
                    truth = if (res.isSuccess) TruthLabel.VERIFIED else TruthLabel.DONT_KNOW,
                    citation = "AlarmClock.ACTION_SET_TIMER",
                    level = PermissionLevel.L3_EXEC,
                )
            }

            "note_add" -> {
                val content = route.arg.trim()
                val title = content.take(28).ifBlank { "Note" }
                noteDao.insert(MemoryNoteEntity(title = title, content = content, tagsCsv = "quick"))
                buildMsg(
                    title = "NOTE SAVED",
                    body = "Saved note: \"$content\"",
                    tool = "note_add",
                    truth = TruthLabel.VERIFIED,
                    citation = "Room memory_notes",
                    level = PermissionLevel.L2_PROPOSE,
                )
            }

            "note_search" -> {
                val hits = noteDao.search(route.arg)
                val body = if (hits.isEmpty()) "No notes matched '${route.arg}'."
                else hits.take(8).joinToString("\n") { "• ${it.title}: ${it.content.take(100)}" }
                buildMsg(
                    title = "NOTE SEARCH",
                    body = body,
                    tool = "note_search",
                    truth = if (hits.isEmpty()) TruthLabel.DONT_KNOW else TruthLabel.VERIFIED,
                    citation = "Room memory_notes (${hits.size} hit(s))",
                    level = PermissionLevel.L0_READ,
                )
            }

            "note_list" -> {
                val all = noteDao.getAll()
                val body = if (all.isEmpty()) "No saved notes yet. Try: 'note: Buy batteries'."
                else all.take(10).joinToString("\n") { "• ${it.title}: ${it.content.take(90)}" }
                buildMsg(
                    title = "NOTES (${all.size})",
                    body = body,
                    tool = "note_list",
                    truth = if (all.isEmpty()) TruthLabel.DONT_KNOW else TruthLabel.VERIFIED,
                    citation = "Room memory_notes",
                    level = PermissionLevel.L0_READ,
                )
            }

            "todo_add" -> {
                val id = skillsPackDao.insertTodo(TodoItemEntity(title = route.arg))
                buildMsg(
                    title = "TO-DO ADDED",
                    body = "Added task #$id: \"${route.arg}\". Say 'todo list' or 'todo done $id'.",
                    tool = "todo_add",
                    truth = TruthLabel.VERIFIED,
                    citation = "Room todo_items",
                    level = PermissionLevel.L2_PROPOSE,
                )
            }

            "todo_done" -> {
                val id = route.arg.toLongOrNull() ?: return@withContext buildMsg(
                    "TO-DO", "Provide a valid numeric task ID (e.g. 'todo done 1').",
                    "todo_done", TruthLabel.DONT_KNOW, "Room todo_items", PermissionLevel.L0_READ
                )
                skillsPackDao.setTodoDone(id, true)
                buildMsg(
                    title = "TO-DO DONE",
                    body = "Marked task #$id as done.",
                    tool = "todo_done",
                    truth = TruthLabel.VERIFIED,
                    citation = "Room todo_items",
                    level = PermissionLevel.L2_PROPOSE,
                )
            }

            "todo_list" -> {
                val items = skillsPackDao.getTodos()
                val body = if (items.isEmpty()) "Your to-do list is empty. Try: 'todo: Pay internet bill'."
                else items.take(15).joinToString("\n") { t ->
                    val mark = if (t.done) "[x]" else "[ ]"
                    "$mark #${t.id} ${t.title}"
                }
                buildMsg(
                    title = "TO-DO LIST (${items.count { !it.done }} open)",
                    body = body,
                    tool = "todo_list",
                    truth = if (items.isEmpty()) TruthLabel.DONT_KNOW else TruthLabel.VERIFIED,
                    citation = "Room todo_items",
                    level = PermissionLevel.L0_READ,
                )
            }

            "expense_add" -> {
                val amount = route.arg.toDoubleOrNull() ?: 0.0
                val note = route.secondaryArg.ifBlank { "general" }
                val monthKey = SimpleDateFormat("yyyy-MM", Locale.US).apply { timeZone = tz }.format(nowDate)
                skillsPackDao.insertExpense(
                    ExpenseEntity(
                        amountTaka = amount,
                        category = note.split(" ").firstOrNull().orEmpty().ifBlank { "general" },
                        note = note,
                        monthKey = monthKey,
                    )
                )
                buildMsg(
                    title = "EXPENSE LOGGED",
                    body = String.format(Locale.US, "Saved %.0f ৳ (%s) for %s. Say 'expense summary' for monthly total.", amount, note, monthKey),
                    tool = "expense_add",
                    truth = TruthLabel.VERIFIED,
                    citation = "Room expense_entries ($monthKey)",
                    level = PermissionLevel.L2_PROPOSE,
                )
            }

            "expense_summary" -> {
                val monthKey = SimpleDateFormat("yyyy-MM", Locale.US).apply { timeZone = tz }.format(nowDate)
                val rows = skillsPackDao.getExpensesForMonth(monthKey)
                val total = rows.sumOf { it.amountTaka }
                val byCat = rows.groupBy { it.category.lowercase(Locale.US) }
                    .mapValues { (_, list) -> list.sumOf { it.amountTaka } }
                    .entries.sortedByDescending { it.value }
                val body = if (rows.isEmpty()) {
                    "No expenses logged for $monthKey yet. Try: 'expense 120 tea snacks'."
                } else {
                    buildString {
                        appendLine(String.format(Locale.US, "Expenses for %s: %.0f ৳ (%d entries)", monthKey, total, rows.size))
                        byCat.take(6).forEach { (cat, sum) ->
                            appendLine(String.format(Locale.US, "• %s: %.0f ৳", cat, sum))
                        }
                    }.trim()
                }
                buildMsg(
                    title = "EXPENSE SUMMARY",
                    body = body,
                    tool = "expense_summary",
                    truth = if (rows.isEmpty()) TruthLabel.DONT_KNOW else TruthLabel.VERIFIED,
                    citation = "Room expense_entries ($monthKey)",
                    level = PermissionLevel.L0_READ,
                )
            }

            "habit_add" -> {
                val name = route.arg.trim()
                skillsPackDao.upsertHabit(HabitEntity(name = name, streak = 0))
                buildMsg(
                    title = "HABIT ADDED",
                    body = "Tracking habit '$name'. Say 'habit done $name' each day to build your streak.",
                    tool = "habit_add",
                    truth = TruthLabel.VERIFIED,
                    citation = "Room habit_entries",
                    level = PermissionLevel.L2_PROPOSE,
                )
            }

            "habit_done" -> {
                val name = route.arg.trim()
                val todayStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }.format(nowDate)
                val existing = skillsPackDao.findHabit(name)
                if (existing == null) {
                    skillsPackDao.upsertHabit(HabitEntity(name = name, streak = 1, lastDoneDate = todayStr))
                    buildMsg(
                        title = "HABIT DONE",
                        body = "Created & checked off '$name' — streak: 1 day!",
                        tool = "habit_done",
                        truth = TruthLabel.VERIFIED,
                        citation = "Room habit_entries",
                        level = PermissionLevel.L2_PROPOSE,
                    )
                } else {
                    val nextStreak = if (existing.lastDoneDate == todayStr) existing.streak else existing.streak + 1
                    skillsPackDao.updateHabit(existing.copy(streak = nextStreak, lastDoneDate = todayStr))
                    buildMsg(
                        title = "HABIT DONE",
                        body = "Checked off '${existing.name}' — streak: $nextStreak day(s)!",
                        tool = "habit_done",
                        truth = TruthLabel.VERIFIED,
                        citation = "Room habit_entries",
                        level = PermissionLevel.L2_PROPOSE,
                    )
                }
            }

            "habit_list" -> {
                val habits = skillsPackDao.getHabits()
                val body = if (habits.isEmpty()) "No habits tracked yet. Try: 'habit add water'."
                else habits.joinToString("\n") { "• ${it.name} — streak ${it.streak}d (last: ${it.lastDoneDate ?: "never"})" }
                buildMsg(
                    title = "HABITS (${habits.size})",
                    body = body,
                    tool = "habit_list",
                    truth = if (habits.isEmpty()) TruthLabel.DONT_KNOW else TruthLabel.VERIFIED,
                    citation = "Room habit_entries",
                    level = PermissionLevel.L0_READ,
                )
            }

            "clipboard_save" -> {
                skillsPackDao.insertClipboard(ClipboardItemEntity(content = route.arg))
                buildMsg(
                    title = "CLIPBOARD SAVED",
                    body = "Saved to local Clipboard Vault: \"${route.arg.take(120)}\"",
                    tool = "clipboard_save",
                    truth = TruthLabel.VERIFIED,
                    citation = "Room clipboard_items",
                    level = PermissionLevel.L2_PROPOSE,
                )
            }

            "clipboard_recall" -> {
                val items = skillsPackDao.getClipboardItems()
                val body = if (items.isEmpty()) "Clipboard Vault is empty. Try: 'clip save <text>'."
                else items.take(10).joinToString("\n") { "• ${it.content.take(100)} (${Formatters.shortTime(it.createdAt)})" }
                buildMsg(
                    title = "CLIPBOARD VAULT",
                    body = body,
                    tool = "clipboard_recall",
                    truth = if (items.isEmpty()) TruthLabel.DONT_KNOW else TruthLabel.VERIFIED,
                    citation = "Room clipboard_items",
                    level = PermissionLevel.L0_READ,
                )
            }

            "calculator" -> {
                val res = SkillsPackEngine.evaluateMath(route.arg)
                val body = res.fold(
                    onSuccess = { v ->
                        val formatted = if (v == kotlin.math.floor(v) && kotlin.math.abs(v) < 1e12) v.toLong().toString()
                        else String.format(Locale.US, "%.6g", v)
                        "${route.arg} = $formatted"
                    },
                    onFailure = { "Math error: ${it.message}" }
                )
                buildMsg(
                    title = "CALCULATOR",
                    body = body,
                    tool = "calculator",
                    truth = if (res.isSuccess) TruthLabel.VERIFIED else TruthLabel.DONT_KNOW,
                    citation = "SkillsPackEngine.evaluateMath (safe parser)",
                    level = PermissionLevel.L0_READ,
                )
            }

            "unit_convert" -> {
                val res = SkillsPackEngine.convertUnit(route.arg)
                val body = res.getOrElse { it.message ?: "Unsupported conversion." }
                buildMsg(
                    title = "UNIT CONVERTER",
                    body = body,
                    tool = "unit_convert",
                    truth = if (res.isSuccess) TruthLabel.VERIFIED else TruthLabel.DONT_KNOW,
                    citation = "SkillsPackEngine.convertUnit",
                    level = PermissionLevel.L0_READ,
                )
            }

            "dial_intent" -> {
                val res = device.openDialerIntent(route.arg)
                buildMsg(
                    title = "PHONE DIALER",
                    body = res.getOrElse { "Dialer error: ${it.message}" },
                    tool = "dial_intent",
                    truth = if (res.isSuccess) TruthLabel.VERIFIED else TruthLabel.DONT_KNOW,
                    citation = "Intent.ACTION_DIAL (approval required)",
                    level = PermissionLevel.L3_EXEC,
                )
            }

            "sms_intent" -> {
                val res = device.openSmsIntent(route.arg, route.secondaryArg)
                buildMsg(
                    title = "SMS DRAFT",
                    body = res.getOrElse { "SMS error: ${it.message}" },
                    tool = "sms_intent",
                    truth = if (res.isSuccess) TruthLabel.VERIFIED else TruthLabel.DONT_KNOW,
                    citation = "Intent.ACTION_SENDTO smsto: (approval required)",
                    level = PermissionLevel.L3_EXEC,
                )
            }

            "share_intent" -> {
                val res = device.shareTextIntent(route.arg)
                buildMsg(
                    title = "SHARE SHEET",
                    body = res.getOrElse { "Share error: ${it.message}" },
                    tool = "share_intent",
                    truth = if (res.isSuccess) TruthLabel.VERIFIED else TruthLabel.DONT_KNOW,
                    citation = "Intent.ACTION_SEND chooser",
                    level = PermissionLevel.L3_EXEC,
                )
            }

            "calendar_intent" -> {
                val res = device.openCalendarEventIntent(route.arg)
                buildMsg(
                    title = "CALENDAR EVENT",
                    body = res.getOrElse { "Calendar error: ${it.message}" },
                    tool = "calendar_intent",
                    truth = if (res.isSuccess) TruthLabel.VERIFIED else TruthLabel.DONT_KNOW,
                    citation = "CalendarContract.Events (approval required)",
                    level = PermissionLevel.L3_EXEC,
                )
            }

            "battery_health" -> {
                buildMsg(
                    title = "BATTERY HEALTH",
                    body = device.readBatteryHealth(),
                    tool = "battery_health",
                    truth = TruthLabel.VERIFIED,
                    citation = "Android BatteryManager extras",
                    level = PermissionLevel.L0_READ,
                )
            }

            "sensor_readout" -> {
                buildMsg(
                    title = "DEVICE SENSORS",
                    body = device.readSensorsSummary(),
                    tool = "sensor_readout",
                    truth = TruthLabel.VERIFIED,
                    citation = "Android SensorManager",
                    level = PermissionLevel.L0_READ,
                )
            }

            "storage_xray" -> {
                buildMsg(
                    title = "STORAGE X-RAY",
                    body = FileIntelligenceEngine.buildStorageXray(files, duplicates),
                    tool = "storage_xray",
                    truth = TruthLabel.VERIFIED,
                    citation = "Room indexed_files (${files.size} files)",
                    level = PermissionLevel.L1_ANALYZE,
                )
            }

            "smart_rename" -> {
                val suggestions = FileIntelligenceEngine.previewSmartRenames(files, limit = 12)
                val body = if (suggestions.isEmpty()) {
                    "No messy downloader/tag filenames detected across ${files.size} indexed file(s)."
                } else {
                    buildString {
                        appendLine("Smart Rename Preview (${suggestions.size} suggestion(s) · zero files renamed yet):")
                        suggestions.forEach { s ->
                            appendLine("• ${s.originalName}\n  → ${s.suggestedName}")
                        }
                        append("\nOpen FILES to approve individual renames with Guardian undo support.")
                    }
                }
                buildMsg(
                    title = "SMART RENAME PREVIEW",
                    body = body,
                    tool = "cap_actions:open_files",
                    truth = if (suggestions.isEmpty()) TruthLabel.DONT_KNOW else TruthLabel.VERIFIED,
                    citation = "FileIntelligenceEngine (${files.size} files scanned)",
                    level = PermissionLevel.L1_ANALYZE,
                )
            }

            "music_playlist" -> {
                val lowerArg = route.arg.lowercase(Locale.US)
                val filterLang = when {
                    lowerArg.contains("bangla") -> "Bangla"
                    lowerArg.contains("hindi") -> "Hindi"
                    lowerArg.contains("english") -> "English"
                    else -> null
                }
                buildMsg(
                    title = "MUSIC PLAYLISTS",
                    body = FileIntelligenceEngine.buildMusicLanguageReport(files, filterLang),
                    tool = "music_playlist",
                    truth = TruthLabel.VERIFIED,
                    citation = "FileIntelligenceEngine + MusicLanguageClassifier",
                    level = PermissionLevel.L0_READ,
                )
            }

            "apk_finder" -> {
                val apks = files.filter { it.extension.equals("apk", ignoreCase = true) }
                    .sortedByDescending { it.sizeBytes }
                val body = if (apks.isEmpty()) {
                    "No old APK installer files found across ${files.size} indexed file(s)."
                } else {
                    buildString {
                        appendLine("Found ${apks.size} APK installer(s) (${Formatters.bytes(apks.sumOf { it.sizeBytes })}):")
                        apks.take(12).forEach { a ->
                            appendLine("• ${a.name} (${Formatters.bytes(a.sizeBytes)}) · ${a.relativePath}")
                        }
                        append("\nReview in FILES → L4 approval before deleting any APK.")
                    }
                }
                buildMsg(
                    title = "APK FINDER",
                    body = body,
                    tool = "cap_actions:open_files",
                    truth = if (apks.isEmpty()) TruthLabel.DONT_KNOW else TruthLabel.VERIFIED,
                    citation = "Room indexed_files (.apk filter)",
                    level = PermissionLevel.L1_ANALYZE,
                )
            }

            "recall_memory" -> {
                if (route.arg == "owner_name" || route.arg == "owner_full_name") {
                    val fullNameMem = memoryDao.findByKey("owner_full_name")?.takeIf { it.value.isNotBlank() }
                    val shortNameMem = memoryDao.findByKey("owner_name")?.takeIf { it.value.isNotBlank() }
                    val primaryMem = fullNameMem ?: shortNameMem
                    val body = if (primaryMem != null) {
                        val extraShort = if (fullNameMem != null && shortNameMem != null && !fullNameMem.value.equals(shortNameMem.value, ignoreCase = true)) {
                            " (short name: ${shortNameMem.value})"
                        } else ""
                        when (route.matchedLanguage) {
                            "bn" -> "আপনার নাম ${primaryMem.value}$extraShort। (উৎস: ${primaryMem.source}, ${Formatters.dateTime(primaryMem.updatedAt)})"
                            "banglish" -> "Tomar nam ${primaryMem.value}$extraShort. (source: ${primaryMem.source}, ${Formatters.dateTime(primaryMem.updatedAt)})"
                            else -> if (fullNameMem != null) {
                                "Your full name is ${primaryMem.value}$extraShort. (source: ${primaryMem.source}, ${Formatters.dateTime(primaryMem.updatedAt)})"
                            } else {
                                "Your name is ${primaryMem.value}. (source: ${primaryMem.source}, ${Formatters.dateTime(primaryMem.updatedAt)})"
                            }
                        }
                    } else {
                        when (route.matchedLanguage) {
                            "bn" -> "আমি এখনো আপনার নাম জানি না। বলুন: \"আমার পুরো নাম <নাম>\"।"
                            "banglish" -> "Ami ekhono tomar nam jani na. Bolo: \"amar puro nam <Name>\"."
                            else -> "I don't know your name yet. Say \"my full name is <Name>\" or \"my name is <Name>\"."
                        }
                    }
                    return@withContext buildMsg(
                        title = "MEMORY RECALL",
                        body = body,
                        tool = "recall_memory",
                        truth = if (primaryMem != null) TruthLabel.MEMORY else TruthLabel.DONT_KNOW,
                        citation = if (primaryMem != null) "Room jarvis_memories · key=${primaryMem.memoryKey}" else "owner_full_name / owner_name not stored",
                        level = PermissionLevel.L0_READ,
                        role = "MEMORY",
                        engine = "LOCAL MEMORY",
                    )
                }
                val memories = memoryDao.getAll()
                val body = CuriosityEngine.buildProfileSummary(memories, route.matchedLanguage)
                buildMsg(
                    title = "MEMORY RECALL",
                    body = body,
                    tool = "recall_memory",
                    truth = if (memories.isEmpty()) TruthLabel.DONT_KNOW else TruthLabel.MEMORY,
                    citation = "Room jarvis_memories (${memories.size} row(s))",
                    level = PermissionLevel.L0_READ,
                    role = "MEMORY",
                    engine = "LOCAL MEMORY",
                )
            }

            "device_status" -> {
                val bat = device.readBattery()
                val usedRam = (hardware.totalRamBytes - hardware.availableRamBytes).coerceAtLeast(0L)
                val body = buildString {
                    appendLine("Battery: ${if (bat.percent >= 0) "${bat.percent}%" else "unknown"}${if (bat.isCharging) " (charging)" else ""} · ${String.format(Locale.US, "%.1f", bat.temperatureC)}°C")
                    appendLine("RAM: ${Formatters.bytes(usedRam)} used / ${Formatters.bytes(hardware.totalRamBytes)} (${Formatters.bytes(hardware.availableRamBytes)} free)")
                    appendLine("CPU: ${hardware.coreCount} cores · ABI ${hardware.cpuAbi}")
                    append("Local AI: ${modelState.status.label} · nativeLib=${if (modelState.nativeLibraryLoaded) "loaded" else "missing"}")
                }
                buildMsg(
                    title = "DEVICE STATUS",
                    body = body,
                    tool = "device_status",
                    truth = TruthLabel.VERIFIED,
                    citation = "BatteryManager + ActivityManager",
                    level = PermissionLevel.L0_READ,
                )
            }

            "storage_report" -> {
                val body = buildString {
                    appendLine("Free internal storage: ${Formatters.bytes(hardware.freeStorageBytes)} / ${Formatters.bytes(hardware.totalStorageBytes)}")
                    appendLine("Indexed files: $fileCount")
                    append("Jarvis sandbox size: ${Formatters.bytes(SandboxWorkspace.dirSizeBytes(sandbox.rootDir))}")
                }
                buildMsg(
                    title = "STORAGE REPORT",
                    body = body,
                    tool = "storage_report",
                    truth = TruthLabel.VERIFIED,
                    citation = "StatFs + Room indexed_files",
                    level = PermissionLevel.L0_READ,
                )
            }

            "duplicate_report" -> {
                // Delegate actual deletion proposals to existing planner when user asks for full duplicate workflow
                val body = "Found $duplicateGroupCount SHA-256 duplicate cluster(s) wasting ${Formatters.bytes(duplicateWastedBytes)}. Open FILES → DUPES or ask 'Find all duplicate images.' to queue L4 review proposals."
                buildMsg(
                    title = "DUPLICATE REPORT",
                    body = body,
                    tool = "duplicate_report",
                    truth = TruthLabel.VERIFIED,
                    citation = "SHA-256 indexed_files ($fileCount scanned)",
                    level = PermissionLevel.L1_ANALYZE,
                )
            }

            "device_guidance" -> {
                val res = device.handleVolumeOrBrightness(route.arg)
                buildMsg(
                    title = "DEVICE CONTROL",
                    body = res.getOrElse { "Action failed: ${it.message}" },
                    tool = "device_guidance",
                    truth = if (res.isSuccess) TruthLabel.VERIFIED else TruthLabel.DONT_KNOW,
                    citation = "AudioManager / Settings.ACTION_DISPLAY_SETTINGS",
                    level = PermissionLevel.L3_EXEC,
                )
            }

            "search_files" -> {
                val files = database.fileDao().search(route.arg)
                val docs = database.documentDao().searchContent(route.arg)
                val body = if (files.isEmpty() && docs.isEmpty()) {
                    "No indexed files or documents matched '${route.arg}'. Check that your folder is scanned in FILES."
                } else {
                    buildString {
                        if (files.isNotEmpty()) {
                            appendLine("Files (${files.size}):")
                            files.take(6).forEach { appendLine("• ${it.name} (${Formatters.bytes(it.sizeBytes)})") }
                        }
                        if (docs.isNotEmpty()) {
                            appendLine("Document content hits (${docs.size}):")
                            docs.take(4).forEach { appendLine("• ${it.fileName}: ${it.summary.take(100)}") }
                        }
                    }.trim()
                }
                buildMsg(
                    title = "FILE SEARCH",
                    body = body,
                    tool = "search_files",
                    truth = if (files.isEmpty() && docs.isEmpty()) TruthLabel.DONT_KNOW else TruthLabel.VERIFIED,
                    citation = "Room indexed_files + document_intelligence",
                    level = PermissionLevel.L0_READ,
                )
            }

            "daily_brief" -> {
                val brief = buildDailyBrief(hardware, opDao.getAll().count { it.status == OperationStatus.PENDING.name })
                val body = buildString {
                    appendLine(brief.greeting)
                    appendLine("Battery: ${brief.batteryPercent}%${if (brief.isCharging) " (charging)" else ""} · ${String.format(Locale.US, "%.1f", brief.batteryTempC)}°C")
                    appendLine("Storage free: ${Formatters.bytes(brief.freeStorageBytes)} / ${Formatters.bytes(brief.totalStorageBytes)}")
                    appendLine("Pending approvals: ${brief.pendingApprovals}")
                    if (brief.remindersToday.isNotEmpty()) {
                        appendLine("Reminders (${brief.remindersToday.size}): ${brief.remindersToday.take(3).joinToString("; ")}")
                    }
                    append("Note: ${brief.observation}")
                }
                buildMsg(
                    title = "DAILY BRIEF",
                    body = body,
                    tool = "daily_brief",
                    truth = TruthLabel.VERIFIED,
                    citation = "BatteryManager + StatFs + Room",
                    level = PermissionLevel.L0_READ,
                )
            }

            "health_check" -> {
                val snap = buildHealthSnapshot(hardware, modelState)
                val body = buildString {
                    appendLine("App: v${snap.appVersionName} (${snap.appVersionCode})")
                    appendLine("Model: ${snap.modelStatusLabel} · nativeLib=${if (snap.nativeLibLoaded) "loaded" else "missing"}")
                    appendLine("RAM free: ${Formatters.bytes(snap.availableRamBytes)} / ${Formatters.bytes(snap.totalRamBytes)}")
                    appendLine("Logs: ${snap.errorLogCount} error(s), ${snap.warningLogCount} warning(s)")
                    appendLine("Memory items: ${snap.memoryItemCount} · Skills: ${snap.skillCount} (${snap.pendingProposalCount} proposal(s) pending)")
                    append("Last backup: ${snap.lastBackupAt?.let { Formatters.dateTime(it) } ?: "never"}")
                }
                buildMsg(
                    title = "HEALTH CHECK",
                    body = body,
                    tool = "health_check",
                    truth = TruthLabel.VERIFIED,
                    citation = "Room + ActivityManager + BatteryManager",
                    level = PermissionLevel.L0_READ,
                )
            }

            "reflect_now" -> {
                val res = runReflectionCycle("MANUAL", modelState)
                buildMsg(
                    title = "SELF-REPORT",
                    body = "${res.report.observedSummary}\n\n${res.report.reflectionsText}\n\nProposals drafted: ${res.report.proposalsCreated}",
                    tool = "reflect_now",
                    truth = TruthLabel.VERIFIED,
                    citation = "ReflectionEngine (Room logs)",
                    level = PermissionLevel.L1_ANALYZE,
                )
            }

            "open_terminal" -> {
                buildMsg(
                    title = "SANDBOX TERMINAL",
                    body = "Opening the local sandbox terminal. Allow-listed commands: help, pwd, ls, cat, stat, search, hash, summarize, env, run-skill, test-skill, clear-scratch.",
                    tool = "cap_actions:open_terminal|Open Terminal",
                    truth = TruthLabel.VERIFIED,
                    citation = "SandboxTerminalRunner (no root · approval-gated)",
                    level = PermissionLevel.L0_READ,
                )
            }

            "terminal_command" -> {
                val res = runTerminalCommand(route.arg, "")
                buildMsg(
                    title = "TERMINAL [${res.status}]",
                    body = res.output,
                    tool = "terminal_command",
                    truth = TruthLabel.VERIFIED,
                    citation = "SandboxTerminalRunner (exit=${res.exitCode})",
                    level = PermissionLevel.entries.firstOrNull { it.code == res.permissionLevel } ?: PermissionLevel.L1_ANALYZE,
                    pendingOps = if (res.status == "BLOCKED_APPROVAL") 1 else 0,
                )
            }

            else -> null
        }
    }

    suspend fun buildDailyBrief(
        hardware: DeviceHardwareSnapshot,
        pendingApprovals: Int,
    ): DailyBrief = withContext(Dispatchers.IO) {
        val bat = device.readBattery()
        val reminders = reminderDao.getActive().map { it.title }
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val greeting = when (hour) {
            in 5..11 -> "Good morning — local brief ready."
            in 12..16 -> "Good afternoon — local brief ready."
            in 17..21 -> "Good evening — local brief ready."
            else -> "Night watch — local brief ready."
        }
        val obs = when {
            pendingApprovals > 0 -> "$pendingApprovals operation(s) waiting for your approval."
            bat.percent in 1..20 && !bat.isCharging -> "Battery is low (${bat.percent}%) — defer large model runs."
            hardware.freeStorageBytes < 2L * 1024 * 1024 * 1024 -> "Under 2 GB free storage — review duplicates before copying large GGUFs."
            reminders.isNotEmpty() -> "You have ${reminders.size} active local reminder(s)."
            else -> "System quiet. Zero unreviewed issues."
        }
        DailyBrief(
            greeting = greeting,
            batteryPercent = bat.percent,
            isCharging = bat.isCharging,
            batteryTempC = bat.temperatureC,
            freeStorageBytes = hardware.freeStorageBytes,
            totalStorageBytes = hardware.totalStorageBytes,
            pendingApprovals = pendingApprovals,
            remindersToday = reminders,
            observation = obs,
            generatedAt = System.currentTimeMillis(),
        )
    }

    suspend fun buildHealthSnapshot(
        hardware: DeviceHardwareSnapshot,
        modelState: ModelRuntimeState,
    ): HealthSnapshot = withContext(Dispatchers.IO) {
        val logs = logDao.getAll()
        val prefs = preferences.prefsFlow.first()
        val skills = skillDao.getAll()
        val pendingProps = skillDao.getAllProposals().count { it.status == "PENDING" }
        val sandboxBytes = SandboxWorkspace.dirSizeBytes(sandbox.rootDir)
        val latestReport = reportDao.getLatest()
        val proposals = mutableListOf<String>()
        val scratchBytes = SandboxWorkspace.dirSizeBytes(File(sandbox.rootDir, "scratch"))
        if (scratchBytes > 0L) proposals.add("Clear scratch cache (${Formatters.bytes(scratchBytes)})")
        if (logs.size > 150) proposals.add("Archive ${logs.size} activity logs to keep Room lean")
        if (prefs.lastBackupAt == null) proposals.add("Create first JSON backup of memories & skills")
        if (modelState.contextLength > 1024 && hardware.availableRamBytes < 3L * 1024 * 1024 * 1024) {
            proposals.add("Lower context length to ctx=1024 for safer RAM headroom")
        }
        HealthSnapshot(
            appVersionName = BuildConfig.VERSION_NAME,
            appVersionCode = BuildConfig.VERSION_CODE,
            modelStatusLabel = modelState.status.label,
            nativeLibLoaded = modelState.nativeLibraryLoaded,
            availableRamBytes = hardware.availableRamBytes,
            totalRamBytes = hardware.totalRamBytes,
            freeStorageBytes = hardware.freeStorageBytes,
            totalStorageBytes = hardware.totalStorageBytes,
            battery = device.readBattery(),
            errorLogCount = logs.count { it.severity == "ERROR" },
            warningLogCount = logs.count { it.severity == "WARN" },
            memoryItemCount = memoryDao.getAll().size,
            skillCount = skills.size,
            pendingProposalCount = pendingProps,
            sandboxBytes = sandboxBytes,
            lastBackupAt = prefs.lastBackupAt,
            lastReflectionAt = latestReport?.createdAt,
            maintenanceProposals = proposals,
        )
    }

    suspend fun runTerminalCommand(command: String, cwdRelative: String): TerminalLogEntity =
        withContext(Dispatchers.IO) {
            val skills = skillDao.getAll()
            val result = SandboxTerminalRunner.execute(
                sandboxRoot = sandbox.rootDir,
                rawCommand = command,
                cwdRelative = cwdRelative,
                skills = skills,
                termuxInstalled = device.isTermuxInstalled(),
            )
            if (result.status == "BLOCKED_APPROVAL" && result.requiresApprovalCommand != null) {
                opDao.insert(
                    PendingOperationEntity(
                        operationType = OperationType.WRITE_REPORT.name,
                        permissionLevel = result.permissionLevel.name,
                        status = OperationStatus.PENDING.name,
                        title = "Sandbox command approval: ${result.requiresApprovalCommand.take(40)}",
                        rationale = "Guardian blocked a potentially mutating/external sandbox command. Review exact command before deciding.\nExact command: ${result.requiresApprovalCommand}",
                        proposedValue = result.requiresApprovalCommand,
                        sourceCommand = command,
                    )
                )
            }
            val entity = TerminalLogEntity(
                command = result.command,
                cwd = result.cwd,
                exitCode = result.exitCode,
                status = result.status,
                output = result.output,
                permissionLevel = result.permissionLevel.code,
            )
            terminalDao.insert(entity)
            entity
        }

    fun listSandboxDir(relativePath: String): List<JarvisSandboxEntry> =
        SandboxWorkspace.listEntries(sandbox.rootDir, relativePath)

    suspend fun runReflectionCycle(triggerSource: String, modelState: ModelRuntimeState): ReflectionResult =
        withContext(Dispatchers.IO) {
            val logs = logDao.getAll()
            val cmds = cmdDao.getRecent(150)
            val skills = skillDao.getAll()
            val rejected = skillDao.getRejectedProposals().map { it.signatureHash }.toSet()
            val pending = skillDao.getAllProposals().filter { it.status == "PENDING" }.map { it.signatureHash }.toSet()
            val result = ReflectionEngine.runReflection(
                triggerSource = triggerSource,
                logs = logs,
                commands = cmds,
                skills = skills,
                modelState = modelState,
                rejectedSignatures = rejected,
                existingPendingSignatures = pending,
            )
            reportDao.insert(result.report)
            result.newProposals.forEach { skillDao.insertProposal(it) }
            result
        }

    suspend fun testSkill(skill: SkillEntity): String = withContext(Dispatchers.IO) {
        val res = SkillEngine.runTests(skill.scriptContent, skill.testSpecJson)
        skillDao.update(
            skill.copy(
                lastTestPassed = res.passed,
                lastTestSummary = "${res.passedCount}/${res.total} assertions passed",
                updatedAt = System.currentTimeMillis(),
            )
        )
        res.details
    }

    suspend fun proposeSampleSkillEdit(skill: SkillEntity, note: String): SkillProposalEntity =
        withContext(Dispatchers.IO) {
            val addition = if (note.isNotBlank()) note.trim() else "Check timestamp and verify owner approval before execution."
            val proposedScript = "${skill.scriptContent.trim()}\n- $addition"
            val testRes = SkillEngine.runTests(proposedScript, skill.testSpecJson)
            val prop = SkillProposalEntity(
                lane = "LANE_A",
                targetSlug = skill.slug,
                title = "Edit '${skill.slug}' (v${skill.version} → v${skill.version + 1})",
                reason = "Owner-requested Lane A skill refinement draft.",
                diffText = SkillEngine.generateUnifiedDiff(skill.scriptContent, proposedScript, "skills/${skill.slug}/script.txt"),
                proposedScript = proposedScript,
                proposedTestJson = skill.testSpecJson,
                expectedBenefit = "Captures updated checklist step with automated test verification.",
                testPassed = testRes.passed,
                testOutput = testRes.details,
                status = "PENDING",
                signatureHash = SkillEngine.signatureHash(skill.slug, proposedScript),
            )
            val id = skillDao.insertProposal(prop)
            prop.copy(id = id)
        }

    suspend fun approveProposal(proposal: SkillProposalEntity): Result<String> = withContext(Dispatchers.IO) {
        if (!proposal.testPassed) {
            return@withContext Result.failure(IllegalStateException("Blocked: sandbox tests failed. Fix tests before approving."))
        }
        if (proposal.lane == "LANE_B") {
            val file = SkillEngine.exportLaneBPatch(sandbox.rootDir, proposal.targetSlug, proposal.title, proposal.diffText)
            skillDao.updateProposal(proposal.copy(status = "APPROVED", resolvedAt = System.currentTimeMillis()))
            return@withContext Result.success("Exported Lane B diff to ${file.relativeTo(sandbox.rootDir).path} (for GitHub/CI review — never auto-installed).")
        }
        val existing = skillDao.findBySlug(proposal.targetSlug)
        val now = System.currentTimeMillis()
        if (existing == null) {
            val created = SkillEntity(
                slug = proposal.targetSlug,
                name = proposal.targetSlug.replace('_', ' ').replaceFirstChar { it.uppercase() },
                description = proposal.reason,
                permissionLevel = "L2",
                toolsCsv = "search_files",
                scriptContent = proposal.proposedScript,
                testSpecJson = proposal.proposedTestJson,
                version = 1,
                lastTestPassed = proposal.testPassed,
                lastTestSummary = proposal.testOutput.lines().firstOrNull(),
                updatedAt = now,
            )
            val id = skillDao.upsert(created)
            skillDao.insertVersion(
                SkillVersionEntity(
                    skillId = id,
                    version = 1,
                    scriptContent = created.scriptContent,
                    testSpecJson = created.testSpecJson,
                    diffText = proposal.diffText,
                    testSummary = created.lastTestSummary ?: "passed",
                )
            )
            SkillEngine.mirrorSkillToSandbox(sandbox.rootDir, created)
        } else {
            val nextVer = existing.version + 1
            val updated = existing.copy(
                scriptContent = proposal.proposedScript,
                testSpecJson = proposal.proposedTestJson,
                version = nextVer,
                lastTestPassed = proposal.testPassed,
                lastTestSummary = proposal.testOutput.lines().firstOrNull(),
                updatedAt = now,
            )
            skillDao.update(updated)
            skillDao.insertVersion(
                SkillVersionEntity(
                    skillId = existing.id,
                    version = nextVer,
                    scriptContent = updated.scriptContent,
                    testSpecJson = updated.testSpecJson,
                    diffText = proposal.diffText,
                    testSummary = updated.lastTestSummary ?: "passed",
                )
            )
            SkillEngine.mirrorSkillToSandbox(sandbox.rootDir, updated)
        }
        skillDao.updateProposal(proposal.copy(status = "APPROVED", resolvedAt = now))
        Result.success("Applied Lane A skill '${proposal.targetSlug}' with version bump.")
    }

    suspend fun rejectProposal(proposal: SkillProposalEntity) = withContext(Dispatchers.IO) {
        skillDao.updateProposal(proposal.copy(status = "REJECTED", resolvedAt = System.currentTimeMillis()))
    }

    suspend fun rollbackSkill(skill: SkillEntity): Result<String> = withContext(Dispatchers.IO) {
        val versions = skillDao.getVersions(skill.id)
        if (versions.size < 2) {
            return@withContext Result.failure(IllegalStateException("No previous version available to roll back."))
        }
        val prev = versions[1]
        val restored = skill.copy(
            scriptContent = prev.scriptContent,
            testSpecJson = prev.testSpecJson,
            version = prev.version,
            lastTestSummary = "rolled back to v${prev.version}",
            updatedAt = System.currentTimeMillis(),
        )
        skillDao.update(restored)
        SkillEngine.mirrorSkillToSandbox(sandbox.rootDir, restored)
        Result.success("Rolled back '${skill.slug}' to v${prev.version}.")
    }

    /** Creates a real approval-gated Lane A skill proposal draft from recent blocked claims, route fixes, or errors. */
    suspend fun proposeSkillFromFailures(): SkillProposalEntity = withContext(Dispatchers.IO) {
        val recentLogs = logDao.getAll().take(80)
        val guardHits = recentLogs.filter { it.actor == "ACTION_GUARD" }
        val routeFixes = recentLogs.filter { it.actor == "ROUTE_FIX" }
        val errors = recentLogs.filter { it.severity == "ERROR" }
        val now = System.currentTimeMillis()
        val slug = "improvement_${now % 10000}"
        val reason = when {
            guardHits.isNotEmpty() -> "Drafted from ${guardHits.size} blocked claim(s): latest '${guardHits.first().message.take(70)}'."
            routeFixes.isNotEmpty() -> "Drafted from ${routeFixes.size} wrong-route correction(s): latest '${routeFixes.first().message.take(70)}'."
            errors.isNotEmpty() -> "Drafted from ${errors.size} error log(s): latest '${errors.first().message.take(70)}'."
            else -> "Owner-requested skill improvement checklist draft (no recent failures recorded)."
        }
        val proposedScript = buildString {
            appendLine("# Skill Improvement Draft ($slug)")
            appendLine("Reason: $reason")
            appendLine("Checklist:")
            appendLine("- Verify deterministic tool match before calling chat LLM.")
            appendLine("- Keep honest truth label (VERIFIED / MEMORY / INFERENCE / ONLINE SOURCE).")
            appendLine("- Require Guardian owner approval before any file mutation or skill activation.")
        }.trim()
        val testJson = """[{"type":"contains","value":"Guardian"},{"type":"contains","value":"VERIFIED"}]"""
        val testRes = SkillEngine.runTests(proposedScript, testJson)
        val prop = SkillProposalEntity(
            lane = "LANE_A",
            targetSlug = slug,
            title = "Improvement draft (from ${guardHits.size} guards, ${routeFixes.size} route fixes)",
            reason = reason,
            diffText = SkillEngine.generateUnifiedDiff("", proposedScript, "skills/$slug/script.txt"),
            proposedScript = proposedScript,
            proposedTestJson = testJson,
            expectedBenefit = "Captures owner-reviewed routing/honesty safeguard with automated assertions.",
            testPassed = testRes.passed,
            testOutput = testRes.details,
            status = "PENDING",
            signatureHash = SkillEngine.signatureHash(slug, proposedScript),
        )
        val id = skillDao.insertProposal(prop)
        prop.copy(id = id)
    }

    suspend fun verifyGroundedAnswer(
        proposedText: String,
        toolOutput: String?,
        sourceCitation: String,
        isLlmGenerated: Boolean,
    ) = TruthEngine.verifyResponse(
        proposedText = proposedText,
        toolOutput = toolOutput,
        sourceCitation = sourceCitation,
        isLlmGenerated = isLlmGenerated,
    )

    private fun buildMsg(
        title: String,
        body: String,
        tool: String,
        truth: TruthLabel,
        citation: String,
        level: PermissionLevel,
        pendingOps: Int = 0,
        role: String = "DETERMINISTIC",
        engine: String = EngineType.DETERMINISTIC_PLANNER.label,
    ) = CommandMessageEntity(
        role = role,
        title = title,
        body = body,
        toolsUsed = tool,
        permissionLevel = level.code,
        pendingOpsCount = pendingOps,
        truthLabel = truth.code,
        engineLabel = engine,
        sourceCitation = citation,
    )
}
