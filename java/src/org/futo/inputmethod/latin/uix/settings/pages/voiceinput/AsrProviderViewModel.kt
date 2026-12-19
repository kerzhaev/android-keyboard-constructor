/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.voiceinput

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.futo.inputmethod.latin.BuildConfig
import org.futo.inputmethod.latin.R
import org.futo.inputmethod.latin.engine.ModelPackagePurpose
import org.futo.inputmethod.latin.engine.ProviderSettings
import org.futo.inputmethod.latin.engine.asr.AsrMode
import org.futo.inputmethod.latin.engine.asr.AsrServerClient
import org.futo.inputmethod.latin.engine.asr.AsrServerConfig
import org.futo.inputmethod.latin.engine.asr.AsrServerOutcome
import org.futo.inputmethod.latin.engine.models.ModelPackage
import org.futo.inputmethod.latin.engine.models.ModelPackageDownloader
import org.futo.inputmethod.latin.engine.models.isCompatibleWithAppVersion
import org.futo.inputmethod.latin.engine.purpose
import org.futo.inputmethod.latin.engine.provider.ProviderEndpoint
import org.futo.inputmethod.latin.uix.SettingsKey
import org.futo.inputmethod.latin.uix.getSetting
import org.futo.inputmethod.latin.uix.setSetting

/**
 * The keys of the settings of the choice of the ASR model of the voice input.
 *
 * The keys are NOT declared here: they live in the frozen object
 * [ProviderSettings], the only place of the tree where a key of the
 * constructor is declared. The names below are only the names of the screen.
 *
 * The names are the ones of the contract of this task:
 *
 *  - `asr_mode`: the mode of the recognition, "local" or "server";
 *  - `asr_local_package_key`: the key of the model package on the device;
 *  - `asr_server_base_url`: the endpoint of the server of the user;
 *  - `asr_server_api_key`: the key of the user of the server;
 *  - `asr_server_model`: the model of the server of the user.
 */
object AsrSettings {

    /** The mode of the recognition: "local" or "server". */
    val Mode = ProviderSettings.AsrMode

    /** The key of the model package on the device, empty when the built in model is used. */
    val LocalPackageKey = ProviderSettings.AsrLocalPackageKey

    /** The endpoint of the server of the user. */
    val ServerBaseUrl = ProviderSettings.AsrServerBaseUrl

    /** The key of the user of the server. */
    val ServerApiKey = ProviderSettings.AsrServerApiKey

    /** The model of the server of the user. */
    val ServerModel = ProviderSettings.AsrServerModel

    /** The deadline of the recognition on the server of the user, in milliseconds. */
    val ServerTimeoutMs = ProviderSettings.AsrServerTimeoutMs
}

/**
 * A snapshot of the choice of the ASR model, read in one go.
 *
 * The defaults are the defaults of the keys, so that the snapshot and the
 * settings never disagree.
 */
data class AsrSettingsSnapshot(
    val mode: String = AsrSettings.Mode.default,
    val localPackageKey: String = AsrSettings.LocalPackageKey.default,
    val serverBaseUrl: String = AsrSettings.ServerBaseUrl.default,
    val serverApiKey: String = AsrSettings.ServerApiKey.default,
    val serverModel: String = AsrSettings.ServerModel.default,
    val serverTimeoutMs: Int = AsrSettings.ServerTimeoutMs.default,
    val offlineOnly: Boolean = ProviderSettings.OfflineOnly.default,
) {

    /**
     * The key of the user never appears in the printed snapshot.
     *
     * The generated `toString()` of a data class prints every field: the key
     * would end up in a crash report or in a log line. The snapshot prints the
     * key masked, like the state of the screen does.
     */
    override fun toString(): String = "AsrSettingsSnapshot(" +
        "mode=$mode, " +
        "localPackageKey=$localPackageKey, " +
        "serverBaseUrl=$serverBaseUrl, " +
        "serverApiKey=***, " +
        "serverModel=$serverModel, " +
        "serverTimeoutMs=$serverTimeoutMs, " +
        "offlineOnly=$offlineOnly" +
        ")"
}

