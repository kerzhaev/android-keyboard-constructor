/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine

import kotlinx.coroutines.runBlocking
import org.futo.inputmethod.latin.Dictionary
import org.futo.inputmethod.latin.NgramContext
import org.futo.inputmethod.latin.SuggestedWords
import org.futo.inputmethod.latin.SuggestedWords.SuggestedWordInfo
import org.futo.inputmethod.latin.common.ComposedData
import org.futo.inputmethod.latin.common.InputPointers
import org.futo.inputmethod.latin.engine.impl.LocalDictionaryEngine
import org.futo.inputmethod.latin.settings.SettingsValuesForSuggestion
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** The bound of the barrier of the overlapping requests, in seconds. */
private const val BARRIER_TIMEOUT_SECONDS = 20L

/** The bound of the wait for the threads of the overlapping requests, in milliseconds. */
private const val THREAD_JOIN_TIMEOUT_MS = 30_000L

/**
 * The values of a request belong to the request.
 *
 * The suggestion path runs on a background scope and the requests overlap: the request B starts
 * before the request A is over. The engine that is published for a request must therefore serve
 * the values of THAT request and of no other one.
 *
 * The tests run on a plain JVM: no Robolectric, no Android framework. The dictionary is a fake
 * that records what it was called with.
 */
class EngineWiringRequestValuesTest {

    @Before
    fun setUp() {
        EngineWiring.reset()
    }

    @After
    fun tearDown() {
        EngineWiring.reset()
    }

    // ------------------------------------------------- the composed data of the request

    @Test
    fun theEngineOfTheFirstRequestStillServesTheComposedDataOfThatRequest() {
        val dictionary = RecordingDictionary()
        val contextA = contextOf("alpha", sessionId = 11)
        val contextB = contextOf("bravo", sessionId = 22)

        // The request A is prepared and its engine is published.
        EngineWiring.registerLocalEngines(dictionary, contextA)
        val engineOfA = engineOfTheLocalDictionary()

        // The request B is prepared before the request A is served.
        EngineWiring.registerLocalEngines(dictionary, contextB)

        runBlocking { engineOfA.suggest(EngineWiring.requestOf(contextA)) }

        // The dictionary was called with the composed data of the request A and with nothing
        // else: the composed data of the request B never reached the engine of the request A.
        val call = dictionary.calls.single()
        assertSame(contextA.composedData, call.composedData)
        assertEquals("alpha", call.composedData.mTypedWord)
    }

    @Test
    fun twoOverlappingRequestsNeverReadTheValuesOfEachOther() {
        // The two calls of the dictionary wait for each other: the requests are really in
        // flight at the same time.
        val dictionary = RecordingDictionary(barrier = CyclicBarrier(2))
        val contextA = contextOf("alpha", sessionId = 11, locale = Locale.US, weight = 1.0f)
        val contextB = contextOf("bravo", sessionId = 22, locale = Locale.FRANCE, weight = 0.8f)

        EngineWiring.registerLocalEngines(dictionary, contextA)
        val engineOfA = engineOfTheLocalDictionary()
        EngineWiring.registerLocalEngines(dictionary, contextB)
        val engineOfB = engineOfTheLocalDictionary()

        val failure = AtomicReference<Throwable?>(null)
        val threadA = Thread {
            try {
                runBlocking { engineOfA.suggest(EngineWiring.requestOf(contextA)) }
            } catch (t: Throwable) {
                failure.compareAndSet(null, t)
            }
        }
        val threadB = Thread {
            try {
                runBlocking { engineOfB.suggest(EngineWiring.requestOf(contextB)) }
            } catch (t: Throwable) {
                failure.compareAndSet(null, t)
            }
        }
        threadA.start()
        threadB.start()
        threadA.join(THREAD_JOIN_TIMEOUT_MS)
        threadB.join(THREAD_JOIN_TIMEOUT_MS)

        assertEquals(null, failure.get())
        assertEquals(2, dictionary.calls.size)

        // Every call of the dictionary got the values of its own request.
        val callA = dictionary.calls.first { it.composedData.mTypedWord == "alpha" }
        val callB = dictionary.calls.first { it.composedData.mTypedWord == "bravo" }
        assertSame(contextA.composedData, callA.composedData)
        assertSame(contextB.composedData, callB.composedData)
        assertEquals(11, callA.sessionId)
        assertEquals(22, callB.sessionId)
        assertEquals(1.0f, callA.weightForLocale, 0.0001f)
        assertEquals(0.8f, callB.weightForLocale, 0.0001f)
    }

    // ------------------------------------------- the session and the settings of the request

    @Test
    fun theSessionIdAndTheSettingsOfTheSuggestionAreTheOnesOfTheRequest() {
        val dictionary = RecordingDictionary()
        val settingsA = SettingsValuesForSuggestion(true, false)
        val settingsB = SettingsValuesForSuggestion(false, true)
        val contextA = contextOf("alpha", sessionId = 11, settings = settingsA)
        val contextB = contextOf("bravo", sessionId = 22, settings = settingsB)

        EngineWiring.registerLocalEngines(dictionary, contextA)
        val engineOfA = engineOfTheLocalDictionary()
        EngineWiring.registerLocalEngines(dictionary, contextB)
        val engineOfB = engineOfTheLocalDictionary()

        runBlocking { engineOfA.suggest(EngineWiring.requestOf(contextA)) }
        runBlocking { engineOfB.suggest(EngineWiring.requestOf(contextB)) }

        // The session and the settings of a request are the ones of that request.
        val callA = dictionary.calls.first { it.composedData.mTypedWord == "alpha" }
        val callB = dictionary.calls.first { it.composedData.mTypedWord == "bravo" }
        assertEquals(11, callA.sessionId)
        assertEquals(22, callB.sessionId)
        assertSame(settingsA, callA.settingsValuesForSuggestion)
        assertSame(settingsB, callB.settingsValuesForSuggestion)
    }

    // ------------------------------------------------------- the weight of the dictionary

    @Test
    fun theWeightOfTheDictionaryFollowsThePrimaryLanguageOfTheRequest() {
        val dictionary = RecordingDictionary()
        val contextA = contextOf("alpha", locale = Locale.US, weight = 1.0f)
        val contextB = contextOf("bravo", locale = Locale.FRANCE, weight = 0.8f)

        EngineWiring.registerLocalEngines(dictionary, contextA)
        val engineOfA = engineOfTheLocalDictionary()
        EngineWiring.registerLocalEngines(dictionary, contextB)
        val engineOfB = engineOfTheLocalDictionary()

        runBlocking { engineOfA.suggest(EngineWiring.requestOf(contextA)) }
        runBlocking { engineOfB.suggest(EngineWiring.requestOf(contextB)) }

        // The dictionary of the locale of the request gets the weight of the request, and the
        // weight of the request B never reaches the engine of the request A.
        val callA = dictionary.calls.first { it.composedData.mTypedWord == "alpha" }
        val callB = dictionary.calls.first { it.composedData.mTypedWord == "bravo" }
        assertEquals(1.0f, callA.weightForLocale, 0.0001f)
        assertEquals(0.8f, callB.weightForLocale, 0.0001f)
    }

    @Test
    fun theDictionaryOfALocaleThatIsNotThePrimaryLanguageOfTheRequestGetsTheWeightOfTheOtherLocales() {
        val dictionary = RecordingDictionary()
        val contextA = contextOf("alpha", locale = Locale.US, weight = 1.0f)

        EngineWiring.registerLocalEngines(dictionary, contextA)
        val engineOfA = engineOfTheLocalDictionary()

        // The request is in another language than the primary language of its own request.
        runBlocking {
            engineOfA.suggest(
                SuggestRequest(
                    text = "alpha",
                    cursorPosition = 5,
                    language = "de",
                    ngramContext = ngramContext("hello"),
                    proximityInfoHandle = 4242L,
                    limit = SuggestedWords.MAX_SUGGESTIONS,
                    deadlineMs = 1500L,
                )
            )
        }

        val call = dictionary.calls.single()
        assertEquals(
            EngineWiring.WEIGHT_FOR_TYPING_IN_NOT_MOST_PROBABLE_LANGUAGE,
            call.weightForLocale,
            0.0001f,
        )
    }

    // --------------------------------------------------------------- the registry of the engines

    @Test
    fun theRegistryKeepsOneLocalDictionaryEngine() {
        val dictionary = RecordingDictionary()

        EngineWiring.registerLocalEngines(dictionary, contextOf("alpha"))
        EngineWiring.registerLocalEngines(dictionary, contextOf("bravo"))

        // The engine of the previous request is replaced, not kept: there is no leak of
        // instances that are never released.
        val localEngines = EngineWiring.registeredEngines()
            .filter { it.id == LocalDictionaryEngine.ID }
        assertEquals(1, localEngines.size)
    }

    // ------------------------------------------------------------------------- the helpers

    private fun engineOfTheLocalDictionary(): SuggestEngine =
        EngineWiring.registeredEngines().first { it.id == LocalDictionaryEngine.ID }

    private fun contextOf(
        typedWord: String,
        sessionId: Int = 7,
        settings: SettingsValuesForSuggestion = SettingsValuesForSuggestion(false, false),
        locale: Locale = Locale.US,
        weight: Float = 1.0f,
    ) = EngineWiring.RequestContext(
        composedData = ComposedData(InputPointers(0), false, typedWord),
        ngramContext = ngramContext("hello"),
        proximityInfoHandle = 4242L,
        settingsValuesForSuggestion = settings,
        sessionId = sessionId,
        locale = locale,
        weightForLocale = weight,
    )

    private fun ngramContext(vararg words: String): NgramContext {
        // NgramContext keeps the most recent word at index 0, the words are given here in
        // chronological order.
        val infos = words.reversed().map { word -> NgramContext.WordInfo(word) }.toTypedArray()
        return NgramContext(*infos)
    }

    /**
     * A dictionary that records what it was called with.
     *
     * The optional barrier makes the calls wait for each other, so that two requests are in
     * flight at the same time.
     */
    private class RecordingDictionary(
        private val barrier: CyclicBarrier? = null,
    ) : Dictionary(Dictionary.TYPE_MAIN, Locale.US) {

        val calls: MutableList<Call> = CopyOnWriteArrayList()

        override fun getNextValidCodePoints(composedData: ComposedData): ArrayList<Int>? = null

        override fun getSuggestions(
            composedData: ComposedData,
            ngramContext: NgramContext,
            proximityInfoHandle: Long,
            settingsValuesForSuggestion: SettingsValuesForSuggestion,
            sessionId: Int,
            weightForLocale: Float,
            inOutWeightOfLangModelVsSpatialModel: FloatArray,
        ): ArrayList<SuggestedWordInfo>? {
            calls.add(
                Call(
                    composedData = composedData,
                    settingsValuesForSuggestion = settingsValuesForSuggestion,
                    sessionId = sessionId,
                    weightForLocale = weightForLocale,
                )
            )
            // The call waits for the other one: the two requests overlap.
            barrier?.await(BARRIER_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            return null
        }

        override fun isInDictionary(word: String): Boolean = false
    }

    /**
     * One call of the dictionary: the values that the engine of a request handed over.
     */
    private class Call(
        val composedData: ComposedData,
        val settingsValuesForSuggestion: SettingsValuesForSuggestion,
        val sessionId: Int,
        val weightForLocale: Float,
    )
}
