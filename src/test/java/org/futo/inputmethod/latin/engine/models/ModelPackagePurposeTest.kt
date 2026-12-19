/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.models

import org.futo.inputmethod.latin.engine.KEYBOARD_LM_FEATURE
import org.futo.inputmethod.latin.engine.ModelPackageManifest
import org.futo.inputmethod.latin.engine.ModelPackagePurpose
import org.futo.inputmethod.latin.engine.asr.AsrModelPackage
import org.futo.inputmethod.latin.engine.purpose
import org.futo.inputmethod.latin.engine.purposeOfFeatures
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The purpose of a package is computed from the features that the manifest declares.
 *
 * The four states are the rule of the wave 20: a package of the language model of the keyboard, a
 * package of the recognition of the speech, a package that says nothing about its purpose and a
 * package that claims both purposes.
 */
class ModelPackagePurposeTest {

    @Test
    fun theFeatureOfTheLanguageModelGivesThePurposeKeyboardLm() {
        assertEquals(
            ModelPackagePurpose.KEYBOARD_LM,
            purposeOfFeatures(listOf(KEYBOARD_LM_FEATURE)),
        )
    }

    @Test
    fun theFeatureOfTheSpeechGivesThePurposeAsr() {
        assertEquals(
            ModelPackagePurpose.ASR,
            purposeOfFeatures(listOf(AsrModelPackage.FEATURE)),
        )
    }

    @Test
    fun noFeatureOfThePurposeGivesThePurposeUndefined() {
        assertEquals(
            ModelPackagePurpose.UNDEFINED,
            purposeOfFeatures(listOf("inverted_space", "xbu_char_autocorrect_v1")),
        )
        assertEquals(
            ModelPackagePurpose.UNDEFINED,
            purposeOfFeatures(emptyList()),
        )
    }

    @Test
    fun bothFeaturesGiveThePurposeContradictory() {
        assertEquals(
            ModelPackagePurpose.CONTRADICTORY,
            purposeOfFeatures(listOf(KEYBOARD_LM_FEATURE, AsrModelPackage.FEATURE)),
        )
    }

    @Test
    fun theOtherFeaturesDoNotChangeThePurpose() {
        assertEquals(
            ModelPackagePurpose.KEYBOARD_LM,
            purposeOfFeatures(listOf(KEYBOARD_LM_FEATURE, "lora_finetunable_v1")),
        )
        assertEquals(
            ModelPackagePurpose.ASR,
            purposeOfFeatures(listOf(AsrModelPackage.FEATURE, "xc0_swipe_typing_v1")),
        )
    }

    @Test
    fun thePurposeOfTheManifestIsThePurposeOfItsFeatures() {
        val keyboard = manifest(listOf(KEYBOARD_LM_FEATURE))
        val speech = manifest(listOf(AsrModelPackage.FEATURE))
        val neither = manifest(listOf("inverted_space"))
        val both = manifest(listOf(KEYBOARD_LM_FEATURE, AsrModelPackage.FEATURE))

        assertEquals(ModelPackagePurpose.KEYBOARD_LM, keyboard.purpose())
        assertEquals(ModelPackagePurpose.ASR, speech.purpose())
        assertEquals(ModelPackagePurpose.UNDEFINED, neither.purpose())
        assertEquals(ModelPackagePurpose.CONTRADICTORY, both.purpose())
    }

    @Test
    fun theNameOfThePackageDecidesNothingAboutThePurpose() {
        val keyboard = manifest(listOf(KEYBOARD_LM_FEATURE), name = "whisper")
        val speech = manifest(listOf(AsrModelPackage.FEATURE), name = "whisper")

        assertEquals(ModelPackagePurpose.KEYBOARD_LM, keyboard.purpose())
        assertEquals(ModelPackagePurpose.ASR, speech.purpose())
    }

    /**
     * A manifest of the test, with the features that the test needs.
     */
    private fun manifest(features: List<String>, name: String = "ml4_q6_k-en"): ModelPackageManifest =
        ModelPackageManifest(
            name = name,
            version = 3,
            url = "https://example.org/models/ml4_q6_k-en.gguf",
            sha256 = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
            size = 123456789L,
            license = "MIT",
            author = "someone",
            languages = listOf("en"),
            features = features,
            tokenizer = "SentencePiece",
            minAppVersion = 1,
        )
}
