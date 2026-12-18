/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.transform

import org.futo.inputmethod.latin.engine.transform.TextTransformResult
import org.futo.inputmethod.latin.engine.transform.TransformKind

/**
 * The messages the screen of the transformation shows to the user.
 *
 * They are plain values: the view model decides which one of them applies and
 * the screen only renders the text of it. The text of every message lives in
 * the string resources of the application, with the prefix `transform_`.
 */
enum class TransformMessage {

    /** A custom rewriting was asked for and the instruction is empty. */
    MISSING_INSTRUCTION,

    /** A translation was asked for and the target language is empty. */
    MISSING_TARGET_LANGUAGE,

    /** There was no text to transform. */
    EMPTY_TEXT,

    /** The engine came back without a change: nothing happened. */
    NOTHING_HAPPENED,

    /** The provider is off: nothing may be sent to it. */
    PROVIDER_OFF,

    /** The provider is disabled: it does not work at all. */
    PROVIDER_DISABLED,

    /** The keyboard works offline: no request may leave the device. */
    OFFLINE_ONLY,

    /** The engine failed. */
    ERROR,

    /** The text could not be applied where it belongs. */
    NOT_APPLIED,
}

/**
 * The result of a transformation, as the screen shows it.
 *
 * The main variant and the alternatives are the ones of the answer of the
 * engine: at most three alternatives travel with the result.
 */
data class TransformResultUi(
    /** The text the user handed over, unchanged. */
    val original: String = "",
    /** The main variant of the rewriting. */
    val transformed: String = "",
    /** The other variants of the same rewriting, at most three of them. */
    val alternatives: List<String> = emptyList(),
    /** The id of the engine that produced the result. */
    val engineId: String = "",
    /** Whether the text really changed. */
    val changed: Boolean = false,
) {

    companion object {

        /** The most alternatives the screen shows besides the main variant. */
        const val MAX_ALTERNATIVES: Int = 3

        /** The result of the engine, as the screen shows it. */
        fun of(result: TextTransformResult): TransformResultUi = TransformResultUi(
            original = result.original,
            transformed = result.transformed,
            alternatives = result.alternatives.take(MAX_ALTERNATIVES),
            engineId = result.engineId,
            changed = result.changed,
        )
    }
}

/**
 * The state of the screen of the transformation.
 *
 * It holds the three values of the settings - the kind of the operation, the
 * target language and the instruction - and the outcome of the last
 * transformation.
 */
data class TransformUiState(
    /** The kind of the operation. */
    val kind: TransformKind = TransformKind.FIX,
    /** The language of the answer of a translation. */
    val targetLanguage: String = "",
    /** The instruction of a custom rewriting. */
    val instruction: String = "",
    /** True while the engine is working. */
    val busy: Boolean = false,
    /** The message the screen shows to the user, null when there is none. */
    val message: TransformMessage? = null,
    /** The detail of a failure: the type of it, never the text of a request. */
    val detail: String? = null,
    /** The result of the last transformation, null when there is none. */
    val result: TransformResultUi? = null,
    /** The text the user applied, null when nothing was applied yet. */
    val applied: String? = null,
) {

    /** True when a custom rewriting is asked for and the instruction is empty. */
    val needsInstruction: Boolean
        get() = kind == TransformKind.CUSTOM && instruction.isBlank()

    /** True when a translation is asked for and the target language is empty. */
    val needsTargetLanguage: Boolean
        get() = kind == TransformKind.TRANSLATE && targetLanguage.isBlank()
}

/**
 * The id of a kind of the operation, as it is written in the settings.
 *
 * The id is the name of the kind in small letters: `fix`, `rephrase`,
 * `translate`, `shorten`, `expand` and `custom`.
 */
fun transformKindId(kind: TransformKind): String = when (kind) {
    TransformKind.FIX -> "fix"
    TransformKind.REPHRASE -> "rephrase"
    TransformKind.TRANSLATE -> "translate"
    TransformKind.SHORTEN -> "shorten"
    TransformKind.EXPAND -> "expand"
    TransformKind.CUSTOM -> "custom"
}

/**
 * The kind of the operation of an id of the settings.
 *
 * An id that is not known is read as `fix`: the screen never refuses to open
 * because of a value that an older version of the application has written.
 */
fun transformKindOf(id: String): TransformKind = when (id.trim().lowercase()) {
    "rephrase" -> TransformKind.REPHRASE
    "translate" -> TransformKind.TRANSLATE
    "shorten" -> TransformKind.SHORTEN
    "expand" -> TransformKind.EXPAND
    "custom" -> TransformKind.CUSTOM
    else -> TransformKind.FIX
}
