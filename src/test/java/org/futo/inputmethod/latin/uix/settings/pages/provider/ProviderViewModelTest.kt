/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.provider

import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.futo.inputmethod.latin.R
import org.futo.inputmethod.latin.engine.ProviderSettings
import org.futo.inputmethod.latin.engine.ProviderType
import org.futo.inputmethod.latin.network.NetworkSwitch
import org.futo.inputmethod.latin.uix.SettingsKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test

/**
 * The tests of the view model of the provider screen.
 *
 * They run on a plain JVM: the view model talks to an injected reader and an
 * injected writer, so that no Android class is needed here.
 */
class ProviderViewModelTest {

    // ------------------------------------------------------------- the defaults

    @Test
    fun theStateIsBuiltFromTheDefaults() = runBlocking {
        val store = FakeStore()
        val viewModel = ProviderViewModel(store, store)

        viewModel.load()

        val state = viewModel.state.value
        assertEquals(ProviderType.OFF, state.type)
        assertEquals(ProviderSettings.Type.default, state.type.id)
        assertEquals(ProviderSettings.BaseUrl.default, state.baseUrl)
        assertEquals(ProviderSettings.ApiKey.default, state.apiKey)
        assertEquals(ProviderSettings.Model.default, state.model)
        assertEquals(ProviderSettings.MaxContextTokens.default, state.maxContextTokens)
        assertEquals(ProviderSettings.TimeoutMs.default, state.timeoutMs)
        assertEquals(ProviderSettings.Enabled.default, state.enabled)
        assertEquals(ProviderSettings.OfflineOnly.default, state.offlineOnly)
        assertFalse(state.busy)
        assertFalse(state.usable)
        assertTrue(state.apiKeyMasked)
    }

    @Test
    fun theConfigurationIsCheckedEvenWhenTheProviderIsOff() = runBlocking {
        val store = FakeStore()
        val viewModel = ProviderViewModel(store, store)

        viewModel.load()

        // The provider is off by default: the fact that it does not work is
        // reported apart, and the configuration is checked all the same.
        val warnings = viewModel.state.value.warnings
        assertTrue(warnings.contains(ProviderWarning.PROVIDER_DISABLED))
        assertTrue(warnings.contains(ProviderWarning.TYPE_IS_OFF))
        assertTrue(warnings.contains(ProviderWarning.MISSING_ENDPOINT))
        assertTrue(warnings.contains(ProviderWarning.MISSING_MODEL))
    }

    // ------------------------------------------------------------ the offline mode

    @Test
    fun theOfflineModeIsReported() = runBlocking {
        val store = FakeStore(
            ProviderSettingsSnapshot(enabled = true, offlineOnly = true)
        )
        val viewModel = ProviderViewModel(store, store)

        viewModel.load()

        val state = viewModel.state.value
        assertTrue(state.warnings.contains(ProviderWarning.OFFLINE_MODE))
        assertFalse(state.usable)
        // The warning is a resource of the application: the class of the screen
        // holds the ID of the resource and never the text itself.
        assertEquals(
            R.string.provider_warning_offline_mode,
            ProviderWarning.OFFLINE_MODE.resource(),
        )
    }

    @Test
    fun theOfflineModeIsReportedEvenWhenTheProviderIsOff() = runBlocking {
        val store = FakeStore(ProviderSettingsSnapshot(offlineOnly = true))
        val viewModel = ProviderViewModel(store, store)

        viewModel.load()

        assertTrue(viewModel.state.value.warnings.contains(ProviderWarning.OFFLINE_MODE))
    }

    @Test
    fun theOfflineModeStopsTheProvider() = runBlocking {
        val store = FakeStore()
        val viewModel = ProviderViewModel(store, store)
        viewModel.load()

        viewModel.onEnabledChanged(true)
        viewModel.onTypeSelected(ProviderType.OPENAI_COMPATIBLE)
        viewModel.onBaseUrlChanged("https://api.openai.com")
        viewModel.onModelChanged("gpt-4o-mini")
        assertTrue(viewModel.state.value.usable)

        viewModel.onOfflineOnlyChanged(true)

        val state = viewModel.state.value
        assertFalse(state.usable)
        assertTrue(state.warnings.contains(ProviderWarning.OFFLINE_MODE))
    }

