package com.example.domain.model

import com.example.data.local.database.CommandMessageEntity

/**
 * Anti-hallucination truth label attached to every substantive Jarvis response.
 * "I don't know" is always preferred over guessing or fabricating facts.
 */
enum class TruthLabel(val code: String, val description: String) {
    VERIFIED("VERIFIED", "Checked via deterministic tool, file, or device API"),
    MEMORY("MEMORY", "Recalled from local owner-confirmed memory"),
    ONLINE_SOURCE("ONLINE SOURCE", "Fetched live from an online search provider (owner-enabled)"),
    INFERENCE("INFERENCE", "Reasoned from available context; not directly measured"),
    GUESS("GUESS", "Low-confidence estimate; verify before relying on it"),
    DONT_KNOW("DON'T KNOW", "Insufficient verified data to answer accurately"),
}

enum class JarvisMemoryCategory(val label: String) {
    FACT("FACT"),
    PREFERENCE("PREF"),
    PROJECT("PROJECT"),
    PERSON("PERSON"),
    DIARY("DIARY"),
    LESSON("LESSON"),
}

data class JarvisToolSpec(
    val name: String,
    val description: String,
    val permissionLevel: PermissionLevel,
    val requiresApproval: Boolean,
    val schemaHint: String,
    val onlineOnly: Boolean = false,
)

/**
 * Canonical allow-listed tool registry. Every tool declares its Guardian level,
 * approval policy, and whether it requires owner-enabled Online Mode.
 */
