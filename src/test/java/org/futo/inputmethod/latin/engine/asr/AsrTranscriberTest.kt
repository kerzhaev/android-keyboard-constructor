/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.asr

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.runBlocking
import org.futo.inputmethod.latin.engine.provider.ProviderHttpClient
import org.futo.inputmethod.latin.engine.provider.ProviderHttpRequest
import org.futo.inputmethod.latin.engine.provider.ProviderHttpResponse
import org.futo.inputmethod.latin.engine.provider.ProviderHttpTransport
import org.futo.inputmethod.latin.engine.provider.ProviderLogger
import org.futo.inputmethod.latin.engine.provider.UrlConnectionProviderTransport
import org.futo.inputmethod.latin.network.NetworkPolicy
import org.futo.inputmethod.latin.network.NetworkSwitch
import org.futo.inputmethod.latin.network.OfflineOnlyNetworkPolicy
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests of the request of the recognition on the server of the user.
 *
 * The transport is always a fake: no test performs a real network call.
 */
class AsrTranscriberTest {

    @After
    fun tearDown() {
        // The state of the master switch is process wide: it is reset after every test.
        NetworkSwitch.setOfflineOnly(false)
    }

    // ------------------------------------------------ the request itself

    @Test
    fun theRequestGoesToTheEndpointOfTheTranscription() = runBlocking {
        val transport = FakeTransport()
        val transcriber = transcriberOf(transport)

        transcriber.transcribe(config(), samples(), language = "en")

        val sent = transport.lastRequest
        assertNotNull(sent)
        assertEquals("https://asr.example.org/v1/audio/transcriptions", sent!!.url)
        assertEquals("POST", sent.method)
    }

    @Test
    fun theKeyOfTheUserTravelsOnlyInTheAuthorizationHeader() = runBlocking {
        val transport = FakeTransport()
        val logger = RecordingLogger()
        val transcriber = transcriberOf(transport, logger = logger)

        transcriber.transcribe(config(), samples())

        val sent = transport.lastRequest
        assertNotNull(sent)
        // The key is in the Authorization header and nowhere else.
        assertEquals("Bearer " + API_KEY, sent!!.headers["Authorization"])
        assertEquals(1, sent.headers.entries.count { entry -> entry.value.contains(API_KEY) })
        assertNull(sent.body)
        assertFalse(String(sent.bodyBytes!!, Charsets.ISO_8859_1).contains(API_KEY))
        assertFalse(sent.url.contains(API_KEY))
        assertTrue(logger.messages.none { message -> message.contains(API_KEY) })
    }

    @Test
    fun theBodyOfTheRequestIsAMultipartWithTheThreeParts() = runBlocking {
        val transport = FakeTransport()
        val transcriber = transcriberOf(transport)

        transcriber.transcribe(config(), samples(), language = "en")

        val sent = transport.lastRequest
        assertNotNull(sent)
        val contentType = sent!!.headers["Content-Type"]
        assertNotNull(contentType)
        assertTrue(
            "the header must carry the boundary of the multipart: " + contentType,
            contentType!!.startsWith("multipart/form-data; boundary="),
        )
        val boundary = contentType.substringAfter("boundary=")
        val body = sent.bodyBytes!!
        val text = String(body, Charsets.ISO_8859_1)
        // The boundary delimits the parts of the body.
        assertTrue(text.contains("--" + boundary + "\r\n"))
        assertTrue(text.endsWith("--" + boundary + "--" + CRLF))
        // The three parts of the contract.
        assertTrue(text.contains("Content-Disposition: form-data; name=\"file\"; filename=\"audio.wav\"\r\n"))
        assertTrue(text.contains("Content-Disposition: form-data; name=\"model\"\r\n"))
        assertTrue(text.contains("Content-Disposition: form-data; name=\"language\"\r\n"))
        assertTrue(text.contains("whisper-1\r\n"))
        assertTrue(text.contains("en\r\n"))
        // The file part holds the WAV file: its header follows the empty line of the
        // part.
        val wavStart = indexOf(body, FILE_PART_HEAD.toByteArray(Charsets.UTF_8))
        assertTrue("the part of the audio must be in the body", wavStart >= 0)
        val fileStart = wavStart + FILE_PART_HEAD.length
        assertEquals("RIFF", String(body, fileStart, 4, Charsets.ISO_8859_1))
        assertEquals("WAVE", String(body, fileStart + 8, 4, Charsets.ISO_8859_1))
    }

