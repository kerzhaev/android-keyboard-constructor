/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.constructor

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.futo.inputmethod.latin.NgramContext
import org.futo.inputmethod.latin.engine.ProviderSettings
import org.futo.inputmethod.latin.engine.SuggestRequest
import org.futo.inputmethod.latin.engine.provider.ProviderConfig
import org.futo.inputmethod.latin.engine.provider.ProviderHttpRequest
import org.futo.inputmethod.latin.engine.provider.ProviderHttpResponse
import org.futo.inputmethod.latin.engine.provider.ProviderHttpTransport
import org.futo.inputmethod.latin.engine.provider.ProviderLogger
import org.futo.inputmethod.latin.engine.provider.ProviderRequestLog
import org.futo.inputmethod.latin.engine.provider.ProviderRequestLogEntry
import org.futo.inputmethod.latin.engine.provider.ProviderSettingsSource
import org.futo.inputmethod.latin.engine.provider.RemoteProviderEngine
import org.futo.inputmethod.latin.network.NetworkSwitch
import org.futo.inputmethod.latin.uix.SettingsKey
import org.futo.inputmethod.latin.uix.settings.pages.provider.ProviderLogViewModel
import org.futo.inputmethod.latin.uix.settings.pages.provider.ProviderSettingsBackend
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.URLDecoder
import kotlin.coroutines.CoroutineContext

/**
 * The tests of the option "keep only the beginning of the content" of the journal of the
 * requests to the provider.
 *
 * The tests run on a plain JVM: no Robolectric and no Android. The transport of the engine is
 * always a fake, so no test performs a real network call.
 *
 * The chain that is proved here is the chain of the product: the switch of the screen writes the
 * frozen key `ai_provider_log_content_prefix_only` through the backend of the settings, the
 * engine reads that key with the snapshot of the request, and the journal keeps only the first
 * characters of the content when the key is on. The redaction of the secret happens BEFORE the
 * cut: the journal never keeps a secret, not even in the first characters.
 *
 * The last test proves that the key is read in ONE place and that the journal holds no copy of
 * it: the journal decides only by the argument of `ProviderRequestLog.record`, and the value of
 * that argument comes from the snapshot of the request.
 */
class ProviderLogPrefixTest {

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

    // ------------------------------------------------ the cut of the beginning

    @Test
    fun theJournalKeepsOnlyTheBeginningOfTheContentWhenTheOptionIsOn() = runBlocking {
        val transport = RecordingTransport(response(LONG_ANSWER))
        val engine = RemoteProviderEngine(
            FakeSettings(logWriteContent = true, logContentPrefixOnly = true),
            transport,
            RecordingLogger(),
        )

        engine.suggest(request(ngramContext(*longWords().toTypedArray())))

        // The content of the request and the content of the answer are cut to the length
        // of the prefix: the journal keeps the BEGINNING of the text.
        val entry = ProviderRequestLog.entries().single()
        assertNotNull(entry.requestContent)
        assertEquals(ProviderRequestLog.CONTENT_PREFIX_CHARS, entry.requestContent!!.length)
        assertEquals(
            longText().take(ProviderRequestLog.CONTENT_PREFIX_CHARS),
            entry.requestContent,
        )
        assertNotNull(entry.responseContent)
        assertEquals(ProviderRequestLog.CONTENT_PREFIX_CHARS, entry.responseContent!!.length)
        assertEquals(
            LONG_ANSWER.take(ProviderRequestLog.CONTENT_PREFIX_CHARS),
            entry.responseContent,
        )
    }

