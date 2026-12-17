/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.impl

import kotlinx.coroutines.runBlocking
import org.futo.inputmethod.latin.Dictionary
import org.futo.inputmethod.latin.NgramContext
import org.futo.inputmethod.latin.SuggestedWords.SuggestedWordInfo
import org.futo.inputmethod.latin.common.ComposedData
import org.futo.inputmethod.latin.common.InputPointers
import org.futo.inputmethod.latin.engine.CandidateSource
import org.futo.inputmethod.latin.engine.SuggestRequest
import org.futo.inputmethod.latin.settings.SettingsValuesForSuggestion
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class LocalDictionaryEngineTest {

    @Test
    fun idIsLocalDictionaryAndNetworkIsNotRequired() {
        val engine = LocalDictionaryEngine(FakeDictionary())

        assertEquals("local_dictionary", engine.id)
        assertFalse(engine.requiresNetwork)
    }

    @Test
    fun suggestMapsDictionaryResultsToCandidates() = runBlocking {
        val dictionary = FakeDictionary(
            suggestions = arrayListOf(
                wordInfo("hello", 120),
                wordInfo("help", 90),
                wordInfo("hell", 60),
            )
        )
        val engine = LocalDictionaryEngine(dictionary)

        val result = engine.suggest(request(limit = 10))

        assertEquals(3, result.size)
        assertEquals("hello", result[0].word)
        assertEquals(120f, result[0].score, 0.0001f)
        assertEquals(CandidateSource.LOCAL_DICTIONARY, result[0].source)
        assertEquals(0f, result[0].confidence, 0.0001f)
        assertEquals("help", result[1].word)
        assertEquals(90f, result[1].score, 0.0001f)
        assertEquals("hell", result[2].word)
        assertEquals(60f, result[2].score, 0.0001f)
        assertEquals(CandidateSource.LOCAL_DICTIONARY, result[2].source)
    }

    @Test
    fun suggestTruncatesToRequestedLimit() = runBlocking {
        val dictionary = FakeDictionary(
            suggestions = arrayListOf(
                wordInfo("one", 5),
                wordInfo("two", 4),
                wordInfo("three", 3),
                wordInfo("four", 2),
                wordInfo("five", 1),
            )
        )
        val engine = LocalDictionaryEngine(dictionary)

        val result = engine.suggest(request(limit = 2))

        assertEquals(2, result.size)
        assertEquals("one", result[0].word)
        assertEquals("two", result[1].word)
    }

    @Test
    fun suggestReturnsEmptyListWhenDictionaryReturnsNull() = runBlocking {
        val engine = LocalDictionaryEngine(FakeDictionary(suggestions = null))

        val result = engine.suggest(request(limit = 10))

        assertTrue(result.isEmpty())
    }

    @Test
    fun suggestReturnsEmptyListWhenDictionaryReturnsEmptyList() = runBlocking {
        val dictionary = FakeDictionary(suggestions = arrayListOf())
        val engine = LocalDictionaryEngine(dictionary)

        val result = engine.suggest(request(limit = 10))

        assertNotNull(result)
        assertTrue(result.isEmpty())
        assertEquals(1, dictionary.callCount)
    }

    @Test
    fun suggestReturnsEmptyListWhenDictionaryThrows() = runBlocking {
        val engine = LocalDictionaryEngine(
            FakeDictionary(error = IllegalStateException("dictionary is broken"))
        )

        val result = engine.suggest(request(limit = 10))

        assertTrue(result.isEmpty())
    }

    @Test
    fun suggestReturnsEmptyListWhenLimitIsNotPositive() = runBlocking {
        val dictionary = FakeDictionary(suggestions = arrayListOf(wordInfo("hello", 120)))
        val engine = LocalDictionaryEngine(dictionary)

        assertTrue(engine.suggest(request(limit = 0)).isEmpty())
        assertTrue(engine.suggest(request(limit = -1)).isEmpty())
        assertEquals(0, dictionary.callCount)
    }

    @Test
    fun suggestCallsDictionaryWithTheSameArgumentsAsTheFacilitator() = runBlocking {
        val dictionary = FakeDictionary(suggestions = arrayListOf(wordInfo("hello", 120)))
        val composedData = ComposedData(InputPointers(0), false, "hel")
        val settingsValues = SettingsValuesForSuggestion(true, false)
        val ngramContext = NgramContext.BEGINNING_OF_SENTENCE
        val engine = LocalDictionaryEngine(
            dictionary,
            composedDataProvider = { composedData },
            settingsValuesForSuggestion = settingsValues,
            sessionId = 7,
            weightForLocaleProvider = { 0.8f },
        )

        engine.suggest(request(limit = 5, ngramContext = ngramContext, proximityInfoHandle = 42L))

        assertEquals(1, dictionary.callCount)
        assertSame(composedData, dictionary.lastComposedData)
        assertSame(ngramContext, dictionary.lastNgramContext)
        assertEquals(42L, dictionary.lastProximityInfoHandle)
        assertSame(settingsValues, dictionary.lastSettingsValues)
        assertEquals(7, dictionary.lastSessionId)
        assertEquals(0.8f, dictionary.lastWeightForLocale, 0.0001f)
        assertArrayEquals(
            floatArrayOf(Dictionary.NOT_A_WEIGHT_OF_LANG_MODEL_VS_SPATIAL_MODEL),
            dictionary.lastWeightOfLangModelVsSpatialModel!!,
            0.0001f,
        )
    }

    @Test
    fun suggestForwardsBothSettingsFlagsToTheDictionary() = runBlocking {
        val dictionary = FakeDictionary(suggestions = arrayListOf(wordInfo("hello", 120)))
        val engine = LocalDictionaryEngine(
            dictionary,
            settingsValuesForSuggestion = SettingsValuesForSuggestion(true, true),
        )

        engine.suggest(request(limit = 5))

        val settings = dictionary.lastSettingsValues
        assertNotNull(settings)
        assertTrue(settings!!.mBlockPotentiallyOffensive)
        assertTrue(settings.mUseTransformerLM)
    }

    @Test
    fun suggestUsesThePlaceholderSettingsValuesWhenNoneAreInjected() = runBlocking {
        val dictionary = FakeDictionary(suggestions = arrayListOf(wordInfo("hello", 120)))
        val engine = LocalDictionaryEngine(dictionary)

        engine.suggest(request(limit = 5))

        val settings = dictionary.lastSettingsValues
        assertNotNull(settings)
        assertFalse(settings!!.mBlockPotentiallyOffensive)
        assertFalse(settings.mUseTransformerLM)
    }

    @Test
    fun suggestUsesTheWeightReturnedByTheWeightProvider() = runBlocking {
        val dictionary = FakeDictionary(suggestions = arrayListOf(wordInfo("hello", 120)))
        var providerCalls = 0
        val engine = LocalDictionaryEngine(
            dictionary,
            weightForLocaleProvider = { _ ->
                providerCalls++
                0.25f
            },
        )

        engine.suggest(request(limit = 5))

        assertEquals(1, providerCalls)
        assertEquals(0.25f, dictionary.lastWeightForLocale, 0.0001f)
    }

    @Test
    fun suggestPassesTheRequestLanguageToTheWeightProvider() = runBlocking {
        val dictionary = FakeDictionary(suggestions = arrayListOf(wordInfo("hello", 120)))
        val requestedLanguages = mutableListOf<String>()
        val engine = LocalDictionaryEngine(
            dictionary,
            weightForLocaleProvider = { language ->
                requestedLanguages += language
                0.8f
            },
        )

        engine.suggest(request(limit = 5, language = "de"))

        assertEquals(listOf("de"), requestedLanguages)
        assertEquals(0.8f, dictionary.lastWeightForLocale, 0.0001f)
    }

    @Test
    fun suggestUsesTheDefaultWeightWhenNoProviderIsInjected() = runBlocking {
        val dictionary = FakeDictionary(suggestions = arrayListOf(wordInfo("hello", 120)))
        val engine = LocalDictionaryEngine(dictionary)

        engine.suggest(request(limit = 5))

        assertEquals(
            LocalDictionaryEngine.WEIGHT_FOR_MOST_PROBABLE_LANGUAGE,
            dictionary.lastWeightForLocale,
            0.0001f,
        )
    }

    @Test
    fun suggestOrdersCandidatesByDescendingScore() = runBlocking {
        val dictionary = FakeDictionary(
            suggestions = arrayListOf(
                wordInfo("low", 10),
                wordInfo("high", 100),
                wordInfo("mid", 50),
            )
        )
        val engine = LocalDictionaryEngine(dictionary)

        val result = engine.suggest(request(limit = 10))

        assertEquals(listOf("high", "mid", "low"), result.map { it.word })
        assertEquals(100f, result[0].score, 0.0001f)
        assertEquals(50f, result[1].score, 0.0001f)
        assertEquals(10f, result[2].score, 0.0001f)
    }

    @Test
    fun suggestKeepsTheDictionaryOrderForEqualScores() = runBlocking {
        val dictionary = FakeDictionary(
            suggestions = arrayListOf(
                wordInfo("first", 10),
                wordInfo("second", 10),
                wordInfo("top", 20),
                wordInfo("third", 10),
            )
        )
        val engine = LocalDictionaryEngine(dictionary)

        val result = engine.suggest(request(limit = 10))

        assertEquals(listOf("top", "first", "second", "third"), result.map { it.word })
    }

    @Test
    fun suggestDropsSuggestionsWithoutWord() = runBlocking {
        val dictionary = FakeDictionary(
            suggestions = arrayListOf(
                wordInfo(null, 100),
                wordInfo("hello", 50),
            )
        )
        val engine = LocalDictionaryEngine(dictionary)

        val result = engine.suggest(request(limit = 10))

        assertEquals(1, result.size)
        assertEquals("hello", result[0].word)
        assertEquals(50f, result[0].score, 0.0001f)
    }

    @Test
    fun suggestUsesTheWordBeforeTheCursorAsComposedWord() = runBlocking {
        val dictionary = FakeDictionary(suggestions = arrayListOf(wordInfo("hello", 120)))
        val engine = LocalDictionaryEngine(dictionary)

        engine.suggest(request(text = "well hel", cursorPosition = 8, limit = 5))

        assertEquals("hel", dictionary.lastComposedData?.mTypedWord)
    }

    @Test
    fun suggestIgnoresTheTextAfterTheCursor() = runBlocking {
        val dictionary = FakeDictionary(suggestions = arrayListOf(wordInfo("hello", 120)))
        val engine = LocalDictionaryEngine(dictionary)

        engine.suggest(request(text = "hel lo", cursorPosition = 3, limit = 5))

        assertEquals("hel", dictionary.lastComposedData?.mTypedWord)
    }

    @Test
    fun suggestReturnsEmptyListWhenProximityInfoHandleIsZero() = runBlocking {
        val dictionary = FakeDictionary(suggestions = arrayListOf(wordInfo("hello", 120)))
        val engine = LocalDictionaryEngine(dictionary)

        val result = engine.suggest(request(limit = 10, proximityInfoHandle = 0L))

        assertTrue(result.isEmpty())
        assertEquals(0, dictionary.callCount)
    }

    private fun request(
        text: String = "hel",
        cursorPosition: Int = 3,
        language: String = "en",
        ngramContext: NgramContext = NgramContext.BEGINNING_OF_SENTENCE,
        proximityInfoHandle: Long = 42L,
        limit: Int = 10,
    ) = SuggestRequest(
        text = text,
        cursorPosition = cursorPosition,
        language = language,
        ngramContext = ngramContext,
        proximityInfoHandle = proximityInfoHandle,
        limit = limit,
        deadlineMs = 1000L,
    )

    private fun wordInfo(word: String?, score: Int) = SuggestedWordInfo(
        word,
        "" /* prevWordsContext */,
        score,
        SuggestedWordInfo.KIND_CORRECTION,
        null /* sourceDict */,
        SuggestedWordInfo.NOT_AN_INDEX,
        SuggestedWordInfo.NOT_A_CONFIDENCE,
    )

    private class FakeDictionary(
        private val suggestions: ArrayList<SuggestedWordInfo>? = arrayListOf(),
        private val error: Throwable? = null,
    ) : Dictionary(Dictionary.TYPE_MAIN, Locale.US) {

        var callCount = 0
        var lastComposedData: ComposedData? = null
        var lastNgramContext: NgramContext? = null
        var lastProximityInfoHandle: Long = -1L
        var lastSettingsValues: SettingsValuesForSuggestion? = null
        var lastSessionId: Int = -1
        var lastWeightForLocale: Float = -1f
        var lastWeightOfLangModelVsSpatialModel: FloatArray? = null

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
            callCount++
            lastComposedData = composedData
            lastNgramContext = ngramContext
            lastProximityInfoHandle = proximityInfoHandle
            lastSettingsValues = settingsValuesForSuggestion
            lastSessionId = sessionId
            lastWeightForLocale = weightForLocale
            lastWeightOfLangModelVsSpatialModel = inOutWeightOfLangModelVsSpatialModel
            error?.let { throw it }
            return suggestions
        }

        override fun isInDictionary(word: String): Boolean = false
    }
}
