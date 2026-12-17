/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.impl

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.futo.inputmethod.latin.NgramContext
import org.futo.inputmethod.latin.SuggestedWords.SuggestedWordInfo
import org.futo.inputmethod.latin.common.ComposedData
import org.futo.inputmethod.latin.common.InputPointers
import org.futo.inputmethod.latin.engine.CandidateSource
import org.futo.inputmethod.latin.engine.PointerCoordinates
import org.futo.inputmethod.latin.engine.ProviderSettings
import org.futo.inputmethod.latin.engine.SuggestRequest
import org.futo.inputmethod.latin.engine.policy.PolicyParams
import org.futo.inputmethod.latin.engine.policy.PolicySettingsReader
import org.futo.inputmethod.latin.engine.policy.PolicySettingsSource
import org.futo.inputmethod.latin.engine.policy.SettingsKeyPolicySettingsSource
import org.futo.inputmethod.latin.uix.SettingsKey
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Arrays
import java.util.Locale

class LocalLmEngineTest {

    /**
     * Records the arguments the engine hands to the model.
     *
     * The model of the production path is a blocking native call, so the fake can block as well:
     * the deadline of the engine is measured against it.
     */
    private class RecordingSource(
        private val result: ArrayList<SuggestedWordInfo>? = null,
        private val failure: Throwable? = null,
        private val delayMs: Long = 0,
        override val modelLocale: Locale = Locale.forLanguageTag("en"),
    ) : LmSuggestionSource {

        var callCount: Int = 0
        var composedData: ComposedData? = null
        var ngramContext: NgramContext? = null
        var proximityInfoHandle: Long? = null
        var autocorrectThreshold: Float? = null
        var personalDictionary: List<String>? = null
        var bannedWords: Array<String>? = null

        override suspend fun getSuggestions(
            composedData: ComposedData,
            ngramContext: NgramContext,
            proximityInfoHandle: Long,
            autocorrectThreshold: Float,
            personalDictionary: List<String>,
            bannedWords: Array<String>
        ): ArrayList<SuggestedWordInfo>? {
            callCount++
            this.composedData = composedData
            this.ngramContext = ngramContext
            this.proximityInfoHandle = proximityInfoHandle
            this.autocorrectThreshold = autocorrectThreshold
            this.personalDictionary = personalDictionary
            this.bannedWords = bannedWords
            if (delayMs > 0) Thread.sleep(delayMs)
            failure?.let { throw it }
            return result
        }
    }

    /**
     * A user dictionary that records the locales it is asked for and whether it is closed.
     *
     * A closed dictionary has no words any more: that is what the release of an observer means.
     */
    private class RecordingUserDictionary(
        private val words: List<String> = listOf("alice"),
    ) : UserDictionarySource {

        var closeCount: Int = 0
        var requestedLocales: List<Locale>? = null
        var closed: Boolean = false

        override fun getWords(locales: List<Locale>): List<String> {
            requestedLocales = locales
            return if (closed) emptyList() else words
        }

        override fun close() {
            closeCount++
            closed = true
        }
    }

    /**
     * A settings store that answers by the name of the key.
     *
     * A key that is not in the store is an error: the engine has to read the keys of the frozen
     * contract and nothing else.
     */
    private class FakeSettingsReader(private val values: Map<String, Any>) : PolicySettingsReader {
        @Suppress("UNCHECKED_CAST")
        override fun <T> get(key: SettingsKey<T>): T {
            val name = key.key.name
            val value = values[name] ?: throw AssertionError("unknown settings key: $name")
            return value as T
        }
    }

    /**
     * A policy source that records the language it is asked the threshold for.
     */
    private class RecordingPolicySource(
        private val thresholds: Map<String, Float> = emptyMap(),
        private val common: Float = 4.0f,
    ) : PolicySettingsSource {

        var askedLanguages: MutableList<String> = mutableListOf()

        override fun autocorrectThreshold(language: String): Float {
            askedLanguages.add(language)
            return thresholds[language] ?: common
        }

        override fun relativeRatio(): Float = 2.5f

        override fun minContextLen(): Int = 1

        override fun personalWeight(): Float = 1.0f

        override fun enableLocalLm(): Boolean = true
    }

