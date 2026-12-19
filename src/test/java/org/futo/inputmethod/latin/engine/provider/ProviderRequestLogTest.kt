/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.provider

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.futo.inputmethod.latin.NgramContext
import org.futo.inputmethod.latin.engine.SuggestRequest
import org.futo.inputmethod.latin.network.NetworkSwitch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Unit tests of the journal of the requests to the provider.
 *
 * The tests run on a plain JVM: no Robolectric and no Android. The transport of the engine is
 * always a fake, so no test performs a real network call.
 */
class ProviderRequestLogTest {

    @Before
    fun setUp() {
        ProviderRequestLog.erase()
        ProviderRequestLog.capacity = ProviderRequestLog.DEFAULT_CAPACITY
    }

    @After
    fun tearDown() {
        // The journal and the master switch are process wide: they are reset after every test.
        ProviderRequestLog.erase()
        ProviderRequestLog.capacity = ProviderRequestLog.DEFAULT_CAPACITY
        NetworkSwitch.setOfflineOnly(false)
    }

    // ------------------------------------------------ the journal itself

    @Test
    fun theJournalHasNoAndroidDependency() {
        // The journal is a pure Kotlin object: it can be exercised on a plain JVM.
        assertNoAndroidDependency(ProviderRequestLog::class.java)
        assertNoAndroidDependency(ProviderRequestLogEntry::class.java)
    }

    @Test
    fun theOldestEntryFallsOutWhenTheLimitIsReached() {
        ProviderRequestLog.capacity = 3

        repeat(5) { index -> ProviderRequestLog.record(entry(index)) }

        val entries = ProviderRequestLog.entries()
        assertEquals(3, entries.size)
        assertEquals(3, ProviderRequestLog.size())
        // The three newest entries are kept, the oldest ones fell out.
        assertEquals(listOf(2, 3, 4), entries.map { it -> it.requestWords })
    }

    @Test
    fun theEntriesAreKeptInTheOrderOfTheRequests() {
        repeat(3) { index -> ProviderRequestLog.record(entry(index)) }

        val entries = ProviderRequestLog.entries()

        assertEquals(listOf(0, 1, 2), entries.map { it -> it.requestWords })
        assertTrue(entries[0].timestampMs <= entries[1].timestampMs)
        assertTrue(entries[1].timestampMs <= entries[2].timestampMs)
    }

    @Test
    fun theJournalIsErasedByTheButton() {
        ProviderRequestLog.record(entry(1))
        ProviderRequestLog.record(entry(2))
        assertEquals(2, ProviderRequestLog.size())

        ProviderRequestLog.erase()

        assertTrue(ProviderRequestLog.entries().isEmpty())
        assertEquals(0, ProviderRequestLog.size())
    }

    @Test
    fun theContentIsNotWrittenByDefault() {
        // The option is off by default: the journal writes no content.
        ProviderRequestLog.record(
            entry(1).copy(
                requestContent = "the words that were sent",
                responseContent = "the answer of the model",
            ),
            writeContent = false,
        )

        val entry = ProviderRequestLog.entries().single()
        assertNull(entry.requestContent)
        assertNull(entry.responseContent)
    }

    @Test
    fun theContentIsWrittenWhenTheOptionIsOn() {
        ProviderRequestLog.record(
            entry(1).copy(
                requestContent = "the words that were sent",
                responseContent = "the answer of the model",
            ),
            writeContent = true,
        )

        val entry = ProviderRequestLog.entries().single()
        assertEquals("the words that were sent", entry.requestContent)
        assertEquals("the answer of the model", entry.responseContent)
    }

    @Test
    fun theContentIsCutToTheAcceptedLength() {
        // The content of an entry is never longer than the accepted length.
        val long = "x".repeat(ProviderRequestLog.MAX_CONTENT_CHARS + 500)

        ProviderRequestLog.record(
            entry(1).copy(requestContent = long, responseContent = long),
            writeContent = true,
        )

        val entry = ProviderRequestLog.entries().single()
        assertNotNull(entry.requestContent)
        assertEquals(ProviderRequestLog.MAX_CONTENT_CHARS, entry.requestContent!!.length)
        assertNotNull(entry.responseContent)
        assertEquals(ProviderRequestLog.MAX_CONTENT_CHARS, entry.responseContent!!.length)
    }

