/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.voiceinput

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.futo.inputmethod.latin.R
import org.futo.inputmethod.latin.engine.ProviderSettings
import org.futo.inputmethod.latin.engine.asr.AsrMode
import org.futo.inputmethod.latin.engine.asr.AsrServerConfig
import org.futo.inputmethod.latin.uix.SettingsKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tests of the view model of the screen of the choice of the ASR model.
 *
 * They run on a plain JVM: the view model talks to an injected reader, an
 * injected writer and an injected source of the packages, so that no Android
 * class is needed here.
 */
class AsrProviderViewModelTest {

    // ------------------------------------------------------------- the defaults

    @Test
    fun theStateIsBuiltFromTheDefaults() = runBlocking {
        val backend = RecordingBackend()
        val viewModel = viewModelOf(backend)

        viewModel.load()

        val state = viewModel.state.value
        assertEquals(AsrMode.LOCAL, state.mode)
        assertNull(state.localPackageKey)
        assertEquals("", state.serverBaseUrl)
        assertEquals("", state.serverApiKey)
        assertEquals("", state.serverModel)
        assertFalse(state.offlineOnly)
        assertTrue(state.apiKeyMasked)
        assertFalse(state.busy)
    }

    @Test
    fun theDefaultsAreTheDefaultsOfTheKeys() {
        assertEquals("local", AsrSettings.Mode.default)
        assertEquals("", AsrSettings.LocalPackageKey.default)
        assertEquals("", AsrSettings.ServerBaseUrl.default)
        assertEquals("", AsrSettings.ServerApiKey.default)
        assertEquals("", AsrSettings.ServerModel.default)
    }

    // --------------------------------------------------------- the writes

    @Test
    fun theModeIsWrittenBackIntoTheSettings() = runBlocking {
        val backend = RecordingBackend()
        val viewModel = viewModelOf(backend)
        viewModel.load()

        viewModel.onModeSelected(AsrMode.SERVER)

        assertEquals(AsrMode.SERVER, viewModel.state.value.mode)
        assertEquals("server", backend.valueOf(AsrSettings.Mode))
        assertEquals("server", backend.lastWriteOf(AsrSettings.Mode))
    }

    @Test
    fun theLocalPackageIsWrittenBackIntoTheSettings() = runBlocking {
        val backend = RecordingBackend()
        val viewModel = viewModelOf(backend)
        viewModel.load()

        viewModel.onLocalPackageSelected("whisper@1")

        assertEquals("whisper@1", backend.valueOf(AsrSettings.LocalPackageKey))
        assertEquals("whisper@1", viewModel.state.value.localPackageKey)
    }

    @Test
    fun theFieldsOfTheServerAreWrittenBackIntoTheSettings() = runBlocking {
        val backend = RecordingBackend()
        val viewModel = viewModelOf(backend)
        viewModel.load()

        viewModel.onServerBaseUrlChanged("https://asr.example.org/v1")
        viewModel.onServerApiKeyChanged("the-secret")
        viewModel.onServerModelChanged("whisper-large")

        assertEquals("https://asr.example.org/v1", backend.valueOf(AsrSettings.ServerBaseUrl))
        assertEquals("the-secret", backend.valueOf(AsrSettings.ServerApiKey))
        assertEquals("whisper-large", backend.valueOf(AsrSettings.ServerModel))
    }

    @Test
    fun theMasterSwitchOfTheNetworkIsNeverWrittenByThisScreen() = runBlocking {
        val backend = RecordingBackend()
        val viewModel = viewModelOf(backend)
        viewModel.load()

        viewModel.onModeSelected(AsrMode.SERVER)
        viewModel.onServerBaseUrlChanged("https://asr.example.org/v1")

        // The switch of the application belongs to the screen of the provider:
        // this screen only reads it.
        assertFalse(backend.writes.any { it.first == ProviderSettings.OfflineOnly })
    }

