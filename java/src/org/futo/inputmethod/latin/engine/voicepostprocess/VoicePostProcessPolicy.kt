/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.voicepostprocess

import org.futo.inputmethod.latin.engine.ProviderSettings
import org.futo.inputmethod.latin.engine.ProviderType
import org.futo.inputmethod.latin.engine.VoicePostProcessMode
import org.futo.inputmethod.latin.engine.provider.ProviderConfig
import org.futo.inputmethod.latin.engine.provider.ProviderEndpoint

/**
 * A stage of the post-processing: the engine a stage is made with.
 *
 * The id of the engine is the id of the mode that asks for this engine alone
 * ("remote", "local_llm", "rules").
 */
enum class VoicePostProcessStage(val engine: String) {

    /** The network provider of the user: the text leaves the device. */
    REMOTE(VoicePostProcessMode.REMOTE.id),

    /** The instruct model on the device: the text never leaves the device. */
    LOCAL_LLM(VoicePostProcessMode.LOCAL_LLM.id),

    /** The deterministic filter of the filler words: no model at all. */
    RULES(VoicePostProcessMode.RULES.id),
}

/**
 * The rules of the post-processing that need neither a model nor the network.
 *
 * Everything here is a pure function: the limits of the deadline, the built-in
 * instruction, the question whether the network provider may be asked, and the
 * order of the stages of every mode.
 */
object VoicePostProcessPolicy {

    /** The engine of a text that was not touched: the mode is "off". */
    val ENGINE_UNTOUCHED: String = VoicePostProcessMode.OFF.id

    /** The engine of a text that every stage refused: the raw text of the recognition. */
    const val ENGINE_RAW: String = "raw"

    /** The least deadline of the post-processing, in milliseconds. */
    const val MIN_TIMEOUT_MS: Int = 1000

    /** The most deadline of the post-processing, in milliseconds. */
    const val MAX_TIMEOUT_MS: Int = 30000

    /** The most tokens a model of the device may generate for one dictation. */
    const val MAX_OUTPUT_TOKENS: Int = 256

    /**
     * The built-in instruction of the post-processing.
     *
     * It is used when the user left the instruction empty. It tells the model to
     * correct and to return nothing but the corrected text.
     */
    const val DEFAULT_INSTRUCTION: String =
        "Исправь распознанную речь: убери слова-паразиты, повторы и оговорки, " +
            "поправь окончания и пунктуацию. Не меняй смысл, не добавляй ничего от себя, " +
            "сохраняй исходный язык текста. Верни только исправленный текст без пояснений."

    /** The network provider may not be used: the mode "remote" has nothing to fall back on but the raw text. */
    const val REASON_REMOTE_NOT_ALLOWED: String = "remote_not_allowed"

    /** No instruct model is installed: the mode "local_llm" has nothing to fall back on but the raw text. */
    const val REASON_LOCAL_MODEL_NOT_INSTALLED: String = "local_model_not_installed"

    /** A stage did not answer inside the deadline. */
    const val REASON_TIMEOUT: String = "timeout"

    /** The stages before took the whole deadline: this stage is not even started. */
    const val REASON_NO_TIME_LEFT: String = "no_time_left"

    /** No stage produced a text and no reason was given: this reason says so. */
    const val REASON_NO_STAGE: String = "no_stage_succeeded"

    // -------------------------------------------------------------- the refusal of the provider

    /** The type of the provider is "off", or one the product does not know. */
    const val REASON_PROVIDER_OFF: String = "provider_off"

    /** The provider is not enabled. */
    const val REASON_PROVIDER_DISABLED: String = "provider_disabled"

    /** The keyboard works offline: nothing may leave the device. */
    const val REASON_OFFLINE_ONLY: String = "offline_only"

    /** The address or the model of the provider is empty. */
    const val REASON_CONFIGURATION_INCOMPLETE: String = "configuration_incomplete"

    /** The rule of the endpoint refuses the address of the provider. */
    const val REASON_ENDPOINT_REFUSED: String = "endpoint_refused"

    // ------------------------------------------------------- the model of the device

    /** The package the user chose is not installed (any more). */
    const val REASON_LOCAL_PACKAGE_NOT_INSTALLED: String = "local_package_not_installed"

    /** The package the user chose is no instruct model: it lacks the feature of the post-processing. */
    const val REASON_LOCAL_PACKAGE_WRONG_FEATURE: String = "local_package_wrong_feature"

    /** The package the user chose needs a newer version of the application. */
    const val REASON_LOCAL_PACKAGE_NEEDS_NEWER_APP: String = "local_package_needs_newer_app"

    /** The path of the imported model does not lie in the directory of the imported models. */
    const val REASON_LOCAL_FILE_OUTSIDE: String = "local_file_outside"

