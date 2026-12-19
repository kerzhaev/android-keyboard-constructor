/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.tts

import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.futo.inputmethod.latin.engine.ProviderSettings
import org.futo.inputmethod.latin.tts.TtsAudioFormat
import org.futo.inputmethod.latin.tts.TtsEngine
import org.futo.inputmethod.latin.tts.TtsEngineKind
import org.futo.inputmethod.latin.tts.TtsRequest
import org.futo.inputmethod.latin.tts.TtsResult
import org.futo.inputmethod.latin.tts.TtsVoice
import org.futo.inputmethod.latin.uix.SettingsKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tests of the view model of the screen of the synthesis.
 *
 * They run on a plain JVM: the view model talks to an injected reader, an
 * injected writer, an injected engine and an injected list of voices, so that
 * no Android class is needed here. The engine is the real selector of the layer
 * of the synthesis, so that the rules of the choice are the ones of the
 * product.
 */
class TtsViewModelTest {

    // ------------------------------------------------------------- the defaults

    @Test
    fun theStateIsBuiltFromTheDefaults() = runBlocking {
        val viewModel = viewModel()

        viewModel.load()

        val state = viewModel.state.value
        assertEquals(TtsEngineChoice.SYSTEM, state.engine)
        assertEquals("", state.baseUrl)
        assertEquals("", state.apiKey)
        assertEquals("", state.model)
        assertEquals("", state.voiceId)
        assertFalse(state.offlineOnly)
        assertFalse(state.busy)
        assertNull(state.message)
        assertTrue(state.systemVoices.isEmpty())
    }

    @Test
    fun theValuesAreReadFromTheSettings() = runBlocking {
        val backend = RecordingBackend()
        backend.values[TtsSettings.Engine] = "remote"
        backend.values[TtsSettings.BaseUrl] = "https://speech.example.com"
        backend.values[TtsSettings.ApiKey] = "sk-secret"
        backend.values[TtsSettings.Model] = "the-model"
        backend.values[TtsSettings.VoiceId] = "Alloy"
        val viewModel = viewModel(backend)

        viewModel.load()

        val state = viewModel.state.value
        assertEquals(TtsEngineChoice.REMOTE, state.engine)
        assertEquals("https://speech.example.com", state.baseUrl)
        assertEquals("sk-secret", state.apiKey)
        assertEquals("the-model", state.model)
        assertEquals("Alloy", state.voiceId)
    }

    @Test
    fun anUnknownEngineIsReadAsTheEngineOfTheSystem() {
        assertEquals(TtsEngineChoice.SYSTEM, TtsEngineChoice.from("what-is-this"))
        assertEquals(TtsEngineChoice.SYSTEM, TtsEngineChoice.from(""))
        assertEquals(TtsEngineChoice.SYSTEM, TtsEngineChoice.from("system"))
        assertEquals(TtsEngineChoice.REMOTE, TtsEngineChoice.from("remote"))
    }

    @Test
    fun theVoicesOfTheSystemAreReadFromTheSystem() = runBlocking {
        val viewModel = viewModel(voices = listOf(VOICE))

        viewModel.load()

        assertEquals(1, viewModel.state.value.systemVoices.size)
        assertEquals(VOICE, viewModel.state.value.systemVoices[0])
    }

    // ---------------------------------------------------------------- the writes

    @Test
    fun theValuesAreWrittenToTheFiveKeys() = runBlocking {
        val backend = RecordingBackend()
        val viewModel = viewModel(backend)
        viewModel.load()
        backend.writes.clear()

        viewModel.onEngineChanged(TtsEngineChoice.REMOTE)
        viewModel.onBaseUrlChanged("https://speech.example.com")
        viewModel.onApiKeyChanged("sk-secret")
        viewModel.onModelChanged("the-model")
        viewModel.onVoiceIdChanged("Alloy")

        assertEquals(5, backend.writes.size)
        assertEquals(TtsSettings.Engine to "remote", backend.writes[0])
        assertEquals(TtsSettings.BaseUrl to "https://speech.example.com", backend.writes[1])
        assertEquals(TtsSettings.ApiKey to "sk-secret", backend.writes[2])
        assertEquals(TtsSettings.Model to "the-model", backend.writes[3])
        assertEquals(TtsSettings.VoiceId to "Alloy", backend.writes[4])
    }

