/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine

import kotlinx.coroutines.runBlocking
import org.futo.inputmethod.latin.uix.SettingsKey
import org.futo.inputmethod.latin.uix.settings.pages.provider.ContextProviderSettingsStore
import org.futo.inputmethod.latin.uix.settings.pages.provider.ProviderSettingsBackend
import org.futo.inputmethod.latin.uix.settings.pages.provider.ProviderSettingsSnapshot
import org.futo.inputmethod.latin.uix.settings.pages.tts.TtsSettings
import org.futo.inputmethod.latin.uix.settings.pages.transform.TransformSettings
import org.futo.inputmethod.latin.uix.settings.pages.voiceinput.AsrSettings
import org.futo.inputmethod.latin.uix.settings.pages.voiceinput.VoicePostProcessSettings
import org.futo.inputmethod.latin.uix.settings.pages.voiceinput.VoicePostProcessSettingsBackend
import org.futo.inputmethod.latin.uix.settings.pages.voiceinput.VoicePostProcessSettingsSnapshot
import org.futo.inputmethod.latin.uix.settings.pages.voiceinput.VoicePostProcessSettingsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The keys of the screens are the keys of the frozen contract.
 *
 * The contract says that every key of the constructor is declared in
 * [ProviderSettings] and nowhere else, so that two parallel tasks never
 * declare two keys of the same name. The screens of the provider, of the
 * speech, of the voice input and of the rewriting therefore point AT the keys
 * of the contract instead of declaring their own.
 *
 * The check is made on the real compiled objects: the key used by the screen
 * must be the very key of the contract, with the same name, the same type and
 * the same default. The identity matters: `Preferences.Key` compares two keys
 * by their name only, so a key that is declared twice would look equal to the
 * key of the contract even when the screen does not use it.
 *
 * For the seven frozen keys of the provider, this suite also verifies that the
 * compiled keys, the frozen contract (`docs/parallel/contracts.md`) and the
 * user guide (`docs/user-guide.md`) all name the same seven keys; the four keys
 * of the post-processing of the voice are checked the same way. Reading those
 * two markdown documents is allowed by the contract and does NOT grow debt M-3,
 * because documents are declarations rather than implementation source files
 * under `java/src` or `native`.
 */
class ProviderSettingsKeysTest {

    @Test
    fun theSevenFrozenKeysOfTheProviderAreHeldByTheContractAndTheStore() {
        val backend = RecordingProviderBackend()
        val store = ContextProviderSettingsStore(backend)

        store.read()
        runBlocking {
            store.write(
                ProviderSettingsSnapshot(
                    type = ProviderType.OPENAI_COMPATIBLE.id,
                    baseUrl = "https://example.invalid/v1",
                    apiKey = "test-key",
                    model = "test-model",
                    maxContextTokens = 64,
                    timeoutMs = 3000,
                    enabled = true,
                    offlineOnly = true,
                ),
            )
        }

        assertFrozenProviderKey(
            expectedName = "ai_provider_type",
            expectedDefault = ProviderType.OFF.id,
            contract = ProviderSettings.Type,
            readKeys = backend.readKeys,
            writtenKeys = backend.writtenKeys,
        )
        assertFrozenProviderKey(
            expectedName = "ai_provider_base_url",
            expectedDefault = "",
            contract = ProviderSettings.BaseUrl,
            readKeys = backend.readKeys,
            writtenKeys = backend.writtenKeys,
        )
        assertFrozenProviderKey(
            expectedName = "ai_provider_api_key",
            expectedDefault = "",
            contract = ProviderSettings.ApiKey,
            readKeys = backend.readKeys,
            writtenKeys = backend.writtenKeys,
        )
        assertFrozenProviderKey(
            expectedName = "ai_provider_model",
            expectedDefault = "",
            contract = ProviderSettings.Model,
            readKeys = backend.readKeys,
            writtenKeys = backend.writtenKeys,
        )
        assertFrozenProviderKey(
            expectedName = "ai_provider_max_context_tokens",
            expectedDefault = 32,
            contract = ProviderSettings.MaxContextTokens,
            readKeys = backend.readKeys,
            writtenKeys = backend.writtenKeys,
        )
        assertFrozenProviderKey(
            expectedName = "ai_provider_timeout_ms",
            expectedDefault = 1500,
            contract = ProviderSettings.TimeoutMs,
            readKeys = backend.readKeys,
            writtenKeys = backend.writtenKeys,
        )
        assertFrozenProviderKey(
            expectedName = "ai_provider_enabled",
            expectedDefault = false,
            contract = ProviderSettings.Enabled,
            readKeys = backend.readKeys,
            writtenKeys = backend.writtenKeys,
        )
    }

