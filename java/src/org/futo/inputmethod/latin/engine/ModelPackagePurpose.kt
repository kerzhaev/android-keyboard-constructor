/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine

import org.futo.inputmethod.latin.engine.asr.AsrModelPackage

/**
 * The purpose of a model package.
 *
 * The purpose says what a package serves: the language model of the keyboard or the recognition
 * of the speech. It is computed from the features that the manifest declares, NEVER from the name
 * of the package: two packages of different purposes may carry the same name.
 *
 * The rule of the wave 20: a package may be assigned to a language ONLY if its purpose is
 * [KEYBOARD_LM], a package may be chosen for the recognition of the speech ONLY if its purpose is
 * [ASR], and the two other purposes are refused.
 */
enum class ModelPackagePurpose {

    /** The package serves the language model of the keyboard. */
    KEYBOARD_LM,

    /** The package serves the recognition of the speech. */
    ASR,

    /** The package declares none of the features that say what it serves. */
    UNDEFINED,

    /** The package declares both features: it cannot serve one purpose only. */
    CONTRADICTORY,
}

/**
 * The feature that marks a package of the language model of the keyboard.
 */
const val KEYBOARD_LM_FEATURE: String = "base_v1"

/**
 * The purpose of a package, computed from the features that it declares.
 *
 * The function takes the features ALONE, because the checker of the built-in index has to say what
 * the purpose of an element is BEFORE the element is parsed into a manifest.
 *
 *  - the feature of the language model of the keyboard alone gives [ModelPackagePurpose.KEYBOARD_LM];
 *  - the feature of the speech alone gives [ModelPackagePurpose.ASR];
 *  - neither of them gives [ModelPackagePurpose.UNDEFINED];
 *  - both of them give [ModelPackagePurpose.CONTRADICTORY].
 */
fun purposeOfFeatures(features: List<String>): ModelPackagePurpose {
    val keyboard = KEYBOARD_LM_FEATURE in features
    val speech = AsrModelPackage.FEATURE in features
    return when {
        keyboard && speech -> ModelPackagePurpose.CONTRADICTORY
        keyboard -> ModelPackagePurpose.KEYBOARD_LM
        speech -> ModelPackagePurpose.ASR
        else -> ModelPackagePurpose.UNDEFINED
    }
}

/**
 * The purpose of the package.
 *
 * The purpose is computed from the features that the manifest already declares: the JSON schema of
 * the manifest does not change.
 */
fun ModelPackageManifest.purpose(): ModelPackagePurpose = purposeOfFeatures(features)