    // ------------------------------------------------ the redaction

    @Test
    fun theRedactionRemovesTheSecretAndTheBearerTokens() {
        val secret = "sk-secret-0123456789"

        val redacted = ProviderRequestLog.redact("key=$secret and Bearer another-token", secret)

        assertNotNull(redacted)
        assertFalse(redacted!!.contains(secret))
        assertFalse(redacted.contains("another-token"))
        assertTrue(redacted.contains(ProviderRequestLog.REDACTED))
    }

    @Test
    fun theRedactionRemovesTheBearerTokenWithAColon() {
        // A server may echo the header it received in either spelling.
        val secret = ""

        val redacted = ProviderRequestLog.redact("bearer: sk-secret-0123456789", secret)

        assertNotNull(redacted)
        assertFalse(redacted!!.contains("sk-secret-0123456789"))
        assertTrue(redacted.contains(ProviderRequestLog.REDACTED))
    }

    @Test
    fun theRedactionKeepsTheOrdinaryTexts() {
        // An ordinary text that mentions a bearer is not a secret and is kept as it is.
        val secret = "sk-secret-0123456789"

        val redacted = ProviderRequestLog.redact("bearer of bad news", secret)

        assertEquals("bearer of bad news", redacted)
    }

    @Test
    fun theRedactionRemovesAShortBearerToken() {
        // A short token of letters only is a credential: it cannot be told from an
        // ordinary word by its signs, and the cost of hiding it is much lower than the
        // cost of keeping a secret in the journal.
        val secret = ""

        val redacted = ProviderRequestLog.redact("Bearer abcdefgh", secret)

        assertNotNull(redacted)
        assertFalse(redacted!!.contains("abcdefgh"))
        assertTrue(redacted.contains(ProviderRequestLog.REDACTED))
    }

    @Test
    fun theRedactionKeepsTheOrdinaryTextWithAColon() {
        val secret = "sk-secret-0123456789"

        val redacted = ProviderRequestLog.redact("bearer: of bad news", secret)

        assertEquals("bearer: of bad news", redacted)
    }

    // ------------------------------------------------ the engine writes the entries

    @Test
    fun theEngineWritesExactlyOneEntryPerRequest() = runBlocking {
        val transport = RecordingTransport(response = response("alpha"))
        val engine = RemoteProviderEngine(FakeSettings(), transport, RecordingLogger())

        engine.suggest(request(ngramContext("hello")))

        assertEquals(1, ProviderRequestLog.entries().size)
    }

    @Test
    fun anEntryHoldsTheTimeTheProviderTheModelTheSizeAndTheStatus() = runBlocking {
        val before = System.currentTimeMillis()
        val transport = RecordingTransport(response = response("alpha"))
        val engine = RemoteProviderEngine(FakeSettings(), transport, RecordingLogger())

        engine.suggest(request(ngramContext("one", "two")))

        val entry = ProviderRequestLog.entries().single()
        assertTrue(entry.timestampMs >= before)
        assertEquals("openai_compatible", entry.provider)
        assertEquals("test-model", entry.model)
        assertEquals(2, entry.requestWords)
        assertEquals("one two".length, entry.requestChars)
        assertEquals(200, entry.httpStatus)
        assertEquals(ProviderRequestLog.REASON_OK, entry.reason)
    }

    @Test
    fun aRefusedRequestLeavesAnEntryWithItsReason() = runBlocking {
        val transport = RecordingTransport(response = response("alpha"))
        val engine = RemoteProviderEngine(
            FakeSettings(offlineOnly = true), transport, RecordingLogger()
        )

        val candidates = engine.suggest(request(ngramContext("hello")))

        // The request never left the device, but the journal knows why.
        assertTrue(candidates.isEmpty())
        assertEquals(0, transport.callCount)
        val entry = ProviderRequestLog.entries().single()
        assertEquals(ProviderRequestLog.REASON_OFFLINE, entry.reason)
        assertNull(entry.httpStatus)
        assertEquals(0, entry.requestWords)
    }