    // --------------------------------------------------------------- the endpoint

    @Test
    fun aPlainHttpEndpointToARemoteHostIsRefused() = runBlocking {
        assertFalse(ProviderViewModel.isEndpointAllowed("http://api.openai.com"))
        assertFalse(ProviderViewModel.isEndpointAllowed("http://example.org:8080/v1"))

        val store = FakeStore()
        val viewModel = ProviderViewModel(store, store)
        viewModel.load()
        viewModel.onEnabledChanged(true)
        viewModel.onTypeSelected(ProviderType.OPENAI_COMPATIBLE)

        viewModel.onBaseUrlChanged("http://api.openai.com")

        val state = viewModel.state.value
        assertTrue(state.warnings.contains(ProviderWarning.INSECURE_ENDPOINT))
        assertFalse(state.usable)
    }

    @Test
    fun aLocalHttpEndpointIsAllowed() {
        assertTrue(ProviderViewModel.isEndpointAllowed("http://localhost:11434"))
        assertTrue(ProviderViewModel.isEndpointAllowed("http://127.0.0.1:8080"))
        assertTrue(ProviderViewModel.isEndpointAllowed("http://[::1]:11434"))
        assertTrue(ProviderViewModel.isEndpointAllowed("https://api.openai.com"))
    }

    @Test
    fun theEndpointIsAcceptedWithAndWithoutTheV1Segment() = runBlocking {
        val store = FakeStore()
        val viewModel = ProviderViewModel(store, store)
        viewModel.load()
        viewModel.onEnabledChanged(true)
        viewModel.onTypeSelected(ProviderType.OPENAI_COMPATIBLE)
        viewModel.onModelChanged("gpt-4o-mini")

        viewModel.onBaseUrlChanged("https://api.openai.com")
        assertTrue(viewModel.state.value.usable)

        viewModel.onBaseUrlChanged("https://api.openai.com/v1")
        assertTrue(viewModel.state.value.usable)
        assertFalse(viewModel.state.value.warnings.contains(ProviderWarning.INSECURE_ENDPOINT))
    }

    @Test
    fun anEndpointWithoutASchemeIsRefused() {
        assertFalse(ProviderViewModel.isEndpointAllowed("api.openai.com"))
        assertFalse(ProviderViewModel.isEndpointAllowed(""))
    }

    @Test
    fun anEndpointWithoutAHostIsRefused() = runBlocking {
        assertFalse(ProviderViewModel.isEndpointAllowed("https://"))
        assertFalse(ProviderViewModel.isEndpointAllowed("http://"))

        val store = FakeStore()
        val viewModel = ProviderViewModel(store, store)
        viewModel.load()
        viewModel.onEnabledChanged(true)
        viewModel.onTypeSelected(ProviderType.OPENAI_COMPATIBLE)
        viewModel.onModelChanged("gpt-4o-mini")

        // The host is empty: the request would be impossible.
        viewModel.onBaseUrlChanged("https://")

        val state = viewModel.state.value
        assertTrue(state.warnings.contains(ProviderWarning.INSECURE_ENDPOINT))
        assertFalse(state.usable)
    }

    // -------------------------------------------------- the warnings of the screen

    @Test
    fun theWarningsOfTheEndpointAreShownWhileTheProviderIsOff() = runBlocking {
        val store = FakeStore()
        val viewModel = ProviderViewModel(store, store)
        viewModel.load()

        // The provider is still off: the user typed an endpoint that is refused
        // and he must see it right away.
        viewModel.onBaseUrlChanged("http://api.openai.com")

        val warnings = viewModel.state.value.warnings
        assertTrue(warnings.contains(ProviderWarning.INSECURE_ENDPOINT))
        // The fact that the provider does not work is reported apart.
        assertTrue(warnings.contains(ProviderWarning.PROVIDER_DISABLED))
        assertFalse(viewModel.state.value.usable)
    }

