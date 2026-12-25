/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.voiceinput

import org.futo.inputmethod.latin.engine.VoicePostProcessMode
import org.futo.inputmethod.latin.engine.provider.ProviderConfig
import org.futo.inputmethod.latin.engine.voicepostprocess.VoicePostProcessPolicy
import org.futo.inputmethod.latin.uix.settings.pages.voiceinput.VoicePostProcessSettings.TimeoutMs

/**
 * An instruct model the user may choose for the post-processing.
 *
 * @param selection the value the setting of the model carries: the key of a
 *        package or the path of an imported file
 * @param name the name the screen shows
 * @param version the version of the package, or null for an imported file
 * @param sizeBytes the size of the file of the model
 * @param imported true for a file the user imported, false for a package
 */
data class VoicePostProcessModelItem(
    val selection: String,
    val name: String,
    val version: Int?,
    val sizeBytes: Long,
    val imported: Boolean,
)

/** What the state of the network provider is, for the post-processing. */
enum class VoicePostProcessRemoteStatus {

    /** The provider may be asked: the dictated text will leave the device. */
    ALLOWED,

    /** The provider is off. */
    PROVIDER_OFF,

    /** The provider is not enabled. */
    PROVIDER_DISABLED,

    /** The keyboard works offline. */
    OFFLINE_ONLY,

    /** The address or the model of the provider is empty. */
    CONFIGURATION_INCOMPLETE,

    /** The rule of the endpoint refuses the address. */
    ENDPOINT_REFUSED,
}

/** Why a file the user chose was not imported. */
enum class VoicePostProcessImportProblem {

    /** The file does not start with the magic of the format. */
    NOT_GGUF,

    /** The guard of the instruct model refuses the file: the engine could not run it, or would stop the process on it. */
    REFUSED,

    /** The file could not be read. */
    READ_FAILED,

    /** The file could not be written into the storage of the application. */
    WRITE_FAILED,

    /** A model with this name is imported already. */
    EXISTS,

    /** The file has no name a model file can take. */
    NAME_INVALID,
}

/**
 * The state of the screen of the post-processing.
 *
 * The state holds the whole choice of the user and everything the screen
 * deduces from it: the models that can be chosen, whether the chosen model is
 * there, and what the provider will do.
 */
data class VoicePostProcessUiState(
    /** The mode the user chose. */
    val mode: VoicePostProcessMode = VoicePostProcessMode.OFF,
    /** The instruction of the user; empty means the built-in one. */
    val prompt: String = "",
    /** The deadline as the settings hold it, in milliseconds. */
    val timeoutMs: Int = TimeoutMs.default,
    /** True when the deadline of the settings lies inside the bounds the product holds. */
    val timeoutHeld: Boolean = true,
    /** The model the user chose: a key of a package, the path of a file, or empty. */
    val localPackageKey: String = "",
    /** The models that can be chosen. */
    val models: List<VoicePostProcessModelItem> = emptyList(),
    /** True when the chosen model is there and can be loaded. */
    val chosenModelAvailable: Boolean = false,
    /** What the network provider will do. */
    val remoteStatus: VoicePostProcessRemoteStatus = VoicePostProcessRemoteStatus.PROVIDER_OFF,
    /** True while the values are written into the settings. */
    val busy: Boolean = false,
    /** True while a file is being imported. */
    val importing: Boolean = false,
    /** The problem of the last import, or null when there was none. */
    val importProblem: VoicePostProcessImportProblem? = null,
    /** The reason of the guard, when the last import was refused. */
    val importRefusal: String? = null,
) {
    /** True when the mode uses the model of the device: the section of the model is shown. */
    val usesLocalModel: Boolean
        get() = mode == VoicePostProcessMode.LOCAL_LLM || mode == VoicePostProcessMode.AUTO

    /** True when the mode may ask the provider: the section of the provider is shown. */
    val usesRemote: Boolean
        get() = mode == VoicePostProcessMode.REMOTE || mode == VoicePostProcessMode.AUTO

    /** True when the mode uses the instruction: the field of the instruction is shown. */
    val usesInstruction: Boolean
        get() = mode != VoicePostProcessMode.OFF && mode != VoicePostProcessMode.RULES

    /** The model the user chose among the models that can be chosen, or null. */
    val chosenModel: VoicePostProcessModelItem? get() = models.firstOrNull { it.selection == localPackageKey }

    /** The least deadline the product holds, in milliseconds. */
    val minTimeoutMs: Int get() = VoicePostProcessPolicy.MIN_TIMEOUT_MS

    /** The most deadline the product holds, in milliseconds. */
    val maxTimeoutMs: Int get() = VoicePostProcessPolicy.MAX_TIMEOUT_MS
}

/**
 * What the network provider will do for the post-processing, told by the rule of
 * the policy: the screen shows the first refusal the engine would report.
 *
 * @param config the settings of the provider, read once
 * @param networkAllowed whether the policy of the network allows a request
 */
fun remoteStatusOf(config: ProviderConfig, networkAllowed: Boolean): VoicePostProcessRemoteStatus =
    when (VoicePostProcessPolicy.remoteRefusalReason(config, networkAllowed)) {
        null -> VoicePostProcessRemoteStatus.ALLOWED
        VoicePostProcessPolicy.REASON_PROVIDER_OFF -> VoicePostProcessRemoteStatus.PROVIDER_OFF
        VoicePostProcessPolicy.REASON_PROVIDER_DISABLED -> VoicePostProcessRemoteStatus.PROVIDER_DISABLED
        VoicePostProcessPolicy.REASON_OFFLINE_ONLY -> VoicePostProcessRemoteStatus.OFFLINE_ONLY
        VoicePostProcessPolicy.REASON_CONFIGURATION_INCOMPLETE -> VoicePostProcessRemoteStatus.CONFIGURATION_INCOMPLETE
        VoicePostProcessPolicy.REASON_ENDPOINT_REFUSED -> VoicePostProcessRemoteStatus.ENDPOINT_REFUSED
        // A reason the screen does not know is shown as a provider that is off.
        else -> VoicePostProcessRemoteStatus.PROVIDER_OFF
    }
