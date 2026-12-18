/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.transform

import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.futo.inputmethod.latin.engine.ProviderType
import org.futo.inputmethod.latin.engine.provider.ProviderConfig
import org.futo.inputmethod.latin.engine.provider.ProviderSettingsSource
import org.futo.inputmethod.latin.engine.transform.TextTransformEngine
import org.futo.inputmethod.latin.engine.transform.TextTransformRequest
import org.futo.inputmethod.latin.engine.transform.TextTransformResult
import org.futo.inputmethod.latin.engine.transform.TransformKind
import org.futo.inputmethod.latin.uix.SettingsKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tests of the view model of the screen of the transformation.
 *
 * They run on a plain JVM: the view model talks to an injected reader, an
 * injected writer, an injected engine, an injected source of the settings of
 * the provider and an injected language, so that no Android class is needed
 * here.
 */
class TransformViewModelTest {

    // ------------------------------------------------------------- the defaults

    @Test
    fun theStateIsBuiltFromTheDefaults() {
        val backend = RecordingBackend()
        val store = TransformSettingsStore(backend)
        val viewModel = viewModel(store, FakeEngine())

        viewModel.load()

        val state = viewModel.state.value
        assertEquals(TransformKind.FIX, state.kind)
        assertEquals("", state.targetLanguage)
        assertEquals("", state.instruction)
        assertFalse(state.busy)
        assertNull(state.message)
        assertNull(state.result)
        assertFalse(state.needsInstruction)
        assertFalse(state.needsTargetLanguage)
    }

    @Test
    fun theValuesAreReadFromTheSettings() {
        val backend = RecordingBackend()
        backend.values[TransformSettings.Kind] = "rephrase"
        backend.values[TransformSettings.TargetLanguage] = "de"
        backend.values[TransformSettings.Instruction] = "make it shorter"
        val store = TransformSettingsStore(backend)
        val viewModel = viewModel(store, FakeEngine())

        viewModel.load()

        val state = viewModel.state.value
        assertEquals(TransformKind.REPHRASE, state.kind)
        assertEquals("de", state.targetLanguage)
        assertEquals("make it shorter", state.instruction)
    }

    @Test
    fun anUnknownKindIsReadAsFix() {
        assertEquals(TransformKind.FIX, transformKindOf("what-is-this"))
        assertEquals(TransformKind.FIX, transformKindOf(""))
        assertEquals(TransformKind.REPHRASE, transformKindOf("rephrase"))
        assertEquals("fix", transformKindId(TransformKind.FIX))
        assertEquals("translate", transformKindId(TransformKind.TRANSLATE))
        assertEquals("custom", transformKindId(TransformKind.CUSTOM))
    }

    // ---------------------------------------------------------------- the writes

    @Test
    fun theValuesAreWrittenToTheThreeKeys() = runBlocking {
        val backend = RecordingBackend()
        val store = TransformSettingsStore(backend)
        val viewModel = viewModel(store, FakeEngine())
        viewModel.load()
        backend.writes.clear()

        viewModel.onKindChanged(TransformKind.TRANSLATE)
        viewModel.onTargetLanguageChanged("de")
        viewModel.onInstructionChanged("be brief")

        assertEquals(3, backend.writes.size)
        assertEquals(TransformSettings.Kind to "translate", backend.writes[0])
        assertEquals(TransformSettings.TargetLanguage to "de", backend.writes[1])
        assertEquals(TransformSettings.Instruction to "be brief", backend.writes[2])
    }

    @Test
    fun theStoreWritesOnlyWhatChanged() = runBlocking {
        val backend = RecordingBackend()
        val store = TransformSettingsStore(backend)
        val viewModel = viewModel(store, FakeEngine())
        viewModel.load()
        backend.writes.clear()

        viewModel.onKindChanged(TransformKind.SHORTEN)
        assertEquals(1, backend.writes.size)

        // The value did not change: nothing is written at all.
        viewModel.onKindChanged(TransformKind.SHORTEN)
        assertEquals(1, backend.writes.size)
    }