    /**
     * The frozen contract and the user guide both name the exact same seven
     * frozen provider keys checked against [ProviderSettings] above.
     *
     * Reading `docs/parallel/contracts.md` and `docs/user-guide.md` is allowed
     * under the contract: both files are declarations (documentation), not
     * implementation source files.
     */
    @Test
    fun theSevenFrozenProviderKeysAgreeAcrossProductContractAndGuide() {
        val root = findRepositoryRoot()
        val contractText = File(root, CONTRACTS_DOC).readText()
        val guideText = File(root, USER_GUIDE_DOC).readText()

        for (keyName in FROZEN_PROVIDER_KEYS) {
            assertTrue(
                "the frozen contract ($CONTRACTS_DOC) must name the provider key `$keyName`",
                contractText.contains("`$keyName`"),
            )
            assertTrue(
                "the user guide ($USER_GUIDE_DOC) must name the provider key `$keyName`",
                guideText.contains("`$keyName`"),
            )
        }
    }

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

    @Test
    fun theKeysOfTheVoicePostProcessingAreTheKeysOfTheContract() {
        assertTheSameKey("voice_postprocess_mode", VoicePostProcessSettings.Mode, ProviderSettings.VoicePostProcessMode)
        assertTheSameKey(
            "voice_postprocess_prompt",
            VoicePostProcessSettings.Prompt,
            ProviderSettings.VoicePostProcessPrompt,
        )
        assertTheSameKey(
            "voice_postprocess_local_package_key",
            VoicePostProcessSettings.LocalPackageKey,
            ProviderSettings.VoicePostProcessLocalPackageKey,
        )
        assertTheSameKey(
            "voice_postprocess_timeout_ms",
            VoicePostProcessSettings.TimeoutMs,
            ProviderSettings.VoicePostProcessTimeoutMs,
        )
    }

    /**
     * The four keys of the post-processing of the voice carry the frozen type and
     * the frozen default: three strings and one whole number.
     *
     * The type of a key is told by its default, the only value of the compiled
     * object that keeps the type at runtime.
     */
    @Test
    fun theKeysOfTheVoicePostProcessingCarryTheFrozenDefaults() {
        assertEquals("off", ProviderSettings.VoicePostProcessMode.default)
        assertEquals("", ProviderSettings.VoicePostProcessPrompt.default)
        assertEquals("", ProviderSettings.VoicePostProcessLocalPackageKey.default)
        assertEquals(8000, ProviderSettings.VoicePostProcessTimeoutMs.default)
        assertEquals(String::class.java, ProviderSettings.VoicePostProcessMode.default.javaClass)
        assertEquals(String::class.java, ProviderSettings.VoicePostProcessPrompt.default.javaClass)
        assertEquals(String::class.java, ProviderSettings.VoicePostProcessLocalPackageKey.default.javaClass)
        assertEquals(Integer::class.java, ProviderSettings.VoicePostProcessTimeoutMs.default.javaClass)
    }

    /** The four keys of the post-processing are named by the store of the screen under their own identity. */
    @Test
    fun theStoreOfTheVoicePostProcessingReadsAndWritesTheKeysOfTheContract() {
        val readKeys = ArrayList<SettingsKey<*>>()
        val writtenKeys = ArrayList<SettingsKey<*>>()
        val backend = object : VoicePostProcessSettingsBackend {
            override fun <T> get(key: SettingsKey<T>): T {
                readKeys.add(key)
                return key.default
            }

            override suspend fun <T> set(key: SettingsKey<T>, value: T) {
                writtenKeys.add(key)
            }
        }
        val store = VoicePostProcessSettingsStore(backend)
        store.read()
        runBlocking {
            store.write(
                VoicePostProcessSettingsSnapshot(
                    mode = "rules",
                    prompt = "инструкция",
                    localPackageKey = "tiny-chat@1",
                    timeoutMs = 5000,
                ),
            )
        }

        for (key in listOf(
            ProviderSettings.VoicePostProcessMode,
            ProviderSettings.VoicePostProcessPrompt,
            ProviderSettings.VoicePostProcessLocalPackageKey,
            ProviderSettings.VoicePostProcessTimeoutMs,
        )) {
            assertTrue("the store must read the key ${key.key.name}", readKeys.any { it === key })
            assertTrue("the store must write the key ${key.key.name}", writtenKeys.any { it === key })
        }
        // Nothing else is read or written: the master switch of the network is only shown.
        assertEquals(4, readKeys.size)
        assertEquals(4, writtenKeys.size)
    }

