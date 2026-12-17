/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.policy

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.futo.inputmethod.latin.common.NativeSuggestOptions
import org.futo.inputmethod.latin.engine.ProviderSettings
import org.futo.inputmethod.latin.uix.DataStoreHelper
import org.futo.inputmethod.latin.uix.SettingsKey

/**
 * The parameters of the correction policy.
 *
 * The parameters travel to the native code through the option vector of
 * [NativeSuggestOptions]: the floating point ones are passed as fixed point values, in
 * thousandths.
 *
 * The defaults are the values the keyboard uses today, so the behaviour does not change
 * until a setting is changed.
 */
data class PolicyParams(
    val autocorrectThreshold: Float = DEFAULT_AUTOCORRECT_THRESHOLD,
    val relativeRatio: Float = DEFAULT_RELATIVE_RATIO,
    val minContextLen: Int = DEFAULT_MIN_CONTEXT_LEN,
    val personalWeight: Float = DEFAULT_PERSONAL_WEIGHT,
    val enableLocalLm: Boolean = DEFAULT_ENABLE_LOCAL_LM,
) {

    /** Writes the parameters into the option vector the native code reads. */
    fun applyTo(options: NativeSuggestOptions) {
        options.setPolicyAutocorrectThreshold(autocorrectThreshold)
        options.setPolicyRelativeRatio(relativeRatio)
        options.setPolicyMinContextLen(minContextLen)
        options.setPolicyPersonalWeight(personalWeight)
        options.setPolicyEnableLocalLm(enableLocalLm)
    }

    companion object {
        /**
         * The confidence threshold the keyboard uses today.
         *
         * It is the default of [ProviderSettings.AutocorrectThreshold], the frozen key of the
         * constructor.
         */
        const val DEFAULT_AUTOCORRECT_THRESHOLD = 4.0f

        /** The relative ratio the keyboard uses today, [ProviderSettings.RelativeRatio]. */
        const val DEFAULT_RELATIVE_RATIO = 2.5f

        /** The minimum length of the context, [ProviderSettings.MinContextLen]. */
        const val DEFAULT_MIN_CONTEXT_LEN = 1

        /**
         * The weight of the personal statistics.
         *
         * The keyboard has no such weight yet, the statistics are used as they are. A weight of
         * one keeps them as they are.
         */
        const val DEFAULT_PERSONAL_WEIGHT = 1.0f

        /**
         * The local language model contributes to the suggestions.
         *
         * The keyboard uses it by default, see Settings.PREF_KEY_USE_TRANSFORMER_LM.
         */
        const val DEFAULT_ENABLE_LOCAL_LM = true

        /**
         * The parameters that keep the behaviour of the keyboard as it is now.
         */
        fun defaults(): PolicyParams = PolicyParams()

        /**
         * The parameters of the policy for a request in [language].
         *
         * The settings are read through the [source], so that the parameters can be built in a
         * plain JVM unit test, without an Android context.
         */
        fun from(source: PolicySettingsSource, language: String): PolicyParams = PolicyParams(
            autocorrectThreshold = source.autocorrectThreshold(language),
            relativeRatio = source.relativeRatio(),
            minContextLen = source.minContextLen(),
            personalWeight = source.personalWeight(),
            enableLocalLm = source.enableLocalLm(),
        )

        /**
         * Reads the parameters of the policy of [language] and writes them into [options].
         *
         * This is the call the product makes: the binary dictionary applies the parameters to
         * the option vector it sends to the native code, so that the native code reads the
         * values of the settings and not zeros.
         */
        @JvmStatic
        fun applyPolicyTo(
            options: NativeSuggestOptions,
            source: PolicySettingsSource,
            language: String,
        ) {
            from(source, language).applyTo(options)
        }

        /**
         * The threshold of the language: the per language override wins over the common one.
         *
         * The overrides are a JSON object, for example `{"en": 4.5, "de": 3.8}`. A language
         * matches an entry when the codes are equal, `en` and `en-US` are the same language.
         * A broken JSON object or a value that is not a number is ignored.
         */
        fun thresholdFor(
            commonThreshold: Float,
            overridesJson: String,
            language: String,
        ): Float {
            return overrideFor(overridesJson, language) ?: commonThreshold
        }

        /** The per language override of the threshold, or null when there is none. */
        fun overrideFor(overridesJson: String, language: String): Float? {
            if (overridesJson.isBlank()) return null

            val overrides = try {
                Json.parseToJsonElement(overridesJson).jsonObject
            } catch (e: Exception) {
                return null
            }

            val exact = overrides.keys.firstOrNull { it.equals(language, ignoreCase = true) }
            val key = exact ?: overrides.keys.firstOrNull {
                primaryLanguage(it) == primaryLanguage(language)
            } ?: return null

            return try {
                overrides[key]?.jsonPrimitive?.floatOrNull
            } catch (e: Exception) {
                null
            }
        }

        private fun primaryLanguage(language: String): String =
            language.trim().lowercase().substringBefore('-').substringBefore('_')
    }
}

/**
 * The source of the settings of the policy.
 *
 * The settings are read through an injected source and not through the Android classes, so that
 * a unit test can substitute it and run on a plain JVM.
 */
interface PolicySettingsSource {

    /** The autocorrect threshold that applies to [language]. */
    fun autocorrectThreshold(language: String): Float

    /** The relative ratio: a candidate must not be worse than this ratio of the best one. */
    fun relativeRatio(): Float

    /** The minimum length of the context the policy needs. */
    fun minContextLen(): Int

    /** The weight of the personal statistics of the user. */
    fun personalWeight(): Float

    /** Whether the local language model contributes to the suggestions. */
    fun enableLocalLm(): Boolean
}

/**
 * Reads the value of a settings key.
 *
 * The integration code implements it over the settings store of the application:
 * `override fun <T> get(key: SettingsKey<T>): T = context.getSetting(key)`.
 */
interface PolicySettingsReader {
    fun <T> get(key: SettingsKey<T>): T
}

/**
 * Reads the settings of the policy from the settings store of the application.
 *
 * The reader is injected, so that this file needs no Android context and stays testable on a
 * plain JVM.
 */
class SettingsKeyPolicySettingsSource(
    private val reader: PolicySettingsReader,
) : PolicySettingsSource {

    override fun autocorrectThreshold(language: String): Float = PolicyParams.thresholdFor(
        reader.get(ProviderSettings.AutocorrectThreshold),
        reader.get(ProviderSettings.AutocorrectThresholdOverrides),
        language,
    )

    override fun relativeRatio(): Float = reader.get(ProviderSettings.RelativeRatio)

    override fun minContextLen(): Int = reader.get(ProviderSettings.MinContextLen)

    override fun personalWeight(): Float = reader.get(ProviderSettings.PersonalWeight)

    override fun enableLocalLm(): Boolean = reader.get(ProviderSettings.EnableLocalLm)
}

/**
 * Reads the settings of the policy from the settings store of the application.
 *
 * The store of the application is a singleton, so the reader needs no Android context and the
 * parameters of the policy can be read from anywhere, for example from the binary dictionary.
 */
class DataStorePolicySettingsReader : PolicySettingsReader {

    override fun <T> get(key: SettingsKey<T>): T = DataStoreHelper.getSetting(key)
}
