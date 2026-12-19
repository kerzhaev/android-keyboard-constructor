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
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.futo.inputmethod.latin.NgramContext
import org.futo.inputmethod.latin.engine.ProviderSettings
import org.futo.inputmethod.latin.engine.SuggestRequest
import org.futo.inputmethod.latin.engine.provider.ProviderConfig
import org.futo.inputmethod.latin.engine.provider.ProviderHttpRequest
import org.futo.inputmethod.latin.engine.provider.ProviderHttpResponse
import org.futo.inputmethod.latin.engine.provider.ProviderHttpTransport
import org.futo.inputmethod.latin.engine.provider.ProviderLogger
import org.futo.inputmethod.latin.engine.provider.ProviderRequestLog
import org.futo.inputmethod.latin.engine.provider.ProviderSettingsSource
import org.futo.inputmethod.latin.engine.provider.RemoteProviderEngine
import org.futo.inputmethod.latin.network.NetworkSwitch
import org.futo.inputmethod.latin.uix.SettingsKey
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The tests of the switch "write the content of the requests and of the answers".
 *
 * They run on a plain JVM: no Robolectric and no Android. The transport of the engine is
 * always a fake, so that no test performs a real network call.
 *
 * The chain that is proved here is the chain of the product: the switch of the screen writes the
 * frozen setting `ai_provider_log_write_content` through the backend of the settings, the engine
 * reads the settings of the application with the same frozen key, and the journal writes the
 * content of the request and of the answer only when that setting is on. The setting of the
 * user is the only value that decides it: there is no copy of the option in the process.
 */
class ProviderLogContentTest {

    @Before
    fun setUp() {
        ProviderRequestLog.erase()
        NetworkSwitch.setOfflineOnly(false)
    }

    @After
    fun tearDown() {
        // The journal and the master switch of the network are process wide: they are
        // reset after every test, so that the other suites are not affected.
        ProviderRequestLog.erase()
        NetworkSwitch.setOfflineOnly(false)
    }

    // ------------------------------------------ the switch writes the frozen setting

    @Test
    fun theSwitchOfTheScreenWritesTheFrozenSettingThroughTheBackend() {
        val backend = RecordingBackend()
        val model = TestModel(backend)

        model.viewModel.onWriteContentChanged(true)
        model.runPending()

        // The switch writes the frozen key of the contract, through the backend of the
        // settings, and nothing else.
        assertEquals(1, backend.writes.size)
        val write = backend.writes.single()
        assertEquals(ProviderSettings.LogWriteContent, write.first)
        assertEquals(true, write.second as Boolean)
        // The key is the one of the contract: the engine reads exactly this key.
        assertEquals("ai_provider_log_write_content", ProviderSettings.LogWriteContent.key.name)
    }

    @Test
    fun theSwitchOfTheScreenWritesTheValueThatWasChosen() {
        val backend = RecordingBackend()
        val model = TestModel(backend)

        model.viewModel.onWriteContentChanged(true)
        model.runPending()
        model.viewModel.onWriteContentChanged(false)
        model.runPending()

        assertEquals(2, backend.writes.size)
        assertEquals(true, backend.writes[0].second as Boolean)
        assertEquals(false, backend.writes[1].second as Boolean)
        assertEquals(false, backend.get(ProviderSettings.LogWriteContent))
    }

    @Test
    fun theJournalFollowsTheStoredValueOfTheSetting() = runBlocking {
        val backend = providerBackend()
        val model = TestModel(backend)
        val transport = RecordingTransport(response("alpha"))

        // The user switches the option on: the setting of the application is written.
        model.viewModel.onWriteContentChanged(true)
        model.runPending()

        // The engine reads the settings of the application, the same frozen key.
        val engine = RemoteProviderEngine(
            BackendSettingsSource(backend),
            transport,
            RecordingLogger(),
        )
        engine.suggest(request(ngramContext("hello")))

        // The journal keeps the content of the request and of the answer, because the
        // setting of the user says so.
        val kept = ProviderRequestLog.entries().single()
        assertEquals("hello", kept.requestContent)
        assertEquals("alpha", kept.responseContent)

        // The user switches the option off: the setting of the application is written again.
        ProviderRequestLog.erase()
        model.viewModel.onWriteContentChanged(false)
        model.runPending()

        engine.suggest(request(ngramContext("hello")))

        // The journal keeps the request and its outcome, but no content at all.
        val dropped = ProviderRequestLog.entries().single()
        assertEquals(1, dropped.requestWords)
        assertNull(dropped.requestContent)
        assertNull(dropped.responseContent)
    }

    // ------------------------------------------- the screen shows the setting itself

    @Test
    fun theStateOfTheScreenIsTheOneOfTheSetting() {
        // The setting is on: the screen shows the setting of the user.
        val backend = RecordingBackend(stored(ProviderSettings.LogWriteContent to true))
        val model = TestModel(backend)

        model.viewModel.load()
        model.runPending()

        assertTrue(model.viewModel.state.value.writeContent)
    }