    @Test
    fun theLanguageIsNotSentWhenTheUserGaveNone() = runBlocking {
        val transport = FakeTransport()
        val transcriber = transcriberOf(transport)

        transcriber.transcribe(config(), samples())

        val sent = transport.lastRequest
        assertNotNull(sent)
        val text = String(sent!!.bodyBytes!!, Charsets.ISO_8859_1)
        assertFalse(text.contains("name=\"language\""))
        // The two other parts are there.
        assertTrue(text.contains("name=\"file\""))
        assertTrue(text.contains("name=\"model\""))
    }

    @Test
    fun theDeadlineOfTheRequestIsTheOneOfTheUser() = runBlocking {
        val transport = FakeTransport()
        val transcriber = transcriberOf(transport)

        transcriber.transcribe(config(timeoutMs = 20000), samples())

        val sent = transport.lastRequest
        assertNotNull(sent)
        assertEquals(20000, sent!!.timeoutMs)
    }

    // ------------------------------------------------ the encoder of the WAV file

    @Test
    fun theWavFileHasTheHeaderOfAWavFile() {
        val samples = floatArrayOf(0f, 0.5f, -0.5f, 1f, -1f)
        val file = AsrWavEncoder.encode(samples, 16000)

        // The header of a WAV file of PCM: 44 bytes before the samples.
        assertEquals(44 + samples.size * 2, file.size)
        assertEquals("RIFF", String(file, 0, 4, Charsets.ISO_8859_1))
        assertEquals(36 + samples.size * 2, intOf(file, 4))
        assertEquals("WAVE", String(file, 8, 4, Charsets.ISO_8859_1))
        assertEquals("fmt ", String(file, 12, 4, Charsets.ISO_8859_1))
        assertEquals(16, intOf(file, 16))
        assertEquals(1, shortOf(file, 20))
        assertEquals(1, shortOf(file, 22))
        assertEquals(16000, intOf(file, 24))
        assertEquals(32000, intOf(file, 28))
        assertEquals(2, shortOf(file, 32))
        assertEquals(16, shortOf(file, 34))
        assertEquals("data", String(file, 36, 4, Charsets.ISO_8859_1))
        assertEquals(samples.size * 2, intOf(file, 40))
    }

    @Test
    fun theWavFileHoldsTheSamplesAs16BitsSigned() {
        val file = AsrWavEncoder.encode(floatArrayOf(0f, 1f, -1f, 0.5f), 16000)

        // The samples are converted into 16 bit signed, little endian.
        assertEquals(0, shortOf(file, 44))
        assertEquals(32767, shortOf(file, 46))
        assertEquals(-32767, shortOf(file, 48))
        assertEquals(16384, shortOf(file, 50))
    }

    @Test
    fun theWavFileClampsTheSamplesThatAreOutOfRange() {
        val file = AsrWavEncoder.encode(floatArrayOf(2f, -2f), 16000)

        // A sample out of the range of the format is brought back into it.
        assertEquals(32767, shortOf(file, 44))
        assertEquals(-32767, shortOf(file, 46))
    }

    @Test
    fun theWavFileOfNoSampleHoldsOnlyTheHeader() {
        val file = AsrWavEncoder.encode(floatArrayOf(), 16000)

        assertEquals(44, file.size)
        assertEquals(0, intOf(file, 40))
        assertEquals("RIFF", String(file, 0, 4, Charsets.ISO_8859_1))
    }

    // ------------------------------------------------ the answer of the server

    @Test
    fun theTextOfTheAnswerIsGiven() = runBlocking {
        val transport = FakeTransport(response = ProviderHttpResponse(200, """{"text":"hello world"}"""))
        val transcriber = transcriberOf(transport)

        val outcome = transcriber.transcribe(config(), samples())

        assertTrue(outcome is AsrTranscriptionOutcome.Transcribed)
        assertEquals("hello world", (outcome as AsrTranscriptionOutcome.Transcribed).text)
    }