    @Test
    fun theJournalKeepsTheWholeContentWhenTheOptionIsOff() = runBlocking {
        val transport = RecordingTransport(response(LONG_ANSWER))
        val engine = RemoteProviderEngine(
            FakeSettings(logWriteContent = true, logContentPrefixOnly = false),
            transport,
            RecordingLogger(),
        )

        engine.suggest(request(ngramContext(*longWords().toTypedArray())))

        // The option is off: the journal keeps the content as it is, exactly like it did
        // before the option existed.
        val entry = ProviderRequestLog.entries().single()
        assertEquals(longText(), entry.requestContent)
        assertEquals(LONG_ANSWER, entry.responseContent)
        assertTrue(
            "the content of the test must be longer than the prefix",
            entry.requestContent!!.length > ProviderRequestLog.CONTENT_PREFIX_CHARS,
        )
    }

    @Test
    fun theContentThatWasCutIsMarked() = runBlocking {
        val engine = RemoteProviderEngine(
            FakeSettings(logWriteContent = true, logContentPrefixOnly = true),
            RecordingTransport(response(LONG_ANSWER)),
            RecordingLogger(),
        )

        engine.suggest(request(ngramContext(*longWords().toTypedArray())))

        // Both contents were cut: the entry says WHICH one of them was cut.
        val cut = ProviderRequestLog.entries().single()
        assertTrue("the content of the request was cut", cut.requestContentTruncated)
        assertTrue("the content of the answer was cut", cut.responseContentTruncated)

        // A short content is not cut: nothing is marked.
        ProviderRequestLog.erase()
        val short = RemoteProviderEngine(
            FakeSettings(logWriteContent = true, logContentPrefixOnly = true),
            RecordingTransport(response("alpha")),
            RecordingLogger(),
        )
        short.suggest(request(ngramContext("hello")))

        val whole = ProviderRequestLog.entries().single()
        assertFalse("the content of the request was not cut", whole.requestContentTruncated)
        assertFalse("the content of the answer was not cut", whole.responseContentTruncated)
    }

    // ------------------------------------------------ the secret and the cut

    @Test
    fun theSecretIsRemovedBeforeTheBeginningIsCut() = runBlocking {
        val secret = "sk-secret-0123456789"
        // The server echoes the key back, and the key is also among the FIRST words of
        // the request: the cut of the beginning must not keep it.
        val transport = RecordingTransport(response("Bearer $secret " + LONG_ANSWER))
        val engine = RemoteProviderEngine(
            FakeSettings(
                apiKey = secret,
                logWriteContent = true,
                logContentPrefixOnly = true,
            ),
            transport,
            RecordingLogger(),
        )

        engine.suggest(request(ngramContext(secret, *longWords().toTypedArray())))

        val entry = ProviderRequestLog.entries().single()
        assertNotNull(entry.requestContent)
        assertFalse(
            "the key must not reach the journal",
            entry.requestContent!!.contains(secret),
        )
        assertTrue(
            "the key must be replaced by the mark of the redaction",
            entry.requestContent!!.contains(ProviderRequestLog.REDACTED),
        )
        // The cut still happened: the content is the beginning of the text.
        assertEquals(ProviderRequestLog.CONTENT_PREFIX_CHARS, entry.requestContent!!.length)
        assertNotNull(entry.responseContent)
        assertFalse(
            "the key must not reach the journal",
            entry.responseContent!!.contains(secret),
        )
        assertTrue(
            "the key must be replaced by the mark of the redaction",
            entry.responseContent!!.contains(ProviderRequestLog.REDACTED),
        )
    }

    // ------------------------------------------------ the key is read in one place

