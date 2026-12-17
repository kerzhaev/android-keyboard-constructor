/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import org.futo.inputmethod.latin.uix.SettingsKey

/** CONTRACT-FROZEN. See docs/parallel/contracts.md. */
enum class ProviderType(val id: String) {
    OFF("off"),
    OPENAI_COMPATIBLE("openai_compatible"),
    OLLAMA("ollama"),
    LLAMACPP_SERVER("llamacpp_server"),
    CUSTOM("custom");

    companion object {
        fun from(id: String): ProviderType = entries.firstOrNull { it.id == id } ?: OFF
    }
}

/**
 * CONTRACT-FROZEN. All settings keys of the constructor live here so that parallel
 * tasks never introduce competing keys.
 */
object ProviderSettings {

    val Type = SettingsKey(stringPreferencesKey("ai_provider_type"), ProviderType.OFF.id)
    val BaseUrl = SettingsKey(stringPreferencesKey("ai_provider_base_url"), "")
    val ApiKey = SettingsKey(stringPreferencesKey("ai_provider_api_key"), "")
    val Model = SettingsKey(stringPreferencesKey("ai_provider_model"), "")
    val MaxContextTokens = SettingsKey(intPreferencesKey("ai_provider_max_context_tokens"), 32)
    val TimeoutMs = SettingsKey(intPreferencesKey("ai_provider_timeout_ms"), 1500)
    val Enabled = SettingsKey(booleanPreferencesKey("ai_provider_enabled"), false)

    /** Master switch: when true the app performs no network I/O at all. */
    val OfflineOnly = SettingsKey(booleanPreferencesKey("offline_only"), false)

    /**
     * Whether the journal of the provider writes the CONTENT of the requests and of the
     * answers. It is off by default: the journal holds only the time, the provider, the model,
     * the size of the request and the status.
     */
    val LogWriteContent = SettingsKey(booleanPreferencesKey("ai_provider_log_write_content"), false)

    /** Autocorrect confidence threshold; the current upstream default is 4.0. */
    val AutocorrectThreshold = SettingsKey(floatPreferencesKey("policy_autocorrect_threshold"), 4.0f)

    /** Relative rule: a candidate must not be within this ratio of the top candidate. */
    val RelativeRatio = SettingsKey(floatPreferencesKey("policy_relative_ratio"), 2.5f)

    val MinContextLen = SettingsKey(intPreferencesKey("policy_min_context_len"), 1)

    /** The weight of the personal statistics of the language model; 1.0 keeps them as they are. */
    val PersonalWeight = SettingsKey(floatPreferencesKey("policy_personal_weight"), 1.0f)

    /** Whether the local language model contributes to the suggestions. */
    val EnableLocalLm = SettingsKey(booleanPreferencesKey("policy_enable_local_lm"), true)

    /** Per-language threshold overrides, stored as a JSON object: {"en": 4.5, "de": 3.8}. */
    val AutocorrectThresholdOverrides = SettingsKey(stringPreferencesKey("policy_autocorrect_overrides"), "{}")
}