    // --------------------------------------------------------------- the refusals

    @Test
    fun aCustomRewritingWithoutAnInstructionIsRefusedAndTheEngineIsNotCalled() =
        runBlocking {
            val engine = FakeEngine()
            val viewModel = viewModel(TransformSettingsStore(RecordingBackend()), engine)
            viewModel.load()
            viewModel.onKindChanged(TransformKind.CUSTOM)

            viewModel.transform("some text")

            assertTrue(engine.requests.isEmpty())
            assertEquals(TransformMessage.MISSING_INSTRUCTION, viewModel.state.value.message)
            assertNull(viewModel.state.value.result)
            assertFalse(viewModel.state.value.busy)
        }

    @Test
    fun aTranslationWithoutATargetLanguageIsRefusedAndTheEngineIsNotCalled() =
        runBlocking {
            val engine = FakeEngine()
            val viewModel = viewModel(TransformSettingsStore(RecordingBackend()), engine)
            viewModel.load()
            viewModel.onKindChanged(TransformKind.TRANSLATE)

            viewModel.transform("some text")

            assertTrue(engine.requests.isEmpty())
            assertEquals(TransformMessage.MISSING_TARGET_LANGUAGE, viewModel.state.value.message)
            assertNull(viewModel.state.value.result)
        }

    @Test
    fun anEmptyTextIsRefusedAndTheEngineIsNotCalled() = runBlocking {
        val engine = FakeEngine()
        val viewModel = viewModel(TransformSettingsStore(RecordingBackend()), engine)
        viewModel.load()

        viewModel.transform("   ")

        assertTrue(engine.requests.isEmpty())
        assertEquals(TransformMessage.EMPTY_TEXT, viewModel.state.value.message)
    }

    // ---------------------------------------------------------------- the request

    @Test
    fun theRequestCarriesTheKindTheLanguageAndTheTargetLanguage() = runBlocking {
        val engine = FakeEngine()
        val viewModel = viewModel(TransformSettingsStore(RecordingBackend()), engine)
        viewModel.load()
        viewModel.onKindChanged(TransformKind.TRANSLATE)
        viewModel.onTargetLanguageChanged("de")

        viewModel.transform("hello")

        assertEquals(1, engine.requests.size)
        val request = engine.requests[0]
        assertEquals("hello", request.text)
        assertEquals(TransformKind.TRANSLATE, request.kind)
        assertEquals("en", request.language)
        assertEquals("de", request.targetLanguage)
        assertNull(request.instruction)
    }

    @Test
    fun theInstructionTravelsWithACustomRewriting() = runBlocking {
        val engine = FakeEngine()
        val viewModel = viewModel(TransformSettingsStore(RecordingBackend()), engine)
        viewModel.load()
        viewModel.onKindChanged(TransformKind.CUSTOM)
        viewModel.onInstructionChanged("make it a title")

        viewModel.transform("hello")

        val request = engine.requests[0]
        assertEquals(TransformKind.CUSTOM, request.kind)
        assertEquals("make it a title", request.instruction)
        assertNull(request.targetLanguage)
    }

    @Test
    fun theDeadlineOfTheRequestIsTheTimeoutOfTheProvider() = runBlocking {
        val engine = FakeEngine()
        val viewModel = viewModel(
            TransformSettingsStore(RecordingBackend()),
            engine,
            provider = providerSource(timeoutMs = 4321),
        )
        viewModel.load()

        viewModel.transform("hello")

        assertEquals(4321L, engine.requests[0].deadlineMs)
    }

    // ------------------------------------------------------------------ the result

