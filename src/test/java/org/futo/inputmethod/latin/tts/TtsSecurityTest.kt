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
import org.futo.inputmethod.latin.network.NetworkSwitch
import org.futo.inputmethod.latin.network.OfflineOnlyNetworkPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tests of the secrecy of the key of the user and of the policy of the network of the
 * transport of the synthesis.
 *
 * The suite runs on a plain JVM: no Robolectric, no Android runtime and no network. The
 * connection of the transport is a seam, so that a test can count how many connections
 * were opened without opening a single one.
 */
class TtsSecurityTest {

    @Test
    fun theKeyOfTheUserIsNeverPrintedInClear() {
        val config = config(apiKey = SECRET_KEY)

        val printed = config.toString()

        // The key of the user never reaches a printed line.
        assertFalse(
            "the key of the user was printed: " + printed,
            printed.contains(SECRET_KEY),
        )
        assertTrue("the key must be masked: " + printed, printed.contains("apiKey=***"))
    }

    @Test
    fun thePrintedConfigurationStillDescribesTheOtherValues() {
        val printed = config(apiKey = SECRET_KEY).toString()

        // The mask hides the key and nothing else: the printed line is still useful
        // for a crash report.
        assertTrue(printed.contains("enabled=true"))
        assertTrue(printed.contains("offlineOnly=false"))
        assertTrue(printed.contains("baseUrl=https://speech.example.com"))
        assertTrue(printed.contains("model=test-model"))
        assertTrue(printed.contains("language=en-US"))
    }

    @Test
    fun theTransportRefusesBeforeTheConnectionIsOpened() {
        var opened = 0
        val transport = UrlConnectionTtsTransport(OfflineOnlyNetworkPolicy { true }) { _ ->
            opened++
            throw IOException("the connection must not be opened")
        }

        val response = transport.execute(httpRequest())

        // The connection was never opened: no name resolution, no DNS query and no
        // socket happened at all.
        assertEquals(0, opened)
        // The refusal is an answer and not an exception: the caller always gets one.
        assertEquals(TtsHttpResponse.REFUSED_STATUS_CODE, response.statusCode)
        assertTrue(response.body.isEmpty())
    }

    @Test
    fun theTransportOpensTheConnectionWhenThePolicyAllowsIt() {
        var opened = 0
        val transport = UrlConnectionTtsTransport(OfflineOnlyNetworkPolicy { false }) { _ ->
            opened++
            throw IOException("the connection of the test")
        }

        val failure = runCatching { transport.execute(httpRequest()) }.exceptionOrNull()

        // The fake is not inert: a policy that allows the network opens the connection.
        assertEquals(1, opened)
        assertNotNull(failure)
        assertTrue(failure is IOException)
    }

    @Test
    fun theMasterSwitchOfTheProcessRefusesTheSynthesisBeforeTheConnectionIsOpened() =
        runBlocking {
            // The master switch of the application is on. The configuration of the
            // engine allows the network, and the transport still refuses the request.
            NetworkSwitch.setOfflineOnly(true)
            var opened = 0
            val transport = UrlConnectionTtsTransport(connectionFactory = { _ ->
                opened++
                throw IOException("the connection must not be opened")
            })
            val engine = RemoteTtsEngine(config(offlineOnly = false), transport)

            val result = engine.synthesize(request())

            // The connection was never opened and nothing left the device.
            assertEquals(0, opened)
            assertFalse(result.isSuccess)
            assertNull(result.audio)
            assertNotNull(result.error)
            assertTrue("the refusal must be the offline one: " + result.error,
                result.error!!.contains("offline"))
        }

    @After
    fun tearDown() {
        // The state of the master switch is process wide: it is reset after every test,
        // so that the other suites are not influenced by this one.
        NetworkSwitch.setOfflineOnly(false)
    }

    // ------------------------------------------------------------- the helpers

    private fun config(
        enabled: Boolean = true,
        offlineOnly: Boolean = false,
        baseUrl: String = "https://speech.example.com",
        apiKey: String = SECRET_KEY,
        model: String = "test-model",
    ): TtsConfig = TtsConfig(
        enabled = enabled,
        offlineOnly = offlineOnly,
        baseUrl = baseUrl,
        apiKey = apiKey,
        model = model,
        voice = VOICE,
        language = "en-US",
    )

    private fun request(): TtsRequest = TtsRequest(
        text = "Hello world",
        voice = VOICE,
        language = "en-US",
    )

    /**
     * The request of the transport: it carries the key of the user in the header
     * `Authorization`, the way the engine builds it.
     */
    private fun httpRequest(): TtsHttpRequest = TtsHttpRequest(
        url = "https://speech.example.com/v1/audio/speech",
        method = "POST",
        headers = mapOf("Authorization" to "Bearer " + SECRET_KEY),
        body = byteArrayOf(0x7B, 0x7D),
        timeoutMs = 5000,
    )

    private companion object {
        private const val SECRET_KEY = "sk-SUPER-SECRET-KEY-1234"

        private val VOICE = TtsVoice(
            id = "voice-1",
            name = "Alloy",
            language = "en-US",
        )
    }
}