    @Test
    fun aDisabledProviderLeavesAnEntryWithItsReason() = runBlocking {
        val transport = RecordingTransport(response = response("alpha"))
        val engine = RemoteProviderEngine(
            FakeSettings(enabled = false), transport, RecordingLogger()
        )

        engine.suggest(request(ngramContext("hello")))

        val entry = ProviderRequestLog.entries().single()
        assertEquals(ProviderRequestLog.REASON_DISABLED, entry.reason)
        assertEquals(0, transport.callCount)
    }

    @Test
    fun anOffProviderTypeLeavesAnEntryWithItsReason() = runBlocking {
        val transport = RecordingTransport(response = response("alpha"))
        val engine = RemoteProviderEngine(
            FakeSettings(type = "off"), transport, RecordingLogger()
        )

        engine.suggest(request(ngramContext("hello")))

        val entry = ProviderRequestLog.entries().single()
        assertEquals(ProviderRequestLog.REASON_OFF, entry.reason)
        assertEquals(0, transport.callCount)
    }

    @Test
    fun anIncompleteConfigurationLeavesAnEntryWithTheReasonConfig() = runBlocking {
        val transport = RecordingTransport(response = response("alpha"))
        val engine = RemoteProviderEngine(
            FakeSettings(model = ""), transport, RecordingLogger()
        )

        engine.suggest(request(ngramContext("hello")))

        val entry = ProviderRequestLog.entries().single()
        assertEquals(ProviderRequestLog.REASON_CONFIG, entry.reason)
        assertEquals(0, transport.callCount)
    }

    @Test
    fun aRefusedEndpointLeavesAnEntryWithTheReasonConfig() = runBlocking {
        // The endpoint has no scheme: the configuration is refused, not a plain error.
        val transport = RecordingTransport(response = response("alpha"))
        val engine = RemoteProviderEngine(
            FakeSettings(baseUrl = "api.openai.com"), transport, RecordingLogger()
        )

        engine.suggest(request(ngramContext("hello")))

        val entry = ProviderRequestLog.entries().single()
        assertEquals(ProviderRequestLog.REASON_CONFIG, entry.reason)
        assertEquals(0, transport.callCount)
    }

    @Test
    fun aPlainHttpToARemoteHostLeavesAnEntryWithTheReasonInsecure() = runBlocking {
        val transport = RecordingTransport(response = response("alpha"))
        val engine = RemoteProviderEngine(
            FakeSettings(baseUrl = "http://example.com"), transport, RecordingLogger()
        )

        engine.suggest(request(ngramContext("hello")))

        val entry = ProviderRequestLog.entries().single()
        assertEquals(ProviderRequestLog.REASON_INSECURE, entry.reason)
        assertEquals(0, transport.callCount)
    }

    @Test
    fun anEmptyContextLeavesAnEntryWithTheReasonNoContext() = runBlocking {
        val transport = RecordingTransport(response = response("alpha"))
        val engine = RemoteProviderEngine(FakeSettings(), transport, RecordingLogger())

        engine.suggest(request(NgramContext.getEmptyPrevWordsContext(4)))

        val entry = ProviderRequestLog.entries().single()
        assertEquals(ProviderRequestLog.REASON_NO_CONTEXT, entry.reason)
        assertEquals(0, transport.callCount)
    }

    @Test
    fun anHttpErrorLeavesAnEntryWithTheStatusCode() = runBlocking {
        val transport = RecordingTransport(
            response = ProviderHttpResponse(401, """{"error":{"message":"nope"}}""")
        )
        val engine = RemoteProviderEngine(FakeSettings(), transport, RecordingLogger())

        engine.suggest(request(ngramContext("hello")))

        val entry = ProviderRequestLog.entries().single()
        assertEquals(401, entry.httpStatus)
        assertEquals(ProviderRequestLog.REASON_HTTP, entry.reason)
    }

    @Test
    fun aTimeoutLeavesAnEntryWithItsReason() = runBlocking {
        val transport = RecordingTransport(response = response("alpha"), delayMs = 400L)
        val engine = RemoteProviderEngine(
            FakeSettings(timeoutMs = 50), transport, RecordingLogger()
        )

        engine.suggest(request(ngramContext("hello")))

        val entry = ProviderRequestLog.entries().single()
        assertEquals(ProviderRequestLog.REASON_TIMEOUT, entry.reason)
        assertNull(entry.httpStatus)
    }

