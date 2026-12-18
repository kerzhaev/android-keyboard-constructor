/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.provider

import org.futo.inputmethod.latin.engine.ProviderType

/**
 * The warnings the provider screen can show.
 *
 * They are plain values: the view model decides which ones apply to the current
 * settings and the screen only renders their message.
 */
enum class ProviderWarning {
    /** The keyboard works offline: no request may leave the device. */
    OFFLINE_MODE,

    /** The provider is switched off. */
    PROVIDER_DISABLED,

    /** The type of the provider is "off". */
    TYPE_IS_OFF,

    /** The endpoint is missing. */
    MISSING_ENDPOINT,

    /** The model is missing. */
    MISSING_MODEL,

    /** The endpoint would be refused: it has no host, or it is not https and it is not local. */
    INSECURE_ENDPOINT,

    /** The limit of the context is not usable. */
    INVALID_CONTEXT_LIMIT,

    /** The timeout is not usable. */
    INVALID_TIMEOUT,
    ;

    /**
     * The message of the warning, as the screen shows it.
     *
     * The texts live here, next to the state, so that they can be checked without
     * a device.
     */
    fun message(): String = when (this) {
        OFFLINE_MODE ->
            "The provider does not work in the offline mode: the keyboard sends nothing to the network."
        PROVIDER_DISABLED ->
            "The provider is disabled: it does not work at all."
        TYPE_IS_OFF ->
            "The type of the provider is off: it does not work at all."
        MISSING_ENDPOINT ->
            "The endpoint is missing."
        MISSING_MODEL ->
            "The model is missing."
        INSECURE_ENDPOINT ->
            "The endpoint is refused: it must be an absolute url with a host and with " +
                "https://; a plain http:// is only allowed for a local server " +
                "(localhost, 127.0.0.1, ::1)."
        INVALID_CONTEXT_LIMIT ->
            "The limit of the context must be at least 1 word."
        INVALID_TIMEOUT ->
            "The timeout must be at least 1 millisecond."
    }
}

/**
 * The state of the provider screen.
 *
 * It holds the values the user sees and the values the user typed; the warnings and
 * the usability of the provider are computed by the view model.
 *
 * The API key is the only secret among them: it is never printed, see [toString].
 */
data class ProviderUiState(
    /** The type of the provider, one of the ids of the frozen `ProviderType`. */
    val type: ProviderType = ProviderType.OFF,
    /** The endpoint of the provider, with or without the `/v1` segment. */
    val baseUrl: String = "",
    /** The API key; it is only shown masked. */
    val apiKey: String = "",
    /** The name of the model. */
    val model: String = "",
    /** The number of words of the context that may be sent. */
    val maxContextTokens: Int = 32,
    /** The deadline of a request, in milliseconds. */
    val timeoutMs: Int = 1500,
    /** The switch of the provider. */
    val enabled: Boolean = false,
    /** The master switch of the network of the application. */
    val offlineOnly: Boolean = false,
    /** True while a value is being written. */
    val busy: Boolean = false,
    /** The warnings of the current values. */
    val warnings: List<ProviderWarning> = emptyList(),
    /** True when the provider is able to work with the current values. */
    val usable: Boolean = false,
    /** True when the field of the API key must be masked. */
    val apiKeyMasked: Boolean = true,
) {

    /**
     * The API key never appears in the printed state.
     *
     * The state is printed by the crash reports and by the debug logs: the key must
     * not be part of it.
     */
    override fun toString(): String = "ProviderUiState(" +
        "type=${type.id}, " +
        "baseUrl=$baseUrl, " +
        "apiKey=***, " +
        "model=$model, " +
        "maxContextTokens=$maxContextTokens, " +
        "timeoutMs=$timeoutMs, " +
        "enabled=$enabled, " +
        "offlineOnly=$offlineOnly, " +
        "busy=$busy, " +
        "warnings=$warnings, " +
        "usable=$usable, " +
        "apiKeyMasked=$apiKeyMasked" +
        ")"
}
