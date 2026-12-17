/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine

/** CONTRACT-FROZEN. See docs/parallel/contracts.md. */
enum class CandidateSource {
    LOCAL_DICTIONARY,
    LOCAL_LM,
    REMOTE,
}

/** CONTRACT-FROZEN. See docs/parallel/contracts.md. */
data class SuggestionCandidate(
    val word: String,
    val score: Float,
    val source: CandidateSource,
    val confidence: Float = 0f,
)