    @Test
    fun aCancelledRequestLeavesAnEntryWithItsReason() = runBlocking {
        val started = CountDownLatch(1)
        val transport = BlockingTransport(started)
        val engine = RemoteProviderEngine(FakeSettings(timeoutMs = 60_000), transport, RecordingLogger())

        val deferred = async(Dispatchers.Default) {
            engine.suggest(request(ngramContext("hello")))
        }
        assertTrue(started.await(5, TimeUnit.SECONDS))

        deferred.cancel()
        val failure = runCatching { deferred.await() }.exceptionOrNull()

        // The caller went away: the cancellation is kept, it is not turned into an empty list.
        assertNotNull(failure)
        val entry = ProviderRequestLog.entries().single()
        assertEquals(ProviderRequestLog.REASON_CANCELLED, entry.reason)
    }

    // ------------------------------------------------ the option of the content

    @Test
    fun theContentIsNotWrittenByDefaultInTheEngine() = runBlocking {
        val transport = RecordingTransport(response = response("alpha"))
        val engine = RemoteProviderEngine(FakeSettings(), transport, RecordingLogger())

        engine.suggest(request(ngramContext("hello")))

        val entry = ProviderRequestLog.entries().single()
        assertNull(entry.requestContent)
        assertNull(entry.responseContent)
    }

    @Test
    fun theContentIsWrittenWhenTheOptionIsOnInTheEngine() = runBlocking {
        val transport = RecordingTransport(response = response("alpha"))
        val engine = RemoteProviderEngine(
            FakeSettings(logWriteContent = true), transport, RecordingLogger()
        )

        engine.suggest(request(ngramContext("hello")))

        val entry = ProviderRequestLog.entries().single()
        assertEquals("hello", entry.requestContent)
        assertEquals("alpha", entry.responseContent)
    }

    @Test
    fun theValueOfTheSettingDecidesWhatTheJournalKeeps() = runBlocking {
        val transport = RecordingTransport(response = response("alpha"))

        // The setting of the user is off: the request carries the content of the user,
        // the journal keeps no content at all.
        val quiet = RemoteProviderEngine(
            FakeSettings(logWriteContent = false), transport, RecordingLogger()
        )
        quiet.suggest(request(ngramContext("hello")))

        val dropped = ProviderRequestLog.entries().single()
        assertEquals(1, dropped.requestWords)
        assertNull(dropped.requestContent)
        assertNull(dropped.responseContent)

        // The setting of the user is on: the very same request is journalled with its
        // content. The value of the settings is the only one that decides.
        ProviderRequestLog.erase()
        val writing = RemoteProviderEngine(
            FakeSettings(logWriteContent = true), transport, RecordingLogger()
        )
        writing.suggest(request(ngramContext("hello")))

        val kept = ProviderRequestLog.entries().single()
        assertEquals("hello", kept.requestContent)
        assertEquals("alpha", kept.responseContent)
    }

    @Test
    fun theApiKeyNeverReachesTheJournal() = runBlocking {
        val apiKey = "sk-secret-0123456789"
        // The server echoes the key back, and the key is also one of the words of the request.
        val transport = RecordingTransport(
            response = ProviderHttpResponse(
                200,
                """{"choices":[{"message":{"role":"assistant","content":"Bearer $apiKey"}}]}""",
            )
        )
        val engine = RemoteProviderEngine(
            FakeSettings(apiKey = apiKey, logWriteContent = true), transport, RecordingLogger()
        )

        engine.suggest(request(ngramContext("hello", apiKey)))

        val entry = ProviderRequestLog.entries().single()
        // The key is neither in the content of the request nor in the content of the answer.
        assertNotNull(entry.requestContent)
        assertFalse(entry.requestContent!!.contains(apiKey))
        assertNotNull(entry.responseContent)
        assertFalse(entry.responseContent!!.contains(apiKey))
        // The key is nowhere else in the entry either.
        assertFalse(entry.toString().contains(apiKey))
        // And it is nowhere in the whole journal.
        assertTrue(ProviderRequestLog.entries().none { it -> it.toString().contains(apiKey) })
    }