    @Test
    fun theKeyIsReadInOnePlaceAndTheJournalHoldsNoCopyOfIt() {
        val root = repoRoot()

        // The symbol of the frozen key lives in exactly three files of the product: the
        // frozen settings (the declaration), the snapshot of the request (the read) and
        // the model of the screen (the switch).
        val holders = mutableListOf<String>()
        for (file in sourceFilesOf(File(root, "java/src"))) {
            if (file.readText().contains(KEY_SYMBOL)) {
                holders.add(file.relativeTo(root).path.replace('\\', '/'))
            }
        }
        assertEquals(
            listOf(
                "java/src/org/futo/inputmethod/latin/engine/ProviderSettings.kt",
                "java/src/org/futo/inputmethod/latin/engine/provider/ProviderModels.kt",
                "java/src/org/futo/inputmethod/latin/uix/settings/pages/provider/ProviderLogViewModel.kt",
            ),
            holders.sorted(),
        )

        // The engine never reaches the frozen settings: it carries the value of the
        // snapshot of the request and hands it over to the journal.
        val engine = File(root, "java/src/org/futo/inputmethod/latin/engine/provider/RemoteProviderEngine.kt")
        assertFalse(
            "the engine must not read the settings of the application",
            engine.readText().contains("ProviderSettings."),
        )

        // The journal holds no copy of the key: the file does not even name it, it does
        // not read the settings of the application, and the object has no field that
        // could hold the value of the option.
        val journal = File(root, "java/src/org/futo/inputmethod/latin/engine/provider/ProviderRequestLog.kt")
        val journalText = journal.readText()
        assertFalse(
            "the journal must not name the key of the option",
            journalText.contains(KEY_SYMBOL),
        )
        assertFalse(
            "the journal must not read the settings of the application",
            journalText.contains("ProviderSettings."),
        )
        assertFalse(
            "the journal must not read the settings of the application",
            journalText.contains("SettingsKey"),
        )
        assertFalse(
            "the journal must not read the settings of the application",
            journalText.contains("getSetting"),
        )
        for (field in ProviderRequestLog::class.java.declaredFields) {
            assertFalse(
                "the journal must not hold a copy of the option: the field " + field.name,
                field.type == java.lang.Boolean.TYPE,
            )
        }

        // The decision is the argument of the record, and it is the ONLY thing that
        // decides: the journal cuts the content when the argument says so, and it keeps
        // it when it does not. No setting of the application is involved at all.
        val long = "x".repeat(ProviderRequestLog.CONTENT_PREFIX_CHARS + 100)
        ProviderRequestLog.record(entryWith(long), writeContent = true, prefixOnly = true)
        assertEquals(
            ProviderRequestLog.CONTENT_PREFIX_CHARS,
            ProviderRequestLog.entries().single().requestContent!!.length,
        )
        ProviderRequestLog.erase()
        ProviderRequestLog.record(entryWith(long), writeContent = true, prefixOnly = false)
        assertEquals(long, ProviderRequestLog.entries().single().requestContent)
    }

    @Test
    fun theOptionIsOffByDefault() {
        // A user who never touched the setting keeps the behaviour of today: the whole
        // content, cut to the limit of the journal.
        assertFalse(ProviderSettings.LogContentPrefixOnly.default)
        assertEquals("ai_provider_log_content_prefix_only", ProviderSettings.LogContentPrefixOnly.key.name)

        val config = ProviderConfig(
            enabled = true,
            offlineOnly = false,
            baseUrl = "http://127.0.0.1:11434",
            apiKey = "",
            model = "test-model",
            maxContextTokens = 32,
            timeoutMs = 1500,
            type = "openai_compatible",
            logWriteContent = true,
        )
        assertFalse(config.logContentPrefixOnly)
    }

    // ------------------------------------------------ the switch of the screen

    @Test
    fun theSwitchOfTheScreenWritesTheFrozenKeyOfTheOption() {
        val backend = RecordingBackend()
        val model = TestModel(backend)

        model.viewModel.onContentPrefixOnlyChanged(true)
        model.runPending()

        // The switch writes the frozen key of the contract, through the backend of the
        // settings, and nothing else.
        assertEquals(1, backend.writes.size)
        val write = backend.writes.single()
        assertEquals(ProviderSettings.LogContentPrefixOnly, write.first)
        assertEquals(true, write.second as Boolean)
    }

    @Test
    fun theStateOfTheScreenIsTheOneOfTheSetting() {
        val backend = RecordingBackend(
            mutableMapOf<SettingsKey<*>, Any?>(ProviderSettings.LogContentPrefixOnly to true)
        )
        val model = TestModel(backend)

        model.viewModel.load()
        model.runPending()

        // The screen shows the setting of the user, not a variable of the process.
        assertTrue(model.viewModel.state.value.contentPrefixOnly)
    }

