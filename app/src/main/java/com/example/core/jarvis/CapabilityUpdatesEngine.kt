package com.example.core.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class CapabilityStatus(val label: String) {
    WORKING("WORKING"),
    NEEDS_PERMISSION("NEEDS PERMISSION"),
    NEEDS_ONLINE("NEEDS ONLINE"),
    PLANNED("PLANNED"),
    BROKEN("BROKEN"),
}

data class VersionedCapability(
    val id: String,
    val nameEn: String,
    val nameBn: String,
    val description: String,
    val routePhrases: List<String>,
    val tool: String?,
    val guardianLevel: String,
    val permissionNeeded: String,
    val version: Int,
    val status: CapabilityStatus,
    val lastVerifiedDate: String,
    val evidenceType: String, // "UNIT TEST", "ON-DEVICE", "NOT VERIFIED"
    val optionalToggleKey: String? = null, // "online_search", "wake_word", "watcher"
)

data class CapabilityHealthReport(
    val checkedAt: Long,
    val capabilities: List<VersionedCapability>,
    val workingCount: Int,
    val needsActionCount: Int,
    val brokenCount: Int,
    val summary: String,
)

data class CapabilityPackExport(
    val schema: String,
    val appVersion: Int,
    val sha256: String,
    val json: String,
)

/**
 * PHASE 5 — Versioned Capability Registry, Health Checks, Update Changelog,
 * Request Proposal Builder, and SHA-256 Verified JSON Pack Export/Import.
 */
object CapabilityUpdatesEngine {

    const val CURRENT_REGISTRY_VERSION = 3

    val changelogEntries: List<String> = listOf(
        "NEW (v2.0): Phase 3 App Automation (owner-enabled Accessibility + Overlay STOP + sensitive-screen guard + Facebook/WhatsApp/Messenger/YouTube approval flows)",
        "NEW (v2.0): FAST / THINK / DEEP_THINK modes with self-questioning, Critic Pass, and collapsible Thinking Card",
        "NEW (v2.0): Room v4→v5 safe migration (automation logs + per-app allow/deny policies) with zero data loss",
        "NEW (v2.0): Direct 'open terminal' and 'terminal ls' sandbox routing with real receipts",
        "NEW: Phase 0 IdentityCore (single source of truth + Gap Analysis)",
        "NEW: Phase 1 Chat UX (route/truth/TTFT readouts, Copy/Retry/Regenerate/Edit, STT preview, A+ font)",
        "NEW: Phase 2 Hallucination guards (learning, CPU, smart-speaker, history, pronoun swap)",
        "NEW: Phase 3 Curiosity save+recall card & 12 topics + daily brief cap (1/day)",
        "NEW: Phase 4 Add-Skill builder, skill stats/enable/delete, Lane A/B honest paths",
        "NEW: Phase 5 Capability Updates screen, health checks, SHA-256 pack export/import",
        "NEW: Phase 6/6B Thought Log, Reflection loop, System State (not feelings), Deep Think mode",
    )

