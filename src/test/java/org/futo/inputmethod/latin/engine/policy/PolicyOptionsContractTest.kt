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
import org.futo.inputmethod.latin.uix.SettingsKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The contract between the option vector of the Java code and the one the native code reads.
 *
 * The native code addresses the policy options relatively to the region they live in, the Java
 * code writes them at absolute indices: the test reads the header of the native code and
 * compares the two, so that a divergence cannot pass unnoticed.
 *
 * The test also decodes the vector of the product the way the native code does, to show that
 * the defaults of the policy keep the behaviour of the keyboard.
 */
class PolicyOptionsContractTest {

    private companion object {
        const val NATIVE_HEADER = "native/jni/src/suggest/core/suggest_options.h"
        const val BINARY_DICTIONARY = "java/src/org/futo/inputmethod/latin/BinaryDictionary.java"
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

    private fun defaultReader(): FakeSettingsReader = FakeSettingsReader(mapOf(
        "policy_autocorrect_threshold" to 4.0f,
        "policy_autocorrect_overrides" to "{}",
        "policy_relative_ratio" to 2.5f,
        "policy_min_context_len" to 1,
        "policy_personal_weight" to 1.0f,
        "policy_enable_local_lm" to true,
    ))

    /** The root of the repository, the one the sources of the product live in. */
    private fun repoRoot(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            if (File(dir, NATIVE_HEADER).isFile) {
                return dir
            }
            dir = dir.parentFile
        }
        throw AssertionError("the root of the repository was not found")
    }

    /** The constants of the option vector the native code declares. */
    private fun nativeConstants(): Map<String, Int> {
        val header = File(repoRoot(), NATIVE_HEADER).readText()
        val constants = mutableMapOf<String, Int>()
        for (match in Regex("static const int (\\w+) = (\\d+);").findAll(header)) {
            constants[match.groupValues[1]] = match.groupValues[2].toInt()
        }
        return constants
    }

    /**
     * The weight of the language cost, the way the native code computes it.
     *
     * See weighting.cpp#getLanguageCostWeight and suggest_options.h: the options that are out
     * of the vector read as zero, the weight of the personal statistics is in thousandths.
     */
    private fun languageCostWeight(vector: IntArray, native: Map<String, Int>): Float {
        val base = native.getValue("POLICY_OPTIONS")
        fun intOption(index: Int): Int = if (index < vector.size) vector[index] else 0
        fun boolOption(index: Int): Boolean = intOption(index) != 0

        val hasPolicyOptions = vector.size >= base + native.getValue("POLICY_OPTIONS_COUNT")
        if (!hasPolicyOptions) {
            return 1.0f
        }
        if (!boolOption(native.getValue("POLICY_ENABLE_LOCAL_LM") + base)) {
            return 0.0f
        }
        val personalWeight =
            intOption(native.getValue("POLICY_PERSONAL_WEIGHT_MILLI") + base) / 1000.0f
        return if (personalWeight > 0.0f) personalWeight else 1.0f
    }

    @Test
    fun theJavaIndicesAgreeWithTheNativeOnes() {
        val native = nativeConstants()

        assertEquals(native.getValue("IS_GESTURE"), NativeSuggestOptions.IS_GESTURE)
        assertEquals(
            native.getValue("USE_FULL_EDIT_DISTANCE"),
            NativeSuggestOptions.USE_FULL_EDIT_DISTANCE,
        )
        assertEquals(
            native.getValue("BLOCK_OFFENSIVE_WORDS"),
            NativeSuggestOptions.BLOCK_OFFENSIVE_WORDS,
        )
        assertEquals(
            native.getValue("SPACE_AWARE_GESTURE_ENABLED"),
            NativeSuggestOptions.SPACE_AWARE_GESTURE_ENABLED,
        )
        assertEquals(
            native.getValue("WEIGHT_FOR_LOCALE_IN_THOUSANDS"),
            NativeSuggestOptions.WEIGHT_FOR_LOCALE_IN_THOUSANDS,
        )
    }