/**
 * Reads the choice of the ASR model.
 */
interface AsrSettingsReader {

    /** The values that are in the settings right now. */
    fun read(): AsrSettingsSnapshot
}

/**
 * Writes the choice of the ASR model.
 */
interface AsrSettingsWriter {

    /** Writes the values that changed. */
    suspend fun write(snapshot: AsrSettingsSnapshot)
}

/**
 * The place where the values of the choice of the ASR model really live.
 *
 * The production implementation writes to the datastore of the application; the
 * tests use a map, so that the rule of the writes can be checked on a plain JVM,
 * without Android.
 */
interface AsrSettingsBackend {

    /** The value of [key], or its default when it was never written. */
    fun <T> get(key: SettingsKey<T>): T

    /** Writes [value] into [key]. */
    suspend fun <T> set(key: SettingsKey<T>, value: T)
}

/**
 * The production backend: the datastore of the application.
 *
 * It reads and writes the keys of the choice of the ASR model with
 * `getSetting` and `setSetting`, nothing else. The master switch of the
 * network is only read: the screen shows the warning of the offline mode, it
 * never writes the switch of the application.
 */
class ContextAsrSettingsBackend(
    private val context: Context,
) : AsrSettingsBackend {

    override fun <T> get(key: SettingsKey<T>): T = context.getSetting(key)

    override suspend fun <T> set(key: SettingsKey<T>, value: T) = context.setSetting(key, value)
}

/**
 * The production store: the only place that touches the settings.
 *
 * It reads and writes the keys of this screen, nothing else. Only the values
 * that changed are written, so that the key of the user is written once, when
 * the user changes it.
 */
class AsrSettingsStore(
    private val backend: AsrSettingsBackend,
) : AsrSettingsReader, AsrSettingsWriter {

    /** The last known values, used to write only what changed. */
    private var lastSnapshot: AsrSettingsSnapshot? = null

    override fun read(): AsrSettingsSnapshot {
        val snapshot = AsrSettingsSnapshot(
            mode = backend.get(AsrSettings.Mode),
            localPackageKey = backend.get(AsrSettings.LocalPackageKey),
            serverBaseUrl = backend.get(AsrSettings.ServerBaseUrl),
            serverApiKey = backend.get(AsrSettings.ServerApiKey),
            serverModel = backend.get(AsrSettings.ServerModel),
            serverTimeoutMs = backend.get(AsrSettings.ServerTimeoutMs),
            offlineOnly = backend.get(ProviderSettings.OfflineOnly),
        )
        lastSnapshot = snapshot
        return snapshot
    }

    override suspend fun write(snapshot: AsrSettingsSnapshot) {
        // The first write compares with the values that are stored, so that only
        // the values that really changed are written.
        val previous = lastSnapshot ?: read()
        if (previous.mode != snapshot.mode) {
            backend.set(AsrSettings.Mode, snapshot.mode)
        }
        if (previous.localPackageKey != snapshot.localPackageKey) {
            backend.set(AsrSettings.LocalPackageKey, snapshot.localPackageKey)
        }
        if (previous.serverBaseUrl != snapshot.serverBaseUrl) {
            backend.set(AsrSettings.ServerBaseUrl, snapshot.serverBaseUrl)
        }
        if (previous.serverApiKey != snapshot.serverApiKey) {
            backend.set(AsrSettings.ServerApiKey, snapshot.serverApiKey)
        }
        if (previous.serverModel != snapshot.serverModel) {
            backend.set(AsrSettings.ServerModel, snapshot.serverModel)
        }
        // The deadline of the server of the user is written like the other values
        // of the server: only when it really changed.
        if (previous.serverTimeoutMs != snapshot.serverTimeoutMs) {
            backend.set(AsrSettings.ServerTimeoutMs, snapshot.serverTimeoutMs)
        }
        // The master switch of the network is NOT written here: the screen of the
        // choice of the ASR model only shows the warning of the offline mode.
        // The values are only forgotten once they are written: a failed write is
        // written again with the next change.
        lastSnapshot = snapshot
    }
}