    @Test
    fun theStateOfTheScreenIsOffWhenTheSettingIsOff() {
        val backend = RecordingBackend(stored(ProviderSettings.LogWriteContent to false))
        val model = TestModel(backend)

        model.viewModel.load()
        model.runPending()

        assertFalse(model.viewModel.state.value.writeContent)
    }

    // ------------------------------------------------ the path of the product

    @Test
    fun theEngineWritesTheContentWhenTheSettingIsOn() = runBlocking {
        val backend = providerBackend()
        val model = TestModel(backend)

        // The user switches the option on: the setting of the application is written.
        model.viewModel.onWriteContentChanged(true)
        model.runPending()

        // The engine reads the settings of the application, the same frozen key.
        val transport = RecordingTransport(response("alpha"))
        val engine = RemoteProviderEngine(
            BackendSettingsSource(backend),
            transport,
            RecordingLogger(),
        )
        engine.suggest(request(ngramContext("hello")))

        // The request really went out: the journal is not empty because nothing happened.
        assertEquals(1, transport.callCount)
        val entry = ProviderRequestLog.entries().single()
        assertEquals(ProviderRequestLog.REASON_OK, entry.reason)
        assertEquals(1, entry.requestWords)
        // The journal holds the content of the request and the content of the answer.
        assertEquals("hello", entry.requestContent)
        assertEquals("alpha", entry.responseContent)
    }

    @Test
    fun theEngineDoesNotWriteTheContentWhenTheSettingIsOff() = runBlocking {
        val backend = providerBackend()
        val model = TestModel(backend)

        // The user switches the option off: the setting of the application is written.
        model.viewModel.onWriteContentChanged(false)
        model.runPending()

        val transport = RecordingTransport(response("alpha"))
        val engine = RemoteProviderEngine(
            BackendSettingsSource(backend),
            transport,
            RecordingLogger(),
        )
        engine.suggest(request(ngramContext("hello")))

        // The request really went out: the journal is not empty because nothing happened.
        assertEquals(1, transport.callCount)
        // The journal holds the request and its outcome, but no content at all.
        val entry = ProviderRequestLog.entries().single()
        assertEquals(ProviderRequestLog.REASON_OK, entry.reason)
        assertNull(entry.requestContent)
        assertNull(entry.responseContent)
        assertEquals(1, entry.requestWords)
    }

    @Test
    fun theJournalKeepsTheContentOnlyOfTheRequestsMadeWhileTheSettingWasOn() = runBlocking {
        val backend = providerBackend()
        val model = TestModel(backend)
        val transport = RecordingTransport(response("alpha"))
        val engine = RemoteProviderEngine(
            BackendSettingsSource(backend),
            transport,
            RecordingLogger(),
        )

        // The setting is off: the request carries the content of the user, the journal
        // keeps no content at all.
        model.viewModel.onWriteContentChanged(false)
        model.runPending()
        engine.suggest(request(ngramContext("hello")))

        // The user switches the option on: the next request is journalled with its content.
        model.viewModel.onWriteContentChanged(true)
        model.runPending()
        engine.suggest(request(ngramContext("world")))

        // The same journal holds both requests: the content is there only for the one
        // that was made while the setting of the user was on.
        val entries = ProviderRequestLog.entries()
        assertEquals(2, entries.size)
        assertEquals(1, entries[0].requestWords)
        assertNull(entries[0].requestContent)
        assertNull(entries[0].responseContent)
        assertEquals("world", entries[1].requestContent)
        assertEquals("alpha", entries[1].responseContent)
    }

    // ------------------------------------------- the write survives the closed screen

    @Test
    fun theWriteOfTheSwitchSurvivesTheClosingOfTheScreen() {
        val backend = SuspendingBackend()
        val model = TestModel(backend)

        // The user taps the switch and the screen leaves the composition in the same
        // frame: the scope of the composition dies at that moment.
        model.viewModel.onWriteContentChanged(true)
        model.compositionScope.cancel()
        model.runPending()

        // The value reached the setting, even though the screen is gone.
        assertTrue(
            backend.writes.any { (key, value) ->
                key == ProviderSettings.LogWriteContent && value == true
            }
        )
    }

    // --------------------------------------------------------------------- helper

    /**
     * The model of the screen, with the scopes of the tests.
     *
     * The scope of the composition and the scope that carries the write are two different
     * scopes: that is the whole point of the model.
     */
    private class TestModel(backend: ProviderSettingsBackend) {

        private val dispatcher = ManualDispatcher()

        /** The scope of the composition of the screen. */
        val compositionScope: CoroutineScope = CoroutineScope(dispatcher + Job())

        /** The scope that carries the write of the option: it outlives the composition. */
        val writeScope: CoroutineScope = CoroutineScope(dispatcher + Job())

