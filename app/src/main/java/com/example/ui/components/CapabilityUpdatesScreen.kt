package com.example.ui.components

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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.jarvis.CapabilityHealthReport
import com.example.core.jarvis.CapabilityStatus
import com.example.core.jarvis.CapabilityUpdatesEngine
import com.example.core.jarvis.VersionedCapability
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
fun CapabilityUpdatesScreen(
    capabilities: List<VersionedCapability>,
    healthReport: CapabilityHealthReport?,
    showNewBuildCard: Boolean,
    onlineSearchEnabled: Boolean,
    disabledOptionalKeys: Set<String>,
    accessibilityEnabled: Boolean = false,
    onDismissNewBuildCard: () -> Unit,
    onRunHealthCheck: () -> Unit,
    onToggleOptionalCap: (String, Boolean) -> Unit,
    onProposeCapability: (String) -> Unit,
    onExportPack: () -> Unit,
    onImportPack: () -> Unit,
    onClose: () -> Unit,
) {
    BackHandler { onClose() }
    var showAddDialog by remember { mutableStateOf(false) }
    var reqText by remember { mutableStateOf("") }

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
            IconButton(onClick = onClose, modifier = Modifier.testTag("cap_updates_back")) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Close capabilities", tint = GlyphWhite)
            }
            Text("CAPABILITY // REGISTRY v${CapabilityUpdatesEngine.CURRENT_REGISTRY_VERSION}", style = MaterialTheme.typography.headlineSmall, color = GlyphWhite, modifier = Modifier.weight(1f))
            SignalBadge(
                text = "${capabilities.count { it.status == CapabilityStatus.WORKING }} OK",
                color = SignalGreen,
                backgroundColor = SurfacePanel,
                modifier = Modifier.padding(end = 10.dp),
            )
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (showNewBuildCard) {
                item {
                    GhostPanel(borderColor = SignalCyan, padding = 12.dp) {
                        Text("NEW CAPABILITIES IN v${CapabilityUpdatesEngine.CURRENT_REGISTRY_VERSION}", style = MaterialTheme.typography.labelLarge, color = SignalCyan)
                        Spacer(Modifier.height(6.dp))
                        CapabilityUpdatesEngine.changelogEntries.forEach { line ->
                            Text("• $line", style = MaterialTheme.typography.bodySmall, color = GlyphWhite)
                        }
                        Spacer(Modifier.height(8.dp))
                        GhostActionButton(
                            label = "GOT IT (DON'T SHOW AGAIN)",
                            onClick = onDismissNewBuildCard,
                            primary = true,
                            modifier = Modifier.fillMaxWidth().testTag("cap_new_dismiss"),
                        )
                    }
                }
            }

            item {
                val activeTools = com.example.domain.model.JarvisToolRegistry.activeTools(onlineSearchEnabled).size
                GhostPanel(padding = 12.dp) {
                    Text(
                        "Live state: Online Search=${if (onlineSearchEnabled) "ON" else "OFF"} · Accessibility=${if (accessibilityEnabled) "ON" else "OFF"} · $activeTools active tools",
                        style = MaterialTheme.typography.labelSmall,
                        color = SignalCyan,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Honest delivery: Lane A capability packs (skills/prompts/routes) import via SHA-256 verified JSON with rollback. Core features require a new APK CI build + owner install.",
                        style = MaterialTheme.typography.labelSmall,
                        color = GlyphGrey,
                    )
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        GhostChipButton(label = "RUN HEALTH CHECK", selected = true, accentColor = SignalGreen, onClick = onRunHealthCheck, modifier = Modifier.testTag("cap_health_btn"))
                        GhostChipButton(label = "ADD CAPABILITY", selected = true, accentColor = SignalCyan, onClick = { showAddDialog = true }, modifier = Modifier.testTag("cap_add_btn"))
                        GhostChipButton(label = "EXPORT PACK", selected = false, onClick = onExportPack, modifier = Modifier.testTag("cap_export_btn"))
                        GhostChipButton(label = "IMPORT PACK", selected = false, onClick = onImportPack, modifier = Modifier.testTag("cap_import_btn"))
                    }
                    healthReport?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it.summary, style = MaterialTheme.typography.labelSmall, color = if (it.brokenCount > 0) SignalRed else SignalGreen)
                    }
                }
            }

            item {
                SectionHeader(title = "REGISTERED CAPABILITIES", meta = "${capabilities.size} TOTAL")
            }

            items(capabilities, key = { it.id }) { cap ->
                val statusColor = when (cap.status) {
                    CapabilityStatus.WORKING -> SignalGreen
                    CapabilityStatus.NEEDS_ONLINE, CapabilityStatus.NEEDS_PERMISSION -> SignalAmber
                    CapabilityStatus.PLANNED -> GlyphDim
                    CapabilityStatus.BROKEN -> SignalRed
                }
                GhostPanel(borderColor = if (cap.status == CapabilityStatus.BROKEN) SignalRed else HairlineBorder, padding = 12.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${cap.nameEn} (v${cap.version})", style = MaterialTheme.typography.titleMedium, color = GlyphWhite)
                            Text(cap.nameBn, style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                        }
                        SignalBadge(text = cap.status.label, color = statusColor, backgroundColor = SurfacePanel)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(cap.description, style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Guardian ${cap.guardianLevel} · ${cap.permissionNeeded} · Tool: ${cap.tool ?: "built-in"}\nEvidence: ${cap.evidenceType} (${cap.lastVerifiedDate})",
                        style = MaterialTheme.typography.labelSmall,
                        color = GlyphDim,
                    )
                    if (cap.optionalToggleKey != null) {
                        val checked = when (cap.optionalToggleKey) {
                            "online_search" -> onlineSearchEnabled && cap.optionalToggleKey !in disabledOptionalKeys
                            "accessibility" -> accessibilityEnabled && cap.optionalToggleKey !in disabledOptionalKeys
                            else -> cap.optionalToggleKey !in disabledOptionalKeys
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Enabled", style = MaterialTheme.typography.labelSmall, color = GlyphGrey)
                            Switch(
                                checked = checked,
                                onCheckedChange = { onToggleOptionalCap(cap.optionalToggleKey, it) },
                                modifier = Modifier.testTag("cap_toggle_${cap.id}"),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            containerColor = SurfacePanel,
            title = { Text("PROPOSE NEW CAPABILITY", style = MaterialTheme.typography.titleSmall, color = GlyphWhite) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Describe what capability you want. Jarvis will analyze missing tools, permissions, risk, and Lane A/B path — never installed silently.",
                        style = MaterialTheme.typography.bodySmall,
                        color = GlyphGrey,
                    )
                    OutlinedTextField(
                        value = reqText,
                        onValueChange = { reqText = it },
                        label = { Text("e.g. expense report / video edit") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (reqText.isNotBlank()) {
                            onProposeCapability(reqText.trim())
                            reqText = ""
                            showAddDialog = false
                        }
                    }
                ) { Text("CREATE PROPOSAL", color = SignalCyan) }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("CANCEL", color = GlyphGrey) }
            },
        )
    }
}
