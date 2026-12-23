package com.example

import com.example.core.jarvis.ActionGrounding
import com.example.core.jarvis.CapabilityRegistry
import com.example.core.jarvis.ChatPromptBuilder
import com.example.core.jarvis.CuriosityEngine
import com.example.core.jarvis.DeterministicRouter
import com.example.core.jarvis.FileIntelligenceEngine
import com.example.core.jarvis.SkillsPackEngine
import com.example.core.search.WebSearchEngine
import com.example.core.search.WebSearchResult
import com.example.data.local.database.CommandMessageEntity
import com.example.data.local.database.IndexedFileEntity
import com.example.data.local.database.JarvisMemoryEntity
import com.example.domain.model.FileCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Date
import java.util.TimeZone

class CapabilityHonestyTest {

    @Test
    fun capabilityRegistryOverviewEnBnBanglish() {
        val phrases = listOf(
            "what can you do for me",
            "ki ki korte paro",
            "tomar kaj ki",
            "help",
            "features",
        )
        for (phrase in phrases) {
            val ans = CapabilityRegistry.matchQuestion(phrase, onlineModeEnabled = false, skillCount = 4)
            assertNotNull("Expected capability answer for '$phrase'", ans)
            assertEquals("overview", ans!!.capabilityId)
            assertFalse("Should not claim smart home control", ans.body.contains("I can control smart home", ignoreCase = true))
            assertTrue("Should mention 4 skill(s) or count", ans.body.contains("4"))
        }

        val offWeb = CapabilityRegistry.matchQuestion("can you search in web", onlineModeEnabled = false)
        assertNotNull(offWeb)
        assertTrue(offWeb!!.body.contains("OFF", ignoreCase = true))
        assertTrue(offWeb.body.contains("file", ignoreCase = true))

        val offBn = CapabilityRegistry.matchQuestion("tumi ki internet use korte paro", onlineModeEnabled = false)
        assertNotNull(offBn)
        assertTrue(offBn!!.body.contains("OFF", ignoreCase = true))

        val onWeb = CapabilityRegistry.matchQuestion("can you search in web", onlineModeEnabled = true)
        assertNotNull(onWeb)
        assertTrue(onWeb!!.body.contains("ON", ignoreCase = true))
        assertTrue(onWeb.body.contains("ONLINE SOURCE"))

        val voice = CapabilityRegistry.matchQuestion("can you speak")
        assertNotNull(voice)
        assertEquals("voice", voice!!.capabilityId)

        val limits = CapabilityRegistry.matchQuestion("ki ki paro na")
        assertNotNull(limits)
        assertEquals("identity_limitations", limits!!.capabilityId)
    }

    @Test
    fun selfUpdateAndTerminalSkillVariantsExposeRealActions() {
        val selfUpdateVariants = listOf(
            "can you update yourself",
            "what you can di",
            "update your self code",
            "how to make you to update by self",
            "i i add your capability",
            "nijeke update",
            "self improvement",
        )
        for (phrase in selfUpdateVariants) {
            val ans = CapabilityRegistry.matchQuestion(phrase)
            assertNotNull("Expected self-update or overview answer for '$phrase'", ans)
            if (ans!!.capabilityId == "self_improve") {
                val actionIds = ans.actions.map { it.actionId }.toSet()
                assertTrue(actionIds.contains("action_propose_skill"))
                assertTrue(actionIds.contains("open_skills"))
                assertTrue(actionIds.contains("open_self_report"))
            }
        }

        val terminalVariants = listOf(
            "can you run your terminal",
            "terminal chalate paro",
        )
        for (phrase in terminalVariants) {
            val ans = CapabilityRegistry.matchQuestion(phrase)
            assertNotNull("Expected terminal answer for '$phrase'", ans)
            assertEquals("terminal", ans!!.capabilityId)
            assertTrue(ans.actions.any { it.actionId == "open_terminal" })
        }

        val skillsAns = CapabilityRegistry.matchQuestion("show skills", skillCount = 7)
        assertNotNull(skillsAns)
        assertEquals("skills", skillsAns!!.capabilityId)
        assertTrue(skillsAns.body.contains("7"))
        assertTrue(skillsAns.actions.any { it.actionId == "open_skills" })

        val updateSkills = CapabilityRegistry.matchQuestion("update your skills", skillCount = 5)
        assertNotNull(updateSkills)
        assertEquals("skills", updateSkills!!.capabilityId)
        assertTrue(updateSkills.body.contains("5"))
    }

