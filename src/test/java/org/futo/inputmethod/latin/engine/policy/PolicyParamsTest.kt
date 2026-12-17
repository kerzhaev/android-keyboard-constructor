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

/**
 * Tests of the policy parameters and of the bridge to the native option vector.
 *
 * The tests run on a plain JVM: the option vector is a plain Java class without Android and the
 * settings are read through an injected source.
 */
class PolicyParamsTest {

    private companion object {
        const val INDEX_AUTOCORRECT_THRESHOLD = 5
        const val INDEX_RELATIVE_RATIO = 6
        const val INDEX_MIN_CONTEXT_LEN = 7
        const val INDEX_PERSONAL_WEIGHT = 8
        const val INDEX_ENABLE_LOCAL_LM = 9
        const val OPTIONS_SIZE = 10
    }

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

    @Test
    fun writesTheDefaultsIntoTheOptionVector() {
        val options = NativeSuggestOptions()
        PolicyParams().applyTo(options)

        val vector = options.options
        assertEquals(OPTIONS_SIZE, vector.size)
        assertEquals(4000, vector[INDEX_AUTOCORRECT_THRESHOLD])
        assertEquals(2500, vector[INDEX_RELATIVE_RATIO])
        assertEquals(1, vector[INDEX_MIN_CONTEXT_LEN])
        assertEquals(1000, vector[INDEX_PERSONAL_WEIGHT])
        assertEquals(1, vector[INDEX_ENABLE_LOCAL_LM])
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
        assertEquals(OPTIONS_SIZE, vector.size)
        assertEquals(4500, vector[INDEX_AUTOCORRECT_THRESHOLD])
        assertEquals(3000, vector[INDEX_RELATIVE_RATIO])
        assertEquals(3, vector[INDEX_MIN_CONTEXT_LEN])
        assertEquals(1500, vector[INDEX_PERSONAL_WEIGHT])
        assertEquals(0, vector[INDEX_ENABLE_LOCAL_LM])
    }

    @Test
    fun keepsTheOtherOptionsOfTheVector() {
        val options = NativeSuggestOptions()
        options.setIsGesture(true)
        options.setWeightForLocale(0.8f)
        PolicyParams().applyTo(options)

        val vector = options.options
        assertEquals(1, vector[0])
        assertEquals(800, vector[4])
        assertEquals(4000, vector[INDEX_AUTOCORRECT_THRESHOLD])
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
        assertEquals(OPTIONS_SIZE, vector.size)
        assertEquals(3800, vector[INDEX_AUTOCORRECT_THRESHOLD])
        assertEquals(2500, vector[INDEX_RELATIVE_RATIO])
        assertEquals(1, vector[INDEX_MIN_CONTEXT_LEN])
        assertEquals(1000, vector[INDEX_PERSONAL_WEIGHT])
        assertEquals(1, vector[INDEX_ENABLE_LOCAL_LM])
    }

    @Test
    fun theThresholdOfTheOtherLanguageIsNotUsed() {
        val source = SettingsKeyPolicySettingsSource(
            defaultReader(overrides = "{\"de\": 3.8, \"en\": 4.5}")
        )

        val options = NativeSuggestOptions()
        PolicyParams.from(source, "en").applyTo(options)

        assertEquals(4500, options.options[INDEX_AUTOCORRECT_THRESHOLD])
    }

    @Test
    fun theNewKeysUseThePolicyPrefix() {
        assertEquals("policy_personal_weight", PolicySettings.PersonalWeight.key.name)
        assertEquals("policy_enable_local_lm", PolicySettings.EnableLocalLm.key.name)
    }
}