        val viewModel: ProviderLogViewModel =
            ProviderLogViewModel(backend, compositionScope, writeScope)

        /** Runs everything that was queued. */
        fun runPending() = dispatcher.runPending()
    }

    /**
     * The datastore of a provider that is able to work: the request really goes out.
     */
    private fun providerBackend(): RecordingBackend = RecordingBackend(stored())

    /**
     * The values of the settings of a provider that is able to work.
     */
    private fun stored(vararg values: Pair<SettingsKey<*>, Any?>): MutableMap<SettingsKey<*>, Any?> {
        val map = mutableMapOf<SettingsKey<*>, Any?>()
        map[ProviderSettings.Enabled] = true
        map[ProviderSettings.OfflineOnly] = false
        map[ProviderSettings.Type] = "openai_compatible"
        map[ProviderSettings.BaseUrl] = "http://127.0.0.1:11434"
        map[ProviderSettings.Model] = "test-model"
        map[ProviderSettings.MaxContextTokens] = 32
        map[ProviderSettings.TimeoutMs] = 1500
        map.putAll(values)
        return map
    }

    /**
     * The datastore of the tests: it keeps the values and it records every write.
     */
    private class RecordingBackend(
        private val values: MutableMap<SettingsKey<*>, Any?> = mutableMapOf(),
    ) : ProviderSettingsBackend {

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
     * A datastore that answers later, like the real one: the value is written when the
     * caller is resumed, not when the call is made.
     */
    private class SuspendingBackend : ProviderSettingsBackend {

        private val values: MutableMap<SettingsKey<*>, Any?> = mutableMapOf()

        /** Every write, in the order it happened. */
        val writes: MutableList<Pair<SettingsKey<*>, Any?>> = mutableListOf()

        @Suppress("UNCHECKED_CAST")
        override fun <T> get(key: SettingsKey<T>): T {
            val stored = values[key] ?: return key.default
            return stored as T
        }

        override suspend fun <T> set(key: SettingsKey<T>, value: T) {
            // The datastore answers later: the write is applied when the caller is
            // resumed, so that a write that was cancelled is never applied.
            yield()
            values[key] = value
            writes.add(key to value)
        }
    }

    /**
     * The settings of the application, read by the engine.
     *
     * It reads the frozen keys of the settings, exactly like the production source
     * [org.futo.inputmethod.latin.engine.provider.ContextProviderSettingsSource] does; the
     * datastore of the application is replaced by the backend of the test, so that the
     * whole chain can be walked on a plain JVM.
     */
    private class BackendSettingsSource(
        private val backend: ProviderSettingsBackend,
    ) : ProviderSettingsSource {

        override fun read(): ProviderConfig = ProviderConfig(
            enabled = backend.get(ProviderSettings.Enabled),
            offlineOnly = backend.get(ProviderSettings.OfflineOnly),
            baseUrl = backend.get(ProviderSettings.BaseUrl),
            apiKey = backend.get(ProviderSettings.ApiKey),
            model = backend.get(ProviderSettings.Model),
            maxContextTokens = backend.get(ProviderSettings.MaxContextTokens),
            timeoutMs = backend.get(ProviderSettings.TimeoutMs),
            type = backend.get(ProviderSettings.Type),
            logWriteContent = backend.get(ProviderSettings.LogWriteContent),
        )
    }

    /**
     * A dispatcher that does nothing until it is told to.
     *
     * It is the model of the dispatcher of the composition: the body of a coroutine is
     * queued and only runs when the thread comes back to it.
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

    private class RecordingTransport(
        private val response: ProviderHttpResponse = ProviderHttpResponse(200, "{}"),
    ) : ProviderHttpTransport {

        var callCount: Int = 0
            private set

        override fun execute(request: ProviderHttpRequest): ProviderHttpResponse {
            callCount++
            return response
        }
    }

    private class RecordingLogger : ProviderLogger {

        val messages: MutableList<String> = mutableListOf()

        override fun log(message: String) {
            messages.add(message)
        }
    }

    private fun ngramContext(vararg words: String): NgramContext {
        // NgramContext keeps the most recent word at index 0, the words are given here in
        // chronological order.
        val infos = words.reversed().map { word -> NgramContext.WordInfo(word) }.toTypedArray()
        return NgramContext(*infos)
    }

    private fun request(
        ngramContext: NgramContext,
        text: String = "typing now",
        limit: Int = 3,
        deadlineMs: Long = 0L,
    ): SuggestRequest = SuggestRequest(
        text = text,
        cursorPosition = text.length,
        language = "en",
        ngramContext = ngramContext,
        proximityInfoHandle = 4242L,
        limit = limit,
        deadlineMs = deadlineMs,
    )

    private fun response(content: String): ProviderHttpResponse = ProviderHttpResponse(
        statusCode = 200,
        body = """{"choices":[{"message":{"role":"assistant","content":"$content"}}]}""",
    )
}