    @Test
    fun theWarningsOfTheEndpointAreTheSameWhileTheProviderIsOffAndOn() = runBlocking {
        val store = FakeStore()
        val viewModel = ProviderViewModel(store, store)
        viewModel.load()
        viewModel.onTypeSelected(ProviderType.OPENAI_COMPATIBLE)
        viewModel.onModelChanged("gpt-4o-mini")
        viewModel.onBaseUrlChanged("http://api.openai.com")

        val off = viewModel.state.value.warnings
        viewModel.onEnabledChanged(true)
        val on = viewModel.state.value.warnings

        assertTrue(off.contains(ProviderWarning.INSECURE_ENDPOINT))
        assertTrue(on.contains(ProviderWarning.INSECURE_ENDPOINT))
        assertTrue(off.contains(ProviderWarning.PROVIDER_DISABLED))
        assertFalse(on.contains(ProviderWarning.PROVIDER_DISABLED))
    }

    // ----------------------------------------------------------------- the API key

    @Test
    fun theApiKeyIsMaskedAndNeverPrinted() = runBlocking {
        val store = FakeStore()
        val viewModel = ProviderViewModel(store, store)
        viewModel.load()

        viewModel.onApiKeyChanged("s3cr3t-key")

        val state = viewModel.state.value
        assertTrue(state.apiKeyMasked)
        assertFalse(state.toString().contains("s3cr3t-key"))
        assertTrue(state.toString().contains("apiKey=***"))
    }

    @Test
    fun theSnapshotNeverPrintsTheApiKey() {
        val snapshot = ProviderSettingsSnapshot(
            type = ProviderType.OPENAI_COMPATIBLE.id,
            baseUrl = "https://api.openai.com",
            apiKey = "sk-SECRET-123456",
            model = "gpt-4o-mini",
            maxContextTokens = 16,
            timeoutMs = 900,
            enabled = true,
            offlineOnly = false,
        )

        val printed = snapshot.toString()

        assertFalse(printed.contains("sk-SECRET-123456"))
        assertTrue(printed.contains("apiKey=***"))
        // The values that are not secrets are still printed.
        assertTrue(printed.contains("https://api.openai.com"))
        assertTrue(printed.contains("gpt-4o-mini"))
    }

    // -------------------------------------------------------------------- the writes

    @Test
    fun theValuesAreWrittenThroughTheWriter() = runBlocking {
        val store = FakeStore()
        val viewModel = ProviderViewModel(store, store)
        viewModel.load()

        viewModel.onTypeSelected(ProviderType.OLLAMA)
        viewModel.onBaseUrlChanged("http://localhost:11434")
        viewModel.onApiKeyChanged("s3cr3t-key")
        viewModel.onModelChanged("llama3")
        viewModel.onMaxContextTokensChanged(64)
        viewModel.onTimeoutMsChanged(2000)
        viewModel.onEnabledChanged(true)
        viewModel.onOfflineOnlyChanged(true)

        val written = store.writes.last()
        assertEquals(ProviderType.OLLAMA.id, written.type)
        assertEquals("http://localhost:11434", written.baseUrl)
        assertEquals("s3cr3t-key", written.apiKey)
        assertEquals("llama3", written.model)
        assertEquals(64, written.maxContextTokens)
        assertEquals(2000, written.timeoutMs)
        assertTrue(written.enabled)
        assertTrue(written.offlineOnly)
    }