    @Test
    fun identifiesItselfAsAnOfflineLocalLmEngine() {
        val engine = engine(RecordingSource())

        assertEquals("local_lm", engine.id)
        assertFalse(engine.requiresNetwork)
    }

    @Test
    fun handsTheModelTheSameArgumentsTheExistingLocalLmPathUses() = runBlocking {
        val source = RecordingSource(arrayListOf(suggestion("hello", 100)))
        val engine = engine(
            source,
            threshold = 4.5f,
            personalDictionary = listOf("alice", "bob"),
            bannedWords = arrayOf("forbidden"),
        )
        val request = request()

        engine.suggest(request)

        assertEquals(1, source.callCount)
        assertEquals(4.5, source.autocorrectThreshold!!.toDouble(), 0.0)
        assertEquals(listOf("alice", "bob"), source.personalDictionary)
        assertArrayEquals(arrayOf("forbidden"), source.bannedWords)
        assertEquals(request.proximityInfoHandle, source.proximityInfoHandle!!)
        assertEquals(request.ngramContext, source.ngramContext)
        assertEquals("hel", source.composedData!!.mTypedWord)
        assertFalse(source.composedData!!.mIsBatchMode)
    }

    @Test
    fun yieldsNoCandidatesWhenTheModelIsNotAvailable() = runBlocking {
        val source = RecordingSource(result = null)
        val engine = engine(source)

        val candidates = engine.suggest(request())

        assertTrue(candidates.isEmpty())
        assertEquals(1, source.callCount)
    }

    @Test
    fun yieldsNoCandidatesWhenTheModelFails() = runBlocking {
        val source = RecordingSource(failure = IllegalStateException("model not loaded"))
        val engine = engine(source)

        val candidates = engine.suggest(request())

        assertTrue(candidates.isEmpty())
    }

    @Test
    fun mapsTheSuggestionsToLocalLmCandidates() = runBlocking {
        val source = RecordingSource(arrayListOf(suggestion("hello", 120), suggestion("help", 80)))
        val engine = engine(source)

        val candidates = engine.suggest(request())

        assertEquals(2, candidates.size)
        assertEquals("hello", candidates[0].word)
        assertEquals(120.0, candidates[0].score.toDouble(), 0.0)
        assertEquals(CandidateSource.LOCAL_LM, candidates[0].source)
        assertEquals("help", candidates[1].word)
        assertEquals(80.0, candidates[1].score.toDouble(), 0.0)
        assertEquals(CandidateSource.LOCAL_LM, candidates[1].source)
    }

    @Test
    fun ordersTheCandidatesByDescendingScore() = runBlocking {
        val source = RecordingSource(arrayListOf(suggestion("help", 80), suggestion("hello", 120)))
        val engine = engine(source)

        val candidates = engine.suggest(request())

        assertEquals(listOf("hello", "help"), candidates.map { it.word })
    }

    @Test
    fun keepsAtMostTheRequestedNumberOfCandidates() = runBlocking {
        val source = RecordingSource(
            arrayListOf(suggestion("a", 30), suggestion("b", 20), suggestion("c", 10))
        )
        val engine = engine(source)

        val candidates = engine.suggest(request(limit = 2))

        assertEquals(2, candidates.size)
        assertEquals(listOf("a", "b"), candidates.map { it.word })
    }

    @Test
    fun yieldsNoCandidatesWhenTheProximityInfoHandleIsZero() = runBlocking {
        val source = RecordingSource(arrayListOf(suggestion("hello", 120)))
        val engine = engine(source)

        val candidates = engine.suggest(request(proximityInfoHandle = 0L))

        assertTrue(candidates.isEmpty())
        assertEquals(0, source.callCount)
    }