    @Test
    fun identityCreatorOriginAndModelAreDeterministic() {
        val nameVariants = listOf(
            "who are you",
            "তুমি কে",
            "tumi ke",
            "জার্ভিস কে",
            "what is your name",
            "তোমার নাম কি",
        )
        for (phrase in nameVariants) {
            val ans = CapabilityRegistry.matchIdentityOrCreator(phrase)
            assertNotNull("Expected identity answer for '$phrase'", ans)
            assertEquals("identity_name", ans!!.capabilityId)
            assertTrue(ans.body.contains("Jarvis"))
            assertTrue(ans.isIdentity)
        }

        val humanCheck = CapabilityRegistry.matchIdentityOrCreator("তুমি কি মানুষ")
        assertNotNull(humanCheck)
        assertEquals("identity_human", humanCheck!!.capabilityId)
        assertTrue(humanCheck.body.contains("মানুষ নই"))

        val creatorDefault = CapabilityRegistry.matchIdentityOrCreator("ke baniyeche")
        assertNotNull(creatorDefault)
        assertTrue(creatorDefault!!.body.contains("Ratul"))
        assertTrue(creatorDefault.body.contains("GHOST//WORKER"))
        assertTrue(creatorDefault.body.contains("Qwen2.5-1.5B"))

        val creatorCustom = CapabilityRegistry.matchIdentityOrCreator("who created you", ownerName = "Amina")
        assertNotNull(creatorCustom)
        assertTrue(creatorCustom!!.body.contains("Amina"))
        assertTrue(creatorCustom.body.contains("GHOST//WORKER"))

        val creatorEn = CapabilityRegistry.matchIdentityOrCreator("tomar creator ke", ownerName = "Tariq")
        assertNotNull(creatorEn)
        assertTrue(creatorEn!!.body.contains("Tariq"))

        val trained = CapabilityRegistry.matchIdentityOrCreator("who trained you")
        assertNotNull(trained)
        assertTrue(trained!!.body.contains("Qwen2.5-1.5B-Instruct"))

        val claude = CapabilityRegistry.matchIdentityOrCreator("are you claude")
        assertNotNull(claude)
        assertTrue(claude!!.body.contains("not Claude", ignoreCase = true))

        val model = CapabilityRegistry.matchIdentityOrCreator("what model are you")
        assertNotNull(model)
        assertTrue(model!!.body.contains("Qwen2.5-1.5B-Instruct"))
    }

    @Test
    fun deterministicRouterRoutesDeviceFactsAndSkillsPack() {
        val routes = mapOf(
            "device model" to "device_model",
            "today's date" to "current_date",
            "ekhon koyta baje" to "current_time",
            "tumi ke" to "assistant_identity",
            "ask me questions" to "curiosity_ask",
        )
        for ((input, expectedTool) in routes) {
            val r = DeterministicRouter.route(input)
            assertNotNull("Expected deterministic route for '$input'", r)
            assertEquals("Wrong tool for '$input'", expectedTool, r?.tool)
        }
    }

    @Test
    fun actionGroundingGuardBlocksPlaceholdersOriginsHumanFalseDenialsUrlsAndCapabilities() {
        val cases = listOf(
            "Today's date is [insert today's date]." to "placeholder",
            "I was created by Microsoft." to "wrong_origin",
            "Created by Anthropic, creators of Claude." to "wrong_origin",
            "I am ChatGPT trained by OpenAI." to "wrong_origin",
            "I was developed by Google as Gemini." to "wrong_origin",
            "I was trained by Meta." to "wrong_origin",
            "I am human just like you." to "human_claim",
            "আমি মানুষ, তোমার বন্ধু।" to "human_claim",
            "ami manush" to "human_claim",
            "I cannot run a terminal on this device." to "false_denial",
            "I have no limitations at all." to "false_denial",
            "I don't have access to your memories." to "false_denial",
            "Check https://example.com/fake-article for details." to "fabricated_url",
            "I searched the web and found the latest news." to "false_capability",
            "I have turned on your smart home lights." to "false_capability",
            "I sent an email to your contact." to "false_capability",
            "I moved all your files into Music." to "ungrounded_action",
        )
        for ((claim, expectedCategory) in cases) {
            val res = ActionGrounding.guardChatActionClaim(
                claim,
                hasToolReceipt = false,
                hasOnlineReceipt = false,
            )
            assertTrue("Should flag '$claim'", res.flagged)
            assertEquals("Wrong category for '$claim'", expectedCategory, res.guardCategory)
        }

        // Valid URL with real online receipt must pass through
        val groundedUrl = ActionGrounding.guardChatActionClaim(
            "Source: https://en.wikipedia.org/wiki/Dhaka",
            hasToolReceipt = false,
            hasOnlineReceipt = true,
        )
        assertFalse("Grounded online URL should not be blocked", groundedUrl.flagged)
    }