    @Test
    fun theStoreWritesOnlyWhatChanged() = runBlocking {
        val backend = RecordingBackend()
        val viewModel = viewModel(backend)
        viewModel.load()
        backend.writes.clear()

        viewModel.onModelChanged("the-model")
        assertEquals(1, backend.writes.size)

        // The value did not change: nothing is written at all.
        viewModel.onModelChanged("the-model")
        assertEquals(1, backend.writes.size)
    }

    @Test
    fun theMasterSwitchOfTheNetworkIsNeverWritten() = runBlocking {
        val backend = RecordingBackend()
        backend.values[ProviderSettings.OfflineOnly] = true
        val viewModel = viewModel(backend)
        viewModel.load()
        backend.writes.clear()

        viewModel.onModelChanged("the-model")

        assertEquals(1, backend.writes.size)
        assertEquals(TtsSettings.Model, backend.writes[0].first)
    }

    // --------------------------------------------------------------- the warnings

    @Test
    fun theOfflineModeShowsItsWarning() = runBlocking {
        val backend = RecordingBackend()
        backend.values[ProviderSettings.OfflineOnly] = true
        val viewModel = viewModel(backend)
        viewModel.load()

        assertTrue(viewModel.state.value.warnings.contains(TtsWarning.OFFLINE_MODE))
    }

    @Test
    fun theOfflineModeMeansTheEngineOfTheSystem() = runBlocking {
        val backend = RecordingBackend()
        backend.values[ProviderSettings.OfflineOnly] = true
        backend.values[TtsSettings.Engine] = "remote"
        backend.values[TtsSettings.BaseUrl] = "https://speech.example.com"
        backend.values[TtsSettings.ApiKey] = "sk-secret"
        val viewModel = viewModel(backend)
        viewModel.load()

        val state = viewModel.state.value
        assertFalse(state.remoteUsable)
        assertEquals("system", state.effectiveEngineId)
        assertTrue(state.warnings.contains(TtsWarning.REMOTE_UNUSABLE))
    }

    @Test
    fun theExternalEngineWithoutAnAddressIsNotUsable() = runBlocking {
        val backend = RecordingBackend()
        backend.values[TtsSettings.Engine] = "remote"
        backend.values[TtsSettings.ApiKey] = "sk-secret"
        val viewModel = viewModel(backend)
        viewModel.load()

        val state = viewModel.state.value
        assertFalse(state.remoteUsable)
        assertEquals("system", state.effectiveEngineId)
        assertTrue(state.warnings.contains(TtsWarning.MISSING_ADDRESS))
        assertTrue(state.warnings.contains(TtsWarning.REMOTE_UNUSABLE))
    }

    @Test
    fun theExternalEngineWithoutAKeyIsNotUsable() = runBlocking {
        val backend = RecordingBackend()
        backend.values[TtsSettings.Engine] = "remote"
        backend.values[TtsSettings.BaseUrl] = "https://speech.example.com"
        val viewModel = viewModel(backend)
        viewModel.load()

        val state = viewModel.state.value
        assertFalse(state.remoteUsable)
        assertEquals("system", state.effectiveEngineId)
        assertTrue(state.warnings.contains(TtsWarning.MISSING_KEY))
        assertTrue(state.warnings.contains(TtsWarning.REMOTE_UNUSABLE))
    }

    @Test
    fun theExternalEngineWithAnAddressAndAKeyIsUsable() = runBlocking {
        val backend = RecordingBackend()
        backend.values[TtsSettings.Engine] = "remote"
        backend.values[TtsSettings.BaseUrl] = "https://speech.example.com"
        backend.values[TtsSettings.ApiKey] = "sk-secret"
        val viewModel = viewModel(backend)
        viewModel.load()

        val state = viewModel.state.value
        assertTrue(state.remoteUsable)
        assertEquals("remote", state.effectiveEngineId)
        assertTrue(state.warnings.isEmpty())
    }

    // ------------------------------------------------------------------ the check

    @Test
    fun theCheckCallsTheEngineOfTheSelectorAndShowsTheResult() = runBlocking {
        val engine = FakeEngine(TtsEngineKind.SYSTEM, "system")
        val viewModel = viewModel(system = engine)
        viewModel.load()

        viewModel.check()

        assertEquals(1, engine.requests.size)
        assertEquals(TtsViewModel.TEST_TEXT, engine.requests[0].text)
        assertEquals(TtsMessage.OK, viewModel.state.value.message)
        assertFalse(viewModel.state.value.busy)
    }

