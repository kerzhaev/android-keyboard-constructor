/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.fusion

import org.futo.inputmethod.latin.engine.CandidateSource
import org.futo.inputmethod.latin.engine.SuggestionCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests of the fusion of the candidates of several engines.
 *
 * The tests run on a plain JVM: the fusion has no Android dependency.
 */
class FusionPolicyTest {

    private fun candidate(
        word: String,
        score: Float,
        source: CandidateSource,
        confidence: Float = 0f,
    ): SuggestionCandidate = SuggestionCandidate(
        word = word,
        score = score,
        source = source,
        confidence = confidence,
    )

    @Test
    fun mergesDuplicatesOfDifferentSources() {
        val result = SuggestionFusion.fuse(
            listOf(
                candidate("hello", 100f, CandidateSource.LOCAL_DICTIONARY),
                candidate("hello", 500000f, CandidateSource.LOCAL_LM),
            ),
            FusionPolicy(),
            10,
        )

        assertEquals(1, result.size)
        assertEquals("hello", result[0].word)
        // Every source reports its only candidate as the best one, so both contribute 1.
        assertEquals(2f, result[0].score, 0.0001f)
        assertEquals(CandidateSource.LOCAL_LM, result[0].source)
    }

    @Test
    fun keepsTheSourceWithTheHighestPriorityAtEqualScore() {
        val result = SuggestionFusion.fuse(
            listOf(
                candidate("word", 10f, CandidateSource.LOCAL_DICTIONARY),
                candidate("word", 20f, CandidateSource.LOCAL_LM),
                candidate("word", 30f, CandidateSource.REMOTE),
            ),
            FusionPolicy(),
            10,
        )

        assertEquals(1, result.size)
        assertEquals(CandidateSource.REMOTE, result[0].source)
        assertEquals(3f, result[0].score, 0.0001f)
    }

    @Test
    fun respectsTheLimit() {
        val result = SuggestionFusion.fuse(
            listOf(
                candidate("a", 100f, CandidateSource.LOCAL_DICTIONARY),
                candidate("b", 90f, CandidateSource.LOCAL_DICTIONARY),
                candidate("c", 80f, CandidateSource.LOCAL_DICTIONARY),
                candidate("d", 70f, CandidateSource.LOCAL_DICTIONARY),
            ),
            FusionPolicy(),
            3,
        )

        assertEquals(3, result.size)
        assertEquals(listOf("a", "b", "c"), result.map { it.word })
    }

    @Test
    fun dropsCandidatesBelowTheMinScore() {
        val candidates = listOf(
            candidate("kept", 100f, CandidateSource.LOCAL_DICTIONARY),
            candidate("dropped", 50f, CandidateSource.LOCAL_DICTIONARY),
        )

        // The normalized scores are 1.0 and 0.5.
        val result = SuggestionFusion.fuse(candidates, FusionPolicy(minScore = 0.6f), 10)

        assertEquals(1, result.size)
        assertEquals("kept", result[0].word)
    }

    @Test
    fun dropsEveryCandidateWhenTheMinScoreIsAboveTheBestScore() {
        val candidates = listOf(
            candidate("best", 100f, CandidateSource.LOCAL_DICTIONARY),
            candidate("worse", 50f, CandidateSource.LOCAL_DICTIONARY),
        )

        // The best normalized score is 1.0, a threshold above it drops every candidate.
        val result = SuggestionFusion.fuse(candidates, FusionPolicy(minScore = 1.5f), 10)

        assertTrue(result.isEmpty())
    }

    @Test
    fun keepsTheScoresOfASourceThatAlreadyReportsThemNormalized() {
        val candidates = listOf(
            candidate("best", 1.0f, CandidateSource.REMOTE),
            candidate("second", 0.5f, CandidateSource.REMOTE),
        )

        // The maximum of the source is 1.0, so the normalization changes nothing.
        val result = SuggestionFusion.fuse(candidates, FusionPolicy(), 10)

        assertEquals(listOf("best", "second"), result.map { it.word })
        assertEquals(1.0f, result[0].score, 0.0001f)
        assertEquals(0.5f, result[1].score, 0.0001f)
    }