    @Test
    fun onlyTheValuesThatChangedAreWritten() = runBlocking {
        val backend = RecordingBackend()
        val viewModel = viewModelOf(backend)
        viewModel.load()

        viewModel.onServerApiKeyChanged("the-secret")
        viewModel.onServerApiKeyChanged("the-secret")

        // The key is written once: the second change is not a change at all.
        assertEquals(1, backend.writes.count { it.first == AsrSettings.ServerApiKey })
    }

    @Test
    fun theDeadlineOfTheServerIsWrittenWhenItChanges() = runBlocking {
        val backend = RecordingBackend()
        val store = AsrSettingsStore(backend)
        val snapshot = store.read()

        store.write(snapshot.copy(serverTimeoutMs = 30000))

        // The deadline of the server of the user is written like the other values
        // of the server: the value of the user can really change.
        assertEquals(30000, backend.valueOf(AsrSettings.ServerTimeoutMs))
        assertEquals(1, backend.writes.count { it.first == AsrSettings.ServerTimeoutMs })
    }

    @Test
    fun theDeadlineOfTheServerIsNotWrittenWhenItDoesNotChange() = runBlocking {
        val backend = RecordingBackend()
        val store = AsrSettingsStore(backend)
        val snapshot = store.read()

        store.write(snapshot.copy(serverBaseUrl = "https://asr.example.org"))

        // The deadline did not change: like every other value that did not change,
        // it is not written.
        assertEquals(0, backend.writes.count { it.first == AsrSettings.ServerTimeoutMs })
    }

    // ------------------------------------------------------- the offline mode

    @Test
    fun theOfflineModeIsReportedWhenTheServerIsChosen() = runBlocking {
        val backend = RecordingBackend()
        backend.set(ProviderSettings.OfflineOnly, true)
        val viewModel = viewModelOf(backend)
        viewModel.load()

        viewModel.onModeSelected(AsrMode.SERVER)

        assertTrue(viewModel.state.value.warnings.contains(AsrWarning.OFFLINE_SERVER))
    }

    @Test
    fun theOfflineModeIsNotReportedWhenTheModelOnTheDeviceIsChosen() = runBlocking {
        val backend = RecordingBackend()
        backend.set(ProviderSettings.OfflineOnly, true)
        val viewModel = viewModelOf(backend)
        viewModel.load()

        assertFalse(viewModel.state.value.warnings.contains(AsrWarning.OFFLINE_SERVER))
    }

    @Test
    fun theOfflineModeIsNotReportedWhenTheKeyboardIsOnline() = runBlocking {
        val backend = RecordingBackend()
        val viewModel = viewModelOf(backend)
        viewModel.load()

        viewModel.onModeSelected(AsrMode.SERVER)

        assertFalse(viewModel.state.value.warnings.contains(AsrWarning.OFFLINE_SERVER))
    }

    // ----------------------------------------- the recognition on the server

    @Test
    fun theTipOfTheServerThatDidNotAnswerIsShown() = runBlocking {
        val backend = RecordingBackend()
        backend.set(AsrSettings.ServerBaseUrl, SERVER_URL)
        backend.set(AsrSettings.ServerModel, SERVER_MODEL)
        val viewModel = viewModelOf(backend, probe = FakeServerProbe(listOf(false)))
        viewModel.load()

        viewModel.onModeSelected(AsrMode.SERVER)

        // The server of the user did not answer: the state carries that answer and
        // the screen says that the server is not connected.
        assertFalse(viewModel.state.value.serverRecognitionConnected)
        assertEquals(
            R.string.asr_server_not_connected,
            viewModel.state.value.serverNotConnectedTipRes,
        )
        assertNull(viewModel.state.value.serverConnectedTipRes)
        // The tip that the screen draws is the one of the state.
        assertEquals(
            R.string.asr_server_not_connected,
            viewModel.state.value.tipRes(),
        )
    }

