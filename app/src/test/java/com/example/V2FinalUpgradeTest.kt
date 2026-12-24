package com.example

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.core.jarvis.AppAutomationEngine
import com.example.core.jarvis.AutomationApp
import com.example.core.jarvis.CapabilityRegistry
import com.example.core.jarvis.CapabilityStatus
import com.example.core.jarvis.CapabilityUpdatesEngine
import com.example.core.jarvis.ChatRouteType
import com.example.core.jarvis.ChatRouter
import com.example.core.jarvis.DeterministicRouter
import com.example.core.jarvis.IdentityCore
import com.example.core.jarvis.SandboxTerminalRunner
import com.example.core.jarvis.ScreenNodeSnapshot
import com.example.core.jarvis.ThinkingMode
import com.example.core.jarvis.ThinkingSystem
import com.example.data.local.database.GhostDatabase
import com.example.domain.model.JarvisToolRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class V2FinalUpgradeTest {

    @Test
    fun thinkingEngineV2_supportsMediumAndDeepWithSelfQuestionsAndCritic() {
        assertEquals("check battery", ThinkingSystem.isMediumThinkRequest("think: check battery"))
        assertEquals("organize downloads", ThinkingSystem.isDeepThinkRequest("think deeply: organize downloads"))
        assertEquals(ChatRouteType.DEEP_THINK, ChatRouter.classify("think: check battery").type)

        val med = ThinkingSystem.buildDeepThinkPlan(
            goal = "organize my downloads",
            knownMemoriesCount = 2,
            onlineModeEnabled = false,
            batteryPercent = 80,
            batteryTempC = 32f,
            availableRamBytes = 3_000_000_000L,
            mode = ThinkingMode.THINK,
        )
        assertEquals(4, med.steps.size)
        assertTrue(med.selfQuestions.isNotEmpty())
        assertTrue(med.criticChecks.isNotEmpty())

        val deep = ThinkingSystem.buildDeepThinkPlan(
            goal = "post on facebook: hello",
            knownMemoriesCount = 2,
            onlineModeEnabled = false,
            batteryPercent = 80,
            batteryTempC = 32f,
            availableRamBytes = 3_000_000_000L,
            mode = ThinkingMode.DEEP_THINK,
        )
        assertEquals(8, deep.steps.size)
        assertTrue(deep.criticChecks.any { it.note.contains("Approval gate REQUIRED") })

        val cardBody = ThinkingSystem.formatThinkingCardBody(deep)
        assertTrue(cardBody.contains("---THINK_DETAILS---"))
        assertTrue(cardBody.contains("Self-questions:"))
        assertTrue(cardBody.contains("Critic pass:"))

        val badCritic = ThinkingSystem.runCriticPass(
            goal = "control smart home and give consciousness",
            onlineModeEnabled = false,
            hasToolMatch = false,
            touchesExternalApp = false,
        )
        assertTrue(badCritic.any { !it.passed && it.note.contains("smart-home") })
    }

    @Test
    fun appAutomation_plansSensitiveStopPolicyAndApprovalGuards() {
        assertEquals(ChatRouteType.APP_AUTOMATION, ChatRouter.classify("open automation").type)
        assertEquals(ChatRouteType.APP_AUTOMATION, ChatRouter.classify("post on facebook: Good morning").type)
        assertEquals(ChatRouteType.APP_AUTOMATION, ChatRouter.classify("whatsapp draft to Rahim: Salam").type)
        assertEquals(ChatRouteType.APP_AUTOMATION, ChatRouter.classify("youtube search lofi music").type)

        val fbPlan = AppAutomationEngine.matchAutomationRequest("post on facebook: Test draft")!!
        assertEquals(AutomationApp.FACEBOOK, fbPlan.targetApp)
        assertTrue(fbPlan.steps.any { it.requiresApproval })

        // Denied app policy
        val denied = AppAutomationEngine.evaluateExecutionGuard(
            plan = fbPlan,
            accessibilityEnabled = true,
            allowedPackages = emptySet(),
            ownerApproved = true,
        )
        assertEquals("DENIED_APP", denied.status)

        // Sensitive banking app & password/OTP detection
        assertNotNull(AppAutomationEngine.detectSensitiveScreen("com.bkash.customerapp", emptyList()))
        val pwStop = AppAutomationEngine.evaluateExecutionGuard(
            plan = fbPlan,
            accessibilityEnabled = true,
            allowedPackages = setOf(AutomationApp.FACEBOOK.packageName),
            screenNodes = listOf(ScreenNodeSnapshot(AutomationApp.FACEBOOK.packageName, isPassword = true)),
            ownerApproved = true,
        )
        assertEquals("STOPPED_SENSITIVE", pwStop.status)
        assertNotNull(AppAutomationEngine.detectSensitiveScreen("com.facebook.katana", listOf(ScreenNodeSnapshot("com.facebook.katana", text = "Enter OTP code"))))

        // Accessibility OFF honesty
        val offSvc = AppAutomationEngine.evaluateExecutionGuard(
            plan = fbPlan,
            accessibilityEnabled = false,
            allowedPackages = setOf(AutomationApp.FACEBOOK.packageName),
            ownerApproved = true,
        )
        assertEquals("NEEDS_ACCESSIBILITY", offSvc.status)
        assertTrue(offSvc.receiptSummary.contains("0 screen taps"))

        // Safe + allowed + enabled + unapproved -> AWAITING_APPROVAL
        val waiting = AppAutomationEngine.evaluateExecutionGuard(
            plan = fbPlan,
            accessibilityEnabled = true,
            allowedPackages = setOf(AutomationApp.FACEBOOK.packageName),
            ownerApproved = false,
        )
        assertEquals("AWAITING_APPROVAL", waiting.status)

        // Safe + allowed + enabled + approved -> APPROVED
        val approved = AppAutomationEngine.evaluateExecutionGuard(
            plan = fbPlan,
            accessibilityEnabled = true,
            allowedPackages = setOf(AutomationApp.FACEBOOK.packageName),
            ownerApproved = true,
        )
        assertEquals("APPROVED", approved.status)
    }

    @Test
    fun terminalRouting_openTerminalAndTerminalLsExecuteHonestly() = runBlocking {
        val openRoute = DeterministicRouter.route("open terminal")
        assertNotNull(openRoute)
        assertEquals("open_terminal", openRoute!!.tool)

        val lsRoute = DeterministicRouter.route("terminal ls")
        assertNotNull(lsRoute)
        assertEquals("terminal_command", lsRoute!!.tool)
        assertEquals("ls", lsRoute.arg)

        val tmpRoot = File.createTempFile("gw_term_", "").apply {
            delete()
            mkdirs()
        }
        try {
            File(tmpRoot, "hello.txt").writeText("hi")
            val lsRes = SandboxTerminalRunner.execute(tmpRoot, "ls")
            assertEquals("OK", lsRes.status)
            assertEquals(0, lsRes.exitCode)
            assertTrue(lsRes.output.contains("hello.txt"))

            val envRes = SandboxTerminalRunner.execute(tmpRoot, "env")
            assertTrue(envRes.output.contains("OPT-IN Online Search", ignoreCase = true))
            assertFalse(envRes.output.contains("no INTERNET permission"))
        } finally {
            tmpRoot.deleteRecursively()
        }
    }

    @Test
    fun capabilityRegistryV3_includesAutomationNeedsPermission() {
        assertEquals(3, CapabilityUpdatesEngine.CURRENT_REGISTRY_VERSION)
        val caps = CapabilityUpdatesEngine.baseRegistry()
        val auto = caps.firstOrNull { it.id == "app_automation" }
        assertNotNull(auto)
        assertEquals(CapabilityStatus.NEEDS_PERMISSION, auto!!.status)
    }

    @Test
    fun roomMigration_3to4to5_preservesAllOwnerDataWithZeroLoss() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = ctx.getDatabasePath("test_migration_v3_v5.db")
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(ctx)
                .name(dbFile.name)
                .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        // Seeded below for explicit clarity
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        val sup: SupportSQLiteDatabase = helper.writableDatabase
        try {
            // Seed v3 tables representing existing owner data before v2.0 upgrade
            sup.execSQL(
                """CREATE TABLE jarvis_memories (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    category TEXT NOT NULL, memoryKey TEXT NOT NULL, value TEXT NOT NULL,
                    source TEXT NOT NULL, truthLabel TEXT NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL
                )"""
            )
            sup.execSQL(
                """CREATE TABLE jarvis_skills (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    slug TEXT NOT NULL, name TEXT NOT NULL, description TEXT NOT NULL,
                    permissionLevel TEXT NOT NULL, toolsCsv TEXT NOT NULL, scriptContent TEXT NOT NULL,
                    testSpecJson TEXT NOT NULL, version INTEGER NOT NULL, enabled INTEGER NOT NULL,
                    lastTestPassed INTEGER, lastTestSummary TEXT, updatedAt INTEGER NOT NULL
                )"""
            )
            sup.execSQL(
                """CREATE TABLE jarvis_reminders (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    title TEXT NOT NULL, dueAt INTEGER, sourceCommand TEXT, done INTEGER NOT NULL, createdAt INTEGER NOT NULL
                )"""
            )
            sup.execSQL(
                "INSERT INTO jarvis_memories (category, memoryKey, value, source, truthLabel, createdAt, updatedAt) VALUES ('PERSON', 'owner_name', 'Ratul', 'owner', 'MEMORY', 1, 1)"
            )
            sup.execSQL(
                "INSERT INTO jarvis_skills (slug, name, description, permissionLevel, toolsCsv, scriptContent, testSpecJson, version, enabled, updatedAt) VALUES ('daily_brief', 'Daily Brief', 'desc', 'L0', '', 'echo ok', '[]', 1, 1, 1)"
            )
            sup.execSQL(
                "INSERT INTO jarvis_reminders (title, done, createdAt) VALUES ('Water plants', 0, 1)"
            )

            // Apply MIGRATION_3_4 then MIGRATION_4_5
            GhostDatabase.MIGRATION_3_4.migrate(sup)
            GhostDatabase.MIGRATION_4_5.migrate(sup)

            // Verify zero data loss
            sup.query("SELECT value FROM jarvis_memories WHERE memoryKey='owner_name'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Ratul", c.getString(0))
            }
            sup.query("SELECT slug, successCount FROM jarvis_skills WHERE slug='daily_brief'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("daily_brief", c.getString(0))
                assertEquals(0, c.getInt(1))
            }
            sup.query("SELECT title FROM jarvis_reminders").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Water plants", c.getString(0))
            }

            // Verify new v4/v5 tables exist and accept writes
            sup.execSQL("INSERT INTO thought_logs (goal, mode, stepsText, toolChosen, risk, confidence, result, lesson, timestamp) VALUES ('test', 'DEEP_THINK', 'steps', 'tool', 'low', 'HIGH', 'ok', 'lesson', 1)")
            sup.execSQL("INSERT INTO automation_logs (taskTitle, targetPackage, draftText, status, receiptSummary, timestamp) VALUES ('FB Post', 'com.facebook.katana', 'hi', 'AWAITING_APPROVAL', 'waiting', 1)")
            sup.execSQL("INSERT INTO app_automation_policies (packageName, displayName, allowed, updatedAt) VALUES ('com.facebook.katana', 'Facebook', 1, 1)")

            sup.query("SELECT COUNT(*) FROM automation_logs").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(1, c.getInt(0))
            }
            sup.query("SELECT COUNT(*) FROM app_automation_policies").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(1, c.getInt(0))
            }
        } finally {
            helper.close()
            dbFile.delete()
        }
    }

    @Test
    fun deviceFix1_compoundAppTaskRoutesBeforeOpenAppAndSimpleOpenStillLaunches() {
        val fbCmd = "open Facebook and write a Facebook post good evening"
        val fbRoute = ChatRouter.classify(fbCmd)
        assertEquals(ChatRouteType.APP_AUTOMATION, fbRoute.type)
        assertTrue(AppAutomationEngine.isCompoundAppTask(fbCmd))
        assertEquals(null, DeterministicRouter.route(fbCmd))

        val fbPlan = AppAutomationEngine.matchAutomationRequest(fbCmd)!!
        assertEquals(AutomationApp.FACEBOOK, fbPlan.targetApp)
        assertEquals("good evening", fbPlan.draftText)

        val instructions = AppAutomationEngine.buildEnableInstructions(
            app = AutomationApp.FACEBOOK,
            accessibilityEnabled = false,
            overlayEnabled = false,
        )
        assertTrue(instructions.contains("Accessibility=OFF"))
        assertTrue(instructions.contains("Enable Accessibility"))
        assertTrue(instructions.contains("STOP Overlay"))

        // Other compound tasks
        val waPlan = AppAutomationEngine.matchAutomationRequest("open WhatsApp and send message to Rahim: Salam")!!
        assertEquals(AutomationApp.WHATSAPP, waPlan.targetApp)
        assertEquals("Rahim", waPlan.queryText)
        assertEquals("Salam", waPlan.draftText)

        val ytPlan = AppAutomationEngine.matchAutomationRequest("open YouTube and search lofi music")!!
        assertEquals(AutomationApp.YOUTUBE, ytPlan.targetApp)
        assertEquals("lofi music", ytPlan.queryText)

        // Simple open command still routes to launcher open_app
        val simpleOpen = ChatRouter.classify("open Facebook")
        assertEquals(ChatRouteType.DETERMINISTIC, simpleOpen.type)
        assertEquals("open_app", simpleOpen.deterministicRoute?.tool)
        assertEquals("Facebook", simpleOpen.deterministicRoute?.arg)
    }

    @Test
    fun deviceFix2_fullNameSavesOwnerFullNameAndWhoAmIRecallsIt() {
        val saveRoute = ChatRouter.classify("my full name is Ismail Ibna Ratul")
        assertEquals(ChatRouteType.MEMORY, saveRoute.type)
        assertEquals("save_owner_full_name", saveRoute.reason)
        assertEquals("owner_full_name", saveRoute.memorySaveKey)
        assertEquals("Ismail Ibna Ratul", saveRoute.memorySaveValue)

        val recallFull = ChatRouter.classify("what is my full name")
        assertEquals(ChatRouteType.MEMORY, recallFull.type)
        assertEquals("recall_owner_name", recallFull.reason)

        val whoAmI = ChatRouter.classify("who am i")
        assertEquals(ChatRouteType.MEMORY, whoAmI.type)
        assertEquals("recall_owner_name", whoAmI.reason)
        assertEquals("owner_name", whoAmI.deterministicRoute?.arg)
    }

    @Test
    fun deviceFix3_brainUpdateAndProgrammingRouteDeterministically() {
        val updateBrain = ChatRouter.classify("update your brain")
        assertEquals(ChatRouteType.IDENTITY, updateBrain.type)
        assertEquals("identity:identity_brain_update", updateBrain.reason)

        val howUpdate = ChatRouter.classify("how to update brain")
        assertEquals(ChatRouteType.IDENTITY, howUpdate.type)
        assertEquals("identity:identity_brain_update", howUpdate.reason)

        val brainAns = IdentityCore.matchIdentityOrSelfQuery("how to update brain")!!
        assertTrue(brainAns.body.contains("Qwen2.5-1.5B"))
        assertTrue(brainAns.body.contains("GGUF"))
        assertTrue(brainAns.body.contains("Lane A"))
        assertTrue(brainAns.body.contains("Lane B"))

        val progRoute = ChatRouter.classify("what is your programming")
        assertEquals(ChatRouteType.IDENTITY, progRoute.type)
        assertEquals("identity:identity_programming", progRoute.reason)

        val progAns = IdentityCore.matchIdentityOrSelfQuery("what is your programming")!!
        assertTrue(progAns.body.contains("Kotlin"))
        assertTrue(progAns.body.contains("Compose"))
        assertTrue(progAns.body.contains("llama.cpp"))
        assertTrue(progAns.body.contains("IdentityCore"))
    }

    @Test
    fun deviceFix4_capabilityRegistryAndHealthCheckMatchLiveTogglesAndToolCounts() {
        // Offline + Accessibility OFF
        val offOverview = CapabilityRegistry.buildOverviewAnswer("en", onlineModeEnabled = false, accessibilityEnabled = false)
        assertTrue(offOverview.title.contains("v3"))
        assertTrue(offOverview.body.contains("App Automation (NEEDS PERMISSION"))
        assertTrue(offOverview.body.contains("Online Search=OFF"))
        assertTrue(offOverview.citation.contains("${JarvisToolRegistry.activeTools(false).size} tools"))

        val offHealth = CapabilityUpdatesEngine.runHealthCheck(
            onlineModeEnabled = false,
            hasStorageAccess = true,
            hasMicPermission = true,
            registeredToolNames = JarvisToolRegistry.toolNames,
            accessibilityEnabled = false,
        )
        assertEquals(CapabilityStatus.NEEDS_PERMISSION, offHealth.capabilities.first { it.id == "app_automation" }.status)
        assertEquals(CapabilityStatus.NEEDS_ONLINE, offHealth.capabilities.first { it.id == "online_search" }.status)
        assertTrue(offHealth.summary.contains("${JarvisToolRegistry.activeTools(false).size} active tools"))

        // Online + Accessibility ON
        val onOverview = CapabilityRegistry.buildOverviewAnswer("en", onlineModeEnabled = true, accessibilityEnabled = true)
        assertTrue(onOverview.body.contains("App Automation (ACTIVE"))
        assertTrue(onOverview.body.contains("Online Search=ON"))
        assertTrue(onOverview.citation.contains("${JarvisToolRegistry.activeTools(true).size} tools"))

        val onHealth = CapabilityUpdatesEngine.runHealthCheck(
            onlineModeEnabled = true,
            hasStorageAccess = true,
            hasMicPermission = true,
            registeredToolNames = JarvisToolRegistry.toolNames,
            accessibilityEnabled = true,
        )
        assertEquals(CapabilityStatus.WORKING, onHealth.capabilities.first { it.id == "app_automation" }.status)
        assertEquals(CapabilityStatus.WORKING, onHealth.capabilities.first { it.id == "online_search" }.status)
        assertTrue(onHealth.summary.contains("${JarvisToolRegistry.activeTools(true).size} active tools"))
    }

    @Test
    fun addendum1_followUpsBanglaYouTubeMissingSpaceAndRestrictedSettings() {
        // Pending follow-ups route to APP_AUTOMATION only when a plan is pending
        for (phrase in listOf("post it", "play it", "yes", "do it", "পোস্ট করো", "চালাও")) {
            val pending = ChatRouter.classify(phrase, hasPendingAutomation = true)
            assertEquals("Expected APP_AUTOMATION for '$phrase'", ChatRouteType.APP_AUTOMATION, pending.type)
            assertEquals("automation_followup", pending.reason)
        }
        val noPending = ChatRouter.classify("yes", hasPendingAutomation = false)
        assertFalse(noPending.type == ChatRouteType.APP_AUTOMATION)

        // Multilingual Bangla+English YouTube song intent
        val bnYt = AppAutomationEngine.matchAutomationRequest("মামা from miner play this song on YouTube")!!
        assertEquals(AutomationApp.YOUTUBE, bnYt.targetApp)
        assertEquals("মামা from miner", bnYt.queryText)
        assertEquals(ChatRouteType.APP_AUTOMATION, ChatRouter.classify("মামা from miner play this song on YouTube").type)

        // Missing-space fuzzy compound YouTube command
        val glued = "open YouTubesearch music on YouTube bangla music"
        assertTrue(AppAutomationEngine.isCompoundAppTask(glued))
        assertEquals(null, DeterministicRouter.route(glued))
        val gluedPlan = AppAutomationEngine.matchAutomationRequest(glued)!!
        assertEquals(AutomationApp.YOUTUBE, gluedPlan.targetApp)
        assertEquals("bangla music", gluedPlan.queryText)

        // Restricted settings instructions present
        val instr = AppAutomationEngine.buildEnableInstructions(AutomationApp.FACEBOOK, accessibilityEnabled = false, overlayEnabled = false)
        assertTrue(instr.contains("Allow restricted settings"))
        assertTrue(instr.contains("App info > ⋮"))
    }

    @Test
    fun addendum4_sensitiveGuardIgnoresOwnPackageAndDisclaimersAndRemovesQueuedStatus() {
        val ownPkg = "com.aistudio.ghostworker.kkjvuj"
        val ownUiNode = ScreenNodeSnapshot(
            packageName = ownPkg,
            text = "Auto-stops on password, OTP, PIN, or banking apps.",
        )
        // Own app package MUST never trigger sensitive stop
        assertEquals(null, AppAutomationEngine.detectSensitiveScreen(ownPkg, listOf(ownUiNode), ownPackageName = ownPkg))

        // Long explanatory disclaimer in another app MUST NOT trigger false sensitive stop
        val disclaimerNode = ScreenNodeSnapshot(
            packageName = "com.facebook.katana",
            text = "Reminder: never share your password, OTP, or PIN with anyone when posting on Facebook or chatting.",
        )
        assertEquals(null, AppAutomationEngine.detectSensitiveScreen("com.facebook.katana", listOf(disclaimerNode), ownPackageName = ownPkg))

        // Real password field & short OTP prompt & banking app MUST still hard-stop
        assertNotNull(AppAutomationEngine.detectSensitiveScreen("com.facebook.katana", listOf(ScreenNodeSnapshot("com.facebook.katana", isPassword = true)), ownPkg))
        assertNotNull(AppAutomationEngine.detectSensitiveScreen("com.facebook.katana", listOf(ScreenNodeSnapshot("com.facebook.katana", text = "Enter OTP code")), ownPkg))
        assertNotNull(AppAutomationEngine.detectSensitiveScreen("com.bkash.customerapp", emptyList(), ownPkg))

        // Approved state launches live, never says "queued"
        val fbPlan = AppAutomationEngine.buildFacebookPostPlan("Good evening")
        val approved = AppAutomationEngine.evaluateExecutionGuard(
            plan = fbPlan,
            accessibilityEnabled = true,
            allowedPackages = setOf(AutomationApp.FACEBOOK.packageName),
            ownerApproved = true,
            ownPackageName = ownPkg,
        )
        assertEquals(AppAutomationEngine.STATE_APPROVED, approved.status)
        assertTrue(approved.receiptSummary.contains("launching Facebook now", ignoreCase = true))
        assertFalse(approved.receiptSummary.contains("queued", ignoreCase = true))
    }
}
