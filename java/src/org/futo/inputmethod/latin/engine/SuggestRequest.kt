/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine

import org.futo.inputmethod.latin.NgramContext

/** CONTRACT-FROZEN. See docs/parallel/contracts.md. */
data class SuggestRequest(
    val text: String,
    val cursorPosition: Int,
    val language: String,
    val ngramContext: NgramContext,
    val proximityInfoHandle: Long,
    val limit: Int,
    val deadlineMs: Long,
)