    @Test
    fun theResultAndTheAlternativesAreShown() = runBlocking {
        val engine = FakeEngine { request ->
            TextTransformResult(
                original = request.text,
                transformed = "Hello!",
                alternatives = listOf("Hi!", "Hey!", "Hello there!", "one too many"),
                engineId = "fake_engine",
                changed = true,
            )
        }
        val viewModel = viewModel(TransformSettingsStore(RecordingBackend()), engine)
        viewModel.load()

        viewModel.transform("hello")

        val result = viewModel.state.value.result
        assertNotNull(result)
        assertEquals("hello", result!!.original)
        assertEquals("Hello!", result.transformed)
        // At most three alternatives are shown.
        assertEquals(3, result.alternatives.size)
        assertEquals("Hi!", result.alternatives[0])
        assertTrue(result.changed)
        assertNull(viewModel.state.value.message)
        assertFalse(viewModel.state.value.busy)
    }

    @Test
    fun theEngineIsNeverCalledOnTheThreadOfTheUserInterface() = runBlocking {
        val engine = FakeEngine()
        val viewModel = viewModel(TransformSettingsStore(RecordingBackend()), engine)
        viewModel.load()

        viewModel.transform("hello")

        assertEquals(1, engine.threads.size)
        // The name of the thread of the dispatcher is the one of the test, with
        // the mark of the coroutine that the runtime adds to it.
        assertTrue(engine.threads[0].startsWith(IO_THREAD_NAME))
        assertFalse(engine.threads[0] == Thread.currentThread().name)
    }

    @Test
    fun anErrorOfTheEngineIsShownAndDoesNotCrash() = runBlocking {
        val engine = FakeEngine { throw IllegalStateException("the secret text of the user") }
        val viewModel = viewModel(TransformSettingsStore(RecordingBackend()), engine)
        viewModel.load()

        viewModel.transform("hello")

        val state = viewModel.state.value
        assertEquals(TransformMessage.ERROR, state.message)
        assertNull(state.result)
        assertFalse(state.busy)
        // The detail never carries the text of the user.
        assertFalse(state.toString().contains("the secret text of the user"))
    }

    @Test
    fun theCancellationOfTheCallerIsNotSwallowed() {
        val engine = FakeEngine { throw CancellationException("the caller went away") }
        val viewModel = viewModel(TransformSettingsStore(RecordingBackend()), engine)

        val thrown = runCatching { runBlocking { viewModel.transform("hello") } }.exceptionOrNull()

        assertTrue(thrown is CancellationException)
    }

    // ------------------------------------------------------- nothing happened

    @Test
    fun nothingHappenedIsNotShownAsAResult() = runBlocking {
        val engine = FakeEngine { request ->
            TextTransformResult(
                original = request.text,
                transformed = request.text,
                alternatives = emptyList(),
                engineId = "fake_engine",
                changed = false,
            )
        }
        val viewModel = viewModel(TransformSettingsStore(RecordingBackend()), engine)
        viewModel.load()

        viewModel.transform("hello")

        val state = viewModel.state.value
        assertNull(state.result)
        assertEquals(TransformMessage.NOTHING_HAPPENED, state.message)
    }

    @Test
    fun theReasonIsShownWhenTheProviderIsOff() = runBlocking {
        val engine = FakeEngine()
        val viewModel = viewModel(
            TransformSettingsStore(RecordingBackend()),
            engine,
            provider = providerSource(type = ProviderType.OFF.id),
        )
        viewModel.load()

        viewModel.transform("hello")

        assertEquals(TransformMessage.PROVIDER_OFF, viewModel.state.value.message)
        assertNull(viewModel.state.value.result)
    }

    @Test
    fun theReasonIsShownWhenTheProviderIsDisabled() = runBlocking {
        val engine = FakeEngine()
        val viewModel = viewModel(
            TransformSettingsStore(RecordingBackend()),
            engine,
            provider = providerSource(enabled = false),
        )
        viewModel.load()

        viewModel.transform("hello")

        assertEquals(TransformMessage.PROVIDER_DISABLED, viewModel.state.value.message)
    }

