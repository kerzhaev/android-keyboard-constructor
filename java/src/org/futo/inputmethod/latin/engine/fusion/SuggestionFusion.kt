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

/**
 * Merges the candidates of several engines into one list.
 *
 * The engines report their scores in their own scales: the dictionary reports small
 * integers, the language model reports values in the hundreds of thousands, the remote
 * provider reports ranked values. The fusion therefore normalizes the candidates of every
 * source before it compares them: inside one source the scores are mapped to 0..1 and the
 * best KEPT candidate of that source gets 1. The candidates with a blank word are dropped
 * before the normalization, they must not lower the score of the candidates that stay. The
 * order inside a source is preserved.
 *
 * The normalization is idempotent: a source that already reports 0..1 values has a maximum
 * of 1, so dividing by the maximum of the source changes nothing.
 *
 * A word that several engines propose becomes one candidate: its score is the sum of the
 * normalized scores of its contributors, weighted by [FusionPolicy.sourceWeights]. Every
 * contributor contributes at most 1.0, so the merged score can be greater than 1.0: the
 * merged score is a ranking signal, not a probability. The source of the result is the
 * source of the contributor with the greatest WEIGHTED contribution, so that the source
 * and the merged score agree, ties are decided by the priority of the source: `REMOTE`
 * before `LOCAL_LM` before `LOCAL_DICTIONARY`.
 *
 * The class is a pure function: no Android dependency, no state, and the same input always
 * gives the same output.
 */
object SuggestionFusion {

    /** The priority of the sources, the lower the number the higher the priority. */
    private val sourcePriorities: Map<CandidateSource, Int> = mapOf(
        CandidateSource.REMOTE to 0,
        CandidateSource.LOCAL_LM to 1,
        CandidateSource.LOCAL_DICTIONARY to 2,
    )

    /** The priority of a source, the lower the number the higher the priority. */
    @JvmStatic
    fun priorityOf(source: CandidateSource): Int = sourcePriorities[source] ?: Int.MAX_VALUE

    /**
     * Merges the candidates of every engine.
     *
     * @param candidates the candidates of all engines
     * @param policy the parameters of the fusion
     * @param limit the maximum number of candidates of the result
     */
    @JvmStatic
    fun fuse(
        candidates: List<SuggestionCandidate>,
        policy: FusionPolicy,
        limit: Int,
    ): List<SuggestionCandidate> {
        return fuse(candidates.groupBy { it.source }, policy, limit)
    }

    /**
     * Merges the candidates of every engine, the groups are the candidates of one engine.
     *
     * @param groups the candidates of every source
     * @param policy the parameters of the fusion
     * @param limit the maximum number of candidates of the result
     */
    @JvmStatic
    fun fuse(
        groups: Map<CandidateSource, List<SuggestionCandidate>>,
        policy: FusionPolicy,
        limit: Int,
    ): List<SuggestionCandidate> {
        if (limit <= 0) return emptyList()

        // The sources are processed in the order of their priority, so that the result does
        // not depend on the iteration order of the map.
        val ordered = groups.entries.sortedBy { priorityOf(it.key) }

        val scored = ArrayList<ScoredCandidate>()
        for ((source, list) in ordered) {
            // The candidates with a blank word are dropped BEFORE the normalization: they
            // must not lower the score of the candidates that stay. The best KEPT candidate
            // of the source gets the normalized score 1.
            val kept = list.filter { it.word.isNotBlank() }
            if (kept.isEmpty()) continue
            val normalized = normalize(kept.map { it.score })
            kept.forEachIndexed { index, candidate ->
                scored.add(ScoredCandidate(candidate, normalized[index]))
            }
        }

        val byWord = LinkedHashMap<String, MutableList<ScoredCandidate>>()
        for (item in scored) {
            byWord.getOrPut(item.candidate.word) { ArrayList() }.add(item)
        }

        val merged = byWord.values.map { contributors -> merge(contributors, policy) }

        return merged
            .filter { it.score >= policy.minScore }
            .sortedWith(
                compareByDescending<SuggestionCandidate> { it.score }
                    .thenBy { priorityOf(it.source) }
            )
            .take(limit)
    }

    /**
     * Merges the contributors of one word into a single candidate.
     */
    private fun merge(
        contributors: List<ScoredCandidate>,
        policy: FusionPolicy,
    ): SuggestionCandidate {
        // The source of the merged candidate is the source of the contributor with the
        // greatest WEIGHTED contribution, so that the source and the merged score agree.
        // At an equal contribution the priority of the source decides.
        val winner = contributors.maxWithOrNull { a, b ->
            val byContribution = weightedScore(a, policy).compareTo(weightedScore(b, policy))
            if (byContribution != 0) {
                byContribution
            } else {
                priorityOf(b.candidate.source).compareTo(priorityOf(a.candidate.source))
            }
        }!!.candidate

        val mergedScore = contributors.sumOf {
            weightedScore(it, policy).toDouble()
        }.toFloat()

        val confidence = contributors.maxOf { it.candidate.confidence }

        return SuggestionCandidate(
            word = winner.word,
            score = mergedScore,
            source = winner.source,
            confidence = confidence,
        )
    }

    /**
     * Maps the scores of one source to 0..1, the best candidate of the source gets 1.
     * The order of the candidates is preserved.
     */
    private fun normalize(scores: List<Float>): List<Float> {
        if (scores.isEmpty()) return emptyList()

        val max = scores.max()
        if (max > 0f) {
            return scores.map { (it / max).coerceIn(0f, 1f) }
        }

        // Every score is zero or negative, the language model reports such scores when it
        // has no context. The scale is then taken from the smallest and the largest value.
        val min = scores.min()
        if (max > min) {
            return scores.map { (it - min) / (max - min) }
        }

        return scores.map { 1f }
    }

    /**
     * The weighted contribution of a contributor to the merged score of its word.
     */
    private fun weightedScore(scored: ScoredCandidate, policy: FusionPolicy): Float =
        policy.weightOf(scored.candidate.source) * scored.normalizedScore

    /** A candidate with its normalized score. */
    private class ScoredCandidate(
        val candidate: SuggestionCandidate,
        val normalizedScore: Float,
    )
}
