/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.impl

import kotlinx.coroutines.runBlocking
import org.futo.inputmethod.latin.NgramContext
import org.futo.inputmethod.latin.SuggestedWords.SuggestedWordInfo
import org.futo.inputmethod.latin.common.ComposedData
import org.futo.inputmethod.latin.engine.CandidateSource
import org.futo.inputmethod.latin.engine.SuggestRequest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalLmEngineTest {

    /** Records the arguments the engine hands to the model. */
    private class RecordingSource(
        private val result: ArrayList<SuggestedWordInfo>? = null,
        private val failure: Throwable? = null,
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
            failure?.let { throw it }
            return result
        }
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

    private fun engine(
        source: LmSuggestionSource,
        threshold: Float = 4.0f,
        personalDictionary: List<String> = listOf("alice"),
        bannedWords: Array<String> = arrayOf(),
    ) = LocalLmEngine(
        source = source,
        autocorrectThresholdProvider = { threshold },
        personalDictionaryProvider = { personalDictionary },
        bannedWordsProvider = { bannedWords },
    )

    private fun request(limit: Int = 10, proximityInfoHandle: Long = 42L) = SuggestRequest(
        text = "hel",
        cursorPosition = 3,
        language = "en",
        ngramContext = NgramContext.getEmptyPrevWordsContext(1),
        proximityInfoHandle = proximityInfoHandle,
        limit = limit,
        deadlineMs = 1000L,
    )

    private fun suggestion(word: String, score: Int) =
        SuggestedWordInfo(word, "", score, SuggestedWordInfo.KIND_PREDICTION, null, 0, 0)
}