    @Test
    fun yieldsNoCandidatesWhenNoCandidateIsRequested() = runBlocking {
        val source = RecordingSource(arrayListOf(suggestion("hello", 120)))
        val engine = engine(source)

        val candidates = engine.suggest(request(limit = 0))

        assertTrue(candidates.isEmpty())
        assertEquals(0, source.callCount)
    }

    @Test
    fun propagatesTheCancellationOfTheCaller() {
        val source = RecordingSource(failure = CancellationException("cancelled"))
        val engine = engine(source)

        var caught: Throwable? = null
        try {
            runBlocking { engine.suggest(request()) }
        } catch (e: CancellationException) {
            caught = e
        }

        assertTrue(
            "the cancellation must not be turned into an empty list",
            caught is CancellationException
        )
        assertEquals("cancelled", caught?.message)
    }

    @Test
    fun yieldsNoCandidatesWhenTheRequestIsInAnotherLanguageThanTheModel() = runBlocking {
        val source = RecordingSource(arrayListOf(suggestion("hallo", 120)))
        val engine = engine(source)

        val candidates = engine.suggest(request(language = "de"))

        assertTrue(candidates.isEmpty())
        assertEquals(0, source.callCount)
    }

    @Test
    fun answersARequestWhoseLanguageOnlyDiffersInTheRegion() = runBlocking {
        val source = RecordingSource(arrayListOf(suggestion("hello", 120)))
        val engine = engine(source)

        val candidates = engine.suggest(request(language = "en-US"))

        assertEquals(1, candidates.size)
        assertEquals(1, source.callCount)
    }

    @Test
    fun passesTheLanguageOfTheRequestToTheUserDictionary() = runBlocking {
        val source = RecordingSource(arrayListOf(suggestion("hello", 120)))
        val dictionary = RecordingUserDictionary(listOf("alice"))
        val engine = engine(source, userDictionary = dictionary)

        engine.suggest(request(language = "en-US"))

        assertEquals(listOf(Locale.forLanguageTag("en-US")), dictionary.requestedLocales)
    }

    @Test
    fun asksTheModelForTheNextWordWhenNothingIsTyped() = runBlocking {
        val source = RecordingSource(arrayListOf(suggestion("hello", 120)))
        val engine = engine(source)

        engine.suggest(request(text = "hello ", cursorPosition = 6))

        assertEquals("", source.composedData!!.mTypedWord)
    }

    @Test
    fun ignoresTheTextAfterTheCursor() = runBlocking {
        val source = RecordingSource(arrayListOf(suggestion("hello", 120)))
        val engine = engine(source)

        engine.suggest(request(text = "hello world", cursorPosition = 5))

        assertEquals("hello", source.composedData!!.mTypedWord)
    }

    @Test
    fun yieldsNoCandidatesWhenTheDeadlineIsExceeded() = runBlocking {
        val source = RecordingSource(arrayListOf(suggestion("hello", 120)), delayMs = 50)
        val engine = engine(source)

        val candidates = engine.suggest(request(deadlineMs = 1L))

        assertTrue(candidates.isEmpty())
    }

    @Test
    fun yieldsNoCandidatesWhenTheDeadlineIsAlreadyOver() = runBlocking {
        val source = RecordingSource(arrayListOf(suggestion("hello", 120)))
        val engine = engine(source)

        val candidates = engine.suggest(request(deadlineMs = 0L))

        assertTrue(candidates.isEmpty())
        assertEquals(0, source.callCount)
    }

    @Test
    fun stopsObservingTheUserDictionaryWhenTheEngineIsClosed() = runBlocking {
        val source = RecordingSource(arrayListOf(suggestion("hello", 120)))
        val dictionary = RecordingUserDictionary(listOf("alice"))
        val engine = engine(source, userDictionary = dictionary)

        engine.suggest(request())
        assertEquals(listOf("alice"), source.personalDictionary)

        engine.close()

        assertEquals(1, dictionary.closeCount)
        assertTrue(dictionary.closed)

        engine.suggest(request())
        assertEquals(emptyList<String>(), source.personalDictionary)
    }

