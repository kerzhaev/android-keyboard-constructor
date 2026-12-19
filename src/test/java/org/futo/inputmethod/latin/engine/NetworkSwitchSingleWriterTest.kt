/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine

import kotlinx.coroutines.runBlocking
import org.futo.inputmethod.latin.NgramContext
import org.futo.inputmethod.latin.common.ComposedData
import org.futo.inputmethod.latin.common.InputPointers
import org.futo.inputmethod.latin.engine.provider.ProviderConfig
import org.futo.inputmethod.latin.engine.provider.ProviderHttpRequest
import org.futo.inputmethod.latin.engine.provider.ProviderHttpResponse
import org.futo.inputmethod.latin.engine.provider.ProviderHttpTransport
import org.futo.inputmethod.latin.engine.provider.ProviderSettingsSource
import org.futo.inputmethod.latin.engine.provider.RemoteProviderEngine
import org.futo.inputmethod.latin.network.NetworkSwitch
import org.futo.inputmethod.latin.network.OfflineGuard
import org.futo.inputmethod.latin.network.OfflineOnlyNetworkPolicy
import org.futo.inputmethod.latin.settings.SettingsValuesForSuggestion
import org.futo.inputmethod.latin.uix.SettingsKey
import org.futo.inputmethod.latin.uix.settings.pages.provider.ContextProviderSettingsBackend
import org.futo.inputmethod.latin.uix.settings.pages.provider.ContextProviderSettingsStore
import org.futo.inputmethod.latin.uix.settings.pages.provider.ProviderSettingsBackend
import org.futo.inputmethod.latin.uix.settings.pages.provider.ProviderViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale

/**
 * The state of the master switch of the network has ONE writer: [OfflineSwitchPublisher].
 *
 * The tests run on a plain JVM: the transport of the provider is a fake that counts the
 * calls, and the state of the process is observed through [NetworkSwitch], the single
 * holder of that state.
 *
 * The tests are behavioural: they run the real engines and they compare the state of the
 * process before and after the run. A test that reads the text of the code would not
 * prove anything.
 */
class NetworkSwitchSingleWriterTest {

    @Before
    fun setUp() {
        // The state of the master switch is process wide: it is put back to its default
        // before and after every test.
        EngineWiring.reset()
    }

    @After
    fun tearDown() {
        EngineWiring.reset()
    }

    // ------------------------------------------------------------------- the engines

    @Test
    fun theProviderEngineDoesNotWriteTheStateOfTheProcess() = runBlocking {
        // The state before the engine runs: the network is allowed.
        OfflineSwitchPublisher.publishValue(false)
        val transport = CountingTransport()
        val engine = RemoteProviderEngine(FakeSettings(offlineOnly = true), transport)

        engine.suggest(request())

        // The engine asked the policy of its own snapshot and refused the request:
        // the transport was never touched.
        assertEquals(0, transport.callCount)
        // The state of the process is the one it was before: the engine wrote nothing.
        assertTrue(NetworkSwitch.isNetworkAllowed())
    }

    @Test
    fun theProviderEngineDoesNotTurnTheNetworkOnForTheWholeProcess() = runBlocking {
        // The master switch of the application is on: the state that the publisher set
        // stays as it is, the engine does not publish another one.
        OfflineSwitchPublisher.publishValue(true)
        val transport = CountingTransport()
        val engine = RemoteProviderEngine(FakeSettings(offlineOnly = true), transport)

        engine.suggest(request())

        // The request was refused before the transport was called.
        assertEquals(0, transport.callCount)
        // The state of the process did not move.
        assertFalse(NetworkSwitch.isNetworkAllowed())
    }

    @Test
    fun theWiringDoesNotWriteTheStateOfTheProcess() {
        // The state before the request: the network is allowed.
        OfflineSwitchPublisher.publishValue(false)
        val transport = CountingTransport()
        val settings = FakeSettings(offlineOnly = true)
        EngineWiring.configure(
            settingsSource = settings,
            networkPolicy = OfflineOnlyNetworkPolicy { settings.offlineOnly },
            remoteEngine = RemoteProviderEngine(settings, transport),
        )

        EngineWiring.remoteCandidates(EngineWiring.requestOf(context()))

        // The request was refused by the policy of the wiring: the transport was never
        // touched.
        assertEquals(0, transport.callCount)
        // The state of the process is the one it was before: the request wrote nothing.
        assertTrue(NetworkSwitch.isNetworkAllowed())
    }