    @Test
    fun theServerThatAnsweredIsAnnouncedAsConnected() = runBlocking {
        val backend = RecordingBackend()
        backend.set(AsrSettings.ServerBaseUrl, SERVER_URL)
        backend.set(AsrSettings.ServerModel, SERVER_MODEL)
        val viewModel = viewModelOf(backend, probe = FakeServerProbe(listOf(true)))
        viewModel.load()

        viewModel.onModeSelected(AsrMode.SERVER)

        // The server of the user answered: the state carries that answer, the tip of
        // the missing connection is gone and the screen says that the speech is
        // recognized on the server of the user.
        assertTrue(viewModel.state.value.serverRecognitionConnected)
        assertNull(viewModel.state.value.serverNotConnectedTipRes)
        assertEquals(
            R.string.asr_server_connected,
            viewModel.state.value.serverConnectedTipRes,
        )
        // The tip that the screen draws is the one of the state.
        assertEquals(
            R.string.asr_server_connected,
            viewModel.state.value.tipRes(),
        )
    }

    @Test
    fun theServerOfTheUserIsAskedWhenTheScreenOpensInTheModeOfTheServer() = runBlocking {
        val backend = RecordingBackend()
        backend.set(AsrSettings.Mode, AsrProviderViewModel.MODE_SERVER)
        backend.set(AsrSettings.ServerBaseUrl, SERVER_URL)
        backend.set(AsrSettings.ServerModel, SERVER_MODEL)
        val probe = FakeServerProbe(listOf(true))
        val viewModel = viewModelOf(backend, probe = probe)

        viewModel.load()

        // The screen opens in the mode of the server: the check is asked at once
        // and its answer is in the state.
        assertEquals(1, probe.asked)
        assertTrue(viewModel.state.value.serverRecognitionConnected)
    }

    @Test
    fun theServerOfTheUserIsAskedWhenTheUserSelectsTheModeOfTheServer() = runBlocking {
        val backend = RecordingBackend()
        backend.set(AsrSettings.ServerBaseUrl, SERVER_URL)
        backend.set(AsrSettings.ServerModel, SERVER_MODEL)
        val probe = FakeServerProbe(listOf(true))
        val viewModel = viewModelOf(backend, probe = probe)
        viewModel.load()

        // The mode of the settings is the model on the device: the server of the
        // user is never asked.
        assertEquals(0, probe.asked)

        // The user selects the mode of the server: the check is asked.
        viewModel.onModeSelected(AsrMode.SERVER)
        assertEquals(1, probe.asked)
    }

    @Test
    fun theServerOfTheUserIsNotAskedWhenItIsNotConfigured() = runBlocking {
        val backend = RecordingBackend()
        backend.set(AsrSettings.ServerBaseUrl, SERVER_URL)
        // the model of the server of the user is missing
        val probe = FakeServerProbe(listOf(true))
        val viewModel = viewModelOf(backend, probe = probe)
        viewModel.load()

        viewModel.onModeSelected(AsrMode.SERVER)

        // The server of the user is not configured: there is nothing to ask.
        assertEquals(0, probe.asked)
        assertFalse(viewModel.state.value.serverRecognitionConnected)
    }

    @Test
    fun theAnswerOfTheCheckIsOverWhenTheConfigurationOfTheServerChanges() {
        val backend = RecordingBackend()
        val probe = FakeServerProbe(listOf(true))
        val viewModel = viewModelOf(backend, probe = probe, quietPeriodMs = LONG_QUIET_PERIOD_MS)
        runBlocking {
            backend.set(AsrSettings.ServerBaseUrl, SERVER_URL)
            backend.set(AsrSettings.ServerModel, SERVER_MODEL)
            viewModel.load()
            viewModel.onModeSelected(AsrMode.SERVER)
            assertTrue(viewModel.state.value.serverRecognitionConnected)
            assertEquals(1, probe.asked)

            // The user typed another endpoint: the answer of the check described the
            // old configuration, it does not describe the new one. The new check is
            // pending: the state carries no answer of the server at all.
            viewModel.onServerBaseUrlChanged("https://asr2.example.org")

            assertFalse(viewModel.state.value.serverRecognitionConnected)
            assertEquals(
                "the server must not be asked before the quiet period is over",
                1,
                probe.asked,
            )
        }
        // The quiet period is over: the check was asked for the new configuration
        // and its answer is in the state of the screen.
        assertEquals(2, probe.asked)
        assertEquals("https://asr2.example.org", probe.lastConfiguration!!.baseUrl)
        assertTrue(viewModel.state.value.serverRecognitionConnected)
    }

