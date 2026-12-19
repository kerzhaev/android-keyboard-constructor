/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.transform

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.futo.inputmethod.latin.engine.provider.ProviderConfig
import org.futo.inputmethod.latin.engine.provider.ProviderHttpRequest
import org.futo.inputmethod.latin.engine.provider.ProviderHttpResponse
import org.futo.inputmethod.latin.engine.provider.ProviderHttpTransport
import org.futo.inputmethod.latin.engine.provider.ProviderLogger
import org.futo.inputmethod.latin.engine.provider.ProviderSettingsSource
import org.futo.inputmethod.latin.engine.provider.ProviderTransportException
import org.futo.inputmethod.latin.network.NetworkSwitch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Unit tests of the rewriting engine.
 *
 * The transport is always a fake: no test of this suite performs a real network call.
 */
class RemoteTransformEngineTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    @Test
    fun theRequestCarriesOnlyTheTextAndTheKindOfTheOperation() = runBlocking {
        val transport = RecordingTransport(response = response("Fixed text"))
        val engine = RemoteTransformEngine(FakeSettings(), transport)

        val result = engine.transform(request(text = "hello wrold", kind = TransformKind.FIX))

        assertEquals(1, transport.callCount)
        val sent = transport.lastRequest
        assertNotNull(sent)
        val body = json.parseToJsonElement(sent!!.body!!).jsonObject
        // The protocol asks for the model and the message, nothing else.
        assertEquals(setOf("model", "messages"), body.keys)
        assertEquals("test-model", body.string("model"))
        val messages = body["messages"]!!.jsonArray
        assertEquals(1, messages.size)
        val message = messages[0].jsonObject
        assertEquals(setOf("role", "content"), message.keys)
        assertEquals("user", message.string("role"))
        // Exactly the text of the user and the kind of the operation, nothing else.
        assertEquals("operation: fix\ntext: hello wrold", message.string("content"))
        // The context of the keyboard never travels.
        assertFalse(sent.body!!.contains("proximity"))
        assertFalse(sent.body!!.contains("ngram"))
        // The answer is read and the text really changed.
        assertEquals("Fixed text", result.transformed)
        assertTrue(result.changed)
    }

    @Test
    fun theTargetLanguageAndTheInstructionTravelWhenTheyApply() = runBlocking {
        val transport = RecordingTransport(response = response("Bonjour"))
        val engine = RemoteTransformEngine(FakeSettings(), transport)

        engine.transform(
            request(
                text = "Hello",
                kind = TransformKind.TRANSLATE,
                targetLanguage = "fr",
            )
        )

        assertEquals(1, transport.callCount)
        assertEquals(
            "operation: translate\ntarget language: fr\ntext: Hello",
            contentOf(transport.lastRequest!!),
        )

        val custom = RecordingTransport(response = response("Bonjour"))
        val other = RemoteTransformEngine(FakeSettings(), custom)
        other.transform(
            request(
                text = "Hello",
                kind = TransformKind.CUSTOM,
                instruction = "make it polite",
            )
        )

        assertEquals(
            "operation: custom\ninstruction: make it polite\ntext: Hello",
            contentOf(custom.lastRequest!!),
        )
    }

    @Test
    fun aTransportFailureDegradesToTheOriginalText() = runBlocking {
        val transport = RecordingTransport(failure = IOException("network down"))
        val engine = RemoteTransformEngine(FakeSettings(), transport)

        val result = engine.transform(request(text = "hello wrold"))

        // The call returned: no exception reached the caller.
        assertEquals(1, transport.callCount)
        assertEquals("hello wrold", result.original)
        assertEquals("hello wrold", result.transformed)
        assertFalse(result.changed)
        assertTrue(result.alternatives.isEmpty())
    }

    @Test
    fun anHttpErrorDegradesToTheOriginalText() = runBlocking {
        val transport = RecordingTransport(
            response = ProviderHttpResponse(401, """{"error":{"message":"nope"}}""")
        )
        val engine = RemoteTransformEngine(FakeSettings(), transport)

        val result = engine.transform(request(text = "hello wrold"))

        assertEquals(1, transport.callCount)
        assertEquals("hello wrold", result.transformed)
        assertFalse(result.changed)
    }

    @Test
    fun anUnreadableAnswerDegradesToTheOriginalText() = runBlocking {
        val transport = RecordingTransport(response = ProviderHttpResponse(200, "not json"))
        val engine = RemoteTransformEngine(FakeSettings(), transport)

        val result = engine.transform(request(text = "hello wrold"))

        assertEquals(1, transport.callCount)
        assertEquals("hello wrold", result.transformed)
        assertFalse(result.changed)
    }

    @Test
    fun aTimeoutDegradesToTheOriginalTextAndDoesNotOutliveTheDeadline() = runBlocking {
        val transport = RecordingTransport(response = response("Fixed text"), delayMs = 30_000L)
        val engine = RemoteTransformEngine(FakeSettings(timeoutMs = 200), transport)

        val startedAt = System.nanoTime()
        val result = engine.transform(request(text = "hello wrold"))
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L

        // The deadline is held in time: the call does not wait for the hanging server.
        assertTrue("elapsed=" + elapsedMs + "ms", elapsedMs < 10_000L)
        assertEquals("hello wrold", result.transformed)
        assertFalse(result.changed)
    }

    @Test
    fun theOfflineModeNeverCallsTheTransport() = runBlocking {
        val transport = RecordingTransport(response = response("Fixed text"))
        val engine = RemoteTransformEngine(FakeSettings(offlineOnly = true), transport)

        val result = engine.transform(request(text = "hello wrold"))

        // The transport was never called: the text never left the device.
        assertEquals(0, transport.callCount)
        assertNull(transport.lastRequest)
        assertFalse(result.changed)
        assertEquals("hello wrold", result.transformed)
        assertTrue(result.alternatives.isEmpty())
    }

    @Test
    fun aDisabledProviderNeverCallsTheTransport() = runBlocking {
        val transport = RecordingTransport(response = response("Fixed text"))
        val engine = RemoteTransformEngine(FakeSettings(enabled = false), transport)

        val result = engine.transform(request(text = "hello wrold"))

        assertEquals(0, transport.callCount)
        assertNull(transport.lastRequest)
        assertFalse(result.changed)
        assertEquals("hello wrold", result.transformed)
    }

    @Test
    fun anOffProviderTypeNeverCallsTheTransport() = runBlocking {
        val transport = RecordingTransport(response = response("Fixed text"))
        // The type is checked before the enabled flag: "off" wins even when the provider
        // is enabled, so that no text leaves the device.
        val engine = RemoteTransformEngine(FakeSettings(type = "off", enabled = true), transport)

        val result = engine.transform(request(text = "hello wrold"))

        assertEquals(0, transport.callCount)
        assertNull(transport.lastRequest)
        assertFalse(result.changed)
    }

    @Test
    fun anUnknownProviderTypeNeverCallsTheTransport() = runBlocking {
        val transport = RecordingTransport(response = response("Fixed text"))
        val engine = RemoteTransformEngine(
            FakeSettings(type = "not_a_provider", enabled = true),
            transport,
        )

        val result = engine.transform(request(text = "hello wrold"))

        assertEquals(0, transport.callCount)
        assertNull(transport.lastRequest)
        assertFalse(result.changed)
    }

    @Test
    fun aCustomRewritingWithoutAnInstructionNeverCallsTheTransport() = runBlocking {
        val transport = RecordingTransport(response = response("Fixed text"))
        val engine = RemoteTransformEngine(FakeSettings(), transport)

        val result = engine.transform(
            request(text = "hello wrold", kind = TransformKind.CUSTOM, instruction = "   ")
        )

        assertEquals(0, transport.callCount)
        assertNull(transport.lastRequest)
        assertFalse(result.changed)
        assertEquals("hello wrold", result.transformed)
    }

    @Test
    fun aTranslationWithoutATargetLanguageNeverCallsTheTransport() = runBlocking {
        val transport = RecordingTransport(response = response("Fixed text"))
        val engine = RemoteTransformEngine(FakeSettings(), transport)

        val result = engine.transform(
            request(text = "hello wrold", kind = TransformKind.TRANSLATE, targetLanguage = " ")
        )

        assertEquals(0, transport.callCount)
        assertNull(transport.lastRequest)
        assertFalse(result.changed)
        assertEquals("hello wrold", result.transformed)
    }

    @Test
    fun theAlternativesNeverHoldMoreThanThreeEntries() = runBlocking {
        val answer = "First variant.\n\nSecond variant.\n\nThird variant.\n\n" +
            "Fourth variant.\n\nFifth variant."
        val transport = RecordingTransport(response = response(answer))
        val engine = RemoteTransformEngine(FakeSettings(), transport)

        val result = engine.transform(request(text = "hello wrold"))

        // The main variant is the first one, at most three other variants come with it.
        assertEquals("First variant.", result.transformed)
        assertEquals(3, result.alternatives.size)
        assertTrue(result.alternatives.size <= 3)
        assertEquals(
            listOf("Second variant.", "Third variant.", "Fourth variant."),
            result.alternatives,
        )
    }

    @Test
    fun theApiKeyTravelsOnlyInTheAuthorizationHeader() = runBlocking {
        val apiKey = "super-secret-api-key"
        val transport = RecordingTransport(response = response("Fixed text"))
        val logger = RecordingLogger()
        val engine = RemoteTransformEngine(FakeSettings(apiKey = apiKey), transport, logger)

        engine.transform(request(text = "hello wrold"))

        val sent = transport.lastRequest
        assertNotNull(sent)
        assertEquals("Bearer " + apiKey, sent!!.headers["Authorization"])
        // The key is in the Authorization header and nowhere else.
        assertEquals(1, sent.headers.entries.count { entry -> entry.value.contains(apiKey) })
        assertFalse(sent.body!!.contains(apiKey))
        assertFalse(sent.url.contains(apiKey))
        assertTrue(logger.messages.none { message -> message.contains(apiKey) })
        // The text of a failure carries no secret either.
        val failure = ProviderTransportException(IOException("failed with " + apiKey))
        assertFalse(failure.message!!.contains(apiKey))
        assertFalse(failure.toString().contains(apiKey))
    }

    @Test
    fun theLogCarriesNeitherTheTextNorTheAnswer() = runBlocking {
        val transport = RecordingTransport(failure = IOException("network down"))
        val logger = RecordingLogger()
        val engine = RemoteTransformEngine(FakeSettings(), transport, logger)

        engine.transform(request(text = "a very private sentence"))

        assertTrue(logger.messages.none { message -> message.contains("a very private sentence") })
        assertTrue(logger.messages.none { message -> message.contains("Fixed text") })
    }

    @Test
    fun aRefusedEndpointNeverCallsTheTransport() = runBlocking {
        // No scheme, no host and a plain http towards a remote host are all refused by
        // the one rule of the endpoint.
        val refused = listOf("api.openai.com", "https://", "http://example.com")
        for (baseUrl in refused) {
            val transport = RecordingTransport(response = response("Fixed text"))
            val engine = RemoteTransformEngine(FakeSettings(baseUrl = baseUrl), transport)

            val result = engine.transform(request(text = "hello wrold"))

            assertEquals("the endpoint " + baseUrl + " must not reach the transport", 0, transport.callCount)
            assertNull(transport.lastRequest)
            assertFalse(result.changed)
            assertEquals("hello wrold", result.transformed)
        }
    }

    @Test
    fun theResultIsUnchangedWhenTheAnswerIsIdenticalToTheOriginal() = runBlocking {
        val transport = RecordingTransport(response = response("hello wrold"))
        val engine = RemoteTransformEngine(FakeSettings(), transport)

        val result = engine.transform(request(text = "hello wrold"))

        assertEquals(1, transport.callCount)
        assertEquals("hello wrold", result.transformed)
        assertFalse(result.changed)
    }

    @Test
    fun theEngineIsTheRemoteTransformEngine() {
        val engine = RemoteTransformEngine(FakeSettings(), RecordingTransport())

        assertEquals(RemoteTransformEngine.ID, engine.id)
        assertEquals("remote_transform", engine.id)
        assertTrue(engine.requiresNetwork)
    }

    @Test
    fun theDeadlineOfTheCallerBoundsTheRequest() = runBlocking {
        val transport = RecordingTransport(response = response("Fixed text"))
        // The configured timeout is far longer than the deadline of the caller.
        val engine = RemoteTransformEngine(FakeSettings(timeoutMs = 60_000), transport)

        engine.transform(request(text = "hello wrold", deadlineMs = 250L))

        assertEquals(250, transport.lastRequest!!.timeoutMs)
    }

    @Test
    fun withoutADeadlineTheConfiguredTimeoutIsTheBound() = runBlocking {
        val transport = RecordingTransport(response = response("Fixed text"))
        val engine = RemoteTransformEngine(FakeSettings(timeoutMs = 1234), transport)

        engine.transform(request(text = "hello wrold", deadlineMs = 0L))

        assertEquals(1234, transport.lastRequest!!.timeoutMs)
    }

    @Test
    fun theCancellationOfTheCallerIsPropagatedAndNotSwallowed() = runBlocking {
        val started = CountDownLatch(1)
        val transport = BlockingTransport(started)
        val engine = RemoteTransformEngine(FakeSettings(timeoutMs = 60_000), transport)

        val deferred = async(Dispatchers.Default) {
            engine.transform(request(text = "hello wrold"))
        }
        assertTrue(started.await(5, TimeUnit.SECONDS))

        deferred.cancel()
        val failure = runCatching { deferred.await() }.exceptionOrNull()

        // The caller went away: the cancellation is kept, it is not turned into a result.
        assertNotNull(failure)
        assertTrue(failure is CancellationException)
        assertEquals(1, transport.callCount)
        // The blocking transport call was interrupted instead of being waited for.
        assertTrue(transport.wasInterrupted)
    }

    @Test
    fun theEngineDoesNotWriteTheStateOfTheMasterSwitch() = runBlocking {
        // The publisher of the application owns the state of the master switch: the
        // rewriting asks the policy of its own snapshot and writes nothing.
        NetworkSwitch.setOfflineOnly(false)
        val transport = RecordingTransport(response = response("Fixed text"))
        val engine = RemoteTransformEngine(FakeSettings(offlineOnly = true), transport)

        val result = engine.transform(request(text = "hello wrold"))

        // The refusal of the offline mode still happens before the transport is touched:
        // the text never left the device.
        assertEquals(0, transport.callCount)
        assertNull(transport.lastRequest)
        assertFalse(result.changed)
        assertEquals("hello wrold", result.transformed)
        // And the state of the whole process is not written by the rewriting.
        assertTrue(NetworkSwitch.isNetworkAllowed())
    }

    @Test
    fun theEngineDoesNotTurnTheNetworkOnForTheWholeProcess() = runBlocking {
        // The master switch of the application is on: the state that the publisher set
        // stays as it is, the rewriting does not publish another one.
        NetworkSwitch.setOfflineOnly(true)
        val transport = RecordingTransport(response = response("Fixed text"))
        val engine = RemoteTransformEngine(FakeSettings(offlineOnly = false), transport)

        engine.transform(request(text = "hello wrold"))

        assertEquals(1, transport.callCount)
        assertFalse(NetworkSwitch.isNetworkAllowed())
    }

    @After
    fun tearDown() {
        // The state of the master switch is process wide: it is reset after every test.
        NetworkSwitch.setOfflineOnly(false)
    }

    // ------------------------------------------------------------- the helpers

    private fun contentOf(sent: ProviderHttpRequest): String {
        val body = json.parseToJsonElement(sent.body!!).jsonObject
        val messages = body["messages"]!!.jsonArray
        return messages[0].jsonObject.string("content")
    }

    private fun JsonObject.string(key: String): String {
        val element = this[key] ?: throw AssertionError("missing field " + key)
        return element.jsonPrimitive.content
    }

    private fun request(
        text: String = "hello wrold",
        kind: TransformKind = TransformKind.FIX,
        targetLanguage: String? = null,
        instruction: String? = null,
        deadlineMs: Long = 0L,
    ): TextTransformRequest = TextTransformRequest(
        text = text,
        kind = kind,
        language = "en",
        targetLanguage = targetLanguage,
        instruction = instruction,
        deadlineMs = deadlineMs,
    )

    private fun response(content: String): ProviderHttpResponse {
        val body = buildJsonObject {
            put("choices", buildJsonArray {
                add(buildJsonObject {
                    put("message", buildJsonObject {
                        put("role", "assistant")
                        put("content", content)
                    })
                })
            })
        }
        return ProviderHttpResponse(statusCode = 200, body = body.toString())
    }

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
        private val timeoutMs: Int = 1500,
        private val type: String = "openai_compatible",
    ) : ProviderSettingsSource {

        override fun read(): ProviderConfig = ProviderConfig(
            enabled = enabled,
            offlineOnly = offlineOnly,
            baseUrl = baseUrl,
            apiKey = apiKey,
            model = model,
            maxContextTokens = 32,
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
