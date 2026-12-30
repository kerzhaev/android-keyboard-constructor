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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.futo.inputmethod.latin.engine.OfflineSwitchPublisher
import org.futo.inputmethod.latin.engine.ProviderSettings
import org.futo.inputmethod.latin.engine.ProviderType
import org.futo.inputmethod.latin.engine.provider.ProviderEndpoint
import org.futo.inputmethod.latin.engine.provider.ProviderHttpClient
import org.futo.inputmethod.latin.engine.provider.ProviderHttpRequest
import org.futo.inputmethod.latin.engine.provider.ProviderHttpTransport
import org.futo.inputmethod.latin.network.OfflineGuard
import org.futo.inputmethod.latin.network.OfflineOnlyNetworkPolicy
import org.futo.inputmethod.latin.uix.SettingsKey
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
) {

    /**
     * The API key never appears in the printed snapshot.
     *
     * The generated `toString()` of a data class prints every field: the key
     * would end up in a crash report or in a log line. The snapshot prints the
     * key masked, like the state of the screen does.
     */
    override fun toString(): String = "ProviderSettingsSnapshot(" +
        "type=$type, " +
        "baseUrl=$baseUrl, " +
        "apiKey=***, " +
        "model=$model, " +
        "maxContextTokens=$maxContextTokens, " +
        "timeoutMs=$timeoutMs, " +
        "enabled=$enabled, " +
        "offlineOnly=$offlineOnly" +
        ")"
}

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
 * The place where the values of the provider settings really live.
 *
 * The production implementation writes to the datastore of the application; the
 * tests use a map, so that the rule of the writes can be checked on a plain JVM,
 * without Android.
 */
interface ProviderSettingsBackend {

    /** The value of [key], or its default when it was never written. */
    fun <T> get(key: SettingsKey<T>): T

    /** Writes [value] into [key]. */
    suspend fun <T> set(key: SettingsKey<T>, value: T)
}

/**
 * The production backend: the datastore of the application.
 *
 * It reads and writes the frozen keys with `getSetting` and `setSetting`,
 * nothing else, and it publishes the state of the master switch of the network.
 *
 * The setting of the offline mode IS the master switch of the network: the code
 * that opens a connection has no Context and cannot read the settings itself, so
 * the state is published here for the whole process - in the one place where the
 * setting is written and in the one place where it is read. The published state
 * therefore follows the stored value at once and never goes stale.
 *
 * The storage is injected, so that the rules can be checked on a plain JVM: the
 * production storage is the datastore of the application, the storage of the
 * tests is a map.
 */
class ContextProviderSettingsBackend(
    private val storage: ProviderSettingsBackend,
) : ProviderSettingsBackend {

    /** The backend of the datastore of the application. */
    constructor(context: Context) : this(DatastoreStorage(context))

    override fun <T> get(key: SettingsKey<T>): T {
        val value = storage.get(key)
        // The settings are read: the published state follows the stored value.
        publishNetworkState(key, value)
        return value
    }

    override suspend fun <T> set(key: SettingsKey<T>, value: T) {
        storage.set(key, value)
        // The value reached the datastore: the state of the switch is published
        // at the moment the setting is written.
        publishNetworkState(key, value)
    }

    /**
     * Publishes the state of the master switch of the network.
     *
     * Only the setting of the offline mode touches the state of the network: the
     * other keys of the provider say nothing about the network.
     */
    private fun publishNetworkState(key: SettingsKey<*>, value: Any?) {
        if (key != ProviderSettings.OfflineOnly) return
        if (value !is Boolean) return
        // The publication goes through the publisher: it is the only writer of the state
        // of the master switch of the process.
        OfflineSwitchPublisher.publishValue(value)
    }

    /**
     * The datastore of the application: where the values of the provider
     * settings really live.
     */
    private class DatastoreStorage(
        private val context: Context,
    ) : ProviderSettingsBackend {

        override fun <T> get(key: SettingsKey<T>): T = context.getSetting(key)

        override suspend fun <T> set(key: SettingsKey<T>, value: T) =
            context.setSetting(key, value)
    }
}

/**
 * The production store: the only place that touches the settings.
 *
 * It reads and writes the frozen keys, nothing else. Only the values that changed
 * are written, so that the API key is written once, when the user changes it.
 */
class ContextProviderSettingsStore(
    private val backend: ProviderSettingsBackend,
) : ProviderSettingsReader, ProviderSettingsWriter {

    /** The last known values, used to write only what changed. */
    private var lastSnapshot: ProviderSettingsSnapshot? = null

    override fun read(): ProviderSettingsSnapshot {
        val snapshot = ProviderSettingsSnapshot(
            type = backend.get(ProviderSettings.Type),
            baseUrl = backend.get(ProviderSettings.BaseUrl),
            apiKey = backend.get(ProviderSettings.ApiKey),
            model = backend.get(ProviderSettings.Model),
            maxContextTokens = backend.get(ProviderSettings.MaxContextTokens),
            timeoutMs = backend.get(ProviderSettings.TimeoutMs),
            enabled = backend.get(ProviderSettings.Enabled),
            offlineOnly = backend.get(ProviderSettings.OfflineOnly),
        )
        lastSnapshot = snapshot
        return snapshot
    }

    override suspend fun write(snapshot: ProviderSettingsSnapshot) {
        // The first write compares with the values that are stored, so that only
        // the values that really changed are written.
        val previous = lastSnapshot ?: read()
        if (previous.type != snapshot.type) {
            backend.set(ProviderSettings.Type, snapshot.type)
        }
        if (previous.baseUrl != snapshot.baseUrl) {
            backend.set(ProviderSettings.BaseUrl, snapshot.baseUrl)
        }
        if (previous.apiKey != snapshot.apiKey) {
            backend.set(ProviderSettings.ApiKey, snapshot.apiKey)
        }
        if (previous.model != snapshot.model) {
            backend.set(ProviderSettings.Model, snapshot.model)
        }
        if (previous.maxContextTokens != snapshot.maxContextTokens) {
            backend.set(ProviderSettings.MaxContextTokens, snapshot.maxContextTokens)
        }
        if (previous.timeoutMs != snapshot.timeoutMs) {
            backend.set(ProviderSettings.TimeoutMs, snapshot.timeoutMs)
        }
        if (previous.enabled != snapshot.enabled) {
            backend.set(ProviderSettings.Enabled, snapshot.enabled)
        }
        if (previous.offlineOnly != snapshot.offlineOnly) {
            backend.set(ProviderSettings.OfflineOnly, snapshot.offlineOnly)
        }
        // The values are only forgotten once they are written: a failed write is
        // written again with the next change.
        lastSnapshot = snapshot
    }
}