    @Test
    fun thePolicyOptionsOfTheJavaCodeAreTheOnesOfTheNativeCode() {
        val native = nativeConstants()
        val base = native.getValue("POLICY_OPTIONS")

        assertEquals(base, NativeSuggestOptions.POLICY_OPTIONS)
        assertEquals(
            native.getValue("POLICY_AUTOCORRECT_THRESHOLD_MILLI") + base,
            NativeSuggestOptions.POLICY_AUTOCORRECT_THRESHOLD_MILLI,
        )
        assertEquals(
            native.getValue("POLICY_RELATIVE_RATIO_MILLI") + base,
            NativeSuggestOptions.POLICY_RELATIVE_RATIO_MILLI,
        )
        assertEquals(
            native.getValue("POLICY_MIN_CONTEXT_LEN") + base,
            NativeSuggestOptions.POLICY_MIN_CONTEXT_LEN,
        )
        assertEquals(
            native.getValue("POLICY_PERSONAL_WEIGHT_MILLI") + base,
            NativeSuggestOptions.POLICY_PERSONAL_WEIGHT_MILLI,
        )
        assertEquals(
            native.getValue("POLICY_ENABLE_LOCAL_LM") + base,
            NativeSuggestOptions.POLICY_ENABLE_LOCAL_LM,
        )
    }

    @Test
    fun theVectorHoldsAllTheOptionsOfTheNativeCode() {
        val native = nativeConstants()

        assertEquals(
            native.getValue("POLICY_OPTIONS") + native.getValue("POLICY_OPTIONS_COUNT"),
            NativeSuggestOptions.OPTIONS_SIZE,
        )
        assertEquals(NativeSuggestOptions.OPTIONS_SIZE, NativeSuggestOptions().options.size)
    }

    @Test
    fun theVectorOfTheProductCarriesTheDefaultsOfThePolicy() {
        val native = nativeConstants()
        val options = NativeSuggestOptions()

        // The call the product makes.
        PolicyParams.applyPolicyTo(
            options,
            SettingsKeyPolicySettingsSource(defaultReader()),
            "en",
        )

        val vector = options.options
        assertEquals(4000, vector[NativeSuggestOptions.POLICY_AUTOCORRECT_THRESHOLD_MILLI])
        assertEquals(2500, vector[NativeSuggestOptions.POLICY_RELATIVE_RATIO_MILLI])
        assertEquals(1, vector[NativeSuggestOptions.POLICY_MIN_CONTEXT_LEN])
        assertEquals(1000, vector[NativeSuggestOptions.POLICY_PERSONAL_WEIGHT_MILLI])
        assertEquals(1, vector[NativeSuggestOptions.POLICY_ENABLE_LOCAL_LM])
    }

    @Test
    fun theNativeCodeReadsTheWeightOfOneWithTheDefaults() {
        val native = nativeConstants()
        val options = NativeSuggestOptions()
        PolicyParams.applyPolicyTo(
            options,
            SettingsKeyPolicySettingsSource(defaultReader()),
            "en",
        )

        // The weight of the language cost is the one of the keyboard: the statistics of the user
        // are used as they are.
        assertEquals(1.0f, languageCostWeight(options.options, native), 0.0f)
    }

    @Test
    fun aVectorWithoutThePolicyOptionsKeepsTheWeightOfOne() {
        val native = nativeConstants()

        // The vector of a keyboard that does not know the policy options.
        assertEquals(1.0f, languageCostWeight(IntArray(5), native), 0.0f)
    }

    @Test
    fun theProductWritesThePolicyIntoTheVectorItSendsToTheNativeCode() {
        val source = File(repoRoot(), BINARY_DICTIONARY).readText()

        val write = source.indexOf("PolicyParams.applyPolicyTo(session.mNativeSuggestOptions")
        val read = source.indexOf("session.mNativeSuggestOptions.getOptions()")

        assertTrue("the product does not write the policy into the option vector", write >= 0)
        assertTrue("the product does not send the option vector to the native code", read >= 0)
        assertTrue(
            "the product writes the policy into the option vector after it sent it to the native code",
            write < read,
        )
    }
}
