/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.provider

import org.futo.inputmethod.latin.R
import org.futo.inputmethod.latin.engine.ProviderType

/**
 * The warnings the provider screen can show.
 *
 * They are plain values: the view model decides which ones apply to the current
 * settings and the screen only renders their text, which is a resource of the
 * application.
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
     * The text of the warning, as the screen shows it.
     *
     * The text is a RESOURCE of the application: the class holds the ID of the
     * resource and never the text itself, so that the user reads the warning in
     * the language of the device.
     */
    fun resource(): Int = when (this) {
        OFFLINE_MODE -> R.string.provider_warning_offline_mode
        PROVIDER_DISABLED -> R.string.provider_warning_provider_disabled
        TYPE_IS_OFF -> R.string.provider_warning_type_is_off
        MISSING_ENDPOINT -> R.string.provider_warning_missing_endpoint
        MISSING_MODEL -> R.string.provider_warning_missing_model
        INSECURE_ENDPOINT -> R.string.provider_warning_insecure_endpoint
        INVALID_CONTEXT_LIMIT -> R.string.provider_warning_invalid_context_limit
        INVALID_TIMEOUT -> R.string.provider_warning_invalid_timeout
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
    /** Outcome of the latest manual connection test, or null if not run yet. */
    val connectionTestResult: ProviderConnectionTestResult? = null,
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
        "apiKeyMasked=$apiKeyMasked, " +
        "connectionTestResult=$connectionTestResult" +
        ")"
}

/** Reason a manual connection check failed, mapped to localized string resources. */
enum class ProviderConnectionFailureKind {
    OFFLINE,
    INVALID_ENDPOINT,
    HTTP_ERROR,
    TRANSPORT_ERROR,
    ;

    fun resource(): Int = when (this) {
        OFFLINE -> R.string.provider_warning_offline_mode
        INVALID_ENDPOINT -> R.string.provider_warning_insecure_endpoint
        HTTP_ERROR -> R.string.provider_settings_test_connection_failed
        TRANSPORT_ERROR -> R.string.provider_settings_test_connection_network_error
    }
}

/** Result of a manual connection check initiated from the provider screen. */
sealed class ProviderConnectionTestResult {
    data object Testing : ProviderConnectionTestResult()
    data object Ok : ProviderConnectionTestResult()
    data class Failed(
        val kind: ProviderConnectionFailureKind,
        val httpStatus: Int? = null,
    ) : ProviderConnectionTestResult()
}