    // --------------------------------------------------------------------- helpers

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
     * A dispatcher that does nothing until it is told to.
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

    /**
     * The settings of the request: the snapshot of the settings of the application.
     */
    private class FakeSettings(
        private val enabled: Boolean = true,
        private val offlineOnly: Boolean = false,
        private val baseUrl: String = "http://127.0.0.1:11434",
        private val apiKey: String = "",
        private val model: String = "test-model",
        private val maxContextTokens: Int = 64,
        private val timeoutMs: Int = 1500,
        private val type: String = "openai_compatible",
        private val logWriteContent: Boolean = false,
        private val logContentPrefixOnly: Boolean = false,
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
            logWriteContent = logWriteContent,
            logContentPrefixOnly = logContentPrefixOnly,
        )
    }

    /**
     * The transport of the tests: it counts its calls and it never touches the network.
     */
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

    /**
     * The logger of the tests: it keeps every message.
     */
    private class RecordingLogger : ProviderLogger {

        val messages: MutableList<String> = mutableListOf()

        override fun log(message: String) {
            messages.add(message)
        }
    }

    /**
     * The words of a request that is longer than the prefix of the journal.
     */
    private fun longWords(): List<String> = (1..WORD_COUNT).map { index ->
        "word" + index.toString().padStart(2, '0')
    }

    /**
     * The text of the request of [longWords]: the words joined by a space, the way the
     * engine joins them.
     */
    private fun longText(): String = longWords().joinToString(" ")

    /**
     * An entry of the journal with a content, for the calls of the journal itself.
     */
    private fun entryWith(content: String): ProviderRequestLogEntry = ProviderRequestLogEntry(
        timestampMs = 1_700_000_000_000L,
        provider = "openai_compatible",
        model = "test-model",
        requestWords = 1,
        requestChars = content.length,
        httpStatus = 200,
        reason = ProviderRequestLog.REASON_OK,
        requestContent = content,
        responseContent = content,
    )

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

    /**
     * The files of the tree that hold the sources of the product.
     */
    private fun sourceFilesOf(directory: File): List<File> {
        val files = mutableListOf<File>()
        for (child in directory.listFiles() ?: emptyArray()) {
            if (child.isDirectory) {
                files.addAll(sourceFilesOf(child))
            } else if (child.name.endsWith(".kt")) {
                files.add(child)
            }
        }
        return files
    }

    /**
     * The root of the repository, the one the sources of the product live in.
     *
     * The root is searched from the working directory of the test and from the place of the
     * classes of the test: the test must not depend on the directory it is started from.
     */
    private fun repoRoot(): File {
        val starts = listOf(File("").absoluteFile, codeLocation())
        for (start in starts) {
            var dir: File? = start
            while (dir != null) {
                if (File(dir, "NOTICE").isFile &&
                    File(dir, "java/src/org/futo/inputmethod/latin/engine").isDirectory
                ) {
                    return dir
                }
                dir = dir.parentFile
            }
        }
        throw AssertionError("the root of the repository was not found")
    }

    /**
     * The place of the classes of the test, the directory of the build of the tree.
     */
    private fun codeLocation(): File? = try {
        val location = ProviderLogPrefixTest::class.java.protectionDomain?.codeSource?.location
        if (location == null) null else File(URLDecoder.decode(location.path, "UTF-8"))
    } catch (e: Exception) {
        null
    }

    private companion object {

        /** The symbol of the frozen key of the option. */
        const val KEY_SYMBOL: String = "LogContentPrefixOnly"

        /** The number of words of the long request of the tests. */
        const val WORD_COUNT: Int = 60

        /** The answer of the server of the tests: it is longer than the prefix. */
        val LONG_ANSWER: String = "alpha ".repeat(120).trim()
    }
}
