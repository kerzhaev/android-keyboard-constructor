/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.provider

import kotlinx.coroutines.runBlocking
import org.futo.inputmethod.latin.engine.ProviderSettings
import org.futo.inputmethod.latin.engine.ProviderType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
    fun theDefaultsDoNotWarnAboutTheConfiguration() = runBlocking {
        val store = FakeStore()
        val viewModel = ProviderViewModel(store, store)

        viewModel.load()

        // The provider is off by default: the user is not told that the endpoint is
        // missing, but that the provider does not work.
        val warnings = viewModel.state.value.warnings
        assertTrue(warnings.contains(ProviderWarning.PROVIDER_DISABLED))
        assertTrue(warnings.contains(ProviderWarning.TYPE_IS_OFF))
        assertFalse(warnings.contains(ProviderWarning.MISSING_ENDPOINT))
        assertFalse(warnings.contains(ProviderWarning.MISSING_MODEL))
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
        assertTrue(
            ProviderWarning.OFFLINE_MODE.message()
                .contains("does not work in the offline mode")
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
}