    /** The file of the model is not there. */
    const val REASON_LOCAL_FILE_MISSING: String = "local_file_missing"

    /** The file of the model cannot be read. */
    const val REASON_LOCAL_FILE_UNREADABLE: String = "local_file_unreadable"

    /** The model is bigger than the device can hold. */
    const val REASON_LOCAL_MODEL_TOO_LARGE: String = "local_model_too_large"

    /** The header of the model cannot be read. */
    const val REASON_LOCAL_HEADER_UNREADABLE: String = "local_header_unreadable"

    /** The guard of the GGUF metadata refuses the file of the model; the reason of the guard follows. */
    const val REASON_LOCAL_MODEL_REFUSED: String = "local_model_refused"

    /**
     * The deadline of the post-processing, held between [MIN_TIMEOUT_MS] and
     * [MAX_TIMEOUT_MS].
     *
     * A value that is not a number of the range (a setting that was imported
     * from another device, a negative number) never disables the deadline: it
     * becomes the nearest bound of the range.
     */
    fun effectiveTimeoutMs(timeoutMs: Int): Int = timeoutMs.coerceIn(MIN_TIMEOUT_MS, MAX_TIMEOUT_MS)

    /**
     * The instruction the post-processing follows: the one of the user, or the
     * built-in one when the user left it empty or blank.
     */
    fun effectiveInstruction(prompt: String): String {
        val trimmed = prompt.trim()
        return if (trimmed.isEmpty()) DEFAULT_INSTRUCTION else trimmed
    }

    /**
     * The stages of a mode, in the order they are tried.
     *
     *  - `off`: no stage at all, the raw text is returned at once;
     *  - `rules`, `local_llm`, `remote`: exactly one stage, the chosen one;
     *  - `auto`: the provider when it may be asked, then the model of the device
     *    when one is installed, then the filter, which needs nothing.
     *
     * The filter is always the last stage of `auto`: it has no model and no
     * network, so it cannot be unavailable.
     */
    fun stagesFor(
        mode: VoicePostProcessMode,
        remoteAllowed: Boolean,
        localModelAvailable: Boolean,
    ): List<VoicePostProcessStage> = when (mode) {
        VoicePostProcessMode.OFF -> emptyList()
        VoicePostProcessMode.RULES -> listOf(VoicePostProcessStage.RULES)
        VoicePostProcessMode.LOCAL_LLM -> listOf(VoicePostProcessStage.LOCAL_LLM)
        VoicePostProcessMode.REMOTE -> listOf(VoicePostProcessStage.REMOTE)
        VoicePostProcessMode.AUTO -> buildList {
            if (remoteAllowed) add(VoicePostProcessStage.REMOTE)
            if (localModelAvailable) add(VoicePostProcessStage.LOCAL_LLM)
            add(VoicePostProcessStage.RULES)
        }
    }

    /**
     * Whether the network provider may be asked to clean a dictated text.
     *
     * The rule is the one of the engine of the rewriting, asked BEFORE the
     * engine: the type of the provider must not be "off" (and must be known), the
     * provider must be enabled, the keyboard must not work offline, the address
     * and the model must be there, and the rule of the endpoint must allow the
     * address. When the answer is "no", nothing leaves the device.
     *
     * @param config the settings of the provider, read once for this decision.
     * @param networkAllowed whether the policy of the network allows a request.
     */
    fun remoteAllowed(config: ProviderConfig, networkAllowed: Boolean): Boolean =
        remoteRefusalReason(config, networkAllowed) == null

    /**
     * Why the network provider may not be asked, or null when it may.
     *
     * The reasons are checked in the order of the engine of the rewriting, so
     * that the first refusal is the same one the engine would report.
     */
    fun remoteRefusalReason(config: ProviderConfig, networkAllowed: Boolean): String? = when {
        ProviderType.from(config.type) == ProviderType.OFF -> REASON_PROVIDER_OFF
        !config.enabled -> REASON_PROVIDER_DISABLED
        config.offlineOnly || !networkAllowed -> REASON_OFFLINE_ONLY
        config.baseUrl.isBlank() || config.model.isBlank() -> REASON_CONFIGURATION_INCOMPLETE
        ProviderEndpoint.check(config.baseUrl) != ProviderEndpoint.Verdict.ALLOWED -> REASON_ENDPOINT_REFUSED
        else -> null
    }

    /**
     * The default of the deadline in the frozen contract is the default here.
     *
     * The contract ([ProviderSettings]) is the only place the default is
     * declared; this function only hands it over.
     */
    fun defaultTimeoutMs(): Int = effectiveTimeoutMs(ProviderSettings.VoicePostProcessTimeoutMs.default)
}
