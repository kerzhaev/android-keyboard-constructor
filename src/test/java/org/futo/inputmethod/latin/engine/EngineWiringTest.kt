/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine

import org.futo.inputmethod.latin.Dictionary
import org.futo.inputmethod.latin.NgramContext
import org.futo.inputmethod.latin.SuggestedWords
import org.futo.inputmethod.latin.SuggestedWords.SuggestedWordInfo
import org.futo.inputmethod.latin.common.ComposedData
import org.futo.inputmethod.latin.common.InputPointers
import org.futo.inputmethod.latin.engine.fusion.SuggestionFusion
import org.futo.inputmethod.latin.engine.provider.ProviderConfig
import org.futo.inputmethod.latin.engine.provider.ProviderHttpRequest
import org.futo.inputmethod.latin.engine.provider.ProviderHttpResponse
import org.futo.inputmethod.latin.engine.provider.ProviderHttpTransport
import org.futo.inputmethod.latin.engine.provider.ProviderSettingsSource
import org.futo.inputmethod.latin.engine.provider.RemoteProviderEngine
import org.futo.inputmethod.latin.network.NetworkSwitch
import org.futo.inputmethod.latin.network.OfflineOnlyNetworkPolicy
import org.futo.inputmethod.latin.settings.SettingsValuesForSuggestion
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale

/**
 * Unit tests of the wiring of the suggestion engines.
 *
 * The tests run on a plain JVM: no Robolectric, no Android framework in the API of the code
 * that is tested. The transport of the provider is always a fake, so no test performs a real
 * network call.
 */
class EngineWiringTest {

    @Before
    fun setUp() {
        EngineWiring.reset()
    }

    @After
    fun tearDown() {
        // The reset publishes the default state of the master switch, so that the other
        // suites are not influenced by the tests of the wiring.
        EngineWiring.reset()
        assertTrue(NetworkSwitch.isNetworkAllowed())
    }

    // ------------------------------------------------------ the local mode does not change

    @Test
    fun theLocalSuggestionsAreUnchangedWhenThereIsNoRemoteCandidate() {
        val local = listOf(
            wordInfo("hello", 120),
            wordInfo("help", 90),
            wordInfo("hell", 60),
        )

        val merged = EngineWiring.merge(local, emptyList(), 40)

        // The same objects, the same words, the same scores, the same order.
        assertEquals(3, merged.size)
        for (index in local.indices) {
            assertSame(local[index], merged[index])
            assertEquals(local[index].mWord, merged[index].mWord)
            assertEquals(local[index].mScore, merged[index].mScore)
            assertEquals(local[index].mKindAndFlags, merged[index].mKindAndFlags)
            assertSame(local[index].mSourceDict, merged[index].mSourceDict)
        }
    }

    @Test
    fun theLocalSuggestionsAreUnchangedWhenTheProviderIsOff() {
        val transport = CountingTransport()
        val settings = FakeSettings(enabled = false)
        EngineWiring.configure(
            settings,
            OfflineOnlyNetworkPolicy { false },
            RemoteProviderEngine(settings, transport),
        )
        val local = listOf(wordInfo("hello", 120), wordInfo("help", 90))

        val added = EngineWiring.remoteSuggestions(local, context())

        assertTrue(added.isEmpty())
        assertEquals(0, transport.callCount)
        assertEquals(2, local.size)
        assertEquals("hello", local[0].mWord)
        assertEquals("help", local[1].mWord)
    }

    // -------------------------------------------------------------- no network when it is off

    @Test
    fun theTransportIsNotTouchedWhenTheProviderTypeIsOff() {
        val transport = CountingTransport()
        val settings = FakeSettings(type = "off", enabled = true)
        EngineWiring.configure(
            settings,
            OfflineOnlyNetworkPolicy { false },
            RemoteProviderEngine(settings, transport),
        )

        val added = EngineWiring.remoteSuggestions(listOf(wordInfo("hello", 120)), context())

        assertTrue(added.isEmpty())
        assertEquals(0, transport.callCount)
    }

    @Test
    fun theTransportIsNotTouchedWhenTheProviderIsDisabled() {
        val transport = CountingTransport()
        val settings = FakeSettings(enabled = false)
        EngineWiring.configure(
            settings,
            OfflineOnlyNetworkPolicy { false },
            RemoteProviderEngine(settings, transport),
        )

        val added = EngineWiring.remoteSuggestions(listOf(wordInfo("hello", 120)), context())

        assertTrue(added.isEmpty())
        assertEquals(0, transport.callCount)
    }

