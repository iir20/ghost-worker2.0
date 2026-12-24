package com.example

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import com.example.core.jarvis.ActionGrounding
import com.example.core.jarvis.AppAutomationEngine
import com.example.core.jarvis.AutomationApp
import com.example.core.jarvis.AutomationFollowUp
import com.example.core.jarvis.AutomationPlan
import com.example.core.jarvis.ChatRouteType
import com.example.core.jarvis.ChatRouter
import com.example.core.jarvis.OwnerAuthManager
import com.example.core.jarvis.ScreenNodeSnapshot
import com.example.core.jarvis.VoiceprintVector
import com.example.data.local.database.GhostDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class V3AutomationTest {

    @Test
    fun youtube_thenPlayIt_stripsPhraseAndSetsPlayFlag() {
        val plan = AppAutomationEngine.matchAutomationRequest("sada by minar then play it")
        assertNotNull(plan)
        assertEquals(AutomationApp.YOUTUBE, plan!!.targetApp)
        assertEquals("sada by minar", plan.queryText.lowercase())
        assertTrue(plan.playFirstResult)

        val plan2 = AppAutomationEngine.matchAutomationRequest("open YouTube search sada by minar then play it")
        assertNotNull(plan2)
        assertEquals("sada by minar", plan2!!.queryText.lowercase())
        assertTrue(plan2.playFirstResult)
    }

    @Test
    fun youtube_shortsWatcher_parsesCountAndInterval() {
        val plan = AppAutomationEngine.matchAutomationRequest("open YouTube select Shorts, watch 7 shorts, 12s each")
        assertNotNull(plan)
        assertEquals(AutomationPlan.RECIPE_YT_SHORTS_WATCHER, plan!!.recipeType)
        assertEquals(7, plan.repeatCount)
        assertEquals(12, plan.intervalSeconds)
    }

    @Test
    fun whatsapp_recipientAndDraftSplit_clean() {
        val plan1 = AppAutomationEngine.matchAutomationRequest("message to ammu text is hello")
        assertNotNull(plan1)
        assertEquals(AutomationApp.WHATSAPP, plan1!!.targetApp)
        assertEquals("ammu", plan1.queryText.lowercase())
        assertEquals("hello", plan1.draftText.lowercase())

        val plan2 = AppAutomationEngine.matchAutomationRequest("open WhatsApp and send message to Rahim saying Good evening")
        assertNotNull(plan2)
        assertEquals("rahim", plan2!!.queryText.lowercase())
        assertEquals("good evening", plan2.draftText.lowercase())
    }

    @Test
    fun whatsapp_verificationCodeChatPreview_doesNotFalseStop() {
        val chatPreviewNodes = listOf(
            ScreenNodeSnapshot(
                packageName = "com.whatsapp",
                text = "Your verification code is 123456",
                isEditable = false,
                isPassword = false,
            ),
            ScreenNodeSnapshot(
                packageName = "com.whatsapp",
                text = "Type a message",
                isEditable = true,
                isPassword = false,
            ),
        )
        val stop = AppAutomationEngine.detectSensitiveScreen("com.whatsapp", chatPreviewNodes)
        assertNull("Passive WhatsApp chat preview must NOT false-stop!", stop)
    }

    @Test
    fun realPasswordAndEditableOtpField_alwaysHardStop() {
        val pwdNodes = listOf(
            ScreenNodeSnapshot(packageName = "com.whatsapp", text = "Password", isPassword = true, isEditable = true),
        )
        assertNotNull(AppAutomationEngine.detectSensitiveScreen("com.whatsapp", pwdNodes))

        val otpInputNodes = listOf(
            ScreenNodeSnapshot(packageName = "com.whatsapp", text = "Enter verification code", isEditable = true),
        )
        assertNotNull(AppAutomationEngine.detectSensitiveScreen("com.whatsapp", otpInputNodes))

        // Banking app always blocked even with zero nodes
        assertNotNull(AppAutomationEngine.detectSensitiveScreen("com.bkash.customerapp", emptyList()))
    }

    @Test
    fun chromeTypo_routesToChromeSearchPlan() {
        val plan = AppAutomationEngine.matchAutomationRequest("open crome search sada by miner song")
        assertNotNull(plan)
        assertEquals(AutomationApp.CHROME, plan!!.targetApp)
        assertEquals("sada by miner song", plan.queryText.lowercase())
    }

    @Test
    fun capcutAndFreeFire_honestyAndApproval() {
        val capcut = AppAutomationEngine.matchAutomationRequest("open CapCut select 6 photo from gallery make slideshow")
        assertNotNull(capcut)
        assertEquals(AutomationPlan.RECIPE_CAPCUT_SLIDESHOW, capcut!!.recipeType)
        assertEquals(6, capcut.repeatCount)
        assertTrue(capcut.steps.any { it.requiresApproval })

        val ff = AppAutomationEngine.matchAutomationRequest("open Free Fire start matchmaking")
        assertNotNull(ff)
        assertEquals(AutomationPlan.RECIPE_GAME_MENU_ONLY, ff!!.recipeType)
        assertTrue(ff.taskTitle.contains("Menu Only"))
    }

    @Test
    fun genericFallback_handlesUnknownInstalledApp() {
        val plan = AppAutomationEngine.matchAutomationRequest("open telegram search study notes")
        assertNotNull(plan)
        assertEquals(AutomationPlan.RECIPE_GENERIC, plan!!.recipeType)
        assertEquals(AutomationApp.GENERIC, plan.targetApp)
        assertEquals("study notes", plan.queryText.lowercase())
    }

    @Test
    fun followUps_neverLeakToChatWhenPending() {
        listOf("approve", "ok approve", "yes do it", "go", "start", "post it", "play it", "send it", "first one", "pause", "next", "stop watching").forEach { phrase ->
            val route = ChatRouter.classify(phrase, hasPendingAutomation = true)
            assertEquals("Expected APP_AUTOMATION for '$phrase'", ChatRouteType.APP_AUTOMATION, route.type)
        }
        val statusRoute = ChatRouter.classify("where music plays", hasPendingAutomation = false)
        assertEquals(ChatRouteType.APP_AUTOMATION, statusRoute.type)
        assertEquals("automation_music_status", statusRoute.reason)

        assertEquals(0, AppAutomationEngine.parseChoiceIndex("first one"))
        assertEquals(1, AppAutomationEngine.parseChoiceIndex("2"))
        assertEquals(AutomationFollowUp.MEDIA_PLAY, AppAutomationEngine.classifyFollowUp("play music"))
    }

    @Test
    fun actionGrounding_blocksFakeMusicStartsPlaying() {
        val res = ActionGrounding.guardChatActionClaim(
            replyText = "Sure! (Music starts playing) Enjoy your song.",
            hasToolReceipt = false,
            language = "en",
        )
        assertTrue(res.flagged)
        assertEquals("false_capability", res.guardCategory)
    }

    @Test
    fun voiceprint_cosineThreshold_acceptsMatchAndRejectsMismatch() {
        val owner = VoiceprintVector(listOf(0.22, 0.14, 0.55, 0.30, 0.15, 0.35), sampleCount = 3)
        val same = VoiceprintVector(listOf(0.21, 0.15, 0.54, 0.31, 0.15, 0.34), sampleCount = 1)
        val other = VoiceprintVector(listOf(0.85, 0.02, 0.10, 0.10, 0.80, 0.90), sampleCount = 1)

        assertTrue(OwnerAuthManager.verifyVoiceSample(owner, same).matched)
        assertFalse(OwnerAuthManager.verifyVoiceSample(owner, other).matched)
        // Round-trip serialization
        val decoded = VoiceprintVector.deserialize(owner.serialize())
        assertNotNull(decoded)
        assertEquals(3, decoded!!.sampleCount)
        assertEquals(6, decoded.features.size)
    }

    @Test
    fun migration5To6_preservesExistingDataAndCreatesRecipesTable() {
        val ctx = RuntimeEnvironment.getApplication()
        val dbName = "test_v5_to_v6.db"
        ctx.deleteDatabase(dbName)

        var migratedDb: SupportSQLiteDatabase? = null
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(ctx)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(5) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE automation_logs (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, taskTitle TEXT NOT NULL, targetPackage TEXT NOT NULL, draftText TEXT NOT NULL, status TEXT NOT NULL, receiptSummary TEXT NOT NULL, timestamp INTEGER NOT NULL)")
                        db.insert("automation_logs", SQLiteDatabase.CONFLICT_REPLACE, ContentValues().apply {
                            put("taskTitle", "Old FB Draft")
                            put("targetPackage", "com.facebook.katana")
                            put("draftText", "good evening")
                            put("status", "WAIT_APPROVAL")
                            put("receiptSummary", "preserved")
                            put("timestamp", 1000L)
                        })
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        if (oldVersion == 5 && newVersion == 6) {
                            GhostDatabase.MIGRATION_5_6.migrate(db)
                        }
                    }
                })
                .build()
        )
        migratedDb = helper.writableDatabase
        GhostDatabase.MIGRATION_5_6.migrate(migratedDb)

        // Existing row preserved
        migratedDb.query("SELECT taskTitle FROM automation_logs").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Old FB Draft", c.getString(0))
        }
        // New automation_recipes table works
        migratedDb.insert("automation_recipes", SQLiteDatabase.CONFLICT_REPLACE, ContentValues().apply {
            put("name", "Evening Check")
            put("targetPackage", "com.google.android.youtube")
            put("stepsPipe", "TAP|com.google.android.youtube|Search")
            put("variablesCsv", "")
            put("usageCount", 0)
            put("createdAt", 2000L)
        })
        migratedDb.query("SELECT name FROM automation_recipes").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Evening Check", c.getString(0))
        }
        helper.close()
        ctx.deleteDatabase(dbName)
    }
}