    @Test
    fun theApiKeyNeverReachesTheJournalWhenTheContentIsOff() = runBlocking {
        val apiKey = "sk-secret-0123456789"
        val transport = RecordingTransport(response = response("alpha"))
        val engine = RemoteProviderEngine(
            FakeSettings(apiKey = apiKey), transport, RecordingLogger()
        )

        engine.suggest(request(ngramContext("hello", apiKey)))

        assertTrue(ProviderRequestLog.entries().none { it -> it.toString().contains(apiKey) })
    }

    @Test
    fun theApiKeyNeverReachesTheLog() = runBlocking {
        val apiKey = "sk-secret-0123456789"
        val logger = RecordingLogger()
        // A refusal, a failure and the offline mode: every mode that writes a message.
        val refused = RemoteProviderEngine(
            FakeSettings(baseUrl = "http://example.com", apiKey = apiKey),
            RecordingTransport(),
            logger,
        )
        refused.suggest(request(ngramContext("hello")))
        val failed = RemoteProviderEngine(
            FakeSettings(apiKey = apiKey),
            RecordingTransport(failure = IOException("network down")),
            logger,
        )
        failed.suggest(request(ngramContext("hello")))
        val offline = RemoteProviderEngine(
            FakeSettings(offlineOnly = true, apiKey = apiKey), RecordingTransport(), logger
        )
        offline.suggest(request(ngramContext("hello")))

        // The logger is a real collaborator: the messages of the engine are there.
        assertTrue(logger.messages.isNotEmpty())
        assertTrue(logger.messages.any { message -> message.contains("plain HTTP") })
        assertTrue(logger.messages.any { message -> message.contains("offline") })
        assertTrue(logger.messages.any { message -> message.contains("failed") })
        // No message of the engine carries the key.
        assertTrue(logger.messages.none { message -> message.contains(apiKey) })
    }

    // ------------------------------------------------ the helpers

    private fun assertNoAndroidDependency(klass: Class<*>) {
        val types = mutableListOf<Class<*>>()
        types.addAll(klass.declaredFields.map { it.type })
        types.addAll(klass.methods.map { it.returnType })
        types.addAll(klass.methods.flatMap { it.parameterTypes.toList() })
        types.addAll(klass.constructors.flatMap { it.parameterTypes.toList() })
        for (type in types) {
            assertFalse(
                "${klass.name} depends on ${type.name}",
                type.name.startsWith("android."),
            )
        }
    }

    private fun entry(index: Int): ProviderRequestLogEntry = ProviderRequestLogEntry(
        timestampMs = 1_700_000_000_000L + index,
        provider = "openai_compatible",
        model = "test-model",
        requestWords = index,
        requestChars = index * 3,
        httpStatus = 200,
        reason = ProviderRequestLog.REASON_OK,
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

    private class RecordingTransport(
        private val response: ProviderHttpResponse = ProviderHttpResponse(200, "{}"),
        private val delayMs: Long = 0L,
        private val failure: Throwable? = null,
    ) : ProviderHttpTransport {

        var callCount: Int = 0
            private set

        override fun execute(request: ProviderHttpRequest): ProviderHttpResponse {
            callCount++
            if (delayMs > 0L) {
                Thread.sleep(delayMs)
            }
            failure?.let { throw it }
            return response
        }
    }

    /**
     * A transport that blocks until it is interrupted.
     */
    private class BlockingTransport(private val started: CountDownLatch) : ProviderHttpTransport {

        var callCount: Int = 0
            private set

        override fun execute(request: ProviderHttpRequest): ProviderHttpResponse {
            callCount++
            started.countDown()
            Thread.sleep(BLOCKING_SLEEP_MS)
            return ProviderHttpResponse(200, "{}")
        }
    }

    private class FakeSettings(
        private val enabled: Boolean = true,
        private val offlineOnly: Boolean = false,
        private val baseUrl: String = "http://127.0.0.1:11434",
        private val apiKey: String = "",
        private val model: String = "test-model",
        private val maxContextTokens: Int = 32,
        private val timeoutMs: Int = 1500,
        private val type: String = "openai_compatible",
        private val logWriteContent: Boolean = false,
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
        )
    }

    private class RecordingLogger : ProviderLogger {

        val messages: MutableList<String> = mutableListOf()

        override fun log(message: String) {
            messages.add(message)
        }
    }

    private companion object {
        private const val BLOCKING_SLEEP_MS = 5_000L
    }
}