    @Test
    fun theTransportIsNotTouchedWhenTheOfflineModeIsOn() {
        val transport = CountingTransport()
        val settings = FakeSettings(offlineOnly = true)
        EngineWiring.configure(
            settings,
            OfflineOnlyNetworkPolicy { true },
            RemoteProviderEngine(settings, transport),
        )

        val added = EngineWiring.remoteSuggestions(listOf(wordInfo("hello", 120)), context())

        assertTrue(added.isEmpty())
        assertEquals(0, transport.callCount)
    }

    @Test
    fun theTransportIsNotTouchedWhenTheOfflinePolicyRefuses() {
        val transport = CountingTransport()
        // The settings do not know about the offline mode, the policy of the application does.
        val settings = FakeSettings(offlineOnly = false)
        EngineWiring.configure(
            settings,
            OfflineOnlyNetworkPolicy { true },
            RemoteProviderEngine(settings, transport),
        )

        val added = EngineWiring.remoteSuggestions(listOf(wordInfo("hello", 120)), context())

        assertTrue(added.isEmpty())
        assertEquals(0, transport.callCount)
    }

    // ------------------------------------------------------------------ the merge with the network

    @Test
    fun theRemoteWordsAreAddedToTheLocalSuggestions() {
        val transport = CountingTransport(content = "alpha, beta")
        val settings = FakeSettings()
        EngineWiring.configure(
            settings,
            OfflineOnlyNetworkPolicy { false },
            RemoteProviderEngine(settings, transport),
        )
        val local = listOf(wordInfo("hello", 120), wordInfo("help", 90))

        val added = EngineWiring.remoteSuggestions(local, context())

        assertEquals(1, transport.callCount)
        assertEquals(listOf("alpha", "beta"), added.map { info -> info.mWord })
        // The words of the network are new suggestions.
        assertEquals(SuggestedWordInfo.KIND_CORRECTION, added[0].mKindAndFlags)
        assertNull(added[0].mSourceDict)
        // The score of a new suggestion is comparable with the score of the local ones.
        assertTrue(added[0].mScore > 0)
        assertTrue(added[0].mScore <= 120)
    }

    @Test
    fun theLocalOrderIsUnchangedWhenTheRemoteWordsAreAdded() {
        val transport = CountingTransport(content = "alpha, beta")
        val settings = FakeSettings()
        EngineWiring.configure(
            settings,
            OfflineOnlyNetworkPolicy { false },
            RemoteProviderEngine(settings, transport),
        )
        val local = listOf(wordInfo("hello", 120), wordInfo("help", 90), wordInfo("hell", 60))

        val merged = EngineWiring.merge(
            local,
            listOf(
                SuggestionCandidate("alpha", 2f, CandidateSource.REMOTE),
                SuggestionCandidate("beta", 1f, CandidateSource.REMOTE),
            ),
            40,
        )

        // "alpha" has the fused score of the best local word and the priority of the
        // network, "beta" has the fused score of the worst local word and the priority of the
        // network. The local words keep their order between them.
        assertEquals(listOf("alpha", "hello", "help", "beta", "hell"), merged.map { it.mWord })
        // The local suggestions are the same objects, in the same order.
        assertSame(local[0], merged[1])
        assertSame(local[1], merged[2])
        assertSame(local[2], merged[4])
        assertEquals(120, merged[1].mScore)
        assertEquals(90, merged[2].mScore)
        assertEquals(60, merged[4].mScore)
    }

    @Test
    fun aRemoteWordNeverPushesALocalWordOutOfTheStrip() {
        // The strip of the keyboard holds 40 words: the local suggestions fill it.
        val local = (1..40).map { index -> wordInfo("local" + index, 1000 - index) }
        val remote = listOf(SuggestionCandidate("alpha", 2f, CandidateSource.REMOTE))

        // The words that the network contributes are the ones that go away: the strip
        // is full and a local word must never be pushed out of it.
        val added = EngineWiring.mergeRemote(local, remote, 40)
        assertTrue(added.isEmpty())

        val merged = EngineWiring.merge(local, remote, 40)

        // Every local word is still in the strip, and the word of the network is not.
        assertEquals(40, merged.size)
        assertTrue(merged.none { info -> info.mWord == "alpha" })
        local.forEach { info ->
            assertTrue(merged.any { candidate -> candidate.mWord == info.mWord })
        }
    }

