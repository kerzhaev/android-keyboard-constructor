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
 * CONTRACT-FROZEN. The mode of the post-processing of the dictated text.
 *
 * The post-processing is OFF by default: the text of the recognition goes into
 * the editor exactly as it was recognized, without a millisecond of delay.
 */
enum class VoicePostProcessMode(val id: String) {
    /** No post-processing: the raw text of the recognition, without a delay. */
    OFF("off"),

    /** The fast deterministic filter of the filler words: offline, no model, no delay. */
    RULES("rules"),

    /** An instruct model on the device, through llama.cpp: offline, 2 to 4 seconds. */
    LOCAL_LLM("local_llm"),

    /** The network provider of the user: the text leaves the device. */
    REMOTE("remote"),

    /** The hybrid: the provider, then the model of the device, then the filter. */
    AUTO("auto");

    companion object {
        fun from(id: String): VoicePostProcessMode = entries.firstOrNull { it.id == id } ?: OFF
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

    /**
     * Whether the journal of the provider keeps only the BEGINNING of the content of the
     * requests and of the answers. It is off by default: the journal keeps the whole
     * content, cut to its limit of 4000 characters.
     */
    val LogContentPrefixOnly = SettingsKey(booleanPreferencesKey("ai_provider_log_content_prefix_only"), false)

    /** Autocorrect confidence threshold; the current upstream default is 4.0. */
    val AutocorrectThreshold = SettingsKey(floatPreferencesKey("policy_autocorrect_threshold"), 4.0f)

    /**
     * LEGACY: the key of the upstream. It is read ONLY inside the migration of the
     * settings and inside the transform of the import of the settings.
     */
    val LegacyAutocorrectThreshold = SettingsKey(floatPreferencesKey("lm_autocorrect_threshold"), Float.NaN)

    /** Relative rule: a candidate must not be within this ratio of the top candidate. */
    val RelativeRatio = SettingsKey(floatPreferencesKey("policy_relative_ratio"), 2.5f)

    val MinContextLen = SettingsKey(intPreferencesKey("policy_min_context_len"), 1)

    /** The weight of the personal statistics of the language model; 1.0 keeps them as they are. */
    val PersonalWeight = SettingsKey(floatPreferencesKey("policy_personal_weight"), 1.0f)

    /** Whether the local language model contributes to the suggestions. */
    val EnableLocalLm = SettingsKey(booleanPreferencesKey("policy_enable_local_lm"), true)

    /** Per-language threshold overrides, stored as a JSON object: {"en": 4.5, "de": 3.8}. */
    val AutocorrectThresholdOverrides = SettingsKey(stringPreferencesKey("policy_autocorrect_overrides"), "{}")

    // ---------------------------------------------------------------- the speech

    /**
     * The engine of the synthesis the user chose: "system" (the engine of the
     * device, the default) or "remote" (the service of the user).
     */
    val TtsEngine = SettingsKey(stringPreferencesKey("tts_engine"), "system")

    /** The address of the external service of the synthesis. */
    val TtsServerBaseUrl = SettingsKey(stringPreferencesKey("tts_server_base_url"), "")

    /** The key of the user for the external service of the synthesis. */
    val TtsServerApiKey = SettingsKey(stringPreferencesKey("tts_server_api_key"), "")

    /** The model of the external service of the synthesis. */
    val TtsServerModel = SettingsKey(stringPreferencesKey("tts_server_model"), "")

    /** The voice that the synthesis uses. */
    val TtsVoiceId = SettingsKey(stringPreferencesKey("tts_voice_id"), "")

    // ------------------------------------------------------- the model of the voice

    /** The mode of the recognition: "local" (the model of the device) or "server". */
    val AsrMode = SettingsKey(stringPreferencesKey("asr_mode"), "local")

    /** The package of the local model of the recognition that the user chose. */
    val AsrLocalPackageKey = SettingsKey(stringPreferencesKey("asr_local_package_key"), "")

    /** The address of the server of the recognition. */
    val AsrServerBaseUrl = SettingsKey(stringPreferencesKey("asr_server_base_url"), "")

    /** The key of the user for the server of the recognition. */
    val AsrServerApiKey = SettingsKey(stringPreferencesKey("asr_server_api_key"), "")

    /** The model of the server of the recognition. */
    val AsrServerModel = SettingsKey(stringPreferencesKey("asr_server_model"), "")

    /** The deadline of the recognition on the server of the user, in milliseconds. */
    val AsrServerTimeoutMs = SettingsKey(intPreferencesKey("asr_server_timeout_ms"), 20000)

    // ------------------------------------------------------------- the rewriting

    /** The kind of the rewriting: "fix", "shorten", "expand", "translate". */
    val TransformKind = SettingsKey(stringPreferencesKey("transform_kind"), "fix")

    /** The language the rewriting writes in; empty means "the language of the text". */
    val TransformTargetLanguage = SettingsKey(stringPreferencesKey("transform_target_language"), "")

    /** The instruction of the user that the rewriting follows. */
    val TransformInstruction = SettingsKey(stringPreferencesKey("transform_instruction"), "")

    // ------------------------------------------- the post-processing of the voice

    /**
     * The mode of the post-processing of the dictated text: "off", "rules",
     * "local_llm", "remote" or "auto" (see [VoicePostProcessMode]).
     *
     * It is "off" by default: the text of the recognition goes into the editor
     * exactly as it was recognized.
     */
    val VoicePostProcessMode = SettingsKey(stringPreferencesKey("voice_postprocess_mode"), "off")

    /**
     * The instruction the post-processing follows. Empty means the built-in
     * instruction (the filler words, the repetitions, the endings and the
     * punctuation are corrected, the meaning and the language are kept).
     */
    val VoicePostProcessPrompt = SettingsKey(stringPreferencesKey("voice_postprocess_prompt"), "")

    /**
     * The instruct model of the device that the post-processing uses: the key of
     * an installed model package (`<name>@<version>`) or the path of an imported
     * GGUF file. Empty means that no model is chosen.
     */
    val VoicePostProcessLocalPackageKey =
        SettingsKey(stringPreferencesKey("voice_postprocess_local_package_key"), "")

    /**
     * The deadline of the post-processing of one dictation, in milliseconds.
     *
     * The generation on the CPU of a phone is slower than the suggestions of the
     * words: the value is held between 1000 and 30000 when it is read.
     */
    val VoicePostProcessTimeoutMs = SettingsKey(intPreferencesKey("voice_postprocess_timeout_ms"), 8000)
}