    /**
     * The frozen contract and the user guide both name the four keys of the
     * post-processing of the voice, exactly as they name the keys of the provider.
     */
    @Test
    fun theFourFrozenKeysOfTheVoicePostProcessingAgreeAcrossContractAndGuide() {
        val root = findRepositoryRoot()
        val contractText = File(root, CONTRACTS_DOC).readText()
        val guideText = File(root, USER_GUIDE_DOC).readText()

        for (keyName in FROZEN_VOICE_POST_PROCESS_KEYS) {
            assertTrue(
                "the frozen contract ($CONTRACTS_DOC) must name the key of the voice post-processing `$keyName`",
                contractText.contains("`$keyName`"),
            )
            assertTrue(
                "the user guide ($USER_GUIDE_DOC) must name the key of the voice post-processing `$keyName`",
                guideText.contains("`$keyName`"),
            )
        }
    }

    /**
     * The key of the screen IS the key of the contract.
     *
     * The type of the two keys is checked by the compiler: the two parameters
     * are `SettingsKey<T>` of the SAME `T`, so a key of another type would not
     * even compile.
     */
    private fun <T> assertTheSameKey(
        name: String,
        screen: SettingsKey<T>,
        contract: SettingsKey<T>,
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

    /**
     * Checks a single frozen provider key: its literal name, its compiled type
     * and default value in [ProviderSettings], and the object identity of the
     * key read and written by [ContextProviderSettingsStore].
     */
    private fun <T> assertFrozenProviderKey(
        expectedName: String,
        expectedDefault: T,
        contract: SettingsKey<T>,
        readKeys: List<SettingsKey<*>>,
        writtenKeys: List<SettingsKey<*>>,
    ) {
        assertEquals(
            "the frozen name of the provider key $expectedName in ProviderSettings",
            expectedName,
            contract.key.name,
        )
        assertEquals(
            "the default value of the provider key $expectedName in ProviderSettings",
            expectedDefault,
            contract.default,
        )

        val readKey = readKeys.firstOrNull { it.key.name == expectedName }
        assertNotNull(
            "ContextProviderSettingsStore.read() must read the frozen key $expectedName",
            readKey,
        )
        assertSame(
            "the key $expectedName read by ContextProviderSettingsStore is not the key of the contract: it is declared twice",
            contract,
            readKey,
        )

        val writtenKey = writtenKeys.firstOrNull { it.key.name == expectedName }
        assertNotNull(
            "ContextProviderSettingsStore.write() must write the frozen key $expectedName",
            writtenKey,
        )
        assertSame(
            "the key $expectedName written by ContextProviderSettingsStore is not the key of the contract: it is declared twice",
            contract,
            writtenKey,
        )
    }

    private fun findRepositoryRoot(): File {
        var dir: File? = File(System.getProperty("user.dir")).canonicalFile
        while (dir != null) {
            if (File(dir, CONTRACTS_DOC).isFile && File(dir, USER_GUIDE_DOC).isFile) {
                return dir
            }
            dir = dir.parentFile
        }
        error("repository root containing $CONTRACTS_DOC and $USER_GUIDE_DOC not found from ${System.getProperty("user.dir")}")
    }

    private class RecordingProviderBackend : ProviderSettingsBackend {
        val readKeys = mutableListOf<SettingsKey<*>>()
        val writtenKeys = mutableListOf<SettingsKey<*>>()

        override fun <T> get(key: SettingsKey<T>): T {
            readKeys.add(key)
            return key.default
        }

        override suspend fun <T> set(key: SettingsKey<T>, value: T) {
            writtenKeys.add(key)
        }
    }

    private companion object {
        const val CONTRACTS_DOC = "docs/parallel/contracts.md"
        const val USER_GUIDE_DOC = "docs/user-guide.md"

        val FROZEN_PROVIDER_KEYS = listOf(
            "ai_provider_type",
            "ai_provider_base_url",
            "ai_provider_api_key",
            "ai_provider_model",
            "ai_provider_max_context_tokens",
            "ai_provider_timeout_ms",
            "ai_provider_enabled",
        )

        val FROZEN_VOICE_POST_PROCESS_KEYS = listOf(
            "voice_postprocess_mode",
            "voice_postprocess_prompt",
            "voice_postprocess_local_package_key",
            "voice_postprocess_timeout_ms",
        )
    }
}
