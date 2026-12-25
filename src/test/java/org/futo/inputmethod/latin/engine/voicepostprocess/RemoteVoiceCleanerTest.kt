/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.voicepostprocess

import java.io.IOException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.futo.inputmethod.latin.engine.ProviderType
import org.futo.inputmethod.latin.engine.provider.ProviderConfig
import org.futo.inputmethod.latin.engine.provider.ProviderHttpRequest
import org.futo.inputmethod.latin.engine.provider.ProviderHttpResponse
import org.futo.inputmethod.latin.engine.provider.ProviderHttpTransport
import org.futo.inputmethod.latin.engine.provider.ProviderLogger
import org.futo.inputmethod.latin.engine.provider.ProviderSettingsSource
import org.futo.inputmethod.latin.engine.transform.RemoteTransformEngine
import org.futo.inputmethod.latin.network.NetworkPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The engine of the network provider, through the REAL engine of the rewriting
 * and a fake transport: no test opens a connection.
 */
class RemoteVoiceCleanerTest {

    /** The transport of the test: it records the request and answers what it is told. */
    private class RecordingTransport(
        private val answer: (ProviderHttpRequest) -> ProviderHttpResponse,
    ) : ProviderHttpTransport {
        val requests = ArrayList<ProviderHttpRequest>()

        override fun execute(request: ProviderHttpRequest): ProviderHttpResponse {
            requests.add(request)
            return answer(request)
        }
    }

    /** The settings of the test. */
    private class FakeSettings(var config: ProviderConfig) : ProviderSettingsSource {
        override fun read(): ProviderConfig = config
    }

    /** The logger of the test: it keeps every line the engine reports. */
    private class RecordingLogger : ProviderLogger {
        val lines = ArrayList<String>()

        override fun log(message: String) {
            lines.add(message)
        }
    }

    /** The answer of a chat completion that says [text]. */
    private fun chatSaying(text: String): ProviderHttpResponse =
        ProviderHttpResponse(200, """{"choices":[{"message":{"role":"assistant","content":${JsonPrimitive(text)}}}]}""")

    private fun config(
        type: String = ProviderType.OPENAI_COMPATIBLE.id,
        enabled: Boolean = true,
        offlineOnly: Boolean = false,
        baseUrl: String = "https://example.invalid/v1",
        model: String = "test-model",
        timeoutMs: Int = 1500,
    ) = ProviderConfig(
        enabled = enabled,
        offlineOnly = offlineOnly,
        baseUrl = baseUrl,
        apiKey = "test-key",
        model = model,
        maxContextTokens = 32,
        timeoutMs = timeoutMs,
        type = type,
    )

    private val raw = "ну э-э я пошёл домой"

    private fun cleaner(
        config: ProviderConfig,
        transport: ProviderHttpTransport,
        logger: ProviderLogger = ProviderLogger { },
        policy: NetworkPolicy? = null,
    ) = RemoteVoiceCleaner(FakeSettings(config), transport, policy, logger)

    // ------------------------------------------------------------------ the refusals

    @Test
    fun theOfflineModeRefusesTheProviderBeforeTheTransportIsCalled() = runBlocking {
        val transport = RecordingTransport { chatSaying("x") }

        val outcome = cleaner(config(offlineOnly = true), transport).clean(raw, "", 8000)

        assertEquals(VoiceCleanOutcome.Fallback("offline_only"), outcome)
        assertEquals(0, transport.requests.size)
    }

    @Test
    fun thePolicyOfTheNetworkRefusesTheProviderBeforeTheTransportIsCalled() = runBlocking {
        val transport = RecordingTransport { chatSaying("x") }
        val blocked = object : NetworkPolicy {
            override fun isNetworkAllowed(): Boolean = false
        }

        val outcome = cleaner(config(), transport, policy = blocked).clean(raw, "", 8000)

        assertEquals(VoiceCleanOutcome.Fallback("offline_only"), outcome)
        assertEquals(0, transport.requests.size)
    }

    @Test
    fun theProviderThatIsOffOrNotEnabledIsRefused() = runBlocking {
        val transport = RecordingTransport { chatSaying("x") }

        val off = cleaner(config(type = ProviderType.OFF.id), transport).clean(raw, "", 8000)
        val disabled = cleaner(config(enabled = false), transport).clean(raw, "", 8000)

        assertEquals(VoiceCleanOutcome.Fallback("provider_off"), off)
        assertEquals(VoiceCleanOutcome.Fallback("provider_disabled"), disabled)
        assertEquals(0, transport.requests.size)
    }