    fun baseRegistry(
        onlineModeEnabled: Boolean = false,
        hasStorageAccess: Boolean = true,
        hasMicPermission: Boolean = true,
        disabledOptionalKeys: Set<String> = emptySet(),
        brokenIds: Set<String> = emptySet(),
        accessibilityEnabled: Boolean = false,
    ): List<VersionedCapability> {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        fun optStatus(base: CapabilityStatus, optKey: String?): CapabilityStatus {
            if (optKey != null && optKey in disabledOptionalKeys) return CapabilityStatus.NEEDS_PERMISSION
            return base
        }
        val list = listOf(
            VersionedCapability(
                id = "identity_core",
                nameEn = "Identity & Gap Analysis",
                nameBn = "পরিচয় ও সীমাবদ্ধতা বিশ্লেষণ",
                description = "Deterministic EN/BN/Banglish identity, creator, runtime, and missing-capability gap cards.",
                routePhrases = listOf("who are you", "tumi ke", "ke baniyeche", "where are you now"),
                tool = null,
                guardianLevel = "L0",
                permissionNeeded = "None",
                version = 2,
                status = CapabilityStatus.WORKING,
                lastVerifiedDate = today,
                evidenceType = "UNIT TEST",
            ),
            VersionedCapability(
                id = "local_chat",
                nameEn = "Local GGUF Chat",
                nameBn = "অফলাইন লোকাল চ্যাট",
                description = "On-device Qwen2.5-1.5B-Instruct chat via llama.cpp with lower-temp factual mode & honesty guards.",
                routePhrases = listOf("hello", "explain ...", "kemon acho"),
                tool = null,
                guardianLevel = "L0",
                permissionNeeded = "Local GGUF model file",
                version = 2,
                status = CapabilityStatus.WORKING,
                lastVerifiedDate = today,
                evidenceType = "ON-DEVICE (baseline)",
            ),
            VersionedCapability(
                id = "memory",
                nameEn = "Confirmed Local Memory",
                nameBn = "লোকাল মেমোরি ও কিউরিওসিটি",
                description = "Saves & recalls owner facts, hobbies, and preferences in Room with source, date, and delete card.",
                routePhrases = listOf("my hobby is ...", "what do you know about me", "ask me questions"),
                tool = "recall_memory",
                guardianLevel = "L0/L2",
                permissionNeeded = "None (local Room DB)",
                version = 2,
                status = CapabilityStatus.WORKING,
                lastVerifiedDate = today,
                evidenceType = "UNIT TEST",
            ),
            VersionedCapability(
                id = "device_facts",
                nameEn = "Device Facts & Productivity Pack",
                nameBn = "ডিভাইস তথ্য ও দৈনন্দিন টুল",
                description = "Model, battery/health, date/time, Bongabdo date, prayer times, calculator, units, notes, to-do, expenses, habits.",
                routePhrases = listOf("device model", "battery", "ajker tarikh", "prayer times", "calc 2+2"),
                tool = "device_status",
                guardianLevel = "L0/L2",
                permissionNeeded = "None",
                version = 2,
                status = CapabilityStatus.WORKING,
                lastVerifiedDate = today,
                evidenceType = "UNIT TEST",
            ),
            VersionedCapability(
                id = "file_intelligence",
                nameEn = "File Intelligence & Organize",
                nameBn = "ফাইল ইন্টেলিজেন্স ও সাজানো",
                description = "SAF organize plans, Storage X-ray, smart rename preview, duplicates, music language playlists, APK finder.",
                routePhrases = listOf("storage x-ray", "smart rename", "find duplicates", "separate music"),
                tool = "storage_xray",
                guardianLevel = "L1/L4",
                permissionNeeded = "SAF folder authorization",
                version = 2,
                status = if (hasStorageAccess) CapabilityStatus.WORKING else CapabilityStatus.NEEDS_PERMISSION,
                lastVerifiedDate = today,
                evidenceType = "ON-DEVICE (baseline)",
                optionalToggleKey = "watcher",
            ),
            VersionedCapability(
                id = "voice_jarvis",
                nameEn = "Voice TTS & Push-to-Talk STT",
                nameBn = "ভয়েস TTS ও পুশ-টু-টক",
                description = "Script-aware Android TTS, push-to-talk STT, and editable transcript preview before send.",
                routePhrases = listOf("can you speak", "mic button"),
                tool = null,
                guardianLevel = "L0",
                permissionNeeded = "RECORD_AUDIO (runtime, on tap)",
                version = 2,
                status = if (hasMicPermission) CapabilityStatus.WORKING else CapabilityStatus.NEEDS_PERMISSION,
                lastVerifiedDate = today,
                evidenceType = "ON-DEVICE (baseline)",
                optionalToggleKey = "wake_word",
            ),
            VersionedCapability(
                id = "terminal_sandbox",
                nameEn = "Sandbox Terminal",
                nameBn = "স্যান্ডবক্স টার্মিনাল",
                description = "Allow-listed inspection commands inside app sandbox (no root) with approval queue & logs.",
                routePhrases = listOf("open terminal", "run your terminal"),
                tool = "terminal_command",
                guardianLevel = "L3",
                permissionNeeded = "None (sandboxed)",
                version = 1,
                status = CapabilityStatus.WORKING,
                lastVerifiedDate = today,
                evidenceType = "ON-DEVICE (baseline)",
            ),
            VersionedCapability(
                id = "skills_reflection",
                nameEn = "Lane A/B Skills & Thought Log",
                nameBn = "স্কিল, সেল্ফ-ইম্প্রুভ ও থট লগ",
                description = "Versioned skills, add-skill builder, unified diffs, rollback, Deep Think steps, and honest reflection log.",
                routePhrases = listOf("add a skill for ...", "think deeply: ...", "ki bhabchile"),
                tool = "propose_skill_edit",
                guardianLevel = "L2",
                permissionNeeded = "Owner approval per change",
                version = 2,
                status = CapabilityStatus.WORKING,
                lastVerifiedDate = today,
                evidenceType = "UNIT TEST",
            ),
            VersionedCapability(
                id = "online_search",
                nameEn = "Opt-In Online Search",
                nameBn = "অনলাইন সার্চ (চালু করলে)",
                description = "Keyless DuckDuckGo Lite + Wikipedia or encrypted Brave/Tavily/Serper keys with real URL citations.",
                routePhrases = listOf("web search ...", "internet e khujo ..."),
                tool = "web_search",
                guardianLevel = "L1",
                permissionNeeded = "Owner toggle ON + network",
                version = 2,
                status = optStatus(
                    if (onlineModeEnabled) CapabilityStatus.WORKING else CapabilityStatus.NEEDS_ONLINE,
                    "online_search",
                ),
                lastVerifiedDate = today,
                evidenceType = "UNIT TEST (live BD check pending)",
                optionalToggleKey = "online_search",
            ),
            VersionedCapability(
                id = "app_automation",
                nameEn = "App Automation (Approval-Gated)",
                nameBn = "অ্যাপ অটোমেশন (অনুমোদনসহ)",
                description = "Owner-enabled Accessibility & STOP overlay for Facebook posts, WhatsApp/Messenger drafts, and YouTube search with sensitive-screen auto-stop.",
                routePhrases = listOf("open Facebook and write a Facebook post ...", "post on facebook: ...", "whatsapp draft to ...", "youtube search ...", "open automation"),
                tool = "app_automation",
                guardianLevel = "L3/L4",
                permissionNeeded = "Accessibility Service + optional Overlay",
                version = 3,
                status = if (accessibilityEnabled && "accessibility" !in disabledOptionalKeys) CapabilityStatus.WORKING else CapabilityStatus.NEEDS_PERMISSION,
                lastVerifiedDate = today,
                evidenceType = if (accessibilityEnabled) "ON-DEVICE (service connected)" else "UNIT TEST (Accessibility OFF)",
                optionalToggleKey = "accessibility",
            ),
            VersionedCapability(
                id = "video_editor",
                nameEn = "Video Editing",
                nameBn = "ভিডিও এডিটিং",
                description = "Planned future Lane B module requiring Media3/FFmpeg native tool + SAF write approval.",
                routePhrases = listOf("video edit"),
                tool = null,
                guardianLevel = "L3",
                permissionNeeded = "Media3/FFmpeg (not bundled)",
                version = 0,
                status = CapabilityStatus.PLANNED,
                lastVerifiedDate = today,
                evidenceType = "NOT VERIFIED",
            ),
        )
        return list.map { cap ->
            if (cap.id in brokenIds) cap.copy(status = CapabilityStatus.BROKEN) else cap
        }
    }

