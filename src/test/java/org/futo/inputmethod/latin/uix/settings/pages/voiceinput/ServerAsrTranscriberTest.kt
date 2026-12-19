/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.voiceinput

import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.futo.inputmethod.latin.engine.ProviderSettings
import org.futo.inputmethod.latin.engine.asr.AsrMode
import org.futo.inputmethod.latin.engine.asr.AsrRegistry
import org.futo.inputmethod.latin.engine.asr.AsrServerConfig
import org.futo.inputmethod.latin.engine.asr.AsrTranscriber
import org.futo.inputmethod.latin.engine.models.ModelPackageDownloader
import org.futo.inputmethod.latin.engine.provider.ProviderHttpRequest
import org.futo.inputmethod.latin.engine.provider.ProviderHttpResponse
import org.futo.inputmethod.latin.engine.provider.ProviderHttpTransport
import org.futo.inputmethod.latin.engine.provider.ProviderLogger
import org.futo.inputmethod.latin.network.OfflineOnlyNetworkPolicy
import org.futo.voiceinput.shared.types.RemoteTranscription
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tests of the adapter between the engine of the recognition and the voice input.
 *
 * They run on a plain JVM: the engine is the real one and the transport of the server
 * is a fake that counts the calls, therefore no test performs a real network call.
 *
 * The tests of the path of the product live in `AsrServerModeProductPathTest`: the
 * promise of the product is proved there.
 */
class ServerAsrTranscriberTest {

    // -------------------------------------------------------- the adapter itself

    @Test
    fun theTextOfTheServerIsGivenToTheVoiceInput() = runBlocking {
        val transport = FakeTransport(
            response = ProviderHttpResponse(200, """{"text":"hello world"}"""),
        )

        val outcome = transcriberOf(transport).transcribe(samples(), 16000)

        assertTrue("the server answered with a text", outcome is RemoteTranscription.Text)
        assertEquals("hello world", (outcome as RemoteTranscription.Text).text)
    }

    @Test
    fun aRefusedRequestIsAFailureOfTheVoiceInput() = runBlocking {
        // A plain http towards a host that is not local: the endpoint is refused.
        val transport = FakeTransport()

        val outcome = transcriberOf(
            transport,
            serverConfig(baseUrl = "http://asr.example.org"),
        ).transcribe(samples(), 16000)

        assertTrue("the request was refused", outcome is RemoteTranscription.Failed)
        assertNotNull((outcome as RemoteTranscription.Failed).reason)
        // Nothing left the device.
        assertEquals(0, transport.callCount)
        assertNull(transport.lastRequest)
    }

    @Test
    fun aFailedRequestIsAFailureOfTheVoiceInput() = runBlocking {
        val transport = FakeTransport(response = ProviderHttpResponse(500, """{"text":"hello"}"""))

        val outcome = transcriberOf(transport).transcribe(samples(), 16000)

        assertTrue("the server answered with an error", outcome is RemoteTranscription.Failed)
        assertNotNull((outcome as RemoteTranscription.Failed).reason)
    }

    @Test
    fun theReasonOfAFailureCarriesNoSecret() = runBlocking {
        val transport = FakeTransport(
            failure = IOException("the request failed with " + API_KEY),
        )

        val outcome = transcriberOf(transport).transcribe(samples(), 16000)

        assertTrue(outcome is RemoteTranscription.Failed)
        val reason = (outcome as RemoteTranscription.Failed).reason
        assertFalse("the reason must carry no secret: " + reason, reason.contains(API_KEY))
    }

    // ------------------------------------------------------- the path of the product

