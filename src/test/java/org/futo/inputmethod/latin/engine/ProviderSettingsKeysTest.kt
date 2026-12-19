/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine

import org.futo.inputmethod.latin.uix.SettingsKey
import org.futo.inputmethod.latin.uix.settings.pages.tts.TtsSettings
import org.futo.inputmethod.latin.uix.settings.pages.transform.TransformSettings
import org.futo.inputmethod.latin.uix.settings.pages.voiceinput.AsrSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * The keys of the screens are the keys of the frozen contract.
 *
 * The contract says that every key of the constructor is declared in
 * [ProviderSettings] and nowhere else, so that two parallel tasks never
 * declare two keys of the same name. The screens of the speech, of the voice
 * input and of the rewriting therefore point AT the keys of the contract
 * instead of declaring their own.
 *
 * The check is made on the real objects: the key of the screen must be the
 * very key of the contract, with the same name, the same type and the same
 * default. The identity matters: `Preferences.Key` compares two keys by
 * their name only, so a key that is declared twice would look equal to the
 * key of the contract even when the screen does not use it.
 */
class ProviderSettingsKeysTest {

    @Test
    fun theKeysOfTheSynthesisAreTheKeysOfTheContract() {
        assertTheSameKey("tts_engine", TtsSettings.Engine, ProviderSettings.TtsEngine)
        assertTheSameKey(
            "tts_server_base_url",
            TtsSettings.BaseUrl,
            ProviderSettings.TtsServerBaseUrl,
        )
        assertTheSameKey(
            "tts_server_api_key",
            TtsSettings.ApiKey,
            ProviderSettings.TtsServerApiKey,
        )
        assertTheSameKey("tts_server_model", TtsSettings.Model, ProviderSettings.TtsServerModel)
        assertTheSameKey("tts_voice_id", TtsSettings.VoiceId, ProviderSettings.TtsVoiceId)
    }

    @Test
    fun theKeysOfTheVoiceInputAreTheKeysOfTheContract() {
        assertTheSameKey("asr_mode", AsrSettings.Mode, ProviderSettings.AsrMode)
        assertTheSameKey(
            "asr_local_package_key",
            AsrSettings.LocalPackageKey,
            ProviderSettings.AsrLocalPackageKey,
        )
        assertTheSameKey(
            "asr_server_base_url",
            AsrSettings.ServerBaseUrl,
            ProviderSettings.AsrServerBaseUrl,
        )
        assertTheSameKey(
            "asr_server_api_key",
            AsrSettings.ServerApiKey,
            ProviderSettings.AsrServerApiKey,
        )
        assertTheSameKey("asr_server_model", AsrSettings.ServerModel, ProviderSettings.AsrServerModel)
    }

    @Test
    fun theKeysOfTheRewritingAreTheKeysOfTheContract() {
        assertTheSameKey("transform_kind", TransformSettings.Kind, ProviderSettings.TransformKind)
        assertTheSameKey(
            "transform_target_language",
            TransformSettings.TargetLanguage,
            ProviderSettings.TransformTargetLanguage,
        )
        assertTheSameKey(
            "transform_instruction",
            TransformSettings.Instruction,
            ProviderSettings.TransformInstruction,
        )
    }

    /**
     * The key of the screen IS the key of the contract.
     *
     * The type of the two keys is checked by the compiler: the parameters of
     * this function are `SettingsKey<String>`, so a key of another type
     * would not even compile.
     */
    private fun assertTheSameKey(
        name: String,
        screen: SettingsKey<String>,
        contract: SettingsKey<String>,
    ) {
        assertSame(
            "the key $name of the screen is not the key of the contract: it is declared twice",
            contract,
            screen,
        )
        assertEquals("the name of the key $name of the screen", name, screen.key.name)
        assertEquals("the name of the key $name of the contract", name, contract.key.name)
        assertEquals("the default of the key $name of the screen", contract.default, screen.default)
    }
}