object JarvisToolRegistry {
    val tools: List<JarvisToolSpec> = listOf(
        JarvisToolSpec("device_status", "Read battery %, charging, temp, RAM, and model status", PermissionLevel.L0_READ, false, "{\"tool\":\"device_status\"}"),
        JarvisToolSpec("device_model", "Read real Build.MANUFACTURER, Build.MODEL, Android & app version", PermissionLevel.L0_READ, false, "{\"tool\":\"device_model\"}"),
        JarvisToolSpec("current_date", "Read current date, day, and Bangla Bongabdo date in device timezone", PermissionLevel.L0_READ, false, "{\"tool\":\"current_date\"}"),
        JarvisToolSpec("current_time", "Read current time, world clock, and offline prayer times", PermissionLevel.L0_READ, false, "{\"tool\":\"current_time\"}"),
        JarvisToolSpec("battery_health", "Read detailed battery health, voltage, temperature, and tech", PermissionLevel.L0_READ, false, "{\"tool\":\"battery_health\"}"),
        JarvisToolSpec("sensor_readout", "Read available hardware sensors (accelerometer, light, compass)", PermissionLevel.L0_READ, false, "{\"tool\":\"sensor_readout\"}"),
        JarvisToolSpec("storage_report", "Report free/used storage, Storage X-ray, and largest files", PermissionLevel.L0_READ, false, "{\"tool\":\"storage_report\"}"),
        JarvisToolSpec("storage_xray", "Analyze largest files, extensions, old files, APKs, and clutter", PermissionLevel.L1_ANALYZE, false, "{\"tool\":\"storage_xray\"}"),
        JarvisToolSpec("smart_rename", "Preview cleaned SnapTube/YouTube filenames with approval + undo", PermissionLevel.L2_PROPOSE, true, "{\"tool\":\"smart_rename\"}"),
        JarvisToolSpec("duplicate_report", "Find SHA-256 duplicate clusters in indexed storage", PermissionLevel.L1_ANALYZE, false, "{\"tool\":\"duplicate_report\",\"query\":\"images|all\"}"),
        JarvisToolSpec("music_playlist", "Group indexed music by language folder and play via chooser", PermissionLevel.L1_ANALYZE, false, "{\"tool\":\"music_playlist\"}"),
        JarvisToolSpec("apk_finder", "List indexed APK files and suggest old-APK cleanup (L4)", PermissionLevel.L1_ANALYZE, true, "{\"tool\":\"apk_finder\"}"),
        JarvisToolSpec("search_files", "Search indexed files and extracted document text", PermissionLevel.L0_READ, false, "{\"tool\":\"search_files\",\"query\":\"keyword\"}"),
        JarvisToolSpec("summarize_document", "Summarize indexed PDFs/documents locally", PermissionLevel.L1_ANALYZE, false, "{\"tool\":\"summarize_document\",\"query\":\"filename\"}"),
        JarvisToolSpec("recall_memory", "Recall owner-confirmed memories with source and date", PermissionLevel.L0_READ, false, "{\"tool\":\"recall_memory\",\"query\":\"topic\"}"),
        JarvisToolSpec("create_note", "Save a local memory note or confirmed preference", PermissionLevel.L2_PROPOSE, false, "{\"tool\":\"create_note\",\"query\":\"title|content\"}"),
        JarvisToolSpec("productivity_notes", "Create, search, and manage local voice/text notes", PermissionLevel.L2_PROPOSE, false, "{\"tool\":\"productivity_notes\"}"),
        JarvisToolSpec("todo_list", "Add, complete, and view local to-do items", PermissionLevel.L2_PROPOSE, false, "{\"tool\":\"todo_list\"}"),
        JarvisToolSpec("expense_tracker", "Log taka expenses by category and view monthly summary", PermissionLevel.L2_PROPOSE, false, "{\"tool\":\"expense_tracker\"}"),
        JarvisToolSpec("habit_tracker", "Track daily habits and streaks locally", PermissionLevel.L2_PROPOSE, false, "{\"tool\":\"habit_tracker\"}"),
        JarvisToolSpec("calculator", "Evaluate math expressions and convert units offline", PermissionLevel.L0_READ, false, "{\"tool\":\"calculator\",\"query\":\"2+2\"}"),
        JarvisToolSpec("clipboard_vault", "Save and recall clipboard text snippets locally", PermissionLevel.L2_PROPOSE, false, "{\"tool\":\"clipboard_vault\"}"),
        JarvisToolSpec("torch", "Toggle device flashlight (on/off/SOS) via CameraManager", PermissionLevel.L3_EXEC, false, "{\"tool\":\"torch\",\"query\":\"on|off|sos\"}"),
        JarvisToolSpec("open_app", "Launch an installed app by name", PermissionLevel.L3_EXEC, false, "{\"tool\":\"open_app\",\"query\":\"app name\"}"),
        JarvisToolSpec("set_alarm", "Open system Clock alarm or timer intent", PermissionLevel.L3_EXEC, false, "{\"tool\":\"set_alarm\",\"query\":\"HH:MM\"}"),
        JarvisToolSpec("set_reminder", "Save a local reminder shown in Daily Brief", PermissionLevel.L2_PROPOSE, false, "{\"tool\":\"set_reminder\",\"query\":\"text\"}"),
        JarvisToolSpec("calendar_intent", "Open Calendar event creator via intent (owner confirms)", PermissionLevel.L3_EXEC, true, "{\"tool\":\"calendar_intent\"}"),
        JarvisToolSpec("share_intent", "Share text or note via Android share chooser", PermissionLevel.L3_EXEC, false, "{\"tool\":\"share_intent\"}"),
        JarvisToolSpec("dial_sms_intent", "Prepare phone dialer or SMS composer with approval", PermissionLevel.L3_EXEC, true, "{\"tool\":\"dial_sms_intent\"}"),
        JarvisToolSpec("propose_workflow", "Queue a file workflow or folder scaffold for approval", PermissionLevel.L3_EXEC, true, "{\"tool\":\"propose_workflow\",\"project\":\"name\"}"),
        JarvisToolSpec("terminal_command", "Run allow-listed sandbox command or queue dangerous command", PermissionLevel.L3_EXEC, true, "{\"tool\":\"terminal_command\",\"query\":\"command\"}"),
        JarvisToolSpec("app_automation", "Plan & execute owner-approved Accessibility tasks with sensitive-screen auto-stop", PermissionLevel.L3_EXEC, true, "{\"tool\":\"app_automation\",\"query\":\"task\"}"),
        JarvisToolSpec("propose_skill_edit", "Draft a versioned Lane A skill edit with diff and sandbox test", PermissionLevel.L2_PROPOSE, true, "{\"tool\":\"propose_skill_edit\",\"query\":\"slug\"}"),
        JarvisToolSpec("health_check", "Inspect app, RAM, battery, error log, and backup health", PermissionLevel.L0_READ, false, "{\"tool\":\"health_check\"}"),
        JarvisToolSpec("web_search", "Search the web with citations ONLY when Online Mode is enabled", PermissionLevel.L1_ANALYZE, false, "{\"tool\":\"web_search\",\"query\":\"topic\"}", onlineOnly = true),
    )

    val toolNames: Set<String> = tools.map { it.name }.toSet()

    fun find(name: String): JarvisToolSpec? = tools.firstOrNull { it.name == name }

    fun activeTools(onlineModeEnabled: Boolean): List<JarvisToolSpec> =
        tools.filter { !it.onlineOnly || onlineModeEnabled }
}

data class TruthCheckResult(
    val label: TruthLabel,
    val body: String,
    val sourceCitation: String,
    val downgraded: Boolean = false,
)

/**
 * Anti-hallucination self-check engine.
 * - Prefers VERIFIED output copied directly from deterministic tools.
 * - Downgrades ungrounded LLM claims lacking source evidence.
 */
object TruthEngine {
    private val numberRegex = Regex("\\b\\d+(?:[.,]\\d+)?\\b")