    @Test
    fun anAnswerWithoutATextIsAFailure() = runBlocking {
        val transport = FakeTransport(response = ProviderHttpResponse(200, """{"error":"nope"}"""))
        val transcriber = transcriberOf(transport)

        val outcome = transcriber.transcribe(config(), samples())

        assertTrue(outcome is AsrTranscriptionOutcome.Failed)
        assertNotNull((outcome as AsrTranscriptionOutcome.Failed).reason)
    }

    @Test
    fun anAnswerWithABlankTextIsAFailure() = runBlocking {
        val transport = FakeTransport(response = ProviderHttpResponse(200, """{"text":"   "}"""))
        val transcriber = transcriberOf(transport)

        val outcome = transcriber.transcribe(config(), samples())

        assertTrue(outcome is AsrTranscriptionOutcome.Failed)
    }

    @Test
    fun anAnswerThatIsNotJsonIsAFailure() = runBlocking {
        val transport = FakeTransport(response = ProviderHttpResponse(200, "not json at all"))
        val transcriber = transcriberOf(transport)

        val outcome = transcriber.transcribe(config(), samples())

        assertTrue(outcome is AsrTranscriptionOutcome.Failed)
    }

    // ------------------------------------------------ the refusals

    @Test
    fun aRefusedEndpointNeverReachesTheTransport() = runBlocking {
        val refused = listOf(
            "asr.example.org",
            "https://",
            "http://asr.example.org",
        )

        for (url in refused) {
            val transport = FakeTransport()
            val transcriber = transcriberOf(transport)

            val outcome = transcriber.transcribe(config(baseUrl = url), samples())

            // Nothing left the device.
            assertEquals("the endpoint " + url + " must not reach the transport", 0, transport.callCount)
            assertNull(transport.lastRequest)
            assertTrue(outcome is AsrTranscriptionOutcome.Refused)
            assertNotNull((outcome as AsrTranscriptionOutcome.Refused).reason)
        }
    }

    @Test
    fun aMissingModelNeverReachesTheTransport() = runBlocking {
        val transport = FakeTransport()
        val transcriber = transcriberOf(transport)

        val outcome = transcriber.transcribe(config(model = "  "), samples())

        assertEquals(0, transport.callCount)
        assertNull(transport.lastRequest)
        assertTrue(outcome is AsrTranscriptionOutcome.Refused)
    }

    @Test
    fun theOfflineModeNeverReachesTheTransport() = runBlocking {
        val transport = FakeTransport()
        val transcriber = transcriberOf(
            transport,
            networkPolicy = OfflineOnlyNetworkPolicy { true },
        )

        val outcome = transcriber.transcribe(config(), samples())

        assertEquals(0, transport.callCount)
        assertNull(transport.lastRequest)
        assertTrue(outcome is AsrTranscriptionOutcome.Refused)
    }

    @Test
    fun theMasterSwitchOfTheApplicationKeepsTheSpeechLocal() = runBlocking {
        NetworkSwitch.setOfflineOnly(true)
        val transport = FakeTransport()
        // The default policy of the transcriber follows the master switch of the
        // application.
        val transcriber = transcriberOf(transport, networkPolicy = NetworkSwitch.policy())

        val outcome = transcriber.transcribe(config(), samples())

        assertEquals(0, transport.callCount)
        assertNull(transport.lastRequest)
        assertTrue(outcome is AsrTranscriptionOutcome.Refused)
    }

    // ------------------------------------------------ the refusals of the transport