    @Test
    fun theValuesAreReadFromTheReader() = runBlocking {
        val store = FakeStore(
            ProviderSettingsSnapshot(
                type = ProviderType.LLAMACPP_SERVER.id,
                baseUrl = "http://127.0.0.1:8080",
                apiKey = "s3cr3t-key",
                model = "qwen",
                maxContextTokens = 16,
                timeoutMs = 900,
                enabled = true,
                offlineOnly = false,
            )
        )
        val viewModel = ProviderViewModel(store, store)

        viewModel.load()

        val state = viewModel.state.value
        assertEquals(ProviderType.LLAMACPP_SERVER, state.type)
        assertEquals("http://127.0.0.1:8080", state.baseUrl)
        assertEquals("qwen", state.model)
        assertEquals(16, state.maxContextTokens)
        assertEquals(900, state.timeoutMs)
        assertTrue(state.enabled)
        assertTrue(state.usable)
    }

    @Test
    fun theStoreIsWrittenOnlyWhenTheValueChanged() = runBlocking {
        val backend = RecordingBackend()
        val store = ContextProviderSettingsStore(backend)
        val viewModel = ProviderViewModel(store, store)
        viewModel.load()
        backend.writes.clear()

        // The value changed: it is written, and only it.
        viewModel.onApiKeyChanged("sk-written-once")
        assertEquals(1, backend.writes.size)
        assertEquals(ProviderSettings.ApiKey, backend.writes[0].first)
        assertEquals("sk-written-once", backend.writes[0].second)

        // The value did not change: the store is not written at all.
        viewModel.onApiKeyChanged("sk-written-once")
        assertEquals(1, backend.writes.size)

        // Another value changed: it is written too.
        viewModel.onModelChanged("gpt-4o-mini")
        assertEquals(2, backend.writes.size)
        assertEquals(ProviderSettings.Model, backend.writes[1].first)
        assertEquals("gpt-4o-mini", backend.writes[1].second)
    }

    // ------------------------------------------- the write is never lost by the screen

    @Test
    fun aChangeReachesTheStoreWhenTheScreenLeavesTheCompositionRightAfter() = runBlocking {
        val backend = SlowBackend()
        val store = ContextProviderSettingsStore(backend)
        val viewModel = ProviderViewModel(store, store)
        viewModel.load()

        val dispatcher = ManualDispatcher()
        val scope = CoroutineScope(dispatcher + Job())

        // The user typed a value: the write starts right away, in the handler.
        scope.launchProviderWrite {
            viewModel.onApiKeyChanged("sk-written-before-the-screen-left")
        }
        // The screen leaves the composition in the same frame: its scope dies.
        scope.cancel()
        dispatcher.runPending()

        // The value reached the store, even though the caller was cancelled.
        assertTrue(
            backend.writes.any { (key, value) ->
                key == ProviderSettings.ApiKey && value == "sk-written-before-the-screen-left"
            }
        )
    }

    // ------------------------------------------- the master switch of the network

    /**
     * The state of the switch of the network is process wide: every test that
     * touches it puts the state back, so that the other suites of the repository
     * are not affected.
     */
    private var theNetworkWasAllowed = true

    @Before
    fun rememberTheStateOfTheSwitch() {
        theNetworkWasAllowed = NetworkSwitch.isNetworkAllowed()
    }

    @After
    fun restoreTheStateOfTheSwitch() {
        NetworkSwitch.setOfflineOnly(!theNetworkWasAllowed)
    }

    @Test
    fun theOfflineModeIsPublishedWhenTheSettingIsWritten() = runBlocking {
        val backend = ContextProviderSettingsBackend(RecordingBackend())

        backend.set(ProviderSettings.OfflineOnly, true)

        // The switch of the network follows the setting at once: nothing may
        // leave the device any more.
        assertFalse(NetworkSwitch.isNetworkAllowed())
    }

    @Test
    fun theNetworkIsAllowedAgainWhenTheSettingIsWrittenBack() = runBlocking {
        val backend = ContextProviderSettingsBackend(RecordingBackend())

        backend.set(ProviderSettings.OfflineOnly, true)
        assertFalse(NetworkSwitch.isNetworkAllowed())

        backend.set(ProviderSettings.OfflineOnly, false)

        assertTrue(NetworkSwitch.isNetworkAllowed())
    }

