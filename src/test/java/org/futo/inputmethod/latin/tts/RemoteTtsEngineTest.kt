/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.tts

import java.io.IOException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tests of the external engine of the synthesis.
 *
 * The transport is always a fake: no test performs a real network call.
 */
class RemoteTtsEngineTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    @Test
    fun theRequestCarriesTheTextTheVoiceAndTheModelAndNothingElse() = runBlocking {
        val transport = FakeTransport()
        val engine = RemoteTtsEngine(config(), transport)

        val result = engine.synthesize(request())

        assertEquals(1, transport.callCount)
        val sent = transport.lastRequest
        assertNotNull(sent)
        assertEquals("https://speech.example.com/v1/audio/speech", sent!!.url)
        assertEquals("POST", sent.method)

        val bodyText = String(sent.body, Charsets.UTF_8)
        val body = json.parseToJsonElement(bodyText).jsonObject
        // Exactly three fields: the model of the user, the text and the name of the voice.
        assertEquals(setOf("model", "input", "voice"), body.keys)
        assertEquals("test-model", body["model"]!!.jsonPrimitive.content)
        assertEquals("Hello world", body["input"]!!.jsonPrimitive.content)
        assertEquals("Alloy", body["voice"]!!.jsonPrimitive.content)
        // No other data of the user travels: no key, no history, no context of the keyboard.
        assertFalse(bodyText.contains(SECRET_KEY))
        assertTrue(result.isSuccess)
    }

    @Test
    fun theExternalEngineIsTheRemoteNetworkEngine() {
        val engine = RemoteTtsEngine(config(), FakeTransport())

        assertEquals(RemoteTtsEngine.ID, engine.id)
        assertEquals("remote", engine.id)
        assertEquals(TtsEngineKind.REMOTE, engine.kind)
        assertTrue(engine.requiresNetwork)
    }

    @Test
    fun aFailingTransportGivesAnErrorAndNoException() = runBlocking {
        val transport = FakeTransport(failure = IOException("the socket is dead"))
        val engine = RemoteTtsEngine(config(), transport)

        val result = engine.synthesize(request())

        assertFalse(result.isSuccess)
        assertNull(result.audio)
        assertNotNull(result.error)
        assertEquals(1, transport.callCount)
    }

    @Test
    fun anAnswerOutsideOfTheSuccessRangeGivesAnErrorAndNoAudio() = runBlocking {
        val transport = FakeTransport(response = TtsHttpResponse(503, ByteArray(0)))
        val engine = RemoteTtsEngine(config(), transport)

        val result = engine.synthesize(request())

        assertFalse(result.isSuccess)
        assertNull(result.audio)
        assertNotNull(result.error)
        assertEquals(1, transport.callCount)
    }

    @Test
    fun anAnswerThatCannotBeReadGivesAnErrorAndNoAudio() = runBlocking {
        val transport = FakeTransport(failure = IOException("the answer is broken"))
        val engine = RemoteTtsEngine(config(), transport)

        val result = engine.synthesize(request())

        assertFalse(result.isSuccess)
        assertNull(result.audio)
        assertNotNull(result.error)
    }

    @Test
    fun aTimeoutGivesAnErrorAndNoAudio() = runBlocking {
        val transport = FakeTransport(delayMs = 5000L)
        val engine = RemoteTtsEngine(config(timeoutMs = 100), transport)

        val result = engine.synthesize(request())

        assertFalse(result.isSuccess)
        assertNull(result.audio)
        assertNotNull(result.error)
    }

    @Test
    fun theKeyTravelsOnlyInTheAuthorizationHeader() = runBlocking {
        val transport = FakeTransport()
        val engine = RemoteTtsEngine(config(apiKey = SECRET_KEY), transport)

        engine.synthesize(request())

        val sent = transport.lastRequest
        assertNotNull(sent)
        assertEquals("Bearer " + SECRET_KEY, sent!!.headers["Authorization"])
        // The key is nowhere else: not in the body, not in the url, not in the other
        // headers.
        assertFalse(String(sent.body, Charsets.UTF_8).contains(SECRET_KEY))
        assertFalse(sent.url.contains(SECRET_KEY))
        sent.headers.filterKeys { name -> name != "Authorization" }
            .values.forEach { value -> assertFalse(value.contains(SECRET_KEY)) }
    }

    @Test
    fun theKeyIsNotInTheTextOfAFailure() = runBlocking {
        // A lower layer that leaks the key in the message of its failure.
        val transport = FakeTransport(failure = IOException("the server said " + SECRET_KEY))
        val engine = RemoteTtsEngine(config(apiKey = SECRET_KEY), transport)

        val result = engine.synthesize(request())

        assertFalse(result.isSuccess)
        assertNull(result.audio)
        assertNotNull(result.error)
        assertFalse(result.error!!.contains(SECRET_KEY))
    }

    @Test
    fun aRefusedEndpointNeverReachesTheTransport() = runBlocking {
        val refused = listOf(
            "speech.example.com",
            "https://",
            "http://speech.example.com",
            "ftp://speech.example.com",
        )
        for (url in refused) {
            val transport = FakeTransport()
            val engine = RemoteTtsEngine(config(baseUrl = url), transport)

            val result = engine.synthesize(request())

            assertTrue("the transport was called for " + url, transport.callCount == 0)
            assertFalse(result.isSuccess)
            assertNull(result.audio)
            assertNotNull(result.error)
        }
        // The fake is not inert: the same engine with a permitted endpoint does call it.
        val transport = FakeTransport()
        val engine = RemoteTtsEngine(config(baseUrl = "http://127.0.0.1:8080"), transport)
        engine.synthesize(request())
        assertEquals(1, transport.callCount)
    }

    @Test
    fun aSuccessfulSynthesisCarriesTheBytesOfTheTransport() = runBlocking {
        val audio = byteArrayOf(0x49, 0x44, 0x33, 0x04, 0x00, 0x7F)
        val transport = FakeTransport(
            response = TtsHttpResponse(200, audio, mapOf("Content-Type" to "audio/mpeg")),
        )
        val engine = RemoteTtsEngine(config(), transport)

        val result = engine.synthesize(request())

        assertTrue(result.isSuccess)
        assertNotNull(result.audio)
        assertArrayEquals(audio, result.audio!!)
        assertEquals(TtsAudioFormat.MP3, result.format)
        assertEquals(RemoteTtsEngine.ID, result.engineId)
        assertNull(result.error)
    }

    @Test
    fun anEngineThatIsOffNeverCallsTheTransport() = runBlocking {
        val transport = FakeTransport()
        // The external engine is off by default: no request is ever sent.
        val engine = RemoteTtsEngine(config(enabled = false), transport)

        val result = engine.synthesize(request())

        assertEquals(0, transport.callCount)
        assertFalse(result.isSuccess)
        assertNotNull(result.error)
    }

    @Test
    fun anEngineWithoutAnAddressOrWithoutAKeyNeverCallsTheTransport() = runBlocking {
        for (config in listOf(config(baseUrl = ""), config(apiKey = ""))) {
            val transport = FakeTransport()
            val engine = RemoteTtsEngine(config, transport)

            val result = engine.synthesize(request())

            assertEquals(0, transport.callCount)
            assertFalse(result.isSuccess)
            assertNotNull(result.error)
        }
    }

    @Test
    fun anEngineInTheOfflineModeNeverCallsTheTransport() = runBlocking {
        val transport = FakeTransport()
        val engine = RemoteTtsEngine(config(offlineOnly = true), transport)

        val result = engine.synthesize(request())

        assertEquals(0, transport.callCount)
        assertFalse(result.isSuccess)
        assertNotNull(result.error)
    }

    private fun config(
        enabled: Boolean = true,
        offlineOnly: Boolean = false,
        baseUrl: String = "https://speech.example.com",
        apiKey: String = SECRET_KEY,
        model: String = "test-model",
        timeoutMs: Int = 5000,
    ): TtsConfig = TtsConfig(
        enabled = enabled,
        offlineOnly = offlineOnly,
        baseUrl = baseUrl,
        apiKey = apiKey,
        model = model,
        voice = VOICE,
        language = "en-US",
        timeoutMs = timeoutMs,
    )

    private fun request(): TtsRequest = TtsRequest(
        text = "Hello world",
        voice = VOICE,
        language = "en-US",
    )

    /**
     * The fake transport: it counts the calls and keeps the last request.
     */
    private class FakeTransport(
        private val response: TtsHttpResponse = TtsHttpResponse(
            statusCode = 200,
            body = byteArrayOf(0x49, 0x44, 0x33, 0x04),
            headers = mapOf("Content-Type" to "audio/mpeg"),
        ),
        private val failure: Throwable? = null,
        private val delayMs: Long = 0L,
    ) : TtsHttpTransport {

        var callCount: Int = 0

        var lastRequest: TtsHttpRequest? = null

        override fun execute(request: TtsHttpRequest): TtsHttpResponse {
            callCount++
            lastRequest = request
            if (delayMs > 0L) {
                Thread.sleep(delayMs)
            }
            failure?.let { throw it }
            return response
        }
    }

    companion object {
        private const val SECRET_KEY = "sk-secret-key-of-the-user"

        private val VOICE = TtsVoice(
            id = "voice-1",
            name = "Alloy",
            language = "en-US",
        )
    }
}
