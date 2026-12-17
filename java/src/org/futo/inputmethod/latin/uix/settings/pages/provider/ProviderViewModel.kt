/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.provider

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.futo.inputmethod.latin.engine.ProviderSettings
import org.futo.inputmethod.latin.engine.ProviderType
import org.futo.inputmethod.latin.uix.getSetting
import org.futo.inputmethod.latin.uix.setSetting

/**
 * A snapshot of the provider settings, read in one go.
 *
 * The defaults are the ones of the frozen settings, so that the snapshot and the
 * settings never disagree.
 */
data class ProviderSettingsSnapshot(
    val type: String = ProviderSettings.Type.default,
    val baseUrl: String = ProviderSettings.BaseUrl.default,
    val apiKey: String = ProviderSettings.ApiKey.default,
    val model: String = ProviderSettings.Model.default,
    val maxContextTokens: Int = ProviderSettings.MaxContextTokens.default,
    val timeoutMs: Int = ProviderSettings.TimeoutMs.default,
    val enabled: Boolean = ProviderSettings.Enabled.default,
    val offlineOnly: Boolean = ProviderSettings.OfflineOnly.default,
)

/**
 * Reads the provider settings.
 *
 * The seam keeps the view model free of the Android framework, so that its logic
 * can be tested on a plain JVM.
 */
interface ProviderSettingsReader {
    fun read(): ProviderSettingsSnapshot
}

/**
 * Writes the provider settings.
 */
interface ProviderSettingsWriter {
    suspend fun write(snapshot: ProviderSettingsSnapshot)
}

/**
 * The production store: the only place that touches the settings.
 *
 * It reads and writes the frozen keys with `getSetting` and `setSetting`, nothing
 * else. Only the values that changed are written, so that the API key is written
 * once, when the user changes it.
 */
class ContextProviderSettingsStore(
    private val context: Context,
) : ProviderSettingsReader, ProviderSettingsWriter {

    /** The last known values, used to write only what changed. */
    private var lastSnapshot: ProviderSettingsSnapshot? = null

    override fun read(): ProviderSettingsSnapshot {
        val snapshot = ProviderSettingsSnapshot(
            type = context.getSetting(ProviderSettings.Type),
            baseUrl = context.getSetting(ProviderSettings.BaseUrl),
            apiKey = context.getSetting(ProviderSettings.ApiKey),
            model = context.getSetting(ProviderSettings.Model),
            maxContextTokens = context.getSetting(ProviderSettings.MaxContextTokens),
            timeoutMs = context.getSetting(ProviderSettings.TimeoutMs),
            enabled = context.getSetting(ProviderSettings.Enabled),
            offlineOnly = context.getSetting(ProviderSettings.OfflineOnly),
        )
        lastSnapshot = snapshot
        return snapshot
    }

    override suspend fun write(snapshot: ProviderSettingsSnapshot) {
        val previous = lastSnapshot
        if (previous == null) {
            writeAll(snapshot)
        } else {
            if (previous.type != snapshot.type) {
                context.setSetting(ProviderSettings.Type, snapshot.type)
            }
            if (previous.baseUrl != snapshot.baseUrl) {
                context.setSetting(ProviderSettings.BaseUrl, snapshot.baseUrl)
            }
            if (previous.apiKey != snapshot.apiKey) {
                context.setSetting(ProviderSettings.ApiKey, snapshot.apiKey)
            }
            if (previous.model != snapshot.model) {
                context.setSetting(ProviderSettings.Model, snapshot.model)
            }
            if (previous.maxContextTokens != snapshot.maxContextTokens) {
                context.setSetting(ProviderSettings.MaxContextTokens, snapshot.maxContextTokens)
            }
            if (previous.timeoutMs != snapshot.timeoutMs) {
                context.setSetting(ProviderSettings.TimeoutMs, snapshot.timeoutMs)
            }
            if (previous.enabled != snapshot.enabled) {
                context.setSetting(ProviderSettings.Enabled, snapshot.enabled)
            }
            if (previous.offlineOnly != snapshot.offlineOnly) {
                context.setSetting(ProviderSettings.OfflineOnly, snapshot.offlineOnly)
            }
        }
        // The values are only forgotten once they are written: a failed write is
        // written again with the next change.
        lastSnapshot = snapshot
    }

    private suspend fun writeAll(snapshot: ProviderSettingsSnapshot) {
        context.setSetting(ProviderSettings.Type, snapshot.type)
        context.setSetting(ProviderSettings.BaseUrl, snapshot.baseUrl)
        context.setSetting(ProviderSettings.ApiKey, snapshot.apiKey)
        context.setSetting(ProviderSettings.Model, snapshot.model)
        context.setSetting(ProviderSettings.MaxContextTokens, snapshot.maxContextTokens)
        context.setSetting(ProviderSettings.TimeoutMs, snapshot.timeoutMs)
        context.setSetting(ProviderSettings.Enabled, snapshot.enabled)
        context.setSetting(ProviderSettings.OfflineOnly, snapshot.offlineOnly)
    }
}