    @Test
    fun aRemoteWordIsAddedWhenTheStripHasRoomForIt() {
        val local = listOf(wordInfo("hello", 120), wordInfo("help", 90))

        val added = EngineWiring.mergeRemote(
            local,
            listOf(SuggestionCandidate("alpha", 2f, CandidateSource.REMOTE)),
            40,
        )

        // There is room in the strip: the word of the network is added.
        assertEquals(listOf("alpha"), added.map { info -> info.mWord })
    }

    @Test
    fun aRemoteWordThatIsAlsoALocalWordAppearsOnce() {
        val local = listOf(wordInfo("hello", 120), wordInfo("help", 90))

        val merged = EngineWiring.merge(
            local,
            listOf(
                SuggestionCandidate("hello", 2f, CandidateSource.REMOTE),
                SuggestionCandidate("alpha", 1f, CandidateSource.REMOTE),
            ),
            40,
        )

        assertEquals(1, merged.count { info -> info.mWord == "hello" })
        // The local suggestion of the word is kept, with its score.
        assertSame(local[0], merged.first { info -> info.mWord == "hello" })
        assertEquals(120, merged.first { info -> info.mWord == "hello" }.mScore)
        assertEquals(listOf("hello", "help", "alpha"), merged.map { info -> info.mWord })
    }

    @Test
    fun theRemoteSourceWinsAtEqualScore() {
        val local = listOf(wordInfo("alpha", 100))

        val merged = EngineWiring.merge(
            local,
            listOf(SuggestionCandidate("beta", 1f, CandidateSource.REMOTE)),
            40,
        )

        // Both words have a fused score of 1, the source of the network wins.
        assertEquals(listOf("beta", "alpha"), merged.map { info -> info.mWord })
        assertSame(local[0], merged[1])
    }

    @Test
    fun theSourcePriorityIsRemoteBeforeTheModelBeforeTheDictionary() {
        val fromDictionary = wordInfo("alpha", 100)
        val fromModel = wordInfo("beta", 100)
        fromModel.mOriginatesFromTransformerLM = true

        val merged = EngineWiring.merge(
            listOf(fromDictionary, fromModel),
            emptyList(),
            40,
        )

        // The order of the local suggestions is not changed by the merge.
        assertEquals(listOf("alpha", "beta"), merged.map { info -> info.mWord })
        // The lower the number, the higher the priority.
        assertTrue(
            SuggestionFusion.priorityOf(CandidateSource.LOCAL_LM)
                < SuggestionFusion.priorityOf(CandidateSource.LOCAL_DICTIONARY),
        )
        assertTrue(
            SuggestionFusion.priorityOf(CandidateSource.REMOTE)
                < SuggestionFusion.priorityOf(CandidateSource.LOCAL_LM),
        )
    }

    @Test
    fun theRemoteSuggestionsOfTheWholePathAreTheOnesOfTheMerge() {
        val transport = CountingTransport(content = "alpha, beta")
        val settings = FakeSettings()
        EngineWiring.configure(
            settings,
            OfflineOnlyNetworkPolicy { false },
            RemoteProviderEngine(settings, transport),
        )
        val local = listOf(wordInfo("hello", 120), wordInfo("help", 90))

        val added = EngineWiring.remoteSuggestions(local, context())
        val merged = EngineWiring.merge(
            local,
            listOf(
                SuggestionCandidate("alpha", 2f, CandidateSource.REMOTE),
                SuggestionCandidate("beta", 1f, CandidateSource.REMOTE),
            ),
            40,
        )

        assertEquals(listOf("alpha", "beta"), added.map { info -> info.mWord })
        assertEquals(listOf("alpha", "hello", "help", "beta"), merged.map { info -> info.mWord })
    }

    // -------------------------------------------------------------------- the degradation

    @Test
    fun aFailingNetworkEngineLeavesTheLocalSuggestionsIntact() {
        EngineWiring.configure(
            FakeSettings(),
            OfflineOnlyNetworkPolicy { false },
            FailingEngine(),
        )
        val local = listOf(wordInfo("hello", 120), wordInfo("help", 90))

        val added = EngineWiring.remoteSuggestions(local, context())

        // No exception escapes, the local suggestions are not lost.
        assertTrue(added.isEmpty())
        assertEquals(2, local.size)
    }

    @Test
    fun aSlowNetworkEngineIsDroppedAndTheLocalSuggestionsStayIntact() {
        EngineWiring.configure(
            FakeSettings(timeoutMs = 50),
            OfflineOnlyNetworkPolicy { false },
            SlowEngine(delayMs = 1_000L),
        )
        val local = listOf(wordInfo("hello", 120), wordInfo("help", 90))

        val startedAt = System.nanoTime()
        val added = EngineWiring.remoteSuggestions(local, context())
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L

        // The bound is held in time: the suggestion path is not held by the network.
        assertTrue("elapsed=${elapsedMs}ms", elapsedMs < 900L)
        assertTrue(added.isEmpty())
        assertEquals(2, local.size)
    }

