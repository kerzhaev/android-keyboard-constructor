/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.voiceinput

import org.futo.inputmethod.latin.engine.ProviderSettings
import org.futo.inputmethod.latin.engine.asr.AsrMode

/**
 * An ASR model package that is installed and that the user may choose.
 *
 * [key] is the key of the package in the private storage of the application:
 * it is the value that the setting of the local package carries and exactly
 * the key that the layer of the voice input expects.
 */
data class AsrPackageItem(
    /** The key of the package in the storage: the name and the version. */
    val key: String,
    /** The name of the package, the name of its manifest. */
    val name: String,
    /** The version of the package. */
    val version: Int,
)

/**
 * The warnings of the screen of the choice of the ASR model.
 *
 * Every warning tells that the choice of the user cannot be honoured as it is:
 * the layer of the voice input falls back to the model on the device.
 */
enum class AsrWarning {

    /**
     * The keyboard works offline: the server cannot be used.
     *
     * The master switch of the network forbids every request, therefore the
     * server of the user is never asked and the model on the device is used.
     */
    OFFLINE_SERVER,

    /** The server is not configured completely: the endpoint or the model is missing. */
    SERVER_INCOMPLETE,

    /** The endpoint of the server is refused by the rule of the endpoint. */
    SERVER_ENDPOINT_REFUSED,

    /** The chosen model package is not installed: the built in model is used instead. */
    LOCAL_PACKAGE_MISSING,
}

/**
 * The state of the screen of the choice of the ASR model.
 *
 * The state holds the whole choice of the user: the mode of the recognition, the
 * model package that is selected on the device, the fields of the server and the
 * packages that are installed.
 */
data class AsrUiState(
    /** Where the speech is recognized: on the device or on the server of the user. */
    val mode: AsrMode = AsrMode.LOCAL,
    /** The key of the selected model package, null when the built in model is used. */
    val localPackageKey: String? = null,
    /** The ASR packages that are installed in the private storage of the application. */
    val installedPackages: List<AsrPackageItem> = emptyList(),
    /** The endpoint of the server of the user. */
    val serverBaseUrl: String = "",
    /** The key of the user of the server. */
    val serverApiKey: String = "",
    /** The model of the server of the user. */
    val serverModel: String = "",
    /** The deadline of the check of the server of the user, in milliseconds. */
    val serverTimeoutMs: Int = ProviderSettings.AsrServerTimeoutMs.default,
    /** True when the field of the key is masked: it always is. */
    val apiKeyMasked: Boolean = true,
    /** True when the keyboard works offline: the server cannot be used then. */
    val offlineOnly: Boolean = false,
    /**
     * True when the server of the user answered the check of the server.
     *
     * The answer is the answer of the check of the engine: the screen never
     * guesses it. It is false when the server did not answer, and also when the
     * server was never asked: the model on the device is chosen, or the server
     * is not configured completely.
     */
    val serverRecognitionConnected: Boolean = false,
    /** The warnings of the choice that cannot be honoured. */
    val warnings: List<AsrWarning> = emptyList(),
    /** True while a value is written into the settings. */
    val busy: Boolean = false,
) {

    /**
     * The key of the user never appears in the printed state.
     *
     * The generated `toString()` of a data class prints every field: the key
     * would end up in a crash report or in a log line. The state prints the key
     * masked, exactly like the screen shows it.
     */
    override fun toString(): String = "AsrUiState(" +
        "mode=$mode, " +
        "localPackageKey=$localPackageKey, " +
        "installedPackages=${installedPackages.size}, " +
        "serverBaseUrl=$serverBaseUrl, " +
        "serverApiKey=***, " +
        "serverModel=$serverModel, " +
        "serverTimeoutMs=$serverTimeoutMs, " +
        "apiKeyMasked=$apiKeyMasked, " +
        "offlineOnly=$offlineOnly, " +
        "serverRecognitionConnected=$serverRecognitionConnected, " +
        "warnings=$warnings, " +
        "busy=$busy" +
        ")"
}

/**
 * The tip that the screen of the choice of the ASR model draws.
 *
 * The tip is a PURE function of the state of the screen: the screen draws what the
 * state says and it keeps no second copy of the condition. The condition that tells
 * whether the server of the user answered lives in the state only, in
 * [serverNotConnectedTipRes] and in [serverConnectedTipRes].
 *
 * The tip is null in the local mode: the server of the user is not even mentioned.
 */
fun AsrUiState.tipRes(): Int? =
    serverNotConnectedTipRes ?: serverConnectedTipRes