/**
 * The view model of the provider screen.
 *
 * It holds the state of the screen, decides which warnings are shown, when the
 * provider is able to work and which endpoint may be used. It only talks to the
 * injected reader and writer, so that all of it can be tested on a plain JVM.
 */
class ProviderViewModel(
    private val reader: ProviderSettingsReader,
    private val writer: ProviderSettingsWriter,
) {

    private val _state = MutableStateFlow(ProviderUiState())

    /** The state of the screen. */
    val state: StateFlow<ProviderUiState> = _state.asStateFlow()

    /**
     * Reads the current values and publishes them.
     *
     * It is called when the screen opens, so that the user sees the values that are
     * in the settings.
     */
    suspend fun load() {
        publish(stateOf(reader.read()))
    }

    /** The user picked another type of provider. */
    suspend fun onTypeSelected(type: ProviderType) = update { it.copy(type = type) }

    /** The user typed another endpoint. */
    suspend fun onBaseUrlChanged(baseUrl: String) = update { it.copy(baseUrl = baseUrl) }

    /** The user typed another API key. */
    suspend fun onApiKeyChanged(apiKey: String) = update { it.copy(apiKey = apiKey) }

    /** The user typed another model. */
    suspend fun onModelChanged(model: String) = update { it.copy(model = model) }

    /** The user typed another limit of the context. */
    suspend fun onMaxContextTokensChanged(maxContextTokens: Int) =
        update { it.copy(maxContextTokens = maxContextTokens) }

    /** The user typed another timeout. */
    suspend fun onTimeoutMsChanged(timeoutMs: Int) = update { it.copy(timeoutMs = timeoutMs) }

    /** The user switched the provider on or off. */
    suspend fun onEnabledChanged(enabled: Boolean) = update { it.copy(enabled = enabled) }

    /** The user switched the offline mode on or off. */
    suspend fun onOfflineOnlyChanged(offlineOnly: Boolean) =
        update { it.copy(offlineOnly = offlineOnly) }

    private suspend fun update(transform: (ProviderUiState) -> ProviderUiState) {
        val next = transform(_state.value)
        publish(next)
        _state.update { it.copy(busy = true) }
        try {
            writer.write(snapshotOf(next))
        } finally {
            _state.update { it.copy(busy = false) }
        }
    }

    /** Publishes a state with the warnings and the usability computed by the rules. */
    private fun publish(state: ProviderUiState) {
        _state.value = state.copy(
            warnings = warningsFor(state),
            usable = isUsable(state),
            apiKeyMasked = API_KEY_IS_MASKED,
        )
    }

    companion object {

        /**
         * The API key is never shown in clear: the field of the screen is always
         * masked and there is no button that would unmask it.
         */
        const val API_KEY_IS_MASKED: Boolean = true

        /** The hosts for which a plain HTTP endpoint is allowed: they are local. */
        private val LOOPBACK_HOSTS: Set<String> = setOf("localhost", "127.0.0.1", "::1")

        /**
         * True when the endpoint may be used.
         *
         * HTTPS is allowed anywhere; a plain HTTP only towards a local server,
         * because the API key would travel in clear text otherwise. The `/v1`
         * segment is optional: the endpoint is accepted with and without it.
         */
        fun isEndpointAllowed(url: String): Boolean {
            val trimmed = url.trim()
            if (trimmed.isEmpty()) return false
            return when (schemeOf(trimmed)) {
                "https" -> true
                "http" -> isLoopbackHost(hostOf(trimmed))
                else -> false
            }
        }

        /** True when the host is a local one. */
        fun isLoopbackHost(host: String): Boolean =
            host.trim('[', ']').lowercase() in LOOPBACK_HOSTS

        /**
         * The warnings of these values.
         *
         * The configuration is only checked when the user means to use the provider:
         * a provider that is off does not need an endpoint.
         */
        fun warningsFor(state: ProviderUiState): List<ProviderWarning> {
            val warnings = mutableListOf<ProviderWarning>()
            if (state.offlineOnly) {
                warnings.add(ProviderWarning.OFFLINE_MODE)
            }
            if (!state.enabled) {
                warnings.add(ProviderWarning.PROVIDER_DISABLED)
            }
            if (state.type == ProviderType.OFF) {
                warnings.add(ProviderWarning.TYPE_IS_OFF)
            }
            if (state.enabled && state.type != ProviderType.OFF) {
                if (state.baseUrl.isBlank()) {
                    warnings.add(ProviderWarning.MISSING_ENDPOINT)
                } else if (!isEndpointAllowed(state.baseUrl)) {
                    warnings.add(ProviderWarning.INSECURE_ENDPOINT)
                }
                if (state.model.isBlank()) {
                    warnings.add(ProviderWarning.MISSING_MODEL)
                }
                if (state.maxContextTokens <= 0) {
                    warnings.add(ProviderWarning.INVALID_CONTEXT_LIMIT)
                }
                if (state.timeoutMs <= 0) {
                    warnings.add(ProviderWarning.INVALID_TIMEOUT)
                }
            }
            return warnings
        }

        /**
         * True when the provider is able to work with these values.
         *
         * A disabled provider, the offline mode, a type that is off and a refused
         * endpoint all mean that the provider does not work at all.
         */
        fun isUsable(state: ProviderUiState): Boolean {
            if (state.offlineOnly) return false
            if (!state.enabled) return false
            if (state.type == ProviderType.OFF) return false
            if (state.baseUrl.isBlank()) return false
            if (!isEndpointAllowed(state.baseUrl)) return false
            if (state.model.isBlank()) return false
            if (state.maxContextTokens <= 0) return false
            if (state.timeoutMs <= 0) return false
            return true
        }

        /** The values of the screen, as they are stored in the settings. */
        fun snapshotOf(state: ProviderUiState): ProviderSettingsSnapshot =
            ProviderSettingsSnapshot(
                type = state.type.id,
                baseUrl = state.baseUrl,
                apiKey = state.apiKey,
                model = state.model,
                maxContextTokens = state.maxContextTokens,
                timeoutMs = state.timeoutMs,
                enabled = state.enabled,
                offlineOnly = state.offlineOnly,
            )

        /** The state of the screen, as it is built from the stored values. */
        fun stateOf(snapshot: ProviderSettingsSnapshot): ProviderUiState = ProviderUiState(
            type = ProviderType.from(snapshot.type),
            baseUrl = snapshot.baseUrl,
            apiKey = snapshot.apiKey,
            model = snapshot.model,
            maxContextTokens = snapshot.maxContextTokens,
            timeoutMs = snapshot.timeoutMs,
            enabled = snapshot.enabled,
            offlineOnly = snapshot.offlineOnly,
        )

        /** The scheme of the url, in lower case, or null when there is none. */
        private fun schemeOf(url: String): String? {
            val index = url.indexOf("://")
            if (index <= 0) return null
            return url.substring(0, index).lowercase()
        }

        /** The host of the url, in lower case and without the brackets of an IPv6 literal. */
        private fun hostOf(url: String): String {
            val afterScheme = url.substringAfter("://", url)
            val authority = afterScheme.substringBefore('/')
                .substringBefore('?')
                .substringBefore('#')
            val hostAndPort = authority.substringAfterLast('@')
            return if (hostAndPort.startsWith("[")) {
                val closing = hostAndPort.indexOf(']')
                if (closing < 0) hostAndPort else hostAndPort.substring(0, closing + 1)
            } else {
                hostAndPort.substringBefore(':')
            }
        }
    }
}
