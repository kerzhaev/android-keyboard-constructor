/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.transform

/**
 * The outcome of a rewriting.
 *
 * @param original the text the user handed over, unchanged
 * @param transformed the main result of the rewriting
 * @param alternatives at most three other variants of the same rewriting
 * @param engineId the id of the engine that produced the result
 * @param changed whether the text really changed
 */
data class TextTransformResult(
    val original: String,
    val transformed: String,
    val alternatives: List<String> = emptyList(),
    val engineId: String,
    val changed: Boolean,
)
