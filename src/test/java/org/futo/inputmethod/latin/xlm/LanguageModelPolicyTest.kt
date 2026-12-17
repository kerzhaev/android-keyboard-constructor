/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.xlm

import org.futo.inputmethod.latin.engine.policy.PolicyParams
import org.futo.inputmethod.latin.engine.policy.PolicySettingsSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The parameters of the policy in the path of the language model.
 *
 * The threshold of the autocorrection and the relative ratio come from the frozen settings:
 * the test substitutes the source of the settings and runs on a plain JVM.
 */
class LanguageModelPolicyTest {

    /** A source of the settings that answers with the values of the test. */
    private class FakeSource(
        private val commonThreshold: Float = 4.0f,
        private val overrides: String = "{}",
        private val ratio: Float = 2.5f,
    ) : PolicySettingsSource {

        override fun autocorrectThreshold(language: String): Float =
            PolicyParams.thresholdFor(commonThreshold, overrides, language)

        override fun relativeRatio(): Float = ratio

        override fun minContextLen(): Int = 1

        override fun personalWeight(): Float = 1.0f

        override fun enableLocalLm(): Boolean = true
    }

    @Test
    fun theThresholdOfTheLanguageModelComesFromTheCommonValue() {
        assertEquals(4.0f, lmAutocorrectThreshold(FakeSource(), "en"), 0.0001f)
    }

    @Test
    fun theOverrideOfTheLanguageWinsOverTheCommonValue() {
        val source = FakeSource(overrides = "{\"de\": 3.8}")

        assertEquals(3.8f, lmAutocorrectThreshold(source, "de"), 0.0001f)
        assertEquals(3.8f, lmAutocorrectThreshold(source, "de-AT"), 0.0001f)
        assertEquals(4.0f, lmAutocorrectThreshold(source, "en"), 0.0001f)
    }

    @Test
    fun theExactLanguageWinsOverTheLanguageWithoutTheRegion() {
        val source = FakeSource(overrides = "{\"de\": 3.8, \"de-AT\": 2.5}")

        assertEquals(2.5f, lmAutocorrectThreshold(source, "de-AT"), 0.0001f)
        assertEquals(3.8f, lmAutocorrectThreshold(source, "de"), 0.0001f)
    }

    @Test
    fun aBrokenOverrideIsIgnored() {
        val source = FakeSource(overrides = "not a json")

        assertEquals(4.0f, lmAutocorrectThreshold(source, "de"), 0.0001f)
    }

    @Test
    fun theRelativeRatioComesFromTheSettings() {
        assertEquals(2.5f, lmRelativeRatio(FakeSource()), 0.0001f)
        assertEquals(1.5f, lmRelativeRatio(FakeSource(ratio = 1.5f)), 0.0001f)
    }

    @Test
    fun theDefaultRatioKeepsTheComparisonOfTheKeyboard() {
        // The comparison the keyboard has always used: a candidate must not be within the ratio
        // of the best one.
        val candidates = floatArrayOf(0.9f, 0.5f, 0.41f, 0.4f, 0.1f)
        val best = 1.0f

        for (candidate in candidates) {
            assertEquals(
                candidate * 2.5f >= best,
                isWithinRelativeRatio(candidate, best, 2.5f),
            )
        }
    }

    @Test
    fun theComparisonUsesTheConfiguredRatio() {
        val best = 1.0f

        // With the ratio of the keyboard the candidate is within the ratio of the best one.
        assertTrue(isWithinRelativeRatio(0.5f, best, 2.5f))
        // With a smaller ratio it is not.
        assertFalse(isWithinRelativeRatio(0.5f, best, 1.5f))
        // With a bigger one it is.
        assertTrue(isWithinRelativeRatio(0.1f, best, 20.0f))
    }
}
