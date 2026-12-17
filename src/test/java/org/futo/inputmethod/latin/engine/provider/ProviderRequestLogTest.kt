/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.provider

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
        ProviderRequestLog.writeContent = false
        ProviderRequestLog.capacity = ProviderRequestLog.DEFAULT_CAPACITY
    }

    @After
    fun tearDown() {
        // The journal and the master switch are process wide: they are reset after every test.
        ProviderRequestLog.erase()
        ProviderRequestLog.writeContent = false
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
        // The option is off by default.
        assertFalse(ProviderRequestLog.writeContent)

        ProviderRequestLog.record(
            entry(1).copy(
                requestContent = "the words that were sent",
                responseContent = "the answer of the model",
            )
        )

        val entry = ProviderRequestLog.entries().single()
        assertNull(entry.requestContent)
        assertNull(entry.responseContent)
    }

    @Test
    fun theContentIsWrittenWhenTheOptionIsOn() {
        ProviderRequestLog.writeContent = true

        ProviderRequestLog.record(
            entry(1).copy(
                requestContent = "the words that were sent",
                responseContent = "the answer of the model",
            )
        )

        val entry = ProviderRequestLog.entries().single()
        assertEquals("the words that were sent", entry.requestContent)
        assertEquals("the answer of the model", entry.responseContent)
    }

    @Test
    fun theRedactionRemovesTheSecretAndTheBearerTokens() {
        val secret = "sk-secret-0123456789"

        val redacted = ProviderRequestLog.redact("key=$secret and Bearer another-token", secret)

        assertNotNull(redacted)
        assertFalse(redacted!!.contains(secret))
        assertFalse(redacted.contains("another-token"))
        assertTrue(redacted.contains(ProviderRequestLog.REDACTED))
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
        ProviderRequestLog.writeContent = true
        val transport = RecordingTransport(response = response("alpha"))
        val engine = RemoteProviderEngine(FakeSettings(), transport, RecordingLogger())

        engine.suggest(request(ngramContext("hello")))

        val entry = ProviderRequestLog.entries().single()
        assertEquals("hello", entry.requestContent)
        assertEquals("alpha", entry.responseContent)
    }

    @Test
    fun theApiKeyNeverReachesTheJournal() = runBlocking {
        val apiKey = "sk-secret-0123456789"
        ProviderRequestLog.writeContent = true
        // The server echoes the key back, and the key is also one of the words of the request.
        val transport = RecordingTransport(
            response = ProviderHttpResponse(
                200,
                """{"choices":[{"message":{"role":"assistant","content":"Bearer $apiKey"}}]}""",
            )
        )
        val engine = RemoteProviderEngine(
            FakeSettings(apiKey = apiKey), transport, RecordingLogger()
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
    ) : ProviderHttpTransport {

        var callCount: Int = 0
            private set

        override fun execute(request: ProviderHttpRequest): ProviderHttpResponse {
            callCount++
            if (delayMs > 0L) {
                Thread.sleep(delayMs)
            }
            return response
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

    private class RecordingLogger : ProviderLogger {

        val messages: MutableList<String> = mutableListOf()

        override fun log(message: String) {
            messages.add(message)
        }
    }
}
