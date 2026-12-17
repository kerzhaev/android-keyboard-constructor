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

/**
 * The parameters of the fusion of candidates that come from several engines.
 *
 * - [minScore]: candidates whose merged score is below this value are dropped. The
 *   default of 0 keeps every candidate.
 * - [sourceWeights]: the weight of every source in the merged score. A source without
 *   an entry has the weight of [DEFAULT_WEIGHT].
 */
data class FusionPolicy @JvmOverloads constructor(
    val minScore: Float = 0f,
    val sourceWeights: Map<CandidateSource, Float> = emptyMap(),
) {

    /** The weight of the given source. */
    fun weightOf(source: CandidateSource): Float = sourceWeights[source] ?: DEFAULT_WEIGHT

    companion object {
        /** The weight of a source that has no explicit weight. */
        const val DEFAULT_WEIGHT = 1f

        /** The policy that keeps every candidate and weights every source equally. */
        @JvmField
        val DEFAULT = FusionPolicy()
    }
}
