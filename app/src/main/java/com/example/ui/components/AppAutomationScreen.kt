package com.example.ui.components

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.common.Formatters
import com.example.core.jarvis.AppAutomationEngine
import com.example.core.jarvis.AutomationApp
import com.example.core.jarvis.AutomationPlan
import com.example.core.jarvis.GhostAccessibilityService
import com.example.core.jarvis.OwnerAuthManager
import com.example.data.local.database.AppPolicyEntity
import com.example.data.local.database.AutomationLogEntity
import com.example.data.local.database.AutomationRecipeEntity
import com.example.ui.theme.GhostActionButton
import com.example.ui.theme.GhostChipButton
import com.example.ui.theme.GhostPanel
import com.example.ui.theme.GlyphDim
import com.example.ui.theme.GlyphGrey
import com.example.ui.theme.GlyphWhite
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.OledBlack
import com.example.ui.theme.SectionHeader
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalBadge
import com.example.ui.theme.SignalCyan
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.SignalRed
import com.example.ui.theme.SurfacePanel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppAutomationScreen(
    accessibilityConnected: Boolean,
    activePackage: String,
    screenSummary: List<String>,
    sensitiveStopReason: String?,
    activePlan: AutomationPlan?,
    debugLog: List<String> = emptyList(),
    detectedChoices: List<String> = emptyList(),
    activePlayerState: String = "none",
    isRecordingRecipe: Boolean = false,
    recordedSteps: List<String> = emptyList(),
    recipes: List<AutomationRecipeEntity> = emptyList(),
    floatingOrbEnabled: Boolean = false,
    orbState: String = "IDLE",
    policies: List<AppPolicyEntity>,
    logs: List<AutomationLogEntity>,
    onToggleAppPolicy: (AutomationApp, Boolean) -> Unit,
    onSubmitPlan: (AutomationPlan, Boolean) -> Unit,
    onConfirmFinalTap: (AutomationPlan) -> Unit = {},
    onTapChoice: (Int) -> Unit = {},
    onControlMedia: (String) -> Unit = {},
    onToggleFloatingOrb: (Boolean) -> Unit = {},
    onStartRecordingRecipe: () -> Unit = {},
    onStopAndSaveRecipe: (String) -> Unit = {},
    onRunRecipe: (AutomationRecipeEntity) -> Unit = {},
    onDeleteRecipe: (Long) -> Unit = {},
    onClearDebugLog: () -> Unit = {},
    onEmergencyStop: () -> Unit,
    onClearLogs: () -> Unit,
    onClose: () -> Unit,
) {
    BackHandler { onClose() }
    val context = LocalContext.current
    val activity = context as? Activity
    val overlayGranted = remember(accessibilityConnected) { GhostAccessibilityService.canDrawOverlays(context) }
    val policyMap = remember(policies) { policies.associateBy { it.packageName } }

    var selectedPreset by remember { mutableStateOf("FB") }
    var draftInput by remember { mutableStateOf("") }
    var recipientInput by remember { mutableStateOf("") }
    var shortsCount by remember { mutableIntStateOf(5) }
    var shortsSeconds by remember { mutableIntStateOf(15) }
    var recipeNameInput by remember { mutableStateOf("") }
    var biometricStatus by remember { mutableStateOf<String?>(null) }
    var pendingApprovePlan by remember { mutableStateOf<AutomationPlan?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OledBlack)
            .safeDrawingPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, HairlineBorder)
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose, modifier = Modifier.testTag("automation_back")) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Close automation", tint = GlyphWhite)
            }
            JarvisOrb(state = orbState, size = 24.dp)
            Spacer(Modifier.width(8.dp))
            Text("APP // AUTOMATION v3", style = MaterialTheme.typography.headlineSmall, color = GlyphWhite, modifier = Modifier.weight(1f))
            SignalBadge(
                text = if (accessibilityConnected) "SVC ON" else "SVC OFF",
                color = if (accessibilityConnected) SignalGreen else SignalAmber,
                backgroundColor = SurfacePanel,
                modifier = Modifier.padding(end = 10.dp),
            )
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                GhostPanel(borderColor = if (sensitiveStopReason != null) SignalRed else SignalCyan, padding = 12.dp) {
                    Text("OWNER CONTROLS & PRIVACY", style = MaterialTheme.typography.labelLarge, color = SignalCyan)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Strictly local screen reading (ignores GHOST//WORKER's own UI). Zero silent posts, sends, exports, or likes. Auto-stops on real password inputs, OTP/PIN fields, or banking apps — normal WhatsApp chat previews never false-stop.",
                        style = MaterialTheme.typography.bodySmall,
                        color = GlyphGrey,
                    )
                    if (!accessibilityConnected) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Restricted setting fix (Android 13–15): App info > ⋮ (top-right) > Allow restricted settings > Accessibility ON.",
                            style = MaterialTheme.typography.labelSmall,
                            color = SignalAmber,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        GhostActionButton(
                            label = if (accessibilityConnected) "ACCESSIBILITY ON" else "ENABLE ACCESSIBILITY",
                            onClick = { GhostAccessibilityService.openAccessibilitySettings(context) },
                            primary = !accessibilityConnected,
                            modifier = Modifier.testTag("automation_open_accessibility"),
                        )
                        if (!accessibilityConnected) {
                            GhostActionButton(
                                label = "APP INFO (RESTRICTED)",
                                onClick = { GhostAccessibilityService.openAppInfoSettings(context) },
                                modifier = Modifier.testTag("automation_open_app_info"),
                            )
                        }
                        GhostActionButton(
                            label = if (overlayGranted) "OVERLAY ON" else "ENABLE OVERLAY",
                            onClick = { GhostAccessibilityService.openOverlaySettings(context) },
                        )
                        GhostActionButton(
                            label = "STOP NOW",
                            onClick = onEmergencyStop,
                            destructive = true,
                            modifier = Modifier.testTag("automation_emergency_stop"),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Outside-App Floating Orb", style = MaterialTheme.typography.labelLarge, color = GlyphWhite)
                            Text("Tap floating 'J' bubble outside app to return. Owner-enabled overlay only.", style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                        }
                        Switch(
                            checked = floatingOrbEnabled,
                            onCheckedChange = onToggleFloatingOrb,
                        )
                    }
                    if (!sensitiveStopReason.isNullOrBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text("LAST SAFETY STOP: $sensitiveStopReason", style = MaterialTheme.typography.labelSmall, color = SignalRed)
                    }
                }
            }

            if (activePlayerState != "none") {
                item {
                    GhostPanel(borderColor = SignalGreen, padding = 12.dp) {
                        SectionHeader(title = "ACTIVE PLAYER RECEIPT", meta = "LIVE")
                        Text(activePlayerState, style = MaterialTheme.typography.bodySmall, color = GlyphWhite)
                        Spacer(Modifier.height(6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GhostChipButton(label = "PAUSE", selected = false, onClick = { onControlMedia("pause") })
                            GhostChipButton(label = "RESUME", selected = false, onClick = { onControlMedia("play") })
                            GhostChipButton(label = "NEXT", selected = false, onClick = { onControlMedia("next") })
                        }
                    }
                }
            }

            if (detectedChoices.isNotEmpty()) {
                item {
                    GhostPanel(borderColor = SignalAmber, padding = 12.dp) {
                        SectionHeader(title = "SCREEN CHOICES (TAP TO PICK)", meta = "${detectedChoices.size}")
                        Spacer(Modifier.height(4.dp))
                        detectedChoices.forEachIndexed { idx, label ->
                            GhostActionButton(
                                label = "${idx + 1}. ${label.take(44)}",
                                onClick = { onTapChoice(idx) },
                                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            )
                        }
                    }
                }
            }

            if (activePlan != null) {
                item {
                    val stateColor = when (activePlan.status) {
                        AppAutomationEngine.STATE_DONE -> SignalGreen
                        AppAutomationEngine.STATE_FAILED, "STOPPED_SENSITIVE", "STOPPED_OWNER", "DENIED_APP" -> SignalRed
                        else -> SignalAmber
                    }
                    GhostPanel(borderColor = stateColor, padding = 12.dp) {
                        SectionHeader(title = "ACTIVE PLAN", meta = activePlan.status)
                        Spacer(Modifier.height(4.dp))
                        Text(activePlan.taskTitle, style = MaterialTheme.typography.labelLarge, color = GlyphWhite)
                        Text(activePlan.receiptSummary, style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                        Spacer(Modifier.height(6.dp))
                        activePlan.steps.forEach { s ->
                            Text(
                                "${s.index}. [${s.status.name}] ${s.targetLabel}${if (s.note.isNotBlank()) " — ${s.note}" else ""}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (s.requiresApproval) SignalAmber else GlyphDim,
                            )
                        }
                        if (activePlan.status == AppAutomationEngine.STATE_WAIT_APPROVAL) {
                            Spacer(Modifier.height(8.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                GhostActionButton(
                                    label = when {
                                        activePlan.targetApp == AutomationApp.FACEBOOK -> "APPROVE & TAP POST"
                                        activePlan.recipeType == AutomationPlan.RECIPE_CAPCUT_SLIDESHOW -> "APPROVE & EXPORT"
                                        else -> "APPROVE & SEND"
                                    },
                                    onClick = { onConfirmFinalTap(activePlan) },
                                    primary = true,
                                    modifier = Modifier.testTag("automation_confirm_final"),
                                )
                                GhostActionButton(
                                    label = "CANCEL",
                                    onClick = onEmergencyStop,
                                    destructive = true,
                                )
                            }
                        }
                    }
                }
            }

            item {
                GhostPanel(borderColor = HairlineBorder, padding = 12.dp) {
                    SectionHeader(title = "APPROVAL TASK BUILDER", meta = "PROVEN FLOWS FIRST")
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        listOf(
                            "FB" to "Facebook Post",
                            "WA" to "WhatsApp Draft",
                            "MS" to "Messenger Draft",
                            "YT" to "YT Search",
                            "YT_PLAY" to "YT Play",
                            "YT_SHORTS" to "YT Shorts",
                            "CHROME" to "Chrome Search",
                            "CAPCUT" to "CapCut Slideshow",
                            "FF" to "Free Fire (Menu)",
                        ).forEach { (k, label) ->
                            GhostChipButton(label = label, selected = selectedPreset == k, onClick = { selectedPreset = k })
                        }
                    }
                    if (selectedPreset == "WA" || selectedPreset == "MS") {
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = recipientInput,
                            onValueChange = { recipientInput = it },
                            label = { Text("Recipient name (e.g. Ammu)", style = MaterialTheme.typography.labelSmall) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (selectedPreset == "YT_SHORTS") {
                        Spacer(Modifier.height(6.dp))
                        Text("Shorts count: $shortsCount · Wait fallback: ${shortsSeconds}s each", style = MaterialTheme.typography.labelSmall, color = GlyphGrey)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(3, 5, 10).forEach { c ->
                                GhostChipButton(label = "$c shorts", selected = shortsCount == c, onClick = { shortsCount = c })
                            }
                            listOf(10, 15, 25).forEach { s ->
                                GhostChipButton(label = "${s}s", selected = shortsSeconds == s, onClick = { shortsSeconds = s })
                            }
                        }
                    } else if (selectedPreset != "CAPCUT" && selectedPreset != "FF") {
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = draftInput,
                            onValueChange = { draftInput = it },
                            label = {
                                Text(
                                    when (selectedPreset) {
                                        "YT", "YT_PLAY", "CHROME" -> "Search query (auto-cleans 'then play it')"
                                        else -> "Exact post/message draft"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else if (selectedPreset == "FF") {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Honesty limit: Game menu launch only — ZERO auto-aim, playing, or botting (ToS/anti-cheat safe). Fails honestly if canvas exposes 0 accessibility nodes.",
                            style = MaterialTheme.typography.labelSmall,
                            color = SignalAmber,
                        )
                    } else {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Privacy: zero silent gallery upload. Opens CapCut > New project and waits for owner photo selection & export approval.",
                            style = MaterialTheme.typography.labelSmall,
                            color = GlyphGrey,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    GhostActionButton(
                        label = "PREVIEW & APPROVE PLAN",
                        onClick = {
                            val plan = when (selectedPreset) {
                                "FB" -> if (draftInput.isNotBlank()) AppAutomationEngine.buildFacebookPostPlan(draftInput) else null
                                "WA" -> if (draftInput.isNotBlank()) AppAutomationEngine.buildMessageDraftPlan(AutomationApp.WHATSAPP, recipientInput.ifBlank { "selected chat" }, draftInput) else null
                                "MS" -> if (draftInput.isNotBlank()) AppAutomationEngine.buildMessageDraftPlan(AutomationApp.MESSENGER, recipientInput.ifBlank { "selected chat" }, draftInput) else null
                                "YT" -> if (draftInput.isNotBlank()) AppAutomationEngine.buildYouTubeSearchPlan(AppAutomationEngine.stripYouTubePlayIntent(draftInput, false).first, false) else null
                                "YT_PLAY" -> if (draftInput.isNotBlank()) AppAutomationEngine.buildYouTubeSearchPlan(AppAutomationEngine.stripYouTubePlayIntent(draftInput, true).first, true) else null
                                "YT_SHORTS" -> AppAutomationEngine.buildYouTubeShortsWatcherPlan(shortsCount, shortsSeconds)
                                "CHROME" -> if (draftInput.isNotBlank()) AppAutomationEngine.buildChromeSearchPlan(draftInput) else null
                                "CAPCUT" -> AppAutomationEngine.buildCapCutSlideshowPlan(0)
                                else -> AppAutomationEngine.buildGameMenuPlan("Free Fire", "lobby menu")
                            }
                            if (plan != null) pendingApprovePlan = plan
                        },
                        primary = true,
                        modifier = Modifier.testTag("automation_preview_plan"),
                    )
                }
            }

            item {
                GhostPanel(borderColor = if (isRecordingRecipe) SignalRed else HairlineBorder, padding = 12.dp) {
                    SectionHeader(title = "TEACH-A-FLOW RECORDER", meta = if (isRecordingRecipe) "RECORDING (${recordedSteps.size})" else "${recipes.size} SAVED")
                    Spacer(Modifier.height(4.dp))
                    Text("Record owner-demonstrated taps locally (passwords/sensitive fields excluded). Replay with STOP guard.", style = MaterialTheme.typography.labelSmall, color = GlyphGrey)
                    Spacer(Modifier.height(6.dp))
                    if (isRecordingRecipe) {
                        OutlinedTextField(
                            value = recipeNameInput,
                            onValueChange = { recipeNameInput = it },
                            label = { Text("Recipe name", style = MaterialTheme.typography.labelSmall) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(6.dp))
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!isRecordingRecipe) {
                            GhostActionButton(label = "START RECORDING", onClick = onStartRecordingRecipe, primary = false)
                        } else {
                            GhostActionButton(
                                label = "STOP & SAVE RECIPE",
                                onClick = {
                                    onStopAndSaveRecipe(recipeNameInput.ifBlank { "My Flow" })
                                    recipeNameInput = ""
                                },
                                destructive = true,
                            )
                        }
                    }
                    if (recipes.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        recipes.forEach { rec ->
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(rec.name, style = MaterialTheme.typography.labelLarge, color = GlyphWhite)
                                    Text("${rec.targetPackage} · used ${rec.usageCount}×", style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                                }
                                GhostChipButton(label = "RUN", selected = false, onClick = { onRunRecipe(rec) })
                                Spacer(Modifier.width(4.dp))
                                GhostChipButton(label = "DEL", selected = false, onClick = { onDeleteRecipe(rec.id) })
                            }
                        }
                    }
                }
            }

            item {
                GhostPanel(borderColor = HairlineBorder, padding = 12.dp) {
                    SectionHeader(title = "OWNER-ONLY BIOMETRIC & VOICE", meta = "LOCAL ONLY")
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Android BiometricPrompt protects sensitive actions with zero cloud upload and zero stored face data. Voiceprint matching is a lightweight local acoustic heuristic (NOT forensic biometrics) — hardware accuracy is NOT YET verified on Nothing Phone 3a.",
                        style = MaterialTheme.typography.labelSmall,
                        color = GlyphGrey,
                    )
                    Spacer(Modifier.height(6.dp))
                    GhostActionButton(
                        label = "TEST BIOMETRIC PROMPT",
                        onClick = {
                            if (activity != null) {
                                OwnerAuthManager.promptOwnerVerification(
                                    activity = activity,
                                    title = "Verify Owner",
                                    subtitle = "Required for sensitive GHOST//WORKER actions",
                                ) { _, msg -> biometricStatus = msg }
                            } else {
                                biometricStatus = "Activity unavailable for BiometricPrompt."
                            }
                        },
                    )
                    biometricStatus?.let {
                        Spacer(Modifier.height(4.dp))
                        Text(it, style = MaterialTheme.typography.labelSmall, color = SignalCyan)
                    }
                }
            }

            if (debugLog.isNotEmpty()) {
                item {
                    GhostPanel(borderColor = HairlineBorder, padding = 12.dp) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            SectionHeader(title = "EXECUTION DEBUG LOG", meta = "${debugLog.size}")
                            GhostChipButton(label = "CLEAR", selected = false, onClick = onClearDebugLog)
                        }
                        Spacer(Modifier.height(4.dp))
                        debugLog.takeLast(18).forEach { line ->
                            Text(line, style = MaterialTheme.typography.labelSmall, color = GlyphGrey)
                        }
                    }
                }
            }

            item {
                GhostPanel(borderColor = HairlineBorder, padding = 12.dp) {
                    SectionHeader(title = "PER-APP ALLOW / DENY POLICY", meta = "BANKING ALWAYS BLOCKED")
                    Spacer(Modifier.height(4.dp))
                    AutomationApp.entries.filter { it != AutomationApp.GENERIC }.forEach { app ->
                        val allowed = policyMap[app.packageName]?.allowed ?: app.defaultAllowed
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(app.displayName, style = MaterialTheme.typography.labelLarge, color = GlyphWhite)
                                Text(app.packageName, style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                            }
                            Switch(
                                checked = allowed,
                                onCheckedChange = { onToggleAppPolicy(app, it) },
                            )
                        }
                    }
                }
            }

            if (screenSummary.isNotEmpty() || activePackage.isNotBlank()) {
                item {
                    GhostPanel(borderColor = HairlineBorder, padding = 12.dp) {
                        SectionHeader(title = "LAST LOCAL SCREEN NODES", meta = activePackage.ifBlank { "—" })
                        Spacer(Modifier.height(4.dp))
                        screenSummary.forEach { line ->
                            Text("• $line", style = MaterialTheme.typography.labelSmall, color = GlyphGrey)
                        }
                    }
                }
            }

            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    SectionHeader(title = "AUTOMATION RECEIPTS", meta = "${logs.size}")
                    if (logs.isNotEmpty()) {
                        GhostChipButton(label = "CLEAR", selected = false, onClick = onClearLogs)
                    }
                }
            }

            items(logs, key = { it.id }) { log ->
                GhostPanel(borderColor = HairlineBorder, padding = 10.dp) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(log.taskTitle, style = MaterialTheme.typography.labelLarge, color = GlyphWhite, modifier = Modifier.weight(1f))
                        SignalBadge(
                            text = log.status,
                            color = when (log.status) {
                                "APPROVED", "COMPLETED", "DONE" -> SignalGreen
                                "STOPPED_SENSITIVE", "DENIED_APP", "STOPPED_OWNER", "FAILED" -> SignalRed
                                else -> SignalAmber
                            },
                            backgroundColor = SurfacePanel,
                        )
                    }
                    if (log.draftText.isNotBlank()) {
                        Text("Draft: \"${log.draftText.take(100)}\"", style = MaterialTheme.typography.labelSmall, color = SignalCyan)
                    }
                    Text(log.receiptSummary, style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                    Text(Formatters.shortTime(log.timestamp), style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                }
            }
        }
    }

    pendingApprovePlan?.let { plan ->
        AlertDialog(
            onDismissRequest = { pendingApprovePlan = null },
            title = { Text("Approve ${plan.targetApp.displayName} Plan?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(plan.taskTitle, style = MaterialTheme.typography.labelLarge)
                    if (plan.draftText.isNotBlank()) Text("Exact text: \"${plan.draftText}\"", style = MaterialTheme.typography.bodySmall)
                    if (plan.queryText.isNotBlank()) Text("Query/Target: ${plan.queryText}", style = MaterialTheme.typography.bodySmall)
                    Text("Steps: ${plan.steps.size}. Sensitive screens auto-stop immediately. Post/Send/Export waits for your final tap.", style = MaterialTheme.typography.labelSmall)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onSubmitPlan(plan, true)
                    pendingApprovePlan = null
                }) { Text("APPROVE & RUN NOW") }
            },
            dismissButton = {
                TextButton(onClick = { pendingApprovePlan = null }) { Text("CANCEL") }
            },
        )
    }
}