    @Test
    fun normalizesTheScoresOfEverySource() {
        val result = SuggestionFusion.fuse(
            listOf(
                candidate("dict-best", 100f, CandidateSource.LOCAL_DICTIONARY),
                candidate("dict-second", 50f, CandidateSource.LOCAL_DICTIONARY),
                candidate("lm-best", 500000f, CandidateSource.LOCAL_LM),
                candidate("lm-second", 400000f, CandidateSource.LOCAL_LM),
            ),
            FusionPolicy(),
            10,
        )

        // The raw scales differ by three orders of magnitude. After the normalization the
        // dictionary contributes 1.0 and 0.5 and the language model 1.0 and 0.8, so the
        // second candidate of the language model is better than the second of the
        // dictionary.
        assertEquals(
            listOf("lm-best", "dict-best", "lm-second", "dict-second"),
            result.map { it.word },
        )
    }

    @Test
    fun isDeterministicAndKeepsTheOrderOfEqualCandidates() {
        val candidates = listOf(
            candidate("first", 100f, CandidateSource.LOCAL_DICTIONARY),
            candidate("second", 100f, CandidateSource.LOCAL_DICTIONARY),
            candidate("third", 100f, CandidateSource.LOCAL_DICTIONARY),
        )

        val first = SuggestionFusion.fuse(candidates, FusionPolicy(), 10)
        val second = SuggestionFusion.fuse(candidates, FusionPolicy(), 10)

        assertEquals(listOf("first", "second", "third"), first.map { it.word })
        assertEquals(first, second)
    }

    @Test
    fun returnsEmptyListForAnEmptyInput() {
        assertTrue(SuggestionFusion.fuse(emptyList(), FusionPolicy(), 10).isEmpty())
        assertTrue(SuggestionFusion.fuse(emptyList(), FusionPolicy(), 0).isEmpty())
    }

    @Test
    fun givesOnePointToTheOnlyCandidateOfASource() {
        val result = SuggestionFusion.fuse(
            listOf(candidate("only", 500000f, CandidateSource.LOCAL_LM)),
            FusionPolicy(),
            10,
        )

        assertEquals(1f, result[0].score, 0.0001f)
    }

    @Test
    fun handlesNegativeScores() {
        val result = SuggestionFusion.fuse(
            listOf(
                candidate("worse", -99990f, CandidateSource.LOCAL_LM),
                candidate("better", -99999f, CandidateSource.LOCAL_LM),
            ),
            FusionPolicy(),
            10,
        )

        assertEquals(2, result.size)
        assertEquals("worse", result[0].word)
        assertTrue(result[0].score > result[1].score)
    }

    @Test
    fun appliesTheSourceWeights() {
        val policy = FusionPolicy(sourceWeights = mapOf(CandidateSource.LOCAL_LM to 2f))
        val result = SuggestionFusion.fuse(
            listOf(
                candidate("word", 100f, CandidateSource.LOCAL_DICTIONARY),
                candidate("word", 500000f, CandidateSource.LOCAL_LM),
            ),
            policy,
            10,
        )

        // 1.0 of the dictionary and 2.0 of the language model.
        assertEquals(3f, result[0].score, 0.0001f)
    }

    @Test
    fun agreesBetweenTheFlatListAndTheGroups() {
        val candidates = listOf(
            candidate("a", 100f, CandidateSource.LOCAL_DICTIONARY),
            candidate("b", 50f, CandidateSource.LOCAL_LM),
        )

        val flat = SuggestionFusion.fuse(candidates, FusionPolicy(), 10)
        val grouped = SuggestionFusion.fuse(candidates.groupBy { it.source }, FusionPolicy(), 10)

        assertEquals(flat, grouped)
    }

    @Test
    fun dropsBlankWords() {
        val result = SuggestionFusion.fuse(
            listOf(
                candidate("", 100f, CandidateSource.LOCAL_DICTIONARY),
                candidate("   ", 90f, CandidateSource.LOCAL_DICTIONARY),
                candidate("word", 80f, CandidateSource.LOCAL_DICTIONARY),
            ),
            FusionPolicy(),
            10,
        )

        assertEquals(1, result.size)
        assertEquals("word", result[0].word)
    }
}