    fun verifyResponse(
        proposedText: String,
        toolOutput: String?,
        sourceCitation: String,
        isFromMemory: Boolean = false,
        isLlmGenerated: Boolean = false,
    ): TruthCheckResult {
        val trimmed = proposedText.trim()
        if (trimmed.isBlank()) {
            return TruthCheckResult(
                label = TruthLabel.DONT_KNOW,
                body = "I don't have enough verified information to answer that yet.",
                sourceCitation = "no source",
                downgraded = true,
            )
        }
        val lower = trimmed.lowercase()
        if (lower.contains("i don't know") || lower.contains("do not know") || lower.contains("cannot verify") || lower.contains("জানি না")) {
            return TruthCheckResult(TruthLabel.DONT_KNOW, trimmed, sourceCitation.ifBlank { "self-check" })
        }
        if (isFromMemory) {
            return TruthCheckResult(
                label = TruthLabel.MEMORY,
                body = trimmed,
                sourceCitation = sourceCitation.ifBlank { "Room jarvis_memories" },
            )
        }
        if (!isLlmGenerated && !toolOutput.isNullOrBlank()) {
            return TruthCheckResult(
                label = TruthLabel.VERIFIED,
                body = trimmed,
                sourceCitation = sourceCitation.ifBlank { "deterministic tool" },
            )
        }
        if (isLlmGenerated) {
            if (toolOutput.isNullOrBlank()) {
                return TruthCheckResult(
                    label = TruthLabel.INFERENCE,
                    body = trimmed,
                    sourceCitation = sourceCitation.ifBlank { "local LLM (no tool source)" },
                    downgraded = true,
                )
            }
            val toolNumbers = numberRegex.findAll(toolOutput).map { it.value }.toSet()
            val claimNumbers = numberRegex.findAll(trimmed).map { it.value }.toSet()
            val ungroundedNumbers = claimNumbers.filter { it !in toolNumbers }
            return if (ungroundedNumbers.isEmpty()) {
                TruthCheckResult(
                    label = TruthLabel.VERIFIED,
                    body = trimmed,
                    sourceCitation = sourceCitation.ifBlank { "tool output verified" },
                )
            } else {
                TruthCheckResult(
                    label = TruthLabel.INFERENCE,
                    body = "$trimmed\n\n[Truth check: unverified numeric token(s) ${ungroundedNumbers.take(4).joinToString(", ")} not found in tool output; downgraded to INFERENCE.]",
                    sourceCitation = sourceCitation.ifBlank { "partial tool match" },
                    downgraded = true,
                )
            }
        }
        return TruthCheckResult(TruthLabel.DONT_KNOW, trimmed, "unverified")
    }
}

data class CuriosityQuestion(
    val memoryKey: String,
    val category: JarvisMemoryCategory,
    val promptEn: String,
    val promptBn: String,
    val quickOptions: List<String> = emptyList(),
)

data class DailyBrief(
    val greeting: String,
    val batteryPercent: Int,
    val isCharging: Boolean,
    val batteryTempC: Float,
    val freeStorageBytes: Long,
    val totalStorageBytes: Long,
    val pendingApprovals: Int,
    val remindersToday: List<String>,
    val observation: String,
    val generatedAt: Long,
)

data class BatterySnapshot(
    val percent: Int = -1,
    val isCharging: Boolean = false,
    val temperatureC: Float = 0f,
    val voltageMv: Int = 0,
)

data class VoiceCapabilityStatus(
    val onDeviceSttAvailable: Boolean,
    val sttLabel: String,
    val ttsReady: Boolean,
    val ttsBanglaAvailable: Boolean,
    val ttsLabel: String,
    val wakeWordSupported: Boolean = false,
    val wakeWordNote: String = "Experimental wake word is OFF (not bundled; continuous listening drains battery).",
    val dndNote: String = "",
    val sttLabelShort: String = "",
    val banglaVoiceNotice: String = "",
)

data class HealthSnapshot(
    val appVersionName: String,
    val appVersionCode: Int,
    val modelStatusLabel: String,
    val nativeLibLoaded: Boolean,
    val availableRamBytes: Long,
    val totalRamBytes: Long,
    val freeStorageBytes: Long,
    val totalStorageBytes: Long,
    val battery: BatterySnapshot,
    val errorLogCount: Int,
    val warningLogCount: Int,
    val memoryItemCount: Int,
    val skillCount: Int,
    val pendingProposalCount: Int,
    val sandboxBytes: Long,
    val lastBackupAt: Long?,
    val lastReflectionAt: Long?,
    val maintenanceProposals: List<String>,
)

data class JarvisSandboxEntry(
    val name: String,
    val relativePath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModified: Long,
)

data class JarvisSkillTestResult(
    val passed: Boolean,
    val total: Int,
    val passedCount: Int,
    val details: String,
)

data class CommandRouterOutcome(
    val handled: Boolean,
    val toolName: String,
    val title: String,
    val body: String,
    val truthLabel: TruthLabel,
    val engineLabel: String,
    val sourceCitation: String,
    val permissionLevel: PermissionLevel,
    val pendingOpsCount: Int = 0,
    val followUpMessage: CommandMessageEntity? = null,
)
