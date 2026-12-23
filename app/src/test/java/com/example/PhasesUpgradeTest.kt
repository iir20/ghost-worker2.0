package com.example

import com.example.core.jarvis.ActionGrounding
import com.example.core.jarvis.CapabilityStatus
import com.example.core.jarvis.CapabilityUpdatesEngine
import com.example.core.jarvis.ChatPromptBuilder
import com.example.core.jarvis.ChatRouteType
import com.example.core.jarvis.ChatRouter
import com.example.core.jarvis.ConfidenceLevel
import com.example.core.jarvis.CuriosityEngine
import com.example.core.jarvis.IdentityCore
import com.example.core.jarvis.SkillEngine
import com.example.domain.model.JarvisToolRegistry
import com.example.core.jarvis.ThinkingSystem
import com.example.data.local.database.JarvisMemoryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PhasesUpgradeTest {

    // --- PHASE 0: IdentityCore & Gap Analysis ---

    @Test
    fun phase0_identityCoreCanonicalPromptUnder60Tokens() {
        val tokens = ChatPromptBuilder.estimateTokens(IdentityCore.CANONICAL_BASE_SYSTEM_PROMPT)
        assertTrue("Expected <60 tokens, got $tokens", tokens < 60)
        assertTrue(ChatPromptBuilder.BASE_SYSTEM_PROMPT.contains("Jarvis"))
        assertTrue(ChatPromptBuilder.BASE_SYSTEM_PROMPT.contains("Nothing Phone 3a"))
    }

    @Test
    fun phase0_identityAnswersEnBnBanglishAndSelfRuntime() {
        val prompts = listOf(
            "who are you" to "identity_name",
            "tumi ke" to "identity_name",
            "ke baniyeche" to "identity_creator",
            "where are you now" to "identity_runtime",
            "how you running on my phone" to "identity_runtime",
            "in cpu how you process" to "identity_runtime",
            "which apk" to "identity_runtime",
            "what is your purpose" to "identity_purpose",
            "write about yourself" to "identity_name",
            "gaining any knowledge" to "identity_learning",
            "what you know" to "identity_learning",
        )
        prompts.forEach { (q, expectedId) ->
            val ans = IdentityCore.matchIdentityOrSelfQuery(q, ownerName = "Ratul")
            assertNotNull("Expected IdentityCore match for '$q'", ans)
            assertEquals("Wrong id for '$q'", expectedId, ans!!.capabilityId)
        }
    }

    @Test
    fun phase0_gapAnalysisCoversMissingFeaturesHonestPaths() {
        assertEquals("LANE_B", IdentityCore.buildGapAnalysis("video edit korte paro?")?.lane)
        assertEquals("LANE_B", IdentityCore.buildGapAnalysis("control smart home light")?.lane)
        assertEquals("LANE_B", IdentityCore.buildGapAnalysis("send whatsapp silently")?.lane)
        assertEquals("LANE_B", IdentityCore.buildGapAnalysis("generate image of cat")?.lane)
        assertEquals("LANE_B", IdentityCore.buildGapAnalysis("face recognition on camera")?.lane)
        val currencyOffline = IdentityCore.buildGapAnalysis("live currency rate USD BDT", onlineModeEnabled = false)
        assertNotNull(currencyOffline)
        assertTrue(currencyOffline!!.status.contains("OFF"))
        assertNull(IdentityCore.buildGapAnalysis("live currency rate USD BDT", onlineModeEnabled = true))
    }

    // --- PHASE 2: Hallucination Guards & Expanded Routing ---

    @Test
    fun phase2_guardsBlockFalseLearningSmartSpeakerCpuDenialAndConsciousness() {
        val falseLearn = ActionGrounding.guardChatActionClaim(
            replyText = "I am constantly learning and updating my knowledge every day.",
            hasToolReceipt = false,
        )
        assertTrue(falseLearn.flagged)
        assertTrue(falseLearn.guardCategory?.contains("false_learning") == true)

        val echoClaim = ActionGrounding.guardChatActionClaim(
            replyText = "You can use me on Amazon Echo or Google Home devices.",
            hasToolReceipt = false,
        )
        assertTrue(echoClaim.flagged)
        assertTrue(echoClaim.guardCategory?.contains("smart_speaker_boilerplate") == true)

        val cpuDeny = ActionGrounding.guardChatActionClaim(
            replyText = "I don't actually run on your phone CPU; I run on cloud servers.",
            hasToolReceipt = false,
        )
        assertTrue(cpuDeny.flagged)
        assertTrue(cpuDeny.guardCategory?.contains("cpu_denial") == true)

        val consciousClaim = ActionGrounding.guardChatActionClaim(
            replyText = "Yes, I have consciousness and real feelings inside me.",
            hasToolReceipt = false,
        )
        assertTrue(consciousClaim.flagged)
        assertTrue(consciousClaim.guardCategory?.contains("consciousness_claim") == true)
    }

    @Test
    fun phase2_routerHandlesHistoryScanPhotoAboutMyselfAndWhoIs() {
        val rHistory = ChatRouter.classify("review all previous messages")
        assertEquals(ChatRouteType.DETERMINISTIC, rHistory.type)
        assertEquals("review_history", rHistory.reason)

        val rScan = ChatRouter.classify("scan photo")
        assertEquals(ChatRouteType.DETERMINISTIC, rScan.type)
        assertEquals("scan_photo", rScan.reason)

        val rAboutMe = ChatRouter.classify("write about myself")
        assertEquals(ChatRouteType.MEMORY, rAboutMe.type)

        val rWhoIs = ChatRouter.classify("who is Tarek zia")
        assertEquals(ChatRouteType.ONLINE_SEARCH, rWhoIs.type)
        assertTrue(rWhoIs.onlineSearchQuery?.contains("Tarek zia", ignoreCase = true) == true)
    }

    // --- PHASE 3: Curiosity Extraction & Skipping Known Topics ---

    @Test
    fun phase3_curiosityExtractsEnglishAndBanglishPersonalFacts() {
        val hobby = CuriosityEngine.extractPersonalFact("my hobby is astrophotography")
        assertNotNull(hobby)
        assertEquals("hobby", hobby!!.key)
        assertTrue(hobby.value.contains("astrophotography", ignoreCase = true))

        val writer = CuriosityEngine.extractPersonalFact("my favourite writer is Humayun Ahmed")
        assertNotNull(writer)
        assertEquals("favourite_books", writer!!.key)
        assertTrue(writer.value.contains("Humayun Ahmed", ignoreCase = true))

        val likes = CuriosityEngine.extractPersonalFact("ami gardening bhalobashi")
        assertNotNull(likes)
        assertEquals("likes", likes!!.key)
        assertTrue(likes.value.contains("gardening", ignoreCase = true))
    }

    @Test
    fun phase3_curiositySkipsKnownTopicsAndBuildsProfileSummary() {
        val next = CuriosityEngine.nextDeepQuestion(knownMemoryKeys = setOf("city", "hobby"), skippedKeys = setOf("plants"))
        assertNotNull(next)
        assertFalse(next!!.memoryKey in setOf("city", "hobby", "plants"))

        val mems = listOf(
            JarvisMemoryEntity(category = "PROFILE", memoryKey = "city", value = "Dhaka", source = "owner"),
            JarvisMemoryEntity(category = "PROFILE", memoryKey = "hobby", value = "Reading", source = "owner"),
        )
        val summary = CuriosityEngine.buildProfileSummary(mems, "en")
        assertTrue(summary.contains("Dhaka"))
        assertTrue(summary.contains("Reading"))
    }

    // --- PHASE 4: Add-Skill Routing & Diff/Test Engine ---

    @Test
    fun phase4_addSkillRoutingAndSkillEngineTestsDiff() {
        assertEquals(ChatRouteType.ADD_SKILL, ChatRouter.classify("add a skill for expense").type)
        assertEquals(ChatRouteType.ADD_SKILL, ChatRouter.classify("add a skill for consciousness").type)

        val script = "# Skill: Expense\nGuardian: L2\nTool: expense_add"
        val testRes = SkillEngine.runTests(script, """[{"type":"contains","value":"Guardian"},{"type":"non_empty","value":""}]""")
        assertTrue(testRes.passed)

        val diff = SkillEngine.generateUnifiedDiff("", script, "skills/expense/script.txt")
        assertTrue(diff.contains("+"))
        assertTrue(diff.contains("Guardian"))
    }

    // --- PHASE 5: Capability Registry, Health Check & SHA-256 Pack ---

    @Test
    fun phase5_healthCheckMarksMissingToolBrokenAndPackVerifiesSha256() {
        val healthy = CapabilityUpdatesEngine.runHealthCheck(
            onlineModeEnabled = false,
            hasStorageAccess = true,
            hasMicPermission = true,
            registeredToolNames = JarvisToolRegistry.toolNames,
        )
        assertEquals(0, healthy.brokenCount)

        val brokenReport = CapabilityUpdatesEngine.runHealthCheck(
            onlineModeEnabled = false,
            hasStorageAccess = true,
            hasMicPermission = true,
            registeredToolNames = emptySet(),
        )
        assertTrue(brokenReport.brokenCount > 0)
        assertTrue(brokenReport.capabilities.any { it.status == CapabilityStatus.BROKEN })

        assertTrue(CapabilityUpdatesEngine.shouldShowUpdateCard(lastSeenVersion = 1))
        assertFalse(CapabilityUpdatesEngine.shouldShowUpdateCard(lastSeenVersion = CapabilityUpdatesEngine.CURRENT_REGISTRY_VERSION))

        val exported = CapabilityUpdatesEngine.exportPackJson(healthy.capabilities, "[]", "[]")
        assertTrue(CapabilityUpdatesEngine.verifyAndParsePack(exported.json).isSuccess)

        val tampered = exported.json.replace("identity_core", "tampered_core")
        assertTrue(CapabilityUpdatesEngine.verifyAndParsePack(tampered).isFailure)
    }

    // --- PHASE 6 & 6B: Honest Reflection & Deep Think System ---

    @Test
    fun phase6_introspectionRoutesAndHonestNonSentienceAnswer() {
        assertEquals("INTROSPECTION_CONSCIOUSNESS", ThinkingSystem.matchIntrospection("are you conscious", "en"))
        assertEquals("INTROSPECTION_CONSCIOUSNESS", ThinkingSystem.matchIntrospection("tomar chetona ache", "banglish"))
        assertEquals("INTROSPECTION_THOUGHTS", ThinkingSystem.matchIntrospection("ki bhabchile", "banglish"))
        assertEquals("INTROSPECTION_DECISION", ThinkingSystem.matchIntrospection("why did you do that", "en"))

        val state = com.example.core.jarvis.SelfStateSnapshot("80%", "3.1/8.0 GB", "HIGH", 4, "8 OK / 0 broken")
        val reply = ThinkingSystem.formatConsciousnessAnswer("en", state, 2)
        assertTrue(reply.contains("do not have consciousness", ignoreCase = true))
        assertTrue(reply.contains("NOT feelings"))
        assertTrue(reply.contains("80%"))
    }

    @Test
    fun phase6b_deepThinkStepsThermalAndBatteryGuardsAndConfidence() {
        val normal = ThinkingSystem.buildDeepThinkPlan(
            goal = "organize my downloads",
            knownMemoriesCount = 3,
            onlineModeEnabled = false,
            batteryPercent = 75,
            batteryTempC = 32.0f,
            availableRamBytes = 3_000_000_000L,
        )
        assertFalse(normal.pausedByGuard)
        assertEquals(8, normal.steps.size)
        assertTrue(normal.options.size >= 2)

        val hot = ThinkingSystem.buildDeepThinkPlan(
            goal = "organize my downloads",
            knownMemoriesCount = 3,
            onlineModeEnabled = false,
            batteryPercent = 75,
            batteryTempC = 43.5f,
            availableRamBytes = 3_000_000_000L,
        )
        assertTrue(hot.pausedByGuard)
        assertTrue(hot.guardReason!!.contains("43.5"))

        val lowBat = ThinkingSystem.buildDeepThinkPlan(
            goal = "organize my downloads",
            knownMemoriesCount = 3,
            onlineModeEnabled = false,
            batteryPercent = 12,
            batteryTempC = 31.0f,
            availableRamBytes = 3_000_000_000L,
        )
        assertTrue(lowBat.pausedByGuard)
        assertTrue(lowBat.guardReason!!.contains("12%"))

        assertEquals(ConfidenceLevel.HIGH, ThinkingSystem.scoreConfidence(hasToolReceipt = true, hasMemory = false, hasOnlineReceipt = false, isDeterministic = false).level)
        assertEquals(ConfidenceLevel.MEDIUM, ThinkingSystem.scoreConfidence(hasToolReceipt = false, hasMemory = true, hasOnlineReceipt = false, isDeterministic = false).level)
        assertEquals(ConfidenceLevel.MEDIUM, ThinkingSystem.scoreConfidence(hasToolReceipt = false, hasMemory = false, hasOnlineReceipt = true, isDeterministic = false).level)
        assertEquals(ConfidenceLevel.LOW, ThinkingSystem.scoreConfidence(hasToolReceipt = false, hasMemory = false, hasOnlineReceipt = false, isDeterministic = false).level)
    }
}