    @Test
    fun usesTheComposedDataOfTheProvider() = runBlocking {
        val source = RecordingSource(arrayListOf(suggestion("hello", 120)))
        val engine = LocalLmEngine(
            source = source,
            userDictionarySource = RecordingUserDictionary(),
            autocorrectThresholdProvider = { 4.0f },
            bannedWordsProvider = { arrayOf() },
            composedDataProvider = { ComposedData(InputPointers(0), true, "gesture") },
        )

        engine.suggest(request())

        assertEquals("gesture", source.composedData!!.mTypedWord)
        assertTrue(source.composedData!!.mIsBatchMode)
    }

    @Test
    fun handsTheGeometryOfTheRequestToTheModelWhenTheComposedDataHasNoGesture() = runBlocking {
        val source = RecordingSource(arrayListOf(suggestion("hello", 120)))
        val seamData = ComposedData(InputPointers(0), true, "gesture")
        val engine = LocalLmEngine(
            source = source,
            userDictionarySource = RecordingUserDictionary(),
            autocorrectThresholdProvider = { 4.0f },
            bannedWordsProvider = { arrayOf() },
            composedDataProvider = { seamData },
        )
        val request = request(
            pointerCoordinates = PointerCoordinates.of(
                intArrayOf(10, 20, 30),
                intArrayOf(11, 21, 31),
                intArrayOf(0, 7, 9),
                intArrayOf(0, 1, 2),
            )
        )

        engine.suggest(request)

        val pointers = source.composedData!!.mInputPointers
        assertEquals(3, pointers.getPointerSize())
        assertArrayEquals(intArrayOf(10, 20, 30), samplesOf(pointers.getXCoordinates(), pointers))
        assertArrayEquals(intArrayOf(11, 21, 31), samplesOf(pointers.getYCoordinates(), pointers))
        assertArrayEquals(intArrayOf(0, 1, 2), samplesOf(pointers.getPointerIds(), pointers))
        assertArrayEquals(intArrayOf(0, 7, 9), samplesOf(pointers.getTimes(), pointers))
        // The typed word and the batch flag of the composed data of the seam are kept.
        assertEquals("gesture", source.composedData!!.mTypedWord)
        assertTrue(source.composedData!!.mIsBatchMode)
        // A new composed data is built: the one of the seam has no gesture.
        assertNotSame(seamData, source.composedData)
    }

    @Test
    fun keepsTheComposedDataOfTheProviderWhenItAlreadyCarriesAGesture() = runBlocking {
        val source = RecordingSource(arrayListOf(suggestion("hello", 120)))
        val seamPointers = InputPointers(0)
        seamPointers.addPointer(1, 2, 3, 4)
        val seamData = ComposedData(seamPointers, true, "gesture")
        val engine = LocalLmEngine(
            source = source,
            userDictionarySource = RecordingUserDictionary(),
            autocorrectThresholdProvider = { 4.0f },
            bannedWordsProvider = { arrayOf() },
            composedDataProvider = { seamData },
        )
        val request = request(
            pointerCoordinates = PointerCoordinates.of(
                intArrayOf(10, 20),
                intArrayOf(11, 21),
                intArrayOf(0, 1),
                intArrayOf(0, 0),
            )
        )

        engine.suggest(request)

        // The composed data of the seam wins, unchanged: no second geometry is built.
        assertSame(seamData, source.composedData)
        assertEquals(1, source.composedData!!.mInputPointers.getPointerSize())
        assertArrayEquals(intArrayOf(1), samplesOf(source.composedData!!.mInputPointers.getXCoordinates(), source.composedData!!.mInputPointers))
        assertArrayEquals(intArrayOf(2), samplesOf(source.composedData!!.mInputPointers.getYCoordinates(), source.composedData!!.mInputPointers))
    }