    @Test
    fun theGuardDoesNotWriteTheStateOfTheProcess() {
        // The state before the read: the network is allowed.
        OfflineSwitchPublisher.publishValue(false)

        val policy = OfflineGuard.policyOf { true }

        // The policy follows the setting it was given.
        assertFalse(policy.isNetworkAllowed())
        // The state of the process is the one it was before: the read wrote nothing.
        assertTrue(NetworkSwitch.isNetworkAllowed())
    }

    // ----------------------------------------------------------- the switch of the user

    @Test
    fun theStateOfTheProcessFollowsTheSwitchOfTheSettings() = runBlocking {
        OfflineSwitchPublisher.publishValue(false)
        val store = ContextProviderSettingsStore(ContextProviderSettingsBackend(MapBackend()))
        val viewModel = ProviderViewModel(store, store)
        viewModel.load()

        // The user turns the switch of the settings on.
        viewModel.onOfflineOnlyChanged(true)

        // The state of the process follows the setting at once: the publisher published it.
        assertFalse(NetworkSwitch.isNetworkAllowed())
    }

    @Test
    fun theResetOfTheWiringPublishesTheDefaultState() {
        OfflineSwitchPublisher.publishValue(true)

        EngineWiring.reset()

        // The reset of the wiring goes through the publisher: the default is published.
        assertTrue(NetworkSwitch.isNetworkAllowed())
    }

    // --------------------------------------------------------------------- the helpers

    private fun context(
        composedData: ComposedData = ComposedData(InputPointers(0), false, "hel"),
        ngramContext: NgramContext = ngramContext("hello"),
        proximityInfoHandle: Long = 4242L,
        settingsValuesForSuggestion: SettingsValuesForSuggestion =
            SettingsValuesForSuggestion(false, false),
        sessionId: Int = 7,
        locale: Locale = Locale.US,
        weightForLocale: Float = 1.0f,
    ) = EngineWiring.RequestContext(
        composedData = composedData,
        ngramContext = ngramContext,
        proximityInfoHandle = proximityInfoHandle,
        settingsValuesForSuggestion = settingsValuesForSuggestion,
        sessionId = sessionId,
        locale = locale,
        weightForLocale = weightForLocale,
    )

    private fun ngramContext(vararg words: String): NgramContext {
        // NgramContext keeps the most recent word at index 0, the words are given here in
        // chronological order.
        val infos = words.reversed().map { word -> NgramContext.WordInfo(word) }.toTypedArray()
        return NgramContext(*infos)
    }

    private fun request(): SuggestRequest = SuggestRequest(
        text = "typing now",
        cursorPosition = 10,
        language = "en",
        ngramContext = ngramContext("hello"),
        proximityInfoHandle = 4242L,
        limit = 3,
        deadlineMs = 0L,
    )

    private class FakeSettings(
        private val enabled: Boolean = true,
        var offlineOnly: Boolean = false,
        private val baseUrl: String = "http://127.0.0.1:11434",
        private val apiKey: String = "",
        private val model: String = "test-model",
        private val maxContextTokens: Int = 32,
        private val timeoutMs: Int = 1500,
        private val type: String = "openai_compatible",
    ) : ProviderSettingsSource {

        override fun read(): ProviderConfig = ProviderConfig(
            enabled = enabled,
            offlineOnly = offlineOnly,
            baseUrl = baseUrl,
            apiKey = apiKey,
            model = model,
            maxContextTokens = maxContextTokens,
            timeoutMs = timeoutMs,
            type = type,
        )
    }

    /**
     * A transport that counts the calls: it never touches the network.
     */
    private class CountingTransport : ProviderHttpTransport {

        var callCount: Int = 0
            private set

        override fun execute(request: ProviderHttpRequest): ProviderHttpResponse {
            callCount++
            return ProviderHttpResponse(
                statusCode = 200,
                body = """{"choices":[{"message":{"role":"assistant","content":"alpha"}}]}""",
            )
        }
    }

    /**
     * The settings of the provider, in a map: no Android, no datastore.
     */
    private class MapBackend : ProviderSettingsBackend {

        private val values = HashMap<SettingsKey<*>, Any?>()

        override fun <T> get(key: SettingsKey<T>): T {
            val value = values[key]
            @Suppress("UNCHECKED_CAST")
            return if (value == null) key.default else value as T
        }

        override suspend fun <T> set(key: SettingsKey<T>, value: T) {
            values[key] = value
        }
    }
}