    // ------------------------------------------------------------------ the request and the registry

    @Test
    fun theRequestCarriesTheRealValuesOfTheCaller() {
        val composedData = ComposedData(InputPointers(3), false, "hel")
        val ngramContext = ngramContext("hello")
        val settings = SettingsValuesForSuggestion(true, true)

        val request = EngineWiring.requestOf(
            context(
                composedData = composedData,
                ngramContext = ngramContext,
                proximityInfoHandle = 4242L,
                settingsValuesForSuggestion = settings,
                sessionId = 7,
                locale = Locale.US,
                weightForLocale = 0.8f,
            )
        )

        assertEquals("hel", request.text)
        assertEquals(3, request.cursorPosition)
        assertEquals("en", request.language)
        assertSame(ngramContext, request.ngramContext)
        assertEquals(4242L, request.proximityInfoHandle)
        assertEquals(SuggestedWords.MAX_SUGGESTIONS, request.limit)
        assertTrue(request.deadlineMs > 0L)
    }

    // ------------------------------------------------------- the master switch of the process

    @Test
    fun theMasterSwitchIsPublishedWhenTheWiringIsConfigured() {
        EngineWiring.configure(FakeSettings(offlineOnly = true), OfflineOnlyNetworkPolicy { true })

        // The state of the switch is published for the whole process without any provider
        // request: the code that opens a connection has no Context.
        assertFalse(NetworkSwitch.isNetworkAllowed())
    }

    @Test
    fun theMasterSwitchStaysAllowedWhenTheOfflineModeIsOff() {
        EngineWiring.configure(FakeSettings(offlineOnly = false), OfflineOnlyNetworkPolicy { false })

        assertTrue(NetworkSwitch.isNetworkAllowed())
    }

    @Test
    fun theMasterSwitchIsRefreshedWhenTheRequestIsServed() {
        val settings = FakeSettings(offlineOnly = false)
        EngineWiring.configure(settings, OfflineOnlyNetworkPolicy { settings.offlineOnly })
        assertTrue(NetworkSwitch.isNetworkAllowed())

        // The user switches the offline mode on.
        settings.offlineOnly = true

        // The next request refreshes the state of the switch for the whole process.
        EngineWiring.remoteCandidates(EngineWiring.requestOf(context()))

        assertFalse(NetworkSwitch.isNetworkAllowed())
    }

    // ------------------------------------------------------------------ the geometry of the gesture

    @Test
    fun theRequestCarriesTheGeometryOfTheGesture() {
        val pointers = InputPointers(0)
        pointers.addPointer(10, 20, 0, 100)
        pointers.addPointer(30, 40, 0, 200)
        val composedData = ComposedData(pointers, false, "")

        val request = EngineWiring.requestOf(context(composedData = composedData))

        val geometry = request.pointerCoordinates
        assertNotNull(geometry)
        assertEquals(2, geometry!!.size)
        assertArrayEquals(intArrayOf(10, 30), geometry.xCoordinates)
        assertArrayEquals(intArrayOf(20, 40), geometry.yCoordinates)
        assertArrayEquals(intArrayOf(100, 200), geometry.times)
        assertArrayEquals(intArrayOf(0, 0), geometry.pointerIds)
    }

    @Test
    fun theRequestHasNoGeometryWhenTheWordWasTyped() {
        val composedData = ComposedData(InputPointers(0), false, "hel")

        val request = EngineWiring.requestOf(context(composedData = composedData))

        // Null is the documented meaning of "no gesture", an empty geometry is not used.
        assertNull(request.pointerCoordinates)
    }

    @Test
    fun theRemoteEngineIsPublishedInTheRegistry() {
        val settings = FakeSettings()
        EngineWiring.configure(
            settings,
            OfflineOnlyNetworkPolicy { false },
            RemoteProviderEngine(settings, CountingTransport()),
        )

        val engine = EngineWiring.registeredEngines().firstOrNull { it.id == "remote" }

        assertNotNull(engine)
        assertEquals("remote", engine!!.id)
        assertTrue(engine.requiresNetwork)
    }