    @Test
    fun theCheckUsesTheExternalEngineWhenItIsUsable() = runBlocking {
        val system = FakeEngine(TtsEngineKind.SYSTEM, "system")
        val remote = FakeEngine(TtsEngineKind.REMOTE, "remote")
        val backend = RecordingBackend()
        backend.values[TtsSettings.Engine] = "remote"
        backend.values[TtsSettings.BaseUrl] = "https://speech.example.com"
        backend.values[TtsSettings.ApiKey] = "sk-secret"
        val viewModel = viewModel(backend, system = system, remote = remote)
        viewModel.load()

        viewModel.check()

        assertEquals(0, system.requests.size)
        assertEquals(1, remote.requests.size)
        assertEquals("remote", viewModel.state.value.effectiveEngineId)
        assertEquals(TtsMessage.OK, viewModel.state.value.message)
    }

    @Test
    fun theCheckUsesTheEngineOfTheSystemWhenTheExternalOneIsNotUsable() = runBlocking {
        val system = FakeEngine(TtsEngineKind.SYSTEM, "system")
        val remote = FakeEngine(TtsEngineKind.REMOTE, "remote")
        val backend = RecordingBackend()
        backend.values[TtsSettings.Engine] = "remote"
        val viewModel = viewModel(backend, system = system, remote = remote)
        viewModel.load()

        viewModel.check()

        assertEquals(1, system.requests.size)
        assertEquals(0, remote.requests.size)
    }

    @Test
    fun theRequestCarriesTheVoiceOfTheSystem() = runBlocking {
        val engine = FakeEngine(TtsEngineKind.SYSTEM, "system")
        val viewModel = viewModel(system = engine, voices = listOf(VOICE))
        viewModel.load()
        viewModel.onVoiceIdChanged(VOICE.id)

        viewModel.check()

        val voice = engine.requests[0].voice
        assertNotNull(voice)
        // The engine of the system knows its voices by their name.
        assertEquals(VOICE.name, voice!!.name)
        assertEquals(VOICE.language, voice.language)
    }

    @Test
    fun theRequestCarriesTheNameOfTheVoiceOfTheService() = runBlocking {
        val engine = FakeEngine(TtsEngineKind.REMOTE, "remote")
        val backend = RecordingBackend()
        backend.values[TtsSettings.Engine] = "remote"
        backend.values[TtsSettings.BaseUrl] = "https://speech.example.com"
        backend.values[TtsSettings.ApiKey] = "sk-secret"
        val viewModel = viewModel(backend, remote = engine)
        viewModel.load()
        viewModel.onVoiceIdChanged("Alloy")

        viewModel.check()

        val voice = engine.requests[0].voice
        assertNotNull(voice)
        // The service knows its voices by their name.
        assertEquals("Alloy", voice!!.name)
    }

    @Test
    fun aFailureOfTheEngineIsShownAndDoesNotCrash() = runBlocking {
        val engine = FakeEngine(TtsEngineKind.SYSTEM, "system") {
            TtsResult(audio = null, format = TtsAudioFormat.UNKNOWN, engineId = "system", error = "it failed")
        }
        val viewModel = viewModel(system = engine)
        viewModel.load()

        viewModel.check()

        val state = viewModel.state.value
        assertEquals(TtsMessage.FAILED, state.message)
        assertEquals("it failed", state.detail)
        assertFalse(state.busy)
    }

    @Test
    fun anErrorOfTheEngineIsShownAndDoesNotCrash() = runBlocking {
        val engine = FakeEngine(TtsEngineKind.SYSTEM, "system") {
            throw IllegalStateException("the secret text of the user")
        }
        val viewModel = viewModel(system = engine)
        viewModel.load()

        viewModel.check()

        val state = viewModel.state.value
        assertEquals(TtsMessage.ERROR, state.message)
        assertFalse(state.busy)
        // The detail never carries the text of the user.
        assertFalse(state.toString().contains("the secret text of the user"))
    }

    @Test
    fun theCancellationOfTheCallerIsNotSwallowed() {
        val engine = FakeEngine(TtsEngineKind.SYSTEM, "system") {
            throw CancellationException("the caller went away")
        }
        val viewModel = viewModel(system = engine)

        val thrown = runCatching { runBlocking { viewModel.check() } }.exceptionOrNull()

        assertTrue(thrown is CancellationException)
    }

    @Test
    fun theEngineIsNeverCalledOnTheThreadOfTheUserInterface() = runBlocking {
        val engine = FakeEngine(TtsEngineKind.SYSTEM, "system")
        val viewModel = viewModel(system = engine)
        viewModel.load()

        viewModel.check()

        assertEquals(1, engine.threads.size)
        assertTrue(engine.threads[0].startsWith(IO_THREAD_NAME))
        assertFalse(engine.threads[0] == Thread.currentThread().name)
    }

