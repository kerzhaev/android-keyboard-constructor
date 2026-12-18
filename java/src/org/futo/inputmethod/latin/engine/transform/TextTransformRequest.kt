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
 * The kind of the rewriting the user asked for.
 *
 * The kind is the only thing of the keyboard that travels with the text: it tells the
 * model what to do, it says nothing about what the user typed before.
 */
enum class TransformKind { FIX, REPHRASE, TRANSLATE, SHORTEN, EXPAND, CUSTOM }

/**
 * The text the user handed over to the rewriting, with the kind of the operation.
 *
 * The request carries only what the user gave explicitly: the text itself, the kind of
 * the operation and, when the kind needs them, the target language and the instruction.
 * There is no field for the context of the keyboard: the rewriting is an operation of
 * its own, never a suggestion.
 *
 * @param text the text to rewrite, exactly as the user handed it over
 * @param kind the kind of the rewriting
 * @param language the language of the text; it stays on the device, the model does not
 *   need it and it would be one more detail about the user
 * @param targetLanguage the language of the answer, required by [TransformKind.TRANSLATE]
 * @param instruction the instruction of the user, required by [TransformKind.CUSTOM]
 * @param deadlineMs the deadline of the caller in milliseconds; a value that is not
 *   positive means that the caller imposes no deadline and the configured timeout of the
 *   provider is the bound of the request
 */
data class TextTransformRequest(
    val text: String,
    val kind: TransformKind,
    val language: String,
    val targetLanguage: String? = null,
    val instruction: String? = null,
    val deadlineMs: Long,
)