    @Test
    fun handsTheComposedDataOfTheProviderUnchangedWhenTheRequestHasNoGeometry() = runBlocking {
        val source = RecordingSource(arrayListOf(suggestion("hello", 120)))
        val seamPointers = InputPointers(0)
        seamPointers.addPointer(1, 2, 3, 4)
        val seamData = ComposedData(seamPointers, true, "gesture")
        val engine = LocalLmEngine(
            source = source,
            userDictionarySource = RecordingUserDictionary(),
            autocorrectThresholdProvider = { 4.0f },
            bannedWordsProvider = { arrayOf() },
            composedDataProvider = { seamData },
        )

        engine.suggest(request())

        assertSame(seamData, source.composedData)
        assertEquals(1, source.composedData!!.mInputPointers.getPointerSize())
    }

    @Test
    fun handsTheComposedDataOfTheProviderUnchangedWhenTheRequestHasAnEmptyGeometry() = runBlocking {
        val source = RecordingSource(arrayListOf(suggestion("hello", 120)))
        val seamData = ComposedData(InputPointers(0), true, "gesture")
        val engine = LocalLmEngine(
            source = source,
            userDictionarySource = RecordingUserDictionary(),
            autocorrectThresholdProvider = { 4.0f },
            bannedWordsProvider = { arrayOf() },
            composedDataProvider = { seamData },
        )

        engine.suggest(request(pointerCoordinates = PointerCoordinates.EMPTY))

        assertSame(seamData, source.composedData)
        assertEquals(0, source.composedData!!.mInputPointers.getPointerSize())
    }

    @Test
    fun yieldsNoCandidatesWhenTheComposedDataProviderYieldsNothing() = runBlocking {
        val source = RecordingSource(arrayListOf(suggestion("hello", 120)))
        val engine = LocalLmEngine(
            source = source,
            userDictionarySource = RecordingUserDictionary(),
            autocorrectThresholdProvider = { 4.0f },
            bannedWordsProvider = { arrayOf() },
            composedDataProvider = { null },
        )

        val candidates = engine.suggest(request())

        assertTrue(candidates.isEmpty())
        assertEquals(0, source.callCount)
    }

    @Test
    fun theFactoryWiresTheAutocorrectThresholdAndTheUserDictionarySource() = runBlocking {
        val source = RecordingSource(arrayListOf(suggestion("hello", 120)))
        val dictionary = RecordingUserDictionary(listOf("alice"))
        val engine = LocalLmEngine.create(
            modelSource = source,
            userDictionarySource = dictionary,
            autocorrectThresholdProvider = { 4.5f },
        )

        engine.suggest(request())

        assertEquals(4.5, source.autocorrectThreshold!!.toDouble(), 0.0)
        assertEquals(listOf("alice"), source.personalDictionary)
        assertEquals(0, source.bannedWords!!.size)
        assertEquals(listOf(Locale.forLanguageTag("en")), dictionary.requestedLocales)
    }

    @Test
    fun theProductionFactoryReadsTheFrozenThresholdSetting() {
        // The production factory reads the threshold of the frozen key, not of the upstream one.
        assertEquals("policy_autocorrect_threshold", ProviderSettings.AutocorrectThreshold.key.name)
        assertEquals(4.0, ProviderSettings.AutocorrectThreshold.default.toDouble(), 0.0)
    }

    @Test
    fun theEngineReadsTheThresholdFromTheFrozenKeys() {
        // The store of the test knows the frozen keys only: a read of any other key is an error.
        val reader = FakeSettingsReader(mapOf<String, Any>(
            "policy_autocorrect_threshold" to 4.0f,
            "policy_autocorrect_overrides" to "{}",
        ))
        val source = SettingsKeyPolicySettingsSource(reader)
        val modelSource = RecordingSource(modelLocale = Locale.forLanguageTag("en"))

        val threshold = LocalLmEngine.thresholdProvider(source, modelSource).invoke()

        assertEquals(4.0, threshold.toDouble(), 0.0)
    }