    // ----------------------------------------------------------------- the secret

    @Test
    fun theKeyNeverAppearsInThePrintedState() {
        val state = TtsUiState(apiKey = "sk-secret-key-of-the-user")
        assertFalse(state.toString().contains("sk-secret-key-of-the-user"))
        assertTrue(state.toString().contains("apiKey=***"))
    }

    @Test
    fun theKeyNeverAppearsInThePrintedSnapshot() {
        val snapshot = TtsSettingsSnapshot(apiKey = "sk-secret-key-of-the-user")
        assertFalse(snapshot.toString().contains("sk-secret-key-of-the-user"))
        assertTrue(snapshot.toString().contains("apiKey=***"))
    }

    @Test
    fun theKeyNeverAppearsInTheDetailOfAFailure() {
        val detail = TtsViewModel.safeDetail("the key sk-secret failed", "sk-secret")
        assertNotNull(detail)
        assertFalse(detail!!.contains("sk-secret"))
    }

    @Test
    fun theFieldOfTheKeyIsAlwaysMasked() = runBlocking {
        val viewModel = viewModel()

        viewModel.load()

        assertTrue(viewModel.state.value.apiKeyMasked)
    }

    // --------------------------------------------------------------------- helper

    /**
     * The view model of the tests: the engine and the voices of the system are
     * given, the work runs on the thread of the tests of the IO.
     *
     * The engine is chosen by the real selector of the layer of the synthesis, so
     * that the rules of the choice are the ones of the product.
     */
    private fun viewModel(
        backend: RecordingBackend = RecordingBackend(),
        system: FakeEngine = FakeEngine(TtsEngineKind.SYSTEM, "system"),
        remote: FakeEngine = FakeEngine(TtsEngineKind.REMOTE, "remote"),
        voices: List<TtsVoice> = emptyList(),
    ): TtsViewModel {
        val store = TtsSettingsStore(backend)
        val provider = SelectorTtsEngineProvider(system) { remote }
        return TtsViewModel(
            reader = store,
            writer = store,
            engineProvider = provider,
            systemVoices = TtsSystemVoiceProvider { voices },
            player = SilentSpeechPlayer(),
            ioDispatcher = IO_EXECUTOR.asCoroutineDispatcher(),
        )
    }

    /**
     * The engine of the tests: it keeps the requests it received and it answers
     * what the test asks for.
     */
    private class FakeEngine(
        override val kind: TtsEngineKind,
        override val id: String,
        private val answer: (TtsRequest) -> TtsResult = { request ->
            TtsResult(
                audio = byteArrayOf(1, 2, 3),
                format = TtsAudioFormat.MP3,
                engineId = id,
            )
        },
    ) : TtsEngine {

        override val requiresNetwork: Boolean = kind == TtsEngineKind.REMOTE

        /** Every request the engine received. */
        val requests: MutableList<TtsRequest> = mutableListOf()

        /** The name of the thread every call of the engine ran on. */
        val threads: MutableList<String> = mutableListOf()

        override suspend fun synthesize(request: TtsRequest): TtsResult {
            requests.add(request)
            threads.add(Thread.currentThread().name)
            return answer(request)
        }
    }

    /**
     * The player of the tests: it plays everything and it says that it did.
     *
     * The playback itself is verified in `TtsSpeechPlaybackTest`.
     */
    private class SilentSpeechPlayer : SpeechPlayer {

        override suspend fun play(bytes: ByteArray): Boolean = true
    }

    /**
     * The datastore of the tests: it keeps the values and it records every
     * write.
     */
    private class RecordingBackend : TtsSettingsBackend {

        /** The values that are stored. */
        val values: MutableMap<SettingsKey<*>, Any?> = mutableMapOf()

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

    companion object {

        /** The name of the thread the engine of the tests runs on. */
        private const val IO_THREAD_NAME = "tts-test-io"

        /** A voice of the system. */
        private val VOICE = TtsVoice(id = "en-us-x-sfg", name = "Samantha", language = "en-US")

        /**
         * The thread of the work of the tests.
         *
         * It is a daemon, so that it never keeps the JVM of the tests alive.
         */
        private val IO_EXECUTOR: ExecutorService =
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, IO_THREAD_NAME).apply { isDaemon = true }
            }
    }
}
