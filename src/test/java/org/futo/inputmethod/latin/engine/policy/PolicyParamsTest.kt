/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.policy

import org.futo.inputmethod.latin.common.NativeSuggestOptions
import org.futo.inputmethod.latin.engine.ProviderSettings
import org.futo.inputmethod.latin.uix.SettingsKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Tests of the policy parameters and of the bridge to the native option vector.
 *
 * The tests run on a plain JVM: the option vector is a plain Java class without Android and the
 * settings are read through an injected source.
 */
class PolicyParamsTest {

    /**
     * A settings store that answers by the name of the key.
     *
     * A key that is not in the store is an error: the production source has to read the keys of
     * the frozen contract.
     */
    private class FakeSettingsReader(private val values: Map<String, Any>) : PolicySettingsReader {
        @Suppress("UNCHECKED_CAST")
        override fun <T> get(key: SettingsKey<T>): T {
            val name = key.key.name
            val value = values[name] ?: throw AssertionError("unknown settings key: $name")
            return value as T
        }
    }

    private fun readerOf(vararg values: Pair<String, Any>): FakeSettingsReader =
        FakeSettingsReader(values.toMap())

    private fun defaultReader(
        commonThreshold: Float = 4.0f,
        overrides: String = "{}",
    ): FakeSettingsReader = readerOf(
        "policy_autocorrect_threshold" to commonThreshold,
        "policy_autocorrect_overrides" to overrides,
        "policy_relative_ratio" to 2.5f,
        "policy_min_context_len" to 1,
        "policy_personal_weight" to 1.0f,
        "policy_enable_local_lm" to true,
    )

