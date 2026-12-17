/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine

/**
 * CONTRACT-FROZEN. See docs/parallel/contracts.md before changing any signature here.
 *
 * A pluggable source of word and phrase suggestions.
 */
interface SuggestEngine {

    /** Stable identifier, for example "local_dictionary", "local_lm", "remote". */
    val id: String

    /** True when the engine performs network I/O. Such engines are skipped in offline-only mode. */
    val requiresNetwork: Boolean

    /**
     * Returns candidates ordered by descending score.
     * Implementations must never throw: a failure yields an empty list.
     */
    suspend fun suggest(request: SuggestRequest): List<SuggestionCandidate>
}