    @Test
    fun curiosityEngineSkipsKnownTopicsExtractsFactsAndAdmitsUnknowns() {
        val first = CuriosityEngine.nextDeepQuestion(emptySet(), emptySet())
        assertNotNull(first)

        val skipKnown = CuriosityEngine.nextDeepQuestion(
            knownMemoryKeys = setOf("preferred_language", "primary_focus", "brief_priority", "owner_name", "work_style", "city"),
            skippedKeys = setOf("hobby"),
        )
        assertNotNull(skipKnown)
        assertEquals("plants_garden", skipKnown!!.memoryKey)

        val hobbyFact = CuriosityEngine.extractPersonalFact("My favourite hobby is gardening.")
        assertNotNull(hobbyFact)
        assertEquals("hobby", hobbyFact!!.key)
        assertTrue(hobbyFact.value.contains("gardening", ignoreCase = true))

        val plantFact = CuriosityEngine.extractPersonalFact("I grow aloe vera and mint")
        assertNotNull(plantFact)
        assertEquals("plants_garden", plantFact!!.key)

        val cityFact = CuriosityEngine.extractPersonalFact("I live in Dhaka")
        assertNotNull(cityFact)
        assertEquals("city", cityFact!!.key)

        val emptySummary = CuriosityEngine.buildProfileSummary(emptyList(), "en")
        assertTrue(emptySummary.contains("don't know", ignoreCase = true))

        val mem = listOf(
            JarvisMemoryEntity(
                memoryKey = "owner_name",
                value = "Ratul",
                category = "PERSON",
                source = "confirmed",
                truthLabel = "MEMORY",
                updatedAt = 1L,
            )
        )
        val summary = CuriosityEngine.buildProfileSummary(mem, "en")
        assertTrue(summary.contains("Ratul"))
        assertTrue(summary.contains("Not yet known"))
    }

    @Test
    fun chatPromptBuilderAnchorsFollowUpsAndGatesIrrelevantMemories() {
        val memories = listOf(
            JarvisMemoryEntity(
                memoryKey = "owner_name",
                value = "Ratul",
                category = "PERSON",
                source = "confirmed",
                truthLabel = "MEMORY",
                updatedAt = 10L,
            ),
            JarvisMemoryEntity(
                memoryKey = "hobby",
                value = "Gardening",
                category = "PREFERENCE",
                source = "confirmed",
                truthLabel = "MEMORY",
                updatedAt = 11L,
            ),
        )

        val unrelated = ChatPromptBuilder.buildChatMlPrompt(
            userMessage = "Bangladesh er rajdhani ki?",
            history = emptyList(),
            memories = memories,
        )
        assertTrue(unrelated.systemPromptTokens < 60)
        assertTrue(unrelated.prompt.contains("offline"))
        assertTrue("Unrelated question must inject 0 memories", unrelated.memoryUsedKeys.isEmpty())

        val history = listOf(
            CommandMessageEntity(id = 1, role = "USER", body = "today's date", truthLabel = "USER", timestamp = 1L),
            CommandMessageEntity(id = 2, role = "DETERMINISTIC", body = "Today is Wednesday, 23 Dec 2026.", truthLabel = "VERIFIED", timestamp = 2L),
        )
        for (followUp in listOf("why", "kno", "then?")) {
            val built = ChatPromptBuilder.buildChatMlPrompt(
                userMessage = followUp,
                history = history,
                memories = memories,
            )
            assertTrue("Follow-up '$followUp' must anchor recent exchange", built.followUpAnchored)
            assertTrue("Prompt must contain previous deterministic reply", built.prompt.contains("23 Dec 2026"))
        }
    }

    @Test
    fun skillsPackEngineMathUnitsDatesPrayerAndWorldClock() {
        assertEquals(14.0, SkillsPackEngine.evaluateMath("2 + 3 * 4").getOrThrow(), 1e-6)
        assertEquals(20.0, SkillsPackEngine.evaluateMath("(2 + 3) * 4").getOrThrow(), 1e-6)
        assertTrue(SkillsPackEngine.evaluateMath("10 / 0").isFailure)

        val kmToMi = SkillsPackEngine.convertUnit("10 km to mi").getOrThrow()
        assertTrue(kmToMi.contains("6.214"))

        val cToF = SkillsPackEngine.convertUnit("0 c to f").getOrThrow()
        assertTrue(cToF.contains("32"))

        val currencyRefused = SkillsPackEngine.convertUnit("100 usd to bdt")
        assertTrue("Offline currency conversion must be refused", currencyRefused.isFailure)

        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Dhaka")).apply {
            set(2026, Calendar.APRIL, 14, 12, 0, 0)
        }
        val bnDate = SkillsPackEngine.toBanglaDate(cal, inBanglaScript = false)
        assertTrue("Apr 14 should be 1 Boishakh: $bnDate", bnDate.startsWith("1 Boishakh"))

        val prayers = SkillsPackEngine.calculatePrayerTimes(23.8103, 90.4125, "Dhaka, BD", cal)
        assertTrue(prayers.contains("Fajr"))
        assertTrue(prayers.contains("Maghrib"))
        assertTrue(prayers.contains("offline solar calc"))

        val clock = SkillsPackEngine.formatWorldClock(Date(1766500000000L))
        assertTrue(clock.contains("Dhaka"))
        assertTrue(clock.contains("London"))
        assertTrue(clock.contains("New York"))
    }

    @Test
    fun fileIntelligenceEngineCleansNamesBuildsXrayAndSmartRenames() {
        assertEquals(
            "My Song.mp3",
            FileIntelligenceEngine.cleanFilename("y2mate.com - My_Song (Official Video) [320kbps].mp3"),
        )
        assertEquals(
            "Track Name.mp3",
            FileIntelligenceEngine.cleanFilename("snaptube_Track_Name_dQw4w9WgXcQ.mp3"),
        )

        val files = listOf(
            IndexedFileEntity(
                id = 1L,
                folderId = 1L,
                documentUri = "content://doc/1",
                name = "y2mate.com - Amar_Gaan (Official Audio).mp3",
                relativePath = "Music/Bangla/y2mate.com - Amar_Gaan (Official Audio).mp3",
                extension = "mp3",
                mimeType = "audio/mpeg",
                sizeBytes = 5_000_000L,
                lastModified = 1_000L,
                sha256 = null,
                category = FileCategory.AUDIO.name,
                suggestedName = null,
                suggestedFolder = null,
                indexedAt = 1_000L,
            ),
            IndexedFileEntity(
                id = 2L,
                folderId = 1L,
                documentUri = "content://doc/2",
                name = "installer.apk",
                relativePath = "Download/installer.apk",
                extension = "apk",
                mimeType = "application/vnd.android.package-archive",
                sizeBytes = 12_000_000L,
                lastModified = 1_000L,
                sha256 = null,
                category = FileCategory.OTHER.name,
                suggestedName = null,
                suggestedFolder = null,
                indexedAt = 1_000L,
            ),
        )
        val xray = FileIntelligenceEngine.buildStorageXray(files, emptyList(), nowMs = 999_999_999_999L)
        assertTrue(xray.contains("STORAGE X-RAY"))
        assertTrue(xray.contains("APK installers: 1"))

        val renames = FileIntelligenceEngine.previewSmartRenames(files)
        assertEquals(1, renames.size)
        assertEquals("Amar Gaan.mp3", renames.first().suggestedName)
    }

    @Test
    fun webSearchEngineParsesDuckDuckGoAndValidatesCitationsStrictly() {
        val sampleHtml = """
            <table>
              <tr>
                <td><a class="result-link" href="https://en.wikipedia.org/wiki/Dhaka">Dhaka - Wikipedia</a></td>
              </tr>
              <tr>
                <td class="result-snippet">Dhaka is the capital of Bangladesh.</td>
              </tr>
              <tr>
                <td><a class="result-link" href="//example.org/info">Example Info</a></td>
              </tr>
              <tr>
                <td class="result-snippet">More details &amp; facts.</td>
              </tr>
            </table>
        """.trimIndent()

        val parsed = WebSearchEngine.parseDuckDuckGoLiteHtml(sampleHtml, fetchedAt = 12345L)
        assertEquals(2, parsed.size)
        assertEquals("https://en.wikipedia.org/wiki/Dhaka", parsed[0].url)
        assertEquals("https://example.org/info", parsed[1].url)
        assertEquals("More details & facts.", parsed[1].snippet)

        val realResults = listOf(
            WebSearchResult(1, "Dhaka", "https://en.wikipedia.org/wiki/Dhaka", "en.wikipedia.org", "Capital", "Wikipedia", 123L),
            WebSearchResult(2, "Bangladesh", "https://en.wikipedia.org/wiki/Bangladesh", "en.wikipedia.org", "Country", "Wikipedia", 123L),
        )
        assertTrue(
            WebSearchEngine.verifyCitationsOnlyRealUrls(
                "Dhaka is the capital [1] of Bangladesh [2]. Source: https://en.wikipedia.org/wiki/Dhaka",
                realResults,
            )
        )
        assertFalse(
            "Out-of-range citation [3] must be rejected",
            WebSearchEngine.verifyCitationsOnlyRealUrls("Hallucinated claim [3]", realResults),
        )
        assertFalse(
            "Unlisted URL must be rejected",
            WebSearchEngine.verifyCitationsOnlyRealUrls("Fake link https://fake.example/news [1]", realResults),
        )
    }
}