    @Test
    fun theLocalDictionaryEngineIsPublishedInTheRegistry() {
        EngineWiring.localSeams().primaryLanguage = "en"
        EngineWiring.localSeams().weightForLocale = 0.8f

        EngineWiring.registerLocalEngines(FakeDictionary())

        val engine = EngineWiring.registeredEngines().firstOrNull { it.id == "local_dictionary" }
        assertNotNull(engine)
        assertEquals("local_dictionary", engine!!.id)
        assertTrue(!engine.requiresNetwork)
    }

    // ------------------------------------------------------------------------- the helpers

    private fun context(
        composedData: ComposedData = ComposedData(InputPointers(0), false, "hel"),
        ngramContext: NgramContext = ngramContext("hello"),
        proximityInfoHandle: Long = 4242L,
        settingsValuesForSuggestion: SettingsValuesForSuggestion =
            SettingsValuesForSuggestion(false, false),
        sessionId: Int = 7,
        locale: Locale = Locale.US,
        weightForLocale: Float = 1.0f,
    ) = EngineWiring.RequestContext(
        composedData = composedData,
        ngramContext = ngramContext,
        proximityInfoHandle = proximityInfoHandle,
        settingsValuesForSuggestion = settingsValuesForSuggestion,
        sessionId = sessionId,
        locale = locale,
        weightForLocale = weightForLocale,
    )

    private fun ngramContext(vararg words: String): NgramContext {
        // NgramContext keeps the most recent word at index 0, the words are given here in
        // chronological order.
        val infos = words.reversed().map { word -> NgramContext.WordInfo(word) }.toTypedArray()
        return NgramContext(*infos)
    }

    private fun wordInfo(word: String, score: Int) = SuggestedWordInfo(
        word,
        "" /* prevWordsContext */,
        score,
        SuggestedWordInfo.KIND_CORRECTION,
        null /* sourceDict */,
        SuggestedWordInfo.NOT_AN_INDEX,
        SuggestedWordInfo.NOT_A_CONFIDENCE,
    )

    private class FakeSettings(
        private val enabled: Boolean = true,
        var offlineOnly: Boolean = false,
        private val baseUrl: String = "http://127.0.0.1:11434",
        private val apiKey: String = "",
        private val model: String = "test-model",
        private val maxContextTokens: Int = 32,
        private val timeoutMs: Int = 1500,
        private val type: String = "openai_compatible",
    ) : ProviderSettingsSource {

        override fun read(): ProviderConfig = ProviderConfig(
            enabled = enabled,
            offlineOnly = offlineOnly,
            baseUrl = baseUrl,
            apiKey = apiKey,
            model = model,
            maxContextTokens = maxContextTokens,
            timeoutMs = timeoutMs,
            type = type,
        )
    }

    /**
     * A transport that counts the calls: it never touches the network.
     */
    private class CountingTransport(
        private val content: String = "alpha, beta",
    ) : ProviderHttpTransport {

        var callCount: Int = 0
            private set

        override fun execute(request: ProviderHttpRequest): ProviderHttpResponse {
            callCount++
            return ProviderHttpResponse(
                statusCode = 200,
                body = """{"choices":[{"message":{"role":"assistant","content":"$content"}}]}""",
            )
        }
    }

    /**
     * An engine that fails, the way a broken provider fails.
     */
    private class FailingEngine : SuggestEngine {

        override val id: String = "failing"

        override val requiresNetwork: Boolean = true

        override suspend fun suggest(request: SuggestRequest): List<SuggestionCandidate> {
            throw IllegalStateException("the provider is broken")
        }
    }

    /**
     * An engine that answers too late.
     */
    private class SlowEngine(private val delayMs: Long) : SuggestEngine {

        override val id: String = "slow"

        override val requiresNetwork: Boolean = true

        override suspend fun suggest(request: SuggestRequest): List<SuggestionCandidate> {
            Thread.sleep(delayMs)
            return listOf(SuggestionCandidate("late", 1f, CandidateSource.REMOTE))
        }
    }

    private class FakeDictionary : Dictionary(Dictionary.TYPE_MAIN, Locale.US) {

        override fun getNextValidCodePoints(composedData: ComposedData): ArrayList<Int>? = null

        override fun getSuggestions(
            composedData: ComposedData,
            ngramContext: NgramContext,
            proximityInfoHandle: Long,
            settingsValuesForSuggestion: SettingsValuesForSuggestion,
            sessionId: Int,
            weightForLocale: Float,
            inOutWeightOfLangModelVsSpatialModel: FloatArray,
        ): ArrayList<SuggestedWordInfo>? = null

        override fun isInDictionary(word: String): Boolean = false
    }
}