    @Test
    fun theEngineAppliesTheOverrideOfTheLanguageOfItsModel() {
        val reader = FakeSettingsReader(mapOf<String, Any>(
            "policy_autocorrect_threshold" to 4.0f,
            "policy_autocorrect_overrides" to "{\"de\": 3.8}",
        ))
        val source = SettingsKeyPolicySettingsSource(reader)
        val modelSource = RecordingSource(modelLocale = Locale.forLanguageTag("de"))

        val threshold = LocalLmEngine.thresholdProvider(source, modelSource).invoke()

        assertEquals(3.8, threshold.toDouble(), 0.0001)
    }

    @Test
    fun theEngineAsksTheThresholdForTheLanguageOfItsModel() {
        val policy = RecordingPolicySource(thresholds = mapOf("en" to 4.5f))
        val modelSource = RecordingSource(modelLocale = Locale.forLanguageTag("en"))

        val threshold = LocalLmEngine.thresholdProvider(policy, modelSource).invoke()

        assertEquals(listOf("en"), policy.askedLanguages)
        assertEquals(4.5, threshold.toDouble(), 0.0)
    }

    @Test
    fun theDefaultThresholdKeepsTheBehaviourOfTheKeyboard() {
        // The default of the frozen key is the threshold the keyboard has always used.
        assertEquals(4.0, ProviderSettings.AutocorrectThreshold.default.toDouble(), 0.0)
        assertEquals(4.0, PolicyParams.DEFAULT_AUTOCORRECT_THRESHOLD.toDouble(), 0.0)

        // Both paths of the keyboard read the frozen key, so both of them answer 4.0.
        val reader = FakeSettingsReader(mapOf<String, Any>(
            "policy_autocorrect_threshold" to ProviderSettings.AutocorrectThreshold.default,
            "policy_autocorrect_overrides" to ProviderSettings.AutocorrectThresholdOverrides.default,
        ))
        val source = SettingsKeyPolicySettingsSource(reader)
        val modelSource = RecordingSource(modelLocale = Locale.forLanguageTag("en"))

        assertEquals(4.0, LocalLmEngine.thresholdProvider(source, modelSource).invoke().toDouble(), 0.0)
        assertEquals(4.0, lmEngineAutocorrectThreshold(source, "en").toDouble(), 0.0)
    }

    private fun engine(
        source: LmSuggestionSource,
        threshold: Float = 4.0f,
        personalDictionary: List<String> = listOf("alice"),
        bannedWords: Array<String> = arrayOf(),
        userDictionary: UserDictionarySource = RecordingUserDictionary(personalDictionary),
    ) = LocalLmEngine(
        source = source,
        userDictionarySource = userDictionary,
        autocorrectThresholdProvider = { threshold },
        bannedWordsProvider = { bannedWords },
    )

    private fun request(
        limit: Int = 10,
        proximityInfoHandle: Long = 42L,
        language: String = "en",
        text: String = "hel",
        cursorPosition: Int = 3,
        deadlineMs: Long = 1000L,
        pointerCoordinates: PointerCoordinates? = null,
    ) = SuggestRequest(
        text = text,
        cursorPosition = cursorPosition,
        language = language,
        ngramContext = NgramContext.getEmptyPrevWordsContext(1),
        proximityInfoHandle = proximityInfoHandle,
        limit = limit,
        deadlineMs = deadlineMs,
        pointerCoordinates = pointerCoordinates,
    )

    /**
     * The samples of the pointers, without the spare capacity of the backing array.
     */
    private fun samplesOf(array: IntArray, pointers: InputPointers): IntArray =
        Arrays.copyOf(array, pointers.getPointerSize())

    private fun suggestion(word: String, score: Int) =
        SuggestedWordInfo(word, "", score, SuggestedWordInfo.KIND_PREDICTION, null, 0, 0)
}