    @Test
    fun theReasonIsShownWhenTheKeyboardWorksOffline() = runBlocking {
        val engine = FakeEngine()
        val viewModel = viewModel(
            TransformSettingsStore(RecordingBackend()),
            engine,
            provider = providerSource(offlineOnly = true),
        )
        viewModel.load()

        viewModel.transform("hello")

        assertEquals(TransformMessage.OFFLINE_ONLY, viewModel.state.value.message)
    }

    // ------------------------------------------------------------ the application

    @Test
    fun theTextTheUserChoseIsTheOneThatIsApplied() = runBlocking {
        val viewModel = viewModel(TransformSettingsStore(RecordingBackend()), FakeEngine())
        viewModel.load()

        viewModel.apply("Hello!")

        assertEquals("Hello!", viewModel.state.value.applied)
        viewModel.onApplied()
        assertNull(viewModel.state.value.applied)
    }

    @Test
    fun theResultIsForgottenWhenTheUserGivesUp() = runBlocking {
        val engine = FakeEngine { request ->
            TextTransformResult(
                original = request.text,
                transformed = "Hello!",
                alternatives = emptyList(),
                engineId = "fake_engine",
                changed = true,
            )
        }
        val viewModel = viewModel(TransformSettingsStore(RecordingBackend()), engine)
        viewModel.load()
        viewModel.transform("hello")

        viewModel.cancel()

        assertNull(viewModel.state.value.result)
        assertNull(viewModel.state.value.message)
    }

    // --------------------------------------------------------------------- helper

    /**
     * The view model of the tests: the engine, the settings of the provider and
     * the language are given, the work runs on the thread of the tests of the
     * IO.
     */
    private fun viewModel(
        store: TransformSettingsStore,
        engine: TextTransformEngine,
        provider: ProviderSettingsSource = providerSource(),
    ): TransformViewModel {
        return TransformViewModel(
            reader = store,
            writer = store,
            engine = engine,
            providerSettings = provider,
            languageProvider = TransformLanguageProvider { "en" },
            ioDispatcher = IO_EXECUTOR.asCoroutineDispatcher(),
        )
    }

    /** The settings of the provider of the tests. */
    private fun providerSource(
        enabled: Boolean = true,
        offlineOnly: Boolean = false,
        type: String = ProviderType.OPENAI_COMPATIBLE.id,
        timeoutMs: Int = 1500,
    ): ProviderSettingsSource = ProviderSettingsSource {
        ProviderConfig(
            enabled = enabled,
            offlineOnly = offlineOnly,
            baseUrl = "https://example.org",
            apiKey = "",
            model = "the-model",
            maxContextTokens = 32,
            timeoutMs = timeoutMs,
            type = type,
        )
    }

    /**
     * The engine of the tests: it keeps the requests it received and it answers
     * what the test asks for.
     */
    private class FakeEngine(
        private val answer: (TextTransformRequest) -> TextTransformResult = { request ->
            TextTransformResult(
                original = request.text,
                transformed = request.text,
                alternatives = emptyList(),
                engineId = "fake_engine",
                changed = false,
            )
        },
    ) : TextTransformEngine {

        override val id: String = "fake_engine"

        override val requiresNetwork: Boolean = true

        /** Every request the engine received. */
        val requests: MutableList<TextTransformRequest> = mutableListOf()

        /** The name of the thread every call of the engine ran on. */
        val threads: MutableList<String> = mutableListOf()

        override suspend fun transform(request: TextTransformRequest): TextTransformResult {
            requests.add(request)
            threads.add(Thread.currentThread().name)
            return answer(request)
        }
    }

    /**
     * The datastore of the tests: it keeps the values and it records every
     * write.
     */
    private class RecordingBackend : TransformSettingsBackend {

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
        private const val IO_THREAD_NAME = "transform-test-io"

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
