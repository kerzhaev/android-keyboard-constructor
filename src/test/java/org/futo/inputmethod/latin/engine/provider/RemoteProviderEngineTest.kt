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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.futo.inputmethod.latin.NgramContext
import org.futo.inputmethod.latin.engine.CandidateSource
import org.futo.inputmethod.latin.engine.SuggestRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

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
        // Exactly the last two words of the context, nothing else.
        assertEquals("two three", message.string("content"))
        assertEquals(2, message.string("content").split(" ").size)
        // The current input, the older context and any identifier never travel.
        assertFalse(sent.body!!.contains("typing now"))
        assertFalse(sent.body!!.contains("one"))
        assertFalse(sent.body!!.contains("proximity"))

        assertEquals(3, candidates.size)
        assertTrue(candidates.all { it.source == CandidateSource.REMOTE })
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
    ): SuggestRequest = SuggestRequest(
        text = text,
        cursorPosition = text.length,
        language = "en",
        ngramContext = ngramContext,
        proximityInfoHandle = 4242L,
        limit = limit,
        deadlineMs = 0L,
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

    private class FakeSettings(
        private val enabled: Boolean = true,
        private val offlineOnly: Boolean = false,
        private val baseUrl: String = "http://127.0.0.1:11434",
        private val apiKey: String = "",
        private val model: String = "test-model",
        private val maxContextTokens: Int = 32,
        private val timeoutMs: Int = 1500,
    ) : ProviderSettingsSource {

        override fun read(): ProviderConfig = ProviderConfig(
            enabled = enabled,
            offlineOnly = offlineOnly,
            baseUrl = baseUrl,
            apiKey = apiKey,
            model = model,
            maxContextTokens = maxContextTokens,
            timeoutMs = timeoutMs,
        )
    }

    private class RecordingLogger : ProviderLogger {

        val messages: MutableList<String> = mutableListOf()

        override fun log(message: String) {
            messages.add(message)
        }
    }
}