    @Test
    fun theIncompleteProviderAndTheRefusedEndpointAreRefused() = runBlocking {
        val transport = RecordingTransport { chatSaying("x") }

        val incomplete = cleaner(config(baseUrl = ""), transport).clean(raw, "", 8000)
        val insecure = cleaner(config(baseUrl = "http://example.invalid/v1"), transport).clean(raw, "", 8000)

        assertEquals(VoiceCleanOutcome.Fallback("configuration_incomplete"), incomplete)
        assertEquals(VoiceCleanOutcome.Fallback("endpoint_refused"), insecure)
        assertEquals(0, transport.requests.size)
    }

    // ------------------------------------------------------------------ the failures of the transport

    @Test
    fun aFailureOfTheTransportIsAFallbackNeverAText() = runBlocking {
        val transport = RecordingTransport { throw IOException("connection refused") }

        val outcome = cleaner(config(), transport).clean(raw, "", 8000)

        assertEquals(VoiceCleanOutcome.Fallback("remote_failed"), outcome)
        assertEquals(1, transport.requests.size)
    }

    @Test
    fun anErrorOfTheServerIsAFallback() = runBlocking {
        val transport = RecordingTransport { ProviderHttpResponse(500, "server error") }

        val outcome = cleaner(config(), transport).clean(raw, "", 8000)

        assertEquals(VoiceCleanOutcome.Fallback("remote_failed"), outcome)
    }

    @Test
    fun anAnswerThatIsNotAChatCompletionIsAFallback() = runBlocking {
        val transport = RecordingTransport { ProviderHttpResponse(200, "<html>not json</html>") }

        val outcome = cleaner(config(), transport).clean(raw, "", 8000)

        assertEquals(VoiceCleanOutcome.Fallback("remote_failed"), outcome)
    }

    // ------------------------------------------------------------------ the request

    @Test
    fun theRequestCarriesTheTextAndTheBuiltInInstruction() = runBlocking {
        val transport = RecordingTransport { chatSaying("Я пошёл домой.") }
        val json = Json { ignoreUnknownKeys = true }

        val outcome = cleaner(config(), transport).clean(raw, "", 8000)

        assertEquals(VoiceCleanOutcome.Success("Я пошёл домой.", "remote"), outcome)
        val request = transport.requests.single()
        assertEquals("https://example.invalid/v1/chat/completions", request.url)
        assertEquals("Bearer test-key", request.headers["Authorization"])
        val content = json.parseToJsonElement(request.body!!).jsonObject
        val message = content["messages"]!!.toString()
        assertTrue(message, message.contains("operation: custom"))
        assertTrue(message, message.contains("instruction: " + VoicePostProcessPolicy.DEFAULT_INSTRUCTION))
        assertTrue(message, message.contains("text: " + raw))
    }

    @Test
    fun theInstructionOfTheUserTravelsInsteadOfTheBuiltInOne() = runBlocking {
        val transport = RecordingTransport { chatSaying("Я пошёл домой.") }

        cleaner(config(), transport).clean(raw, "  Сделай текст короче ", 8000)

        assertTrue(transport.requests.single().body!!.contains("instruction: Сделай текст короче"))
    }

    @Test
    fun theDeadlineOfThePostProcessingIsTheTimeoutOfTheRequest() = runBlocking {
        val transport = RecordingTransport { chatSaying("Я пошёл домой.") }

        // The provider of the suggestions allows 1500 ms; the post-processing asks for 8000.
        cleaner(config(timeoutMs = 1500), transport).clean(raw, "", 8000)

        assertEquals(8000, transport.requests.single().timeoutMs)
    }

    @Test
    fun theDeadlineIsHeldInsideTheBounds() = runBlocking {
        val transport = RecordingTransport { chatSaying("Я пошёл домой.") }

        cleaner(config(), transport).clean(raw, "", 50)

        assertEquals(1000, transport.requests.single().timeoutMs)
    }

    // ------------------------------------------------------------------ the journal of the engine

    @Test
    fun theEngineReportsNothingOnSuccessAndItsRefusalOnAFailure() = runBlocking {
        val quiet = RecordingLogger()
        val failing = RecordingLogger()

        cleaner(config(), RecordingTransport { chatSaying("x") }, logger = quiet).clean(raw, "", 8000)
        cleaner(config(), RecordingTransport { throw IOException("down") }, logger = failing).clean(raw, "", 8000)

        // The cleaner tells a failure from an answer by this property of the engine:
        // the engine logs on the way to a refusal and to a failure only.
        assertEquals(0, quiet.lines.size)
        assertTrue(failing.lines.isNotEmpty())
    }

    @Test
    fun theEngineOfTheProductIsTheOneUsed() {
        // The cleaner reuses the engine of the rewriting: its id is the id of the engine.
        assertEquals("remote_transform", RemoteTransformEngine.ID)
    }
}