/**
 * Starts the write of a value of the screen.
 *
 * The coroutine starts UNDISPATCHED: its body runs right away, in the handler of
 * the user, until the first real suspension - that is, until the write has
 * reached the datastore.
 *
 * The scope that carries the write must NOT be the scope of the composition: the
 * datastore applies the transformation in the context of the caller, so a write
 * whose caller was cancelled before the transformation ran is lost. The writes of
 * the provider therefore run in the scope of the PROCESS, which is never
 * cancelled - see [ProviderSettingsWrites]. The scope of the composition is still
 * the right one for the reads: a lost read is harmless, the value is read again
 * the next time the screen is opened.
 */
fun CoroutineScope.launchProviderWrite(block: suspend () -> Unit): Job =
    launch(start = CoroutineStart.UNDISPATCHED) { block() }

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

    /**
     * Tests connectivity to the configured endpoint with a lightweight GET `/models` request.
     *
     * Respects `offline_only` and [ProviderEndpoint.isAllowed]; the API key is only sent in
     * the `Authorization` header and never appears in the returned status detail.
     */
    suspend fun testConnection(
        transport: ProviderHttpTransport = ProviderHttpClient.defaultTransport,
    ) {
        val current = _state.value
        if (current.offlineOnly || !OfflineGuard.isAllowed(OfflineOnlyNetworkPolicy { current.offlineOnly })) {
            _state.update {
                it.copy(
                    connectionTestResult = ProviderConnectionTestResult.Failed(
                        ProviderConnectionFailureKind.OFFLINE,
                    ),
                )
            }
            return
        }
        val baseUrl = current.baseUrl.trim()
        if (baseUrl.isBlank() || !isEndpointAllowed(baseUrl)) {
            _state.update {
                it.copy(
                    connectionTestResult = ProviderConnectionTestResult.Failed(
                        ProviderConnectionFailureKind.INVALID_ENDPOINT,
                    ),
                )
            }
            return
        }
        val timeout = current.timeoutMs.coerceIn(500, MAX_TIMEOUT_MS)
        val url = ProviderEndpoint.v1Url(baseUrl) + "/models"
        val headers = buildMap {
            put("Accept", "application/json")
            if (current.apiKey.isNotBlank()) {
                put("Authorization", "Bearer ${current.apiKey}")
            }
        }
        _state.update { it.copy(connectionTestResult = ProviderConnectionTestResult.Testing) }
        val outcome = try {
            val response = withContext(Dispatchers.IO) {
                runInterruptible {
                    transport.execute(
                        ProviderHttpRequest(
                            url = url,
                            method = "GET",
                            headers = headers,
                            body = "",
                            timeoutMs = timeout,
                        ),
                    )
                }
            }
            if (response.isSuccessful) {
                ProviderConnectionTestResult.Ok
            } else {
                ProviderConnectionTestResult.Failed(
                    ProviderConnectionFailureKind.HTTP_ERROR,
                    httpStatus = response.statusCode,
                )
            }
        } catch (e: Exception) {
            ProviderConnectionTestResult.Failed(ProviderConnectionFailureKind.TRANSPORT_ERROR)
        }
        _state.update { it.copy(connectionTestResult = outcome) }
    }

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

        /**
         * True when the endpoint may be used.
         *
         * The rule lives in [ProviderEndpoint], the only implementation of it: the
         * screen and the engine cannot disagree.
         */
        fun isEndpointAllowed(url: String): Boolean = ProviderEndpoint.isAllowed(url)

        /** True when the host is a local one. */
        fun isLoopbackHost(host: String): Boolean = ProviderEndpoint.isLoopbackHost(host)

        /**
         * The warnings of these values.
         *
         * The validity of the configuration does not depend on the switch of the
         * provider: the warnings of the endpoint are computed always, so that the
         * user sees the problem of what he typed before he switches the provider
         * on. The fact that the provider does not work is reported apart, by
         * [ProviderWarning.PROVIDER_DISABLED] and its neighbours.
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
            if (state.timeoutMs <= 0 || state.timeoutMs > MAX_TIMEOUT_MS) {
                warnings.add(ProviderWarning.INVALID_TIMEOUT)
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
            if (state.timeoutMs <= 0 || state.timeoutMs > MAX_TIMEOUT_MS) return false
            return true
        }

        /** Upper bound on suggestion-request timeout so a dead server cannot stall typing. */
        const val MAX_TIMEOUT_MS: Int = 5_000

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
    }
}
