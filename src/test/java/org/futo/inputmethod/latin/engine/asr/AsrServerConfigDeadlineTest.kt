/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.asr

import kotlinx.coroutines.runBlocking
import org.futo.inputmethod.latin.engine.ProviderSettings
import org.futo.inputmethod.latin.engine.provider.ProviderHttpRequest
import org.futo.inputmethod.latin.engine.provider.ProviderHttpResponse
import org.futo.inputmethod.latin.engine.provider.ProviderHttpTransport
import org.futo.inputmethod.latin.engine.provider.ProviderLogger
import org.futo.inputmethod.latin.network.OfflineOnlyNetworkPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The deadline of the recognition on the server of the user.
 *
 * The default of the configuration is the value of the frozen key
 * `asr_server_timeout_ms` (20000) and NOT the deadline of the LLM provider (1500).
 *
 * The test builds the configuration through the compiled class: it never reads the
 * source of a file. The transport is always a fake: no test performs a real network
 * call.
 */
class AsrServerConfigDeadlineTest {

    // ------------------------------------------------ the frozen key

    @Test
    fun theFrozenKeyOfTheDeadlineIsTheOneOfTheServer() {
        assertEquals("asr_server_timeout_ms", ProviderSettings.AsrServerTimeoutMs.key.name)
        assertEquals(20000, ProviderSettings.AsrServerTimeoutMs.default)
    }

    // ------------------------------------------------ the default of the configuration

    @Test
    fun theDefaultDeadlineOfTheConfigurationIsTheFrozenValue() {
        // The constructor without the deadline gives the frozen value.
        val config = AsrServerConfig(
            baseUrl = BASE_URL,
            apiKey = API_KEY,
            model = MODEL,
        )

        assertEquals(20000, config.timeoutMs)
        assertEquals(ProviderSettings.AsrServerTimeoutMs.default, config.timeoutMs)
        // The deadline of the LLM provider belongs to another path.
        assertFalse(config.timeoutMs == ProviderSettings.TimeoutMs.default)
    }

    @Test
    fun theDefaultDeadlineIsTheDeadlineOfTheRequestOfTheRecognition() = runBlocking {
        val transport = RecordingTransport()
        val transcriber = AsrTranscriber(
            transport = transport,
            networkPolicy = OfflineOnlyNetworkPolicy { false },
            logger = SilentLogger(),
        )

        transcriber.transcribe(configuration(), floatArrayOf(0f, 0.5f, -0.5f))

        val sent = transport.lastRequest
        assertNotNull(sent)
        assertEquals(ProviderSettings.AsrServerTimeoutMs.default, sent!!.timeoutMs)
    }

    @Test
    fun theDefaultDeadlineIsTheDeadlineOfTheRequestOfTheCheck() = runBlocking {
        val transport = RecordingTransport(
            response = ProviderHttpResponse(200, """{"data":[{"id":"whisper-1"}]}"""),
        )
        val client = AsrServerClient(
            transport = transport,
            networkPolicy = OfflineOnlyNetworkPolicy { false },
            logger = SilentLogger(),
        )

        client.probe(configuration())

        val sent = transport.lastRequest
        assertNotNull(sent)
        assertEquals(ProviderSettings.AsrServerTimeoutMs.default, sent!!.timeoutMs)
    }

    // ------------------------------------------------ the errors of the server

    @Test
    fun anErrorOfTheServerIsAFailureAndNotARefusal() = runBlocking {
        for (status in listOf(500, 404, 401)) {
            val transport = RecordingTransport(response = ProviderHttpResponse(status, ""))
            val transcriber = AsrTranscriber(
                transport = transport,
                networkPolicy = OfflineOnlyNetworkPolicy { false },
                logger = SilentLogger(),
            )

            val outcome = transcriber.transcribe(configuration(), floatArrayOf(0f))

            // The request was sent and the server answered with an error: the answer
            // is a failure of the server, never a refusal.
            assertEquals(1, transport.callCount)
            assertTrue(
                "the status " + status + " must be a failure",
                outcome is AsrTranscriptionOutcome.Failed,
            )
            assertFalse(
                "the status " + status + " must not be a refusal",
                outcome is AsrTranscriptionOutcome.Refused,
            )
        }
    }

    // ------------------------------------------------ the helpers

    private fun configuration(): AsrServerConfig = AsrServerConfig(
        baseUrl = BASE_URL,
        apiKey = API_KEY,
        model = MODEL,
    )

    /**
     * The fake transport: it keeps the last request it received.
     */
    private class RecordingTransport(
        private val response: ProviderHttpResponse = ProviderHttpResponse(200, """{"text":"hello"}"""),
    ) : ProviderHttpTransport {

        var callCount: Int = 0
            private set

        var lastRequest: ProviderHttpRequest? = null
            private set

        override fun execute(request: ProviderHttpRequest): ProviderHttpResponse {
            callCount++
            lastRequest = request
            return response
        }
    }

    private class SilentLogger : ProviderLogger {

        override fun log(message: String) {
            // The test does not read the log.
        }
    }

    private companion object {

        private const val BASE_URL = "https://asr.example.org"

        private const val API_KEY = "super-secret-api-key"

        private const val MODEL = "whisper-1"
    }
}