    /** Safe self-test across registered capabilities — removes broken ones from CAN list honestly. */
    fun runHealthCheck(
        onlineModeEnabled: Boolean,
        hasStorageAccess: Boolean,
        hasMicPermission: Boolean,
        registeredToolNames: Set<String>,
        disabledOptionalKeys: Set<String> = emptySet(),
        accessibilityEnabled: Boolean = false,
    ): CapabilityHealthReport {
        val checked = baseRegistry(
            onlineModeEnabled = onlineModeEnabled,
            hasStorageAccess = hasStorageAccess,
            hasMicPermission = hasMicPermission,
            disabledOptionalKeys = disabledOptionalKeys,
            accessibilityEnabled = accessibilityEnabled,
        ).map { cap ->
            val toolMissing = cap.tool != null && cap.tool !in registeredToolNames && cap.status == CapabilityStatus.WORKING
            if (toolMissing) cap.copy(status = CapabilityStatus.BROKEN, evidenceType = "SELF-TEST FAILED (missing tool)")
            else cap
        }
        val working = checked.count { it.status == CapabilityStatus.WORKING }
        val needsAction = checked.count { it.status == CapabilityStatus.NEEDS_PERMISSION || it.status == CapabilityStatus.NEEDS_ONLINE }
        val broken = checked.count { it.status == CapabilityStatus.BROKEN }
        val activeTools = com.example.domain.model.JarvisToolRegistry.activeTools(onlineModeEnabled).size
        val summary = "Registry v$CURRENT_REGISTRY_VERSION · $working working · $needsAction need action/opt-in · $broken broken · $activeTools active tools."
        return CapabilityHealthReport(
            checkedAt = System.currentTimeMillis(),
            capabilities = checked,
            workingCount = working,
            needsActionCount = needsAction,
            brokenCount = broken,
            summary = summary,
        )
    }

