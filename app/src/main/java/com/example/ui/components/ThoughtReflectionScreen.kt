package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.common.Formatters
import com.example.core.jarvis.SelfStateSnapshot
import com.example.data.local.database.StandingGoalEntity
import com.example.data.local.database.ThoughtLogEntity
import com.example.ui.theme.GhostActionButton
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
import com.example.ui.theme.SurfacePanel

@Composable
fun ThoughtReflectionScreen(
    selfState: SelfStateSnapshot,
    thoughtLogs: List<ThoughtLogEntity>,
    standingGoals: List<StandingGoalEntity>,
    nightConsolidationEnabled: Boolean,
    nightReport: String,
    onToggleNightConsolidation: (Boolean) -> Unit,
    onRunNightConsolidationNow: () -> Unit,
    onAddStandingGoal: (String) -> Unit,
    onDeleteStandingGoal: (Long) -> Unit,
    onDeleteThought: (Long) -> Unit,
    onClearAllThoughts: () -> Unit,
    onClose: () -> Unit,
) {
    BackHandler { onClose() }
    var newGoal by remember { mutableStateOf("") }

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
            IconButton(onClick = onClose, modifier = Modifier.testTag("thoughts_back")) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Close thoughts", tint = GlyphWhite)
            }
            Text("THOUGHTS & REFLECTION", style = MaterialTheme.typography.headlineSmall, color = GlyphWhite, modifier = Modifier.weight(1f))
            SignalBadge(text = "NOT SENTIENT", color = SignalAmber, backgroundColor = SurfacePanel, modifier = Modifier.padding(end = 10.dp))
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                GhostPanel(borderColor = SignalCyan, padding = 12.dp) {
                    Text("HONEST SYSTEM STATE (NOT FEELINGS)", style = MaterialTheme.typography.labelLarge, color = SignalCyan)
                    Spacer(Modifier.height(6.dp))
                    Text("• Energy (battery/temp): ${selfState.energyLabel}", style = MaterialTheme.typography.bodySmall, color = GlyphWhite)
                    Text("• Load (RAM/CPU): ${selfState.loadLabel}", style = MaterialTheme.typography.bodySmall, color = GlyphWhite)
                    Text("• Confidence (evidence): ${selfState.confidenceLabel}", style = MaterialTheme.typography.bodySmall, color = GlyphWhite)
                    Text("• Curiosity (unknown topics): ${selfState.curiosityCount}", style = MaterialTheme.typography.bodySmall, color = GlyphWhite)
                    Text("• Health (cap checks): ${selfState.healthLabel}", style = MaterialTheme.typography.bodySmall, color = GlyphWhite)
                    Spacer(Modifier.height(4.dp))
                    Text("Jarvis has NO consciousness, feelings, or inner life. This page shows real inspectable software logs & metrics.", style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                }
            }

            item {
                GhostPanel(padding = 12.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Night Consolidation ('dream' metaphor)", style = MaterialTheme.typography.titleSmall, color = GlyphWhite)
                            Text("Charging/idle summary of memories, thoughts & proposals.", style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                        }
                        Switch(
                            checked = nightConsolidationEnabled,
                            onCheckedChange = onToggleNightConsolidation,
                            modifier = Modifier.testTag("night_consolidation_toggle"),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(nightReport, style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                    Spacer(Modifier.height(8.dp))
                    GhostActionButton(
                        label = "RUN CONSOLIDATION SUMMARY NOW",
                        onClick = onRunNightConsolidationNow,
                        modifier = Modifier.fillMaxWidth().testTag("night_consolidation_run"),
                    )
                }
            }

            item {
                SectionHeader(title = "STANDING GOALS (OWNER-APPROVED)", meta = "${standingGoals.size}")
                Spacer(Modifier.height(6.dp))
                GhostPanel(padding = 12.dp) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = newGoal,
                            onValueChange = { newGoal = it },
                            placeholder = { Text("e.g. Keep Downloads tidy") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        GhostActionButton(
                            label = "ADD",
                            onClick = {
                                if (newGoal.isNotBlank()) {
                                    onAddStandingGoal(newGoal.trim())
                                    newGoal = ""
                                }
                            },
                            primary = true,
                        )
                    }
                    if (standingGoals.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        standingGoals.forEach { g ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(g.title, style = MaterialTheme.typography.bodySmall, color = GlyphWhite)
                                    Text("${g.progressNote} · ${g.receiptCount} receipt(s)", style = MaterialTheme.typography.labelSmall, color = SignalGreen)
                                }
                                IconButton(onClick = { onDeleteStandingGoal(g.id) }) {
                                    Icon(Icons.Outlined.Delete, contentDescription = "Delete goal", tint = GlyphDim)
                                }
                            }
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SectionHeader(title = "THOUGHT & DECISION LOG", meta = "${thoughtLogs.size}")
                    if (thoughtLogs.isNotEmpty()) {
                        GhostActionButton(label = "CLEAR", destructive = true, onClick = onClearAllThoughts)
                    }
                }
            }

            if (thoughtLogs.isEmpty()) {
                item {
                    GhostPanel {
                        Text("No thoughts recorded yet. Try 'think deeply: organize my downloads' in Brain.", style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                    }
                }
            } else {
                items(thoughtLogs, key = { it.id }) { t ->
                    GhostPanel(padding = 10.dp) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                SignalBadge(text = t.mode, color = if (t.mode == "DEEP_THINK") SignalCyan else GlyphGrey, backgroundColor = SurfacePanel)
                                SignalBadge(text = t.confidence, color = when (t.confidence) { "HIGH" -> SignalGreen; "MEDIUM" -> SignalAmber; else -> GlyphDim }, backgroundColor = SurfacePanel)
                                Text(Formatters.shortTime(t.timestamp), style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                            }
                            IconButton(onClick = { onDeleteThought(t.id) }) {
                                Icon(Icons.Outlined.Delete, contentDescription = "Delete thought", tint = GlyphDim)
                            }
                        }
                        Text("Goal: ${t.goal}", style = MaterialTheme.typography.labelLarge, color = GlyphWhite)
                        Text("Tool: ${t.toolChosen} · Risk: ${t.risk}", style = MaterialTheme.typography.labelSmall, color = GlyphDim)
                        if (t.stepsText.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(t.stepsText, style = MaterialTheme.typography.bodySmall, color = GlyphGrey)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text("Result: ${t.result}\nLesson: ${t.lesson}", style = MaterialTheme.typography.labelSmall, color = SignalCyan)
                    }
                }
            }
        }
    }
}