    @Test
    fun theCheckOfTheServerIsAskedAgainAfterTheChangeOfTheConfiguration() = runBlocking {
        val backend = RecordingBackend()
        backend.set(AsrSettings.ServerBaseUrl, SERVER_URL)
        backend.set(AsrSettings.ServerModel, SERVER_MODEL)
        val probe = FakeServerProbe(listOf(true))
        val viewModel = viewModelOf(backend, probe = probe)
        viewModel.load()
        viewModel.onModeSelected(AsrMode.SERVER)
        assertEquals(1, probe.asked)

        // The user typed another endpoint, another key and another model: the check
        // of the server is asked again, for the new configuration.
        viewModel.onServerBaseUrlChanged("https://asr2.example.org")
        viewModel.onServerApiKeyChanged("the-secret")
        viewModel.onServerModelChanged("whisper-2")

        assertEquals(4, probe.asked)
        val configuration = probe.lastConfiguration!!
        assertEquals("https://asr2.example.org", configuration.baseUrl)
        assertEquals("the-secret", configuration.apiKey)
        assertEquals("whisper-2", configuration.model)
    }

    @Test
    fun theStateCarriesTheAnswerOfTheNewConfigurationOfTheServer() = runBlocking {
        val backend = RecordingBackend()
        backend.set(AsrSettings.ServerBaseUrl, SERVER_URL)
        backend.set(AsrSettings.ServerModel, SERVER_MODEL)
        // The first check answers "the server answered", the second one answers
        // "the server did not answer".
        val probe = FakeServerProbe(listOf(true, false))
        val viewModel = viewModelOf(backend, probe = probe)
        viewModel.load()
        viewModel.onModeSelected(AsrMode.SERVER)
        assertTrue(viewModel.state.value.serverRecognitionConnected)

        // The user typed another endpoint: the answer of the check describes the
        // new configuration of the server, not the previous one.
        viewModel.onServerBaseUrlChanged("https://asr2.example.org")

        assertEquals(2, probe.asked)
        assertEquals("https://asr2.example.org", probe.lastConfiguration!!.baseUrl)
        assertFalse(viewModel.state.value.serverRecognitionConnected)
    }

    @Test
    fun theChecksOfTheServerAreMergedAfterTheChangesOfTheConfiguration() {
        val backend = RecordingBackend()
        val probe = FakeServerProbe(listOf(true))
        val viewModel = viewModelOf(backend, probe = probe, quietPeriodMs = LONG_QUIET_PERIOD_MS)
        runBlocking {
            backend.set(AsrSettings.ServerBaseUrl, SERVER_URL)
            backend.set(AsrSettings.ServerModel, SERVER_MODEL)
            viewModel.load()
            viewModel.onModeSelected(AsrMode.SERVER)

            // The field of the screen reports every keystroke: the checks are merged
            // into one, the check of the intermediate configuration is cancelled.
            viewModel.onServerBaseUrlChanged("https://asr2.example.org")
            viewModel.onServerModelChanged("whisper-2")
        }

        // The server of the user was asked once for the mode and once for the
        // configuration: the two changes were merged into one check.
        assertEquals(2, probe.asked)
        assertEquals(2, probe.configurations.size)
        // The check that ran described the last configuration of the server.
        assertEquals("https://asr2.example.org", probe.configurations[1].baseUrl)
        assertEquals("whisper-2", probe.configurations[1].model)
    }

    @Test
    fun theServerOfTheUserIsNotAskedAfterAChangeInTheLocalMode() = runBlocking {
        val backend = RecordingBackend()
        backend.set(AsrSettings.ServerBaseUrl, SERVER_URL)
        backend.set(AsrSettings.ServerModel, SERVER_MODEL)
        val probe = FakeServerProbe(listOf(true))
        val viewModel = viewModelOf(backend, probe = probe)
        viewModel.load()

        // The mode is the model on the device: the server of the user is never
        // asked, nothing leaves the device.
        viewModel.onServerBaseUrlChanged("https://asr2.example.org")

        assertEquals(0, probe.asked)
        assertFalse(viewModel.state.value.serverRecognitionConnected)
    }