    @Test
    fun aRequestThatTheTransportRefusesIsARefusalAndNotAFailure() = runBlocking {
        val transport = FakeTransport(
            response = ProviderHttpResponse(ProviderHttpClient.REFUSED_STATUS_CODE, ""),
        )
        val transcriber = transcriberOf(transport)

        val outcome = transcriber.transcribe(config(), samples())

        // The transport refused the request before the connection was opened: nothing
        // left the device, therefore the server of the user never saw the request.
        assertEquals(1, transport.callCount)
        assertTrue(
            "a refused request must be a refusal: " + outcome,
            outcome is AsrTranscriptionOutcome.Refused,
        )
        assertFalse(
            "a refused request must not be a failure: " + outcome,
            outcome is AsrTranscriptionOutcome.Failed,
        )
        val reason = (outcome as AsrTranscriptionOutcome.Refused).reason
        assertNotNull(reason)
        // The reason of the refusal carries no secret.
        assertFalse(reason.contains(API_KEY))
    }

    // ------------------------------------------------ the failures

    @Test
    fun aStatusOutsideOf2xxIsAFailure() = runBlocking {
        val transport = FakeTransport(response = ProviderHttpResponse(500, """{"text":"hello"}"""))
        val transcriber = transcriberOf(transport)

        val outcome = transcriber.transcribe(config(), samples())

        assertTrue(outcome is AsrTranscriptionOutcome.Failed)
        val reason = (outcome as AsrTranscriptionOutcome.Failed).reason
        assertTrue("the reason must hold the status: " + reason, reason.contains("500"))
    }

    @Test
    fun aServerThatDoesNotAnswerWithinTheDeadlineIsAFailure() = runBlocking {
        val transport = FakeTransport(delayMs = 30_000L)
        val transcriber = transcriberOf(transport)

        val startedAt = System.nanoTime()
        val outcome = transcriber.transcribe(config(timeoutMs = 200), samples())
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L

        // The deadline is held in time: the call does not wait for the hanging server.
        assertTrue("elapsed=" + elapsedMs + "ms", elapsedMs < 10_000L)
        assertTrue(outcome is AsrTranscriptionOutcome.Failed)
        assertEquals(1, transport.callCount)
    }

    @Test
    fun aTransportThatFailsIsAFailureWithoutAnySecret() = runBlocking {
        val transport = FakeTransport(failure = IOException("the request failed with " + API_KEY))
        val logger = RecordingLogger()
        val transcriber = transcriberOf(transport, logger = logger)

        val outcome = transcriber.transcribe(config(), samples())

        assertTrue(outcome is AsrTranscriptionOutcome.Failed)
        // The text of the failure carries no secret.
        val reason = (outcome as AsrTranscriptionOutcome.Failed).reason
        assertFalse(reason.contains(API_KEY))
        assertTrue(logger.messages.none { message -> message.contains(API_KEY) })
    }

    // ------------------------------------------------ the transport of the tree

    @Test
    fun theTransportRefusesARequestThatCarriesBothBodies() {
        val transport = UrlConnectionProviderTransport(
            policy = OfflineOnlyNetworkPolicy { false },
            connectionFactory = { request ->
                throw AssertionError("no connection must be opened: " + request.url)
            },
        )
        val request = ProviderHttpRequest(
            url = "https://asr.example.org/v1/audio/transcriptions",
            method = "POST",
            headers = emptyMap(),
            body = "{}",
            timeoutMs = 1000,
            bodyBytes = byteArrayOf(1, 2, 3),
        )

        val failure = runCatching { transport.execute(request) }.exceptionOrNull()

        // A request that carries both bodies is a programming error.
        assertTrue(failure is IllegalArgumentException)
    }

    @Test
    fun theTransportWritesTheBytesOfTheBodyOnce() {
        val connection = FakeConnection()
        val transport = UrlConnectionProviderTransport(
            policy = OfflineOnlyNetworkPolicy { false },
            connectionFactory = { connection },
        )
        val payload = "the bytes of the audio".toByteArray(Charsets.UTF_8)

        val response = transport.execute(
            ProviderHttpRequest(
                url = "https://asr.example.org/v1/audio/transcriptions",
                method = "POST",
                headers = mapOf("Content-Type" to "multipart/form-data; boundary=abc"),
                body = null,
                timeoutMs = 1000,
                bodyBytes = payload,
            )
        )

        assertEquals(200, response.statusCode)
        // The body is written exactly once.
        assertArrayEquals(payload, connection.written.toByteArray())
    }

