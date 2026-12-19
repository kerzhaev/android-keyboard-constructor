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
        val viewModel = viewModelOf(backend, probe = FakeServerProbe(answers = false))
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
    }

    @Test
    fun theServerThatAnsweredIsAnnouncedAsConnected() = runBlocking {
        val backend = RecordingBackend()
        backend.set(AsrSettings.ServerBaseUrl, SERVER_URL)
        backend.set(AsrSettings.ServerModel, SERVER_MODEL)
        val viewModel = viewModelOf(backend, probe = FakeServerProbe(answers = true))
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
    }

    @Test
    fun theServerOfTheUserIsAskedWhenTheScreenOpensInTheModeOfTheServer() = runBlocking {
        val backend = RecordingBackend()
        backend.set(AsrSettings.Mode, AsrProviderViewModel.MODE_SERVER)
        backend.set(AsrSettings.ServerBaseUrl, SERVER_URL)
        backend.set(AsrSettings.ServerModel, SERVER_MODEL)
        val probe = FakeServerProbe(answers = true)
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
        val probe = FakeServerProbe(answers = true)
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
        val probe = FakeServerProbe(answers = true)
        val viewModel = viewModelOf(backend, probe = probe)
        viewModel.load()

        viewModel.onModeSelected(AsrMode.SERVER)

        // The server of the user is not configured: there is nothing to ask.
        assertEquals(0, probe.asked)
        assertFalse(viewModel.state.value.serverRecognitionConnected)
    }

    @Test
    fun theAnswerOfTheCheckIsOverWhenTheConfigurationOfTheServerChanges() = runBlocking {
        val backend = RecordingBackend()
        backend.set(AsrSettings.ServerBaseUrl, SERVER_URL)
        backend.set(AsrSettings.ServerModel, SERVER_MODEL)
        val viewModel = viewModelOf(backend, probe = FakeServerProbe(answers = true))
        viewModel.load()
        viewModel.onModeSelected(AsrMode.SERVER)
        assertTrue(viewModel.state.value.serverRecognitionConnected)

        // The user typed another endpoint: the answer of the check described the old
        // configuration, it does not describe the new one.
        viewModel.onServerBaseUrlChanged("https://asr2.example.org")

        assertFalse(viewModel.state.value.serverRecognitionConnected)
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
    ): AsrProviderViewModel {
        val store = AsrSettingsStore(backend)
        return AsrProviderViewModel(store, store, packages, Dispatchers.Unconfined, probe)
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
     */
    private class FakeServerProbe(
        private val answers: Boolean,
    ) : AsrServerProbe {

        /** How many times the server of the user was asked. */
        var asked: Int = 0
            private set

        override suspend fun answered(config: AsrServerConfig): Boolean {
            asked++
            return answers
        }
    }

    private companion object {

        /** The endpoint of the server of the user, of the tests. */
        const val SERVER_URL: String = "https://asr.example.org"

        /** The model of the server of the user, of the tests. */
        const val SERVER_MODEL: String = "whisper-1"
    }
}