    @Test
    fun theServerOfTheUserIsNotAskedAfterAChangeWhenItIsNotConfigured() = runBlocking {
        val backend = RecordingBackend()
        backend.set(AsrSettings.ServerBaseUrl, SERVER_URL)
        // the model of the server of the user is missing
        val probe = FakeServerProbe(listOf(true))
        val viewModel = viewModelOf(backend, probe = probe)
        viewModel.load()
        viewModel.onModeSelected(AsrMode.SERVER)
        assertEquals(0, probe.asked)

        // The server of the user is still not configured completely: there is
        // nothing to ask.
        viewModel.onServerBaseUrlChanged("https://asr2.example.org")

        assertEquals(0, probe.asked)
    }

    @Test
    fun theServerOfTheUserIsNotAskedAfterAChangeWhenTheKeyboardIsOffline() = runBlocking {
        val backend = RecordingBackend()
        backend.set(ProviderSettings.OfflineOnly, true)
        backend.set(AsrSettings.ServerBaseUrl, SERVER_URL)
        backend.set(AsrSettings.ServerModel, SERVER_MODEL)
        val probe = FakeServerProbe(listOf(true))
        val viewModel = viewModelOf(backend, probe = probe)
        viewModel.load()
        viewModel.onModeSelected(AsrMode.SERVER)
        assertEquals(0, probe.asked)

        // The master switch of the network forbids every request: the server of the
        // user is never asked.
        viewModel.onServerBaseUrlChanged("https://asr2.example.org")

        assertEquals(0, probe.asked)
    }

    @Test
    fun theRecognitionOnTheServerIsNotConnectedWhenTheModelOnTheDeviceIsChosen() = runBlocking {
        val backend = RecordingBackend()
        val viewModel = viewModelOf(backend)
        viewModel.load()

        // The server of the user is never asked in the local mode: the state carries
        // no answer of the server, therefore the speech is not recognized on the
        // server of the user.
        assertFalse(viewModel.state.value.serverRecognitionConnected)
    }

    // ---------------------------------------------------- the packages on the device

    @Test
    fun theInstalledPackagesComeFromTheSource() = runBlocking {
        val packages = FakePackageSource(
            listOf(
                AsrPackageItem("whisper-base@1", "whisper-base", 1),
                AsrPackageItem("whisper-large@2", "whisper-large", 2),
            )
        )
        val viewModel = viewModelOf(RecordingBackend(), packages)

        viewModel.load()

        assertEquals(2, viewModel.state.value.installedPackages.size)
        assertEquals("whisper-base@1", viewModel.state.value.installedPackages[0].key)
        assertEquals("whisper-large", viewModel.state.value.installedPackages[1].name)
    }

    @Test
    fun thePackageThatIsNotInstalledIsReported() = runBlocking {
        val viewModel = viewModelOf(RecordingBackend())

        viewModel.load()
        viewModel.onLocalPackageSelected("whisper-base@1")

        assertTrue(viewModel.state.value.warnings.contains(AsrWarning.LOCAL_PACKAGE_MISSING))
    }

    @Test
    fun thePackageThatIsInstalledIsNotReported() = runBlocking {
        val packages = FakePackageSource(listOf(AsrPackageItem("whisper-base@1", "whisper-base", 1)))
        val viewModel = viewModelOf(RecordingBackend(), packages)

        viewModel.load()
        viewModel.onLocalPackageSelected("whisper-base@1")

        assertFalse(viewModel.state.value.warnings.contains(AsrWarning.LOCAL_PACKAGE_MISSING))
    }

    // ------------------------------------------------------------- the key