/**
 * The seam that gives the ASR packages that are installed.
 */
interface AsrPackageSource {

    /** The ASR packages that are installed in the private storage of the application. */
    fun installed(): List<AsrPackageItem>
}

/**
 * The production source: the machinery of the model packages of the constructor.
 *
 * The list comes from the downloader of the packages, the same API that the
 * catalog of the models uses: there is no second implementation of the storage
 * of the packages and no second reader of the manifests. Only the packages that
 * declare the feature of the ASR are returned, exactly like the layer of the
 * voice input accepts them.
 */
class DownloaderAsrPackageSource(
    private val downloader: ModelPackageDownloader,
    /**
     * The packages of the storage of the application.
     *
     * The downloader is the source in the product; the seam exists for the tests,
     * that build the list of the packages themselves.
     */
    private val packages: () -> List<ModelPackage> = { downloader.installedPackages() },
) : AsrPackageSource {

    /**
     * The packages of the speech that the user may choose.
     *
     * The purpose of the package decides: only a package of the speech is offered. A
     * package of the language model of the keyboard, a package of an undefined purpose
     * and a package of a contradictory purpose are offered nowhere.
     *
     * The version of the application decides too: a package that needs a newer version
     * of the application is never used.
     *
     * The name of the package decides nothing: two packages of different purposes may
     * carry the same name, therefore only the purpose tells them apart.
     */
    override fun installed(): List<AsrPackageItem> = packages()
        .filter { it.installed && it.manifest.purpose() == ModelPackagePurpose.ASR }
        .filter { isCompatibleWithAppVersion(it.manifest, BuildConfig.VERSION_CODE) }
        .map {
            AsrPackageItem(
                key = downloader.packageKey(it.manifest),
                name = it.manifest.name,
                version = it.manifest.version,
            )
        }
}

/**
 * The seam that asks the server of the user whether it answers.
 *
 * The production implementation asks the engine of the product
 * ([AsrServerClient.probe]); the tests use a fake, therefore they run on a plain
 * JVM and they never touch the network.
 *
 * The seam answers one question: did the server of the user answer? The reason of a
 * failure is not shown to the user: the screen shows that the server did not answer.
 */
interface AsrServerProbe {

    /** True when the server of the user answered the check of the server. */
    suspend fun answered(config: AsrServerConfig): Boolean

    companion object {

        /**
         * The check that asks nobody: the server of the user did not answer.
         *
         * It is the default of the view model, so that a caller that does not know
         * the server of the user never triggers a network call. The screen of the
         * product injects the check of the engine.
         */
        val NONE: AsrServerProbe = object : AsrServerProbe {
            override suspend fun answered(config: AsrServerConfig): Boolean = false
        }
    }
}

/**
 * The production check of the server of the user: it asks the engine of the product.
 *
 * The engine holds the rule of the endpoint, the policy of the network and the
 * deadline of the request: the screen asks the engine and does not decide on its own.
 */
class ClientAsrServerProbe(
    private val client: AsrServerClient = AsrServerClient(),
) : AsrServerProbe {

    override suspend fun answered(config: AsrServerConfig): Boolean =
        client.probe(config) is AsrServerOutcome.Usable
}

/**
 * The scope that carries the writes of the settings of the choice of the ASR model.
 *
 * The scope of the composition of a screen is cancelled when the screen leaves the
 * composition, and the datastore of the application applies a write IN THE CONTEXT
 * OF THE CALLER: a write that runs in a cancelled scope is lost. The writes of
 * this screen therefore run in the scope of the PROCESS, exactly like the writes
 * of the settings of the provider do.
 */
object AsrProviderWrites {

    /** The scope of the writes: it lives as long as the process. */
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Starts a write of the settings of the choice of the ASR model. */
    fun launch(block: suspend () -> Unit): Job = scope.launch(start = CoroutineStart.UNDISPATCHED) { block() }
}