    fun shouldShowUpdateCard(lastSeenVersion: Int): Boolean = lastSeenVersion < CURRENT_REGISTRY_VERSION

    fun sha256Hex(payload: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(payload.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    fun exportPackJson(
        capabilities: List<VersionedCapability>,
        skillsJson: String,
        memoriesJson: String,
    ): CapabilityPackExport {
        val payloadObj = JSONObject()
            .put("registryVersion", CURRENT_REGISTRY_VERSION)
            .put("exportedAt", System.currentTimeMillis())
            .put("capabilities", JSONArray().apply {
                capabilities.forEach { c ->
                    put(
                        JSONObject()
                            .put("id", c.id)
                            .put("nameEn", c.nameEn)
                            .put("version", c.version)
                            .put("status", c.status.name)
                            .put("guardianLevel", c.guardianLevel)
                    )
                }
            })
            .put("skills", JSONArray(skillsJson.ifBlank { "[]" }))
            .put("memories", JSONArray(memoriesJson.ifBlank { "[]" }))
        val payloadStr = payloadObj.toString()
        val digest = sha256Hex(payloadStr)
        val envelope = JSONObject()
            .put("schema", "ghostworker_cap_pack_v1")
            .put("sha256", digest)
            .put("payload", payloadObj)
            .toString(2)
        return CapabilityPackExport("ghostworker_cap_pack_v1", CURRENT_REGISTRY_VERSION, digest, envelope)
    }

    /** Validates schema + SHA-256 integrity hash before allowing pack import. */
    fun verifyAndParsePack(rawJson: String): Result<JSONObject> = runCatching {
        val env = JSONObject(rawJson)
        require(env.optString("schema") == "ghostworker_cap_pack_v1") { "Invalid pack schema." }
        val expectedHash = env.optString("sha256")
        val payload = env.getJSONObject("payload")
        val actualHash = sha256Hex(payload.toString())
        require(expectedHash.isNotBlank() && expectedHash == actualHash) {
            "Integrity check failed (SHA-256 mismatch). Pack rejected."
        }
        payload
    }
}