    @Test
    fun theKeyIsNeverPrinted() = runBlocking {
        val backend = RecordingBackend()
        val viewModel = viewModelOf(backend)
        viewModel.load()

        viewModel.onServerApiKeyChanged("the-secret")

        // The state and the snapshot are printed in a crash report: the key must
        // not be part of them.
        assertFalse(viewModel.state.value.toString().contains("the-secret"))
        assertFalse(AsrSettingsSnapshot(serverApiKey = "the-secret").toString().contains("the-secret"))
    }

    @Test
    fun theKeyIsAlwaysMasked() {
        assertTrue(AsrProviderViewModel.API_KEY_IS_MASKED)
    }

    // ----------------------------------------------------------------- helper

    /** The view model of the tests, over the real store and a fake backend. */
    private fun viewModelOf(
        backend: RecordingBackend,
        packages: AsrPackageSource = FakePackageSource(),
        probe: AsrServerProbe = AsrServerProbe.NONE,
        quietPeriodMs: Long = QUIET_PERIOD_MS,
    ): AsrProviderViewModel {
        val store = AsrSettingsStore(backend)
        return AsrProviderViewModel(
            store,
            store,
            packages,
            Dispatchers.Unconfined,
            probe,
            quietPeriodMs,
        )
    }

    /**
     * The datastore of the tests: it keeps the values and it records every write.
     */
    private class RecordingBackend : AsrSettingsBackend {

        private val values: MutableMap<SettingsKey<*>, Any?> = mutableMapOf()

        /** Every write, in the order it happened. */
        val writes: MutableList<Pair<SettingsKey<*>, Any?>> = mutableListOf()

        @Suppress("UNCHECKED_CAST")
        override fun <T> get(key: SettingsKey<T>): T {
            val stored = values[key] ?: return key.default
            return stored as T
        }

        override suspend fun <T> set(key: SettingsKey<T>, value: T) {
            values[key] = value
            writes.add(key to value)
        }

        /** The value that is stored, or the default of the key. */
        @Suppress("UNCHECKED_CAST")
        fun <T> valueOf(key: SettingsKey<T>): T {
            val stored = values[key] ?: return key.default
            return stored as T
        }

        /** The value of the last write of the key, or null when there was none. */
        @Suppress("UNCHECKED_CAST")
        fun <T> lastWriteOf(key: SettingsKey<T>): T? {
            val last = writes.lastOrNull { it.first == key } ?: return null
            return last.second as T
        }
    }

    /** The source of the packages of the tests: it gives the packages that are installed. */
    private class FakePackageSource(
        private val packages: List<AsrPackageItem> = emptyList(),
    ) : AsrPackageSource {
        override fun installed(): List<AsrPackageItem> = packages
    }

    /**
     * The check of the server of the user, of the tests: it answers what the test
     * says and it counts how many times it was asked.
     *
     * The answers are one per call: when the list is exhausted, the last answer of
     * the list is repeated. The configurations that the server was asked with are
     * kept: they show which configuration the check described.
     */
    private class FakeServerProbe(
        private val answers: List<Boolean>,
    ) : AsrServerProbe {

        /** How many times the server of the user was asked. */
        var asked: Int = 0
            private set

        /** The configurations that the server of the user was asked with. */
        val configurations: MutableList<AsrServerConfig> = mutableListOf()

        /** The last configuration that the server of the user was asked with. */
        val lastConfiguration: AsrServerConfig? get() = configurations.lastOrNull()

        override suspend fun answered(config: AsrServerConfig): Boolean {
            asked++
            configurations.add(config)
            return answers.getOrElse(asked - 1) { answers.lastOrNull() ?: false }
        }
    }

    private companion object {

        /** The endpoint of the server of the user, of the tests. */
        const val SERVER_URL: String = "https://asr.example.org"

        /** The model of the server of the user, of the tests. */
        const val SERVER_MODEL: String = "whisper-1"

        /**
         * The quiet period of the check of the server, of the tests: it is zero,
         * the check is asked at once.
         */
        const val QUIET_PERIOD_MS: Long = 0L

        /**
         * The quiet period of the tests that need to see the check waiting: the
         * check is asked after the quiet period, not at once.
         */
        const val LONG_QUIET_PERIOD_MS: Long = 300L
    }
}