/**
 * The view model of the screen of the choice of the ASR model.
 *
 * It holds the state of the screen and decides which warnings are shown. It only
 * talks to the injected reader, writer and package source, so that all of it can
 * be tested on a plain JVM.
 *
 * The key of the user never reaches a log: the state and the snapshot mask it and
 * no logger is used here at all.
 */
class AsrProviderViewModel(
    private val reader: AsrSettingsReader,
    private val writer: AsrSettingsWriter,
    private val packages: AsrPackageSource,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val probe: AsrServerProbe = AsrServerProbe.NONE,
    private val quietPeriodMs: Long = SERVER_CHECK_QUIET_PERIOD_MS,
) {

    private val _state = MutableStateFlow(AsrUiState())

    /** The state of the screen. */
    val state: StateFlow<AsrUiState> = _state.asStateFlow()

    /**
     * The check of the server of the user that is pending, if any.
     *
     * There is at most one pending check: the field of the screen reports every
     * keystroke and the checks are merged, therefore a new change of the
     * configuration cancels the check that is waiting.
     */
    private var pendingServerCheck: Job? = null

    /**
     * Reads the current values and publishes them.
     *
     * It is called when the screen opens, so that the user sees the values that
     * are in the settings and the packages that are installed right now.
     */
    suspend fun load() {
        val installed = withContext(dispatcher) { packages.installed() }
        publish(stateOf(reader.read()).copy(installedPackages = installed))
        // The screen opens: the check of the server of the user is asked now and
        // its answer belongs to the state of the screen.
        awaitServerAnswer()
    }

    /** The user chose another mode of the recognition. */
    suspend fun onModeSelected(mode: AsrMode) {
        update { it.copy(mode = mode) }
        // The check that is pending describes the previous mode: the check of the
        // new mode supersedes it.
        cancelPendingServerCheck()
        // The mode of the server of the user is the only one that asks the server:
        // the check is asked again, the answer of the previous mode is over.
        awaitServerAnswer()
    }

    /** The user chose another model package on the device. */
    suspend fun onLocalPackageSelected(key: String?) = update { it.copy(localPackageKey = key) }

    /**
     * The user typed another endpoint of the server.
     *
     * The check of the server is asked again: the answer of the previous
     * configuration of the server is over.
     */
    suspend fun onServerBaseUrlChanged(baseUrl: String) {
        update { it.withNewServerConfiguration(baseUrl = baseUrl) }
        scheduleServerCheck()
    }

    /**
     * The user typed another key of the server.
     *
     * The check of the server is asked again: the answer of the previous
     * configuration of the server is over.
     */
    suspend fun onServerApiKeyChanged(apiKey: String) {
        update { it.withNewServerConfiguration(apiKey = apiKey) }
        scheduleServerCheck()
    }

    /**
     * The user typed another model of the server.
     *
     * The check of the server is asked again: the answer of the previous
     * configuration of the server is over.
     */
    suspend fun onServerModelChanged(model: String) {
        update { it.withNewServerConfiguration(model = model) }
        scheduleServerCheck()
    }

    private suspend fun update(transform: (AsrUiState) -> AsrUiState) {
        val next = transform(_state.value)
        publish(next)
        _state.update { it.copy(busy = true) }
        try {
            writer.write(snapshotOf(next))
        } finally {
            _state.update { it.copy(busy = false) }
        }
    }

    /**
     * Asks the server of the user whether it answers, and publishes the answer.
     *
     * The check is asked only when the mode is the server of the user and the server
     * is configured completely: the address and the model are not blank. In the local
     * mode the server of the user is never asked, therefore nothing leaves the device.
     *
     * The check never breaks the screen: a failure of the check is the answer "the
     * server did not answer".
     */
    private suspend fun awaitServerAnswer() {
        val state = _state.value
        val configuration = state.serverConfig()
        val answered = if (state.mode == AsrMode.SERVER &&
            state.serverBaseUrl.isNotBlank() &&
            state.serverModel.isNotBlank() &&
            !state.offlineOnly
        ) {
            withContext(dispatcher) {
                try {
                    probe.answered(configuration)
                } catch (e: CancellationException) {
                    // The caller went away: the cancellation is not a failure of the
                    // server of the user.
                    throw e
                } catch (e: Exception) {
                    false
                }
            }
        } else {
            false
        }
        // The answer of the check describes the configuration that was checked: it
        // is published only when the screen still shows that configuration. The
        // state never carries the answer of a configuration that was not checked.
        val current = _state.value
        if (current.mode != state.mode || current.serverConfig() != configuration) {
            return
        }
        _state.update { it.copy(serverRecognitionConnected = answered) }
    }

    /**
     * Asks the check of the server of the user again, after a short quiet period.
     *
     * The checks are merged: the field of the screen reports every keystroke, the
     * check that is pending is cancelled and the check is asked again after the
     * quiet period. The screen therefore never asks the server on every keystroke.
     *
     * The check keeps the rules that are already there: it is asked only in the mode
     * of the server of the user, only when the address and the model are not blank
     * and only when the keyboard is not offline.
     */
    private suspend fun scheduleServerCheck() {
        // The check that is pending describes the previous configuration of the
        // server: it is over.
        cancelPendingServerCheck()
        // The check waits in the scope of the caller: it goes away with the screen
        // that asked it. It runs on the dispatcher of the view model.
        val scope = CoroutineScope(currentCoroutineContext() + dispatcher)
        pendingServerCheck = scope.launch {
            if (quietPeriodMs > 0L) {
                delay(quietPeriodMs)
            }
            awaitServerAnswer()
        }
    }

    /** Cancels the check of the server of the user that is pending, if any. */
    private fun cancelPendingServerCheck() {
        pendingServerCheck?.cancel()
        pendingServerCheck = null
    }

    /**
     * A new configuration of the server of the user.
     *
     * The answer of the check describes the configuration that was checked: it does
     * not describe the new one. The state therefore says that the server did not
     * answer, until the screen asks again.
     */
    private fun AsrUiState.withNewServerConfiguration(
        baseUrl: String = serverBaseUrl,
        apiKey: String = serverApiKey,
        model: String = serverModel,
    ): AsrUiState = copy(
        serverBaseUrl = baseUrl,
        serverApiKey = apiKey,
        serverModel = model,
        serverRecognitionConnected = false,
    )

    /** The configuration of the server of the user, for the check of the server. */
    private fun AsrUiState.serverConfig(): AsrServerConfig = AsrServerConfig(
        baseUrl = serverBaseUrl,
        apiKey = serverApiKey,
        model = serverModel,
        timeoutMs = serverTimeoutMs,
    )

    /** Publishes a state with the warnings computed by the rules of the screen. */
    private fun publish(state: AsrUiState) {
        _state.value = state.copy(
            warnings = warningsFor(state),
            apiKeyMasked = API_KEY_IS_MASKED,
        )
    }

    /** The state of the screen for a snapshot of the settings. */
    private fun stateOf(snapshot: AsrSettingsSnapshot): AsrUiState = AsrUiState(
        mode = modeOf(snapshot.mode),
        localPackageKey = snapshot.localPackageKey.takeIf { it.isNotBlank() },
        serverBaseUrl = snapshot.serverBaseUrl,
        serverApiKey = snapshot.serverApiKey,
        serverModel = snapshot.serverModel,
        serverTimeoutMs = snapshot.serverTimeoutMs,
        offlineOnly = snapshot.offlineOnly,
        apiKeyMasked = API_KEY_IS_MASKED,
        // The answer of the check of the server of the user is not known yet: the
        // check is asked right after the state is published.
        serverRecognitionConnected = false,
    )

    /** The snapshot of the settings for a state of the screen. */
    private fun snapshotOf(state: AsrUiState): AsrSettingsSnapshot = AsrSettingsSnapshot(
        mode = valueOf(state.mode),
        localPackageKey = state.localPackageKey ?: "",
        serverBaseUrl = state.serverBaseUrl,
        serverApiKey = state.serverApiKey,
        serverModel = state.serverModel,
        serverTimeoutMs = state.serverTimeoutMs,
        offlineOnly = state.offlineOnly,
    )

    /**
     * The warnings of a state.
     *
     * The rule of the endpoint has ONE implementation, in [ProviderEndpoint]: the
     * screen asks it and does not decide on its own.
     */
    private fun warningsFor(state: AsrUiState): List<AsrWarning> {
        val warnings = mutableListOf<AsrWarning>()
        if (state.mode == AsrMode.SERVER) {
            if (state.offlineOnly) {
                // The master switch of the network forbids every request: the
                // server of the user is never asked.
                warnings += AsrWarning.OFFLINE_SERVER
            }
            if (state.serverBaseUrl.isBlank() || state.serverModel.isBlank()) {
                warnings += AsrWarning.SERVER_INCOMPLETE
            } else if (!ProviderEndpoint.isAllowed(state.serverBaseUrl)) {
                warnings += AsrWarning.SERVER_ENDPOINT_REFUSED
            }
        }
        val key = state.localPackageKey
        if (key != null && state.installedPackages.none { it.key == key }) {
            warnings += AsrWarning.LOCAL_PACKAGE_MISSING
        }
        return warnings
    }

    companion object {

        /**
         * The key of the user is never shown in clear: the field of the screen is
         * always masked and there is no button that would unmask it.
         */
        const val API_KEY_IS_MASKED: Boolean = true

        /**
         * The tip that the screen shows when the server of the user did not answer.
         *
         * The tip is the one of the screen: `asr_server_not_connected`.
         */
        val SERVER_NOT_CONNECTED_TIP: Int = R.string.asr_server_not_connected

        /**
         * The message that the screen shows when the server of the user answered.
         *
         * The message is the one of the screen: `asr_server_connected`.
         */
        val SERVER_CONNECTED_TIP: Int = R.string.asr_server_connected

        /**
         * The quiet period of the check of the server of the user.
         *
         * The field of the screen reports every keystroke: the checks are merged
         * and the check of the server is asked after this quiet period, never on
         * every keystroke. A test may set it to zero.
         */
        const val SERVER_CHECK_QUIET_PERIOD_MS: Long = 400L

        /** The value of the setting of the mode that means the model on the device. */
        const val MODE_LOCAL: String = "local"

        /** The value of the setting of the mode that means the server of the user. */
        const val MODE_SERVER: String = "server"

        /** The mode of a value of the setting. */
        fun modeOf(value: String): AsrMode =
            if (value == MODE_SERVER) AsrMode.SERVER else AsrMode.LOCAL

        /** The value of the setting of a mode. */
        fun valueOf(mode: AsrMode): String =
            if (mode == AsrMode.SERVER) MODE_SERVER else MODE_LOCAL
    }
}

/**
 * The tip that the state of the screen shows about the server of the user.
 *
 * The tip is in the state of the screen when the mode is the server of the user and
 * the server did not answer: the screen shows it, so that the user is not offered a
 * mode that silently does nothing.
 *
 * The tip is null in the local mode: the server of the user is not even mentioned.
 */
val AsrUiState.serverNotConnectedTipRes: Int?
    get() = if (mode == AsrMode.SERVER && !serverRecognitionConnected) {
        AsrProviderViewModel.SERVER_NOT_CONNECTED_TIP
    } else {
        null
    }

/**
 * The message that the state of the screen shows when the server of the user answered.
 *
 * The message is in the state of the screen when the mode is the server of the user
 * and the check of the server answered: the screen then says that the speech is
 * recognized on the server of the user.
 *
 * The message is null in the local mode and when the server did not answer.
 */
val AsrUiState.serverConnectedTipRes: Int?
    get() = if (mode == AsrMode.SERVER && serverRecognitionConnected) {
        AsrProviderViewModel.SERVER_CONNECTED_TIP
    } else {
        null
    }