    @Test
    fun anotherKeyOfTheProviderDoesNotTouchTheStateOfTheSwitch() = runBlocking {
        val backend = ContextProviderSettingsBackend(RecordingBackend())
        backend.set(ProviderSettings.OfflineOnly, true)

        // The model says nothing about the network: the state of the switch is
        // the one of the offline mode and it does not move.
        backend.set(ProviderSettings.Model, "gpt-4o-mini")
        assertFalse(NetworkSwitch.isNetworkAllowed())

        // The same the other way around: the network stays allowed.
        NetworkSwitch.setOfflineOnly(false)
        backend.set(ProviderSettings.Model, "gpt-4o-mini")
        assertTrue(NetworkSwitch.isNetworkAllowed())
    }

    @Test
    fun theStateOfTheSwitchIsPublishedWhenTheSettingsAreRead() = runBlocking {
        val storage = RecordingBackend()
        storage.set(ProviderSettings.OfflineOnly, true)
        val backend = ContextProviderSettingsBackend(storage)

        val store = ContextProviderSettingsStore(backend)
        store.read()

        // The value that is stored is the value that is published.
        assertFalse(NetworkSwitch.isNetworkAllowed())
    }

    @Test
    fun theOfflineModeIsPublishedWhenTheUserSwitchesIt() = runBlocking {
        val store = ContextProviderSettingsStore(
            ContextProviderSettingsBackend(RecordingBackend())
        )
        val viewModel = ProviderViewModel(store, store)
        viewModel.load()

        // The default of the setting is false: a fresh installation stays online.
        assertTrue(NetworkSwitch.isNetworkAllowed())

        viewModel.onOfflineOnlyChanged(true)

        assertFalse(NetworkSwitch.isNetworkAllowed())
    }

    @Test
    fun theStateOfTheSwitchIsPublishedWhenTheScreenIsLoaded() = runBlocking {
        val storage = RecordingBackend()
        storage.set(ProviderSettings.OfflineOnly, true)
        val store = ContextProviderSettingsStore(ContextProviderSettingsBackend(storage))
        val viewModel = ProviderViewModel(store, store)

        viewModel.load()

        assertFalse(NetworkSwitch.isNetworkAllowed())
    }

    // --------------------------------------------------------------------- helper

    /**
     * The store of the tests: it keeps the values and the writes.
     */
    private class FakeStore(
        private var snapshot: ProviderSettingsSnapshot = ProviderSettingsSnapshot(),
    ) : ProviderSettingsReader, ProviderSettingsWriter {

        val writes: MutableList<ProviderSettingsSnapshot> = mutableListOf()

        override fun read(): ProviderSettingsSnapshot = snapshot

        override suspend fun write(snapshot: ProviderSettingsSnapshot) {
            this.snapshot = snapshot
            writes.add(snapshot)
        }
    }

    /**
     * The datastore of the tests: it keeps the values and it records every write.
     */
    private class RecordingBackend : ProviderSettingsBackend {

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
    }

    /**
     * A datastore that answers late, like the real one: the value is written at
     * once and the caller waits for the answer of the datastore.
     */
    private class SlowBackend : ProviderSettingsBackend {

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
            // The datastore answers later: the caller waits for the answer.
            awaitCancellation()
        }
    }

    /**
     * A dispatcher that does nothing until it is told to.
     *
     * It is the model of the dispatcher of the composition: the body of a
     * coroutine is queued and only runs when the thread comes back to it.
     */
    private class ManualDispatcher : CoroutineDispatcher() {

        private val tasks: MutableList<Runnable> = mutableListOf()

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            tasks.add(block)
        }

        /** Runs everything that was queued. */
        fun runPending() {
            while (tasks.isNotEmpty()) {
                tasks.removeAt(0).run()
            }
        }
    }
}