    /** The root of the repository, the one the sources of the product live in. */
    private fun repoRoot(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            if (File(dir, "native/jni/src/suggest/core/suggest_options.h").isFile) {
                return dir
            }
            dir = dir.parentFile
        }
        throw AssertionError("the root of the repository was not found")
    }

    @Test
    fun writesTheDefaultsIntoTheOptionVector() {
        val options = NativeSuggestOptions()
        PolicyParams().applyTo(options)

        val vector = options.options
        assertEquals(NativeSuggestOptions.OPTIONS_SIZE, vector.size)
        assertEquals(4000, vector[NativeSuggestOptions.POLICY_AUTOCORRECT_THRESHOLD_MILLI])
        assertEquals(2500, vector[NativeSuggestOptions.POLICY_RELATIVE_RATIO_MILLI])
        assertEquals(1, vector[NativeSuggestOptions.POLICY_MIN_CONTEXT_LEN])
        assertEquals(1000, vector[NativeSuggestOptions.POLICY_PERSONAL_WEIGHT_MILLI])
        assertEquals(1, vector[NativeSuggestOptions.POLICY_ENABLE_LOCAL_LM])
    }

    @Test
    fun writesTheParametersIntoTheOptionVector() {
        val options = NativeSuggestOptions()
        PolicyParams(
            autocorrectThreshold = 4.5f,
            relativeRatio = 3.0f,
            minContextLen = 3,
            personalWeight = 1.5f,
            enableLocalLm = false,
        ).applyTo(options)

        val vector = options.options
        assertEquals(NativeSuggestOptions.OPTIONS_SIZE, vector.size)
        assertEquals(4500, vector[NativeSuggestOptions.POLICY_AUTOCORRECT_THRESHOLD_MILLI])
        assertEquals(3000, vector[NativeSuggestOptions.POLICY_RELATIVE_RATIO_MILLI])
        assertEquals(3, vector[NativeSuggestOptions.POLICY_MIN_CONTEXT_LEN])
        assertEquals(1500, vector[NativeSuggestOptions.POLICY_PERSONAL_WEIGHT_MILLI])
        assertEquals(0, vector[NativeSuggestOptions.POLICY_ENABLE_LOCAL_LM])
    }

    @Test
    fun keepsTheOtherOptionsOfTheVector() {
        val options = NativeSuggestOptions()
        options.setIsGesture(true)
        options.setWeightForLocale(0.8f)
        PolicyParams().applyTo(options)

        val vector = options.options
        assertEquals(1, vector[NativeSuggestOptions.IS_GESTURE])
        assertEquals(800, vector[NativeSuggestOptions.WEIGHT_FOR_LOCALE_IN_THOUSANDS])
        assertEquals(4000, vector[NativeSuggestOptions.POLICY_AUTOCORRECT_THRESHOLD_MILLI])
    }

    @Test
    fun theDefaultsAreTheDefaultsOfTheFrozenKeys() {
        assertEquals(
            ProviderSettings.AutocorrectThreshold.default,
            PolicyParams.DEFAULT_AUTOCORRECT_THRESHOLD,
            0f,
        )
        assertEquals(
            ProviderSettings.RelativeRatio.default,
            PolicyParams.DEFAULT_RELATIVE_RATIO,
            0f,
        )
        assertEquals(
            ProviderSettings.MinContextLen.default,
            PolicyParams.DEFAULT_MIN_CONTEXT_LEN,
        )
        assertEquals(
            ProviderSettings.PersonalWeight.default,
            PolicyParams.DEFAULT_PERSONAL_WEIGHT,
            0f,
        )
        assertEquals(
            ProviderSettings.EnableLocalLm.default,
            PolicyParams.DEFAULT_ENABLE_LOCAL_LM,
        )
    }

    @Test
    fun readsTheFrozenKeysOfThePolicy() {
        val source = SettingsKeyPolicySettingsSource(defaultReader())

        assertEquals(4.0f, source.autocorrectThreshold("en"), 0f)
        assertEquals(2.5f, source.relativeRatio(), 0f)
        assertEquals(1, source.minContextLen())
        assertEquals(1.0f, source.personalWeight(), 0f)
        assertTrue(source.enableLocalLm())
    }

    @Test
    fun theProductionCallWritesTheDefaultsIntoTheOptionVector() {
        val options = NativeSuggestOptions()

        // The call the product makes: the binary dictionary applies the parameters of the
        // settings to the option vector it sends to the native code.
        PolicyParams.applyPolicyTo(
            options,
            SettingsKeyPolicySettingsSource(defaultReader()),
            "en",
        )

        val vector = options.options
        assertEquals(NativeSuggestOptions.OPTIONS_SIZE, vector.size)
        assertEquals(4000, vector[NativeSuggestOptions.POLICY_AUTOCORRECT_THRESHOLD_MILLI])
        assertEquals(2500, vector[NativeSuggestOptions.POLICY_RELATIVE_RATIO_MILLI])
        assertEquals(1, vector[NativeSuggestOptions.POLICY_MIN_CONTEXT_LEN])
        assertEquals(1000, vector[NativeSuggestOptions.POLICY_PERSONAL_WEIGHT_MILLI])
        assertEquals(1, vector[NativeSuggestOptions.POLICY_ENABLE_LOCAL_LM])
    }

    @Test
    fun theProductionCallUsesThePerLanguageThresholdOverride() {
        val options = NativeSuggestOptions()
        PolicyParams.applyPolicyTo(
            options,
            SettingsKeyPolicySettingsSource(defaultReader(overrides = "{\"de\": 3.8}")),
            "de",
        )

        assertEquals(3800, options.options[NativeSuggestOptions.POLICY_AUTOCORRECT_THRESHOLD_MILLI])
    }

    @Test
    fun usesThePerLanguageThresholdOverride() {
        val overrides = "{\"de\": 3.8}"
        assertEquals(3.8f, PolicyParams.thresholdFor(4.0f, overrides, "de"), 0.0001f)
        assertEquals(4.0f, PolicyParams.thresholdFor(4.0f, overrides, "en"), 0.0001f)
    }

    @Test
    fun matchesTheLanguageWithItsRegion() {
        val overrides = "{\"de\": 3.8}"
        assertEquals(3.8f, PolicyParams.thresholdFor(4.0f, overrides, "de-AT"), 0.0001f)
        assertEquals(3.8f, PolicyParams.thresholdFor(4.0f, overrides, "de_AT"), 0.0001f)
    }

    @Test
    fun matchesTheRegionsOfTheSameLanguage() {
        val overrides = "{\"en-US\": 4.5}"
        assertEquals(4.5f, PolicyParams.thresholdFor(4.0f, overrides, "en-GB"), 0.0001f)
        assertEquals(4.0f, PolicyParams.thresholdFor(4.0f, overrides, "de"), 0.0001f)
    }

    @Test
    fun prefersTheExactLanguage() {
        val overrides = "{\"de\": 3.8, \"de-AT\": 2.5}"
        assertEquals(2.5f, PolicyParams.thresholdFor(4.0f, overrides, "de-AT"), 0.0001f)
        assertEquals(3.8f, PolicyParams.thresholdFor(4.0f, overrides, "de"), 0.0001f)
    }

    @Test
    fun ignoresABrokenOverride() {
        assertEquals(4.0f, PolicyParams.thresholdFor(4.0f, "not a json", "de"), 0.0001f)
        assertEquals(4.0f, PolicyParams.thresholdFor(4.0f, "", "de"), 0.0001f)
        assertNull(PolicyParams.overrideFor("not a json", "de"))
    }

    @Test
    fun ignoresAnOverrideThatIsNotANumber() {
        val overrides = "{\"en\": \"high\"}"
        assertEquals(4.0f, PolicyParams.thresholdFor(4.0f, overrides, "en"), 0.0001f)
        assertNull(PolicyParams.overrideFor(overrides, "en"))
    }

    @Test
    fun writesThePolicyOfTheLanguageIntoTheOptionVector() {
        val source = SettingsKeyPolicySettingsSource(
            defaultReader(overrides = "{\"de\": 3.8, \"en\": 4.5}")
        )

        val options = NativeSuggestOptions()
        PolicyParams.from(source, "de").applyTo(options)

        val vector = options.options
        assertEquals(NativeSuggestOptions.OPTIONS_SIZE, vector.size)
        assertEquals(3800, vector[NativeSuggestOptions.POLICY_AUTOCORRECT_THRESHOLD_MILLI])
        assertEquals(2500, vector[NativeSuggestOptions.POLICY_RELATIVE_RATIO_MILLI])
        assertEquals(1, vector[NativeSuggestOptions.POLICY_MIN_CONTEXT_LEN])
        assertEquals(1000, vector[NativeSuggestOptions.POLICY_PERSONAL_WEIGHT_MILLI])
        assertEquals(1, vector[NativeSuggestOptions.POLICY_ENABLE_LOCAL_LM])
    }

    @Test
    fun theThresholdOfTheOtherLanguageIsNotUsed() {
        val source = SettingsKeyPolicySettingsSource(
            defaultReader(overrides = "{\"de\": 3.8, \"en\": 4.5}")
        )

        val options = NativeSuggestOptions()
        PolicyParams.from(source, "en").applyTo(options)

        assertEquals(4500, options.options[NativeSuggestOptions.POLICY_AUTOCORRECT_THRESHOLD_MILLI])
    }

    @Test
    fun theNewKeysAreDeclaredInTheFrozenContract() {
        assertEquals("policy_personal_weight", ProviderSettings.PersonalWeight.key.name)
        assertEquals("policy_enable_local_lm", ProviderSettings.EnableLocalLm.key.name)
    }

    @Test
    fun theKeysAreDeclaredOnlyInTheFrozenContract() {
        val root = repoRoot()
        val sources = listOf("java/src", "common/src")
            .flatMap { dir ->
                File(root, dir).walkTopDown()
                    .filter { it.isFile && (it.extension == "kt" || it.extension == "java") }
                    .toList()
            }

        for (key in listOf("policy_personal_weight", "policy_enable_local_lm")) {
            val declaring = sources
                .filter { it.readText().contains("\"$key\"") }
                .map { it.relativeTo(root).path.replace('\\', '/') }

            assertEquals(
                listOf("java/src/org/futo/inputmethod/latin/engine/ProviderSettings.kt"),
                declaring,
            )
        }
    }
}