    @Test
    fun theServerModeBuildsATranscriberAndTheLocalModeDoesNot() {
        val transport = FakeTransport()
        val registry = registryOf(transport)

        val server = AsrModelProvider.planFor(
            snapshot = AsrSettingsSnapshot(
                mode = "server",
                serverBaseUrl = "https://asr.example.org",
                serverApiKey = API_KEY,
                serverModel = "whisper-1",
            ),
            registry = registry,
            deviceModel = null,
            serverTimeoutMs = ProviderSettings.AsrServerTimeoutMs.default,
        )
        val local = AsrModelProvider.planFor(
            snapshot = AsrSettingsSnapshot(),
            registry = registry,
            deviceModel = null,
            serverTimeoutMs = ProviderSettings.AsrServerTimeoutMs.default,
        )

        // The mode of the user decides: the mode "server" builds the transcriber and
        // the mode "local" builds none.
        assertEquals(AsrMode.SERVER, server.mode)
        assertNotNull("the mode server must build a transcriber", server.remoteTranscriber)
        assertEquals(AsrMode.LOCAL, local.mode)
        assertNull("the mode local must build no transcriber", local.remoteTranscriber)
        assertNull(local.serverConfig)
    }

    @Test
    fun theDeadlineOfTheRequestIsTheOneOfTheFrozenKey() = runBlocking {
        val transport = FakeTransport()
        val plan = AsrModelProvider.planFor(
            snapshot = AsrSettingsSnapshot(
                mode = "server",
                serverBaseUrl = "https://asr.example.org",
                serverApiKey = API_KEY,
                serverModel = "whisper-1",
            ),
            registry = registryOf(transport),
            deviceModel = null,
            serverTimeoutMs = ProviderSettings.AsrServerTimeoutMs.default,
        )

        plan.remoteTranscriber!!.transcribe(samples(), 16000)

        // The deadline of the recognition is the frozen key of the recognition, and
        // not the deadline of the provider of the words.
        assertEquals("asr_server_timeout_ms", ProviderSettings.AsrServerTimeoutMs.key.name)
        assertEquals(20000, ProviderSettings.AsrServerTimeoutMs.default)
        val sent = transport.lastRequest
        assertNotNull(sent)
        assertEquals(ProviderSettings.AsrServerTimeoutMs.default, sent!!.timeoutMs)
    }

    // ------------------------------------------------------------------- helpers

    /**
     * The adapter of the tests, over the real engine and a fake transport.
     */
    private fun transcriberOf(
        transport: ProviderHttpTransport,
        config: AsrServerConfig = serverConfig(),
    ): ServerAsrTranscriber = ServerAsrTranscriber(
        config = config,
        engine = AsrTranscriber(
            transport = transport,
            networkPolicy = OfflineOnlyNetworkPolicy { false },
            logger = RecordingLogger(),
        ),
    )

    /**
     * The configuration of the server of the user.
     */
    private fun serverConfig(
        baseUrl: String = "https://asr.example.org",
        model: String = "whisper-1",
        timeoutMs: Int = ProviderSettings.AsrServerTimeoutMs.default,
    ): AsrServerConfig = AsrServerConfig(
        baseUrl = baseUrl,
        apiKey = API_KEY,
        model = model,
        timeoutMs = timeoutMs,
    )

    /**
     * The registry of the product, over a fake transport.
     */
    private fun registryOf(transport: ProviderHttpTransport): AsrRegistry {
        val root = Files.createTempDirectory("asr-transcriber-test").toFile()
        root.deleteOnExit()
        return AsrRegistry(
            packages = ModelPackageDownloader(root),
            transport = transport,
            networkPolicy = OfflineOnlyNetworkPolicy { false },
            logger = RecordingLogger(),
        )
    }

    /** The audio of a speech, in the shape that the recorder collects. */
    private fun samples(): FloatArray = floatArrayOf(0f, 0.25f, -0.25f, 1f, -1f)

    /**
     * The fake transport of the server: it counts the calls and keeps the last request.
     */
    private class FakeTransport(
        private val response: ProviderHttpResponse = ProviderHttpResponse(200, """{"text":"hello"}"""),
        private val failure: Throwable? = null,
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
            failure?.let { throw it }
            return response
        }
    }

    /** The logger of the tests: it keeps the messages, it never writes them. */
    private class RecordingLogger : ProviderLogger {

        val messages: MutableList<String> = mutableListOf()

        override fun log(message: String) {
            messages.add(message)
        }
    }

    private companion object {
        private const val API_KEY = "the-key-of-the-user"
    }
}
