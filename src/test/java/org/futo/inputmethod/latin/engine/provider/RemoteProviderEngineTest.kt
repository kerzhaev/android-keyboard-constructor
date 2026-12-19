/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.provider

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.futo.inputmethod.latin.NgramContext
import org.futo.inputmethod.latin.engine.CandidateSource
import org.futo.inputmethod.latin.engine.SuggestRequest
import org.futo.inputmethod.latin.network.NetworkSwitch
import org.futo.inputmethod.latin.network.OfflineOnlyNetworkPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Unit tests of the remote provider engine. The transport is always a fake: no test performs a
 * real network call.
 */
class RemoteProviderEngineTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    @Test
    fun sendsOnlyTheLastContextWords() = runBlocking {
        val transport = RecordingTransport(response = response("alpha beta gamma"))
        val engine = RemoteProviderEngine(FakeSettings(maxContextTokens = 2), transport)

        val candidates = engine.suggest(
            request(ngramContext("one", "two", "three"), text = "typing now")
        )

        assertEquals(1, transport.callCount)
        val sent = transport.lastRequest
        assertNotNull(sent)

        assertEquals("http://127.0.0.1:11434/v1/chat/completions", sent!!.url)
        assertEquals("POST", sent.method)

        val body = json.parseToJsonElement(sent.body!!).jsonObject
        assertEquals("test-model", body.string("model"))
        val messages = body["messages"]!!.jsonArray
        assertEquals(1, messages.size)
        val message = messages[0].jsonObject
        assertEquals("user", message.string("role"))
        // Exactly the last two words of the context, compared word by word, nothing else.
        val sentWords = message.string("content").split(" ").filter { word -> word.isNotBlank() }
        assertEquals(listOf("two", "three"), sentWords)
        assertEquals(2, sentWords.size)
        // The current input, the older context and any identifier never travel.
        assertFalse(sent.body!!.contains("typing now"))
        assertFalse(sent.body!!.contains("proximity"))

        assertEquals(3, candidates.size)
        assertTrue(candidates.all { it.source == CandidateSource.REMOTE })
    }

    @Test
    fun theEngineIsTheRemoteNetworkEngine() {
        val engine = RemoteProviderEngine(FakeSettings(), RecordingTransport())

        assertEquals(RemoteProviderEngine.ID, engine.id)
        assertEquals("remote", engine.id)
        assertTrue(engine.requiresNetwork)
    }

    @Test
    fun offlineOnlyModeNeverCallsTheTransport() = runBlocking {
        val transport = RecordingTransport(response = response("alpha"))
        val engine = RemoteProviderEngine(FakeSettings(offlineOnly = true), transport)

        val candidates = engine.suggest(request(ngramContext("hello")))

        assertEquals(0, transport.callCount)
        assertNull(transport.lastRequest)
        assertTrue(candidates.isEmpty())
    }

    @Test
    fun aDisabledProviderNeverCallsTheTransport() = runBlocking {
        val transport = RecordingTransport(response = response("alpha"))
        // The provider is disabled by default, so this is the out of the box behaviour.
        val engine = RemoteProviderEngine(FakeSettings(enabled = false), transport)

        val candidates = engine.suggest(request(ngramContext("hello")))

        assertEquals(0, transport.callCount)
        assertNull(transport.lastRequest)
        assertTrue(candidates.isEmpty())
    }

    @Test
    fun anOffProviderTypeNeverCallsTheTransport() = runBlocking {
        val transport = RecordingTransport(response = response("alpha"))
        // The type is checked before the enabled flag: "off" wins even when the provider is
        // enabled, so that no context leaves the device.
        val engine = RemoteProviderEngine(FakeSettings(type = "off", enabled = true), transport)

        val candidates = engine.suggest(request(ngramContext("hello")))

        assertEquals(0, transport.callCount)
        assertNull(transport.lastRequest)
        assertTrue(candidates.isEmpty())
    }

    @Test
    fun anUnknownProviderTypeNeverCallsTheTransport() = runBlocking {
        val transport = RecordingTransport(response = response("alpha"))
        val engine = RemoteProviderEngine(FakeSettings(type = "not_a_provider", enabled = true), transport)

        val candidates = engine.suggest(request(ngramContext("hello")))

        assertEquals(0, transport.callCount)
        assertNull(transport.lastRequest)
        assertTrue(candidates.isEmpty())
    }

    @Test
    fun anEmptyContextSendsNoRequest() = runBlocking {
        val transport = RecordingTransport(response = response("alpha"))
        val engine = RemoteProviderEngine(FakeSettings(), transport)

        val candidates = engine.suggest(
            request(NgramContext.getEmptyPrevWordsContext(4))
        )

        assertEquals(0, transport.callCount)
        assertTrue(candidates.isEmpty())
    }

    @Test
    fun aTransportFailureDegradesToAnEmptyList() = runBlocking {
        val transport = RecordingTransport(failure = IOException("network down"))
        val engine = RemoteProviderEngine(FakeSettings(), transport)

        val candidates = engine.suggest(request(ngramContext("hello")))

        assertEquals(1, transport.callCount)
        assertTrue(candidates.isEmpty())
    }

    @Test
    fun anHttpErrorDegradesToAnEmptyList() = runBlocking {
        val transport = RecordingTransport(
            response = ProviderHttpResponse(401, """{"error":{"message":"nope"}}""")
        )
        val engine = RemoteProviderEngine(FakeSettings(), transport)

        val candidates = engine.suggest(request(ngramContext("hello")))

        assertEquals(1, transport.callCount)
        assertTrue(candidates.isEmpty())
    }

    @Test
    fun aTimeoutDegradesToAnEmptyList() = runBlocking {
        val transport = RecordingTransport(response = response("alpha"), delayMs = 400L)
        val engine = RemoteProviderEngine(FakeSettings(timeoutMs = 50), transport)

        val candidates = engine.suggest(request(ngramContext("hello")))

        assertEquals(1, transport.callCount)
        assertTrue(candidates.isEmpty())
    }

    @Test
    fun aHangingTransportDoesNotOutliveTheDeadline() = runBlocking {
        val transport = RecordingTransport(response = response("alpha"), delayMs = 30_000L)
        val engine = RemoteProviderEngine(FakeSettings(timeoutMs = 200), transport)

        val startedAt = System.nanoTime()
        val candidates = engine.suggest(request(ngramContext("hello")))
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L

        // The deadline is held in time: the call does not wait for the hanging server.
        assertTrue("elapsed=${elapsedMs}ms", elapsedMs < 10_000L)
        assertTrue(candidates.isEmpty())
    }

    @Test
    fun theCallerDeadlineBoundsTheRequest() = runBlocking {
        val transport = RecordingTransport(response = response("alpha"), delayMs = 30_000L)
        // The configured timeout is far longer than the deadline of the caller.
        val engine = RemoteProviderEngine(FakeSettings(timeoutMs = 60_000), transport)

        val startedAt = System.nanoTime()
        val candidates = engine.suggest(
            request(ngramContext("hello"), deadlineMs = 200L)
        )
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L

        assertTrue("elapsed=${elapsedMs}ms", elapsedMs < 10_000L)
        assertTrue(candidates.isEmpty())
    }

    @Test
    fun aCallerCancellationIsPropagatedAndNotSwallowed() = runBlocking {
        val started = CountDownLatch(1)
        val transport = BlockingTransport(started)
        val engine = RemoteProviderEngine(FakeSettings(timeoutMs = 60_000), transport)

        val deferred = async(Dispatchers.Default) {
            engine.suggest(request(ngramContext("hello")))
        }
        assertTrue(started.await(5, TimeUnit.SECONDS))

        deferred.cancel()
        val failure = runCatching { deferred.await() }.exceptionOrNull()

        // The caller went away: the cancellation is kept, it is not turned into an empty list.
        assertNotNull(failure)
        assertTrue(failure is CancellationException)
        assertFalse(failure is ProviderException)
        assertEquals(1, transport.callCount)
        // The blocking transport call was interrupted instead of being waited for.
        assertTrue(transport.wasInterrupted)
    }

    @Test
    fun aBaseUrlWithV1IsNotDuplicated() = runBlocking {
        val transport = RecordingTransport(response = response("alpha"))
        val engine = RemoteProviderEngine(
            FakeSettings(baseUrl = "https://api.openai.com/v1"), transport
        )

        engine.suggest(request(ngramContext("hello")))

        assertEquals(1, transport.callCount)
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            transport.lastRequest!!.url
        )
    }

    @Test
    fun aBaseUrlWithoutV1GetsTheV1Segment() = runBlocking {
        val transport = RecordingTransport(response = response("alpha"))
        val engine = RemoteProviderEngine(
            FakeSettings(baseUrl = "https://api.openai.com"), transport
        )

        engine.suggest(request(ngramContext("hello")))

        assertEquals(1, transport.callCount)
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            transport.lastRequest!!.url
        )
    }

    @Test
    fun aBaseUrlWithATrailingSlashGetsTheV1Segment() = runBlocking {
        val transport = RecordingTransport(response = response("alpha"))
        val engine = RemoteProviderEngine(
            FakeSettings(baseUrl = "http://127.0.0.1:11434/"), transport
        )

        engine.suggest(request(ngramContext("hello")))

        assertEquals(1, transport.callCount)
        assertEquals(
            "http://127.0.0.1:11434/v1/chat/completions",
            transport.lastRequest!!.url
        )
    }

    @Test
    fun aBaseUrlWithV1AndATrailingSlashIsNotDuplicated() = runBlocking {
        val transport = RecordingTransport(response = response("alpha"))
        val engine = RemoteProviderEngine(
            FakeSettings(baseUrl = "https://api.openai.com/v1/"), transport
        )

        engine.suggest(request(ngramContext("hello")))

        assertEquals(1, transport.callCount)
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            transport.lastRequest!!.url
        )
    }

    @Test
    fun plainHttpIsAllowedForALocalServer() = runBlocking {
        val transport = RecordingTransport(response = response("alpha"))
        val engine = RemoteProviderEngine(
            FakeSettings(baseUrl = "http://127.0.0.1:11434"), transport
        )

        val candidates = engine.suggest(request(ngramContext("hello")))

        assertEquals(1, transport.callCount)
        assertEquals(
            "http://127.0.0.1:11434/v1/chat/completions",
            transport.lastRequest!!.url
        )
        assertEquals(1, candidates.size)
    }

    @Test
    fun plainHttpIsRefusedForARemoteHost() = runBlocking {
        val apiKey = "super-secret-api-key"
        val transport = RecordingTransport(response = response("alpha"))
        val logger = RecordingLogger()
        val engine = RemoteProviderEngine(
            FakeSettings(baseUrl = "http://example.com", apiKey = apiKey),
            transport,
            logger,
        )

        val candidates = engine.suggest(request(ngramContext("hello")))

        // No request is sent: the key would have travelled in clear text.
        assertEquals(0, transport.callCount)
        assertNull(transport.lastRequest)
        assertTrue(candidates.isEmpty())
        // The log explains the refusal, without the key and without the URL.
        assertTrue(logger.messages.any { message -> message.contains("plain HTTP") })
        assertTrue(logger.messages.none { message -> message.contains(apiKey) })
        assertTrue(logger.messages.none { message -> message.contains("example.com") })
    }

    @Test
    fun theApiKeyTravelsOnlyInTheAuthorizationHeader() = runBlocking {
        val apiKey = "super-secret-api-key"
        val transport = RecordingTransport(response = response("alpha"))
        val logger = RecordingLogger()
        val engine = RemoteProviderEngine(FakeSettings(apiKey = apiKey), transport, logger)

        engine.suggest(request(ngramContext("hello")))

        val sent = transport.lastRequest
        assertNotNull(sent)
        assertEquals("Bearer $apiKey", sent!!.headers["Authorization"])
        // The key is in the Authorization header and nowhere else.
        assertEquals(1, sent.headers.entries.count { entry -> entry.value.contains(apiKey) })
        assertFalse(sent.body!!.contains(apiKey))
        assertFalse(sent.url.contains(apiKey))
        assertTrue(logger.messages.none { message -> message.contains(apiKey) })
    }

    @Test
    fun failuresNeverLeakTheApiKey() = runBlocking {
        val apiKey = "super-secret-api-key"
        val transport = RecordingTransport(failure = IOException("failed with $apiKey"))
        val logger = RecordingLogger()
        val engine = RemoteProviderEngine(FakeSettings(apiKey = apiKey), transport, logger)

        val candidates = engine.suggest(request(ngramContext("hello")))

        assertTrue(candidates.isEmpty())
        assertTrue(logger.messages.none { message -> message.contains(apiKey) })
        // The exception text carries no secret either.
        val failure = ProviderTransportException(IOException("failed with $apiKey"))
        assertFalse(failure.message!!.contains(apiKey))
        assertFalse(failure.toString().contains(apiKey))
    }

    @Test
    fun parsesRemoteCandidatesAndIgnoresUnknownFields() = runBlocking {
        val body = """
            {"id":"chatcmpl-1","object":"chat.completion","created":1700000000,
             "model":"test-model","system_fingerprint":"fp_1",
             "choices":[{"index":0,"finish_reason":"stop",
                 "message":{"role":"assistant","content":"alpha, beta; gamma!","refusal":null},
                 "logprobs":null}],
             "usage":{"prompt_tokens":3,"completion_tokens":3,"total_tokens":6}}
        """.trimIndent()
        val transport = RecordingTransport(response = ProviderHttpResponse(200, body))
        val engine = RemoteProviderEngine(FakeSettings(), transport)

        val candidates = engine.suggest(request(ngramContext("hello"), limit = 2))

        // The words beyond the limit are dropped.
        assertEquals(2, candidates.size)
        assertEquals(listOf("alpha", "beta"), candidates.map { candidate -> candidate.word })
        assertTrue(candidates.all { candidate -> candidate.source == CandidateSource.REMOTE })
        assertTrue(candidates[0].score > candidates[1].score)
    }

    @Test
    fun anUnreadableResponseDegradesToAnEmptyList() = runBlocking {
        val transport = RecordingTransport(response = ProviderHttpResponse(200, "not json"))
        val engine = RemoteProviderEngine(FakeSettings(), transport)

        val candidates = engine.suggest(request(ngramContext("hello")))

        assertTrue(candidates.isEmpty())
    }

    @Test
    fun anOversizedResponseIsRejected() {
        val payload = ByteArray(ProviderHttpClient.MAX_RESPONSE_BYTES + 1024) { 'a'.code.toByte() }

        val failure = runCatching {
            ProviderHttpClient.readResponseBody(ByteArrayInputStream(payload))
        }.exceptionOrNull()

        assertTrue(failure is ProviderResponseTooLargeException)
    }

    @Test
    fun aResponseWithinTheLimitIsRead() {
        val payload = "hello".toByteArray(Charsets.UTF_8)

        val text = ProviderHttpClient.readResponseBody(ByteArrayInputStream(payload))

        assertEquals("hello", text)
    }

    @Test
    fun theTransportDoesNotFollowRedirectsAndUsesTheDeadline() {
        val transport = UrlConnectionProviderTransport()
        val url = "http://127.0.0.1:11434/v1/chat/completions"
        val connection = URL(url).openConnection() as HttpURLConnection
        val request = ProviderHttpRequest(
            url = url,
            method = "POST",
            headers = mapOf("Authorization" to "Bearer test"),
            body = "{}",
            timeoutMs = 1234,
        )

        try {
            transport.configure(connection, request)

            assertFalse(connection.instanceFollowRedirects)
            assertEquals(1234, connection.connectTimeout)
            assertEquals(1234, connection.readTimeout)
        } finally {
            connection.disconnect()
        }
    }

    @After
    fun tearDown() {
        // The state of the master switch is process wide: it is reset after every test.
        NetworkSwitch.setOfflineOnly(false)
    }

    // ------------------------------------------------ the master switch (acceptance)

    @Test
    fun theOfflineModeRefusesTheRequestBeforeTheTransportIsCalled() = runBlocking {
        val transport = RecordingTransport(response = response("alpha"))
        val engine = RemoteProviderEngine(FakeSettings(offlineOnly = true), transport)

        val candidates = engine.suggest(request(ngramContext("hello")))

        // The transport was never called: the request never left the device.
        assertEquals(0, transport.callCount)
        assertNull(transport.lastRequest)
        assertTrue(candidates.isEmpty())
    }

    @Test
    fun theRequestReachesTheTransportExactlyOnceWhenTheOfflineModeIsOff() = runBlocking {
        val transport = RecordingTransport(response = response("alpha"))
        val engine = RemoteProviderEngine(FakeSettings(offlineOnly = false), transport)

        val candidates = engine.suggest(request(ngramContext("hello")))

        assertEquals(1, transport.callCount)
        assertEquals(1, candidates.size)
    }

    @Test
    fun theEngineAsksThePolicyAndNotTheOfflineFlag() = runBlocking {
        // The settings allow the network, but the policy forbids it: the policy decides,
        // the engine does not read the flag itself.
        val transport = RecordingTransport(response = response("alpha"))
        val engine = RemoteProviderEngine(
            FakeSettings(offlineOnly = false),
            transport,
            RecordingLogger(),
            OfflineOnlyNetworkPolicy { true },
        )

        val candidates = engine.suggest(request(ngramContext("hello")))

        assertEquals(0, transport.callCount)
        assertNull(transport.lastRequest)
        assertTrue(candidates.isEmpty())
    }

    @Test
    fun theEngineDoesNotWriteTheStateOfTheMasterSwitch() = runBlocking {
        NetworkSwitch.setOfflineOnly(false)
        val engine = RemoteProviderEngine(FakeSettings(offlineOnly = true), RecordingTransport())

        engine.suggest(request(ngramContext("hello")))

        // The engine asks the policy of its own snapshot: the state of the whole process
        // is not written by the engine, the publisher owns it.
        assertTrue(NetworkSwitch.isNetworkAllowed())
    }

    private fun JsonObject.string(key: String): String {
        val element = this[key] ?: throw AssertionError("missing field $key")
        return element.jsonPrimitive.content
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

    private class RecordingTransport(
        private val response: ProviderHttpResponse = ProviderHttpResponse(200, "{}"),
        private val failure: Throwable? = null,
        private val delayMs: Long = 0L,
    ) : ProviderHttpTransport {

        var callCount: Int = 0
            private set

        var lastRequest: ProviderHttpRequest? = null
            private set

        override fun execute(request: ProviderHttpRequest): ProviderHttpResponse {
            callCount++
            lastRequest = request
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

        @Volatile
        var wasInterrupted: Boolean = false
            private set

        var callCount: Int = 0
            private set

        override fun execute(request: ProviderHttpRequest): ProviderHttpResponse {
            callCount++
            started.countDown()
            try {
                Thread.sleep(BLOCKING_SLEEP_MS)
            } catch (e: InterruptedException) {
                wasInterrupted = true
                throw e
            }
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

    private companion object {
        private const val BLOCKING_SLEEP_MS = 5_000L
    }
}
