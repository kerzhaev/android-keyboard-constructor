/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.asr

/**
 * Where the speech is recognized: on the device or on a server of the user.
 */
enum class AsrMode { LOCAL, SERVER }

/**
 * The choice of the user for the voice input.
 *
 * The layer never reads the settings: the caller builds the selection and hands it over.
 * A local selection without a package key means the built in Whisper model, exactly as
 * before this layer existed, therefore the voice input keeps working when the layer is
 * not configured at all.
 */
data class AsrSelection(
    val mode: AsrMode = AsrMode.LOCAL,
    val localPackageKey: String? = null,
    val server: AsrServerConfig? = null,
)

/**
 * What the voice input must use now.
 *
 * [localPackageKey] is null when the built in Whisper model is used and [server] is null
 * when the speech is not recognized on a server. [usedFallback] tells that the choice of
 * the user could not be honoured and that the local path was taken instead, [reason] says
 * why.
 */
data class AsrResolution(
    val mode: AsrMode,
    val localPackageKey: String?,
    val server: AsrServerConfig?,
    val usedFallback: Boolean,
    val reason: String?,
) {

    /**
     * The key of the user never appears in the printed resolution.
     *
     * The generated `toString()` of a data class prints every field: the key of the
     * user would end up in a crash report or in a log line. The configuration of the
     * server prints the key masked, therefore the resolution prints it masked too.
     */
    override fun toString(): String = "AsrResolution(" +
        "mode=$mode, " +
        "localPackageKey=$localPackageKey, " +
        "server=$server, " +
        "usedFallback=$usedFallback, " +
        "reason=$reason" +
        ")"
}

/**
 * The layer that chooses the backend of the voice input.
 *
 * A provider never throws at the caller: a server that does not answer degrades to the
 * local path, so that the voice input of the keyboard keeps working.
 */
interface AsrProvider {
    val id: String
    val requiresNetwork: Boolean
    suspend fun resolve(selection: AsrSelection): AsrResolution
}