    @Test
    fun theTransportWritesTheTextOfTheBodyWhenThereAreNoBytes() {
        val connection = FakeConnection()
        val transport = UrlConnectionProviderTransport(
            policy = OfflineOnlyNetworkPolicy { false },
            connectionFactory = { connection },
        )

        transport.execute(
            ProviderHttpRequest(
                url = "https://asr.example.org/v1/chat/completions",
                method = "POST",
                headers = mapOf("Content-Type" to "application/json"),
                body = "{}",
                timeoutMs = 1000,
            )
        )

        assertEquals("{}", connection.written.toString(Charsets.UTF_8.name()))
    }

    // ------------------------------------------------ the helpers

    private fun transcriberOf(
        transport: ProviderHttpTransport,
        networkPolicy: NetworkPolicy = OfflineOnlyNetworkPolicy { false },
        logger: ProviderLogger = RecordingLogger(),
    ): AsrTranscriber = AsrTranscriber(
        transport = transport,
        networkPolicy = networkPolicy,
        logger = logger,
    )

    private fun config(
        baseUrl: String = "https://asr.example.org",
        model: String = "whisper-1",
        timeoutMs: Int = 20000,
    ): AsrServerConfig = AsrServerConfig(
        baseUrl = baseUrl,
        apiKey = API_KEY,
        model = model,
        timeoutMs = timeoutMs,
    )

    private fun samples(): FloatArray = floatArrayOf(0f, 0.25f, -0.25f, 1f, -1f)

    /**
     * The value of a little endian integer of [file], at [offset].
     */
    private fun intOf(file: ByteArray, offset: Int): Int {
        var value = 0
        for (index in 0 until 4) {
            value = value or ((file[offset + index].toInt() and 0xFF) shl (8 * index))
        }
        return value
    }

    /**
     * The value of a little endian integer of two bytes of [file], at [offset].
     */
    private fun shortOf(file: ByteArray, offset: Int): Int {
        val value = (file[offset].toInt() and 0xFF) or ((file[offset + 1].toInt() and 0xFF) shl 8)
        return if (value >= 0x8000) value - 0x10000 else value
    }

    /**
     * The place of [needle] in [haystack], or -1.
     */
    private fun indexOf(haystack: ByteArray, needle: ByteArray): Int {
        outer@ for (start in 0..(haystack.size - needle.size)) {
            for (index in needle.indices) {
                if (haystack[start + index] != needle[index]) continue@outer
            }
            return start
        }
        return -1
    }

    /**
     * The fake transport: it counts the calls and keeps the last request.
     */
    private class FakeTransport(
        private val response: ProviderHttpResponse = ProviderHttpResponse(200, """{"text":"hello"}"""),
        private val failure: Throwable? = null,
        private val delayMs: Long = 0L,
    ) : ProviderHttpTransport {

        @Volatile
        var callCount: Int = 0
            private set

        @Volatile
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

    private class RecordingLogger : ProviderLogger {

        val messages: MutableList<String> = mutableListOf()

        override fun log(message: String) {
            messages.add(message)
        }
    }

    /**
     * The fake connection: it keeps what the transport writes on it.
     */
    private class FakeConnection : HttpURLConnection(URL("https://asr.example.org")) {

        val written = ByteArrayOutputStream()

        var disconnected: Boolean = false
            private set

        override fun connect() {
            // Nothing: no socket is opened.
        }

        override fun disconnect() {
            disconnected = true
        }

        override fun usingProxy(): Boolean = false

        override fun getInputStream(): InputStream =
            ByteArrayInputStream("{}".toByteArray(Charsets.UTF_8))

        override fun getOutputStream(): OutputStream = written

        override fun getResponseCode(): Int = 200

        override fun setRequestProperty(key: String, value: String?) {
            // The properties of the request are not interesting here.
        }
    }

    private companion object {
        private const val API_KEY = "super-secret-api-key"

        /** The end of a line of a multipart. */
        private const val CRLF = "\r\n"

        /** The head of the part of the audio: the WAV file follows it. */
        private const val FILE_PART_HEAD = "Content-Type: audio/wav\r\n\r\n"
    }
}
