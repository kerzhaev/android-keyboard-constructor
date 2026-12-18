/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.tts

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tests of the choice between the engine of the system and the external one.
 *
 * The selector is plain Kotlin, so it is verified here on a plain JVM, without
 * Robolectric and without any Android dependency.
 */
class TtsEngineSelectorTest {

    @Test
    fun nothingConfiguredMeansTheEngineOfTheSystem() {
        val system = FakeSystemEngine()
        val transport = FakeTransport()
        val selector = TtsEngineSelector(system) { config -> RemoteTtsEngine(config, transport) }

        val engine = selector.select(TtsConfig())

        assertSame(system, engine)
        assertEquals(TtsEngineKind.SYSTEM, engine.kind)
        assertFalse(engine.requiresNetwork)
        assertEquals(0, transport.callCount)
    }

    @Test
    fun aCompleteConfigurationMeansTheExternalEngine() {
        val system = FakeSystemEngine()
        val transport = FakeTransport()
        val selector = TtsEngineSelector(system) { config -> RemoteTtsEngine(config, transport) }

        val engine = selector.select(config())

        assertEquals(TtsEngineKind.REMOTE, engine.kind)
        assertTrue(engine.requiresNetwork)
        assertEquals(RemoteTtsEngine.ID, engine.id)
    }

    @Test
    fun anExternalEngineWithoutAnAddressMeansTheEngineOfTheSystem() = runBlocking {
        val system = FakeSystemEngine()
        val transport = FakeTransport()
        val config = config(baseUrl = "")
        val selector = TtsEngineSelector(system) { cfg -> RemoteTtsEngine(cfg, transport) }

        val engine = selector.select(config)

        assertSame(system, engine)
        assertEquals(0, transport.callCount)
        // The external engine refuses it as well: the counter stays at zero even when
        // it is asked directly.
        val result = RemoteTtsEngine(config, transport).synthesize(request())
        assertEquals(0, transport.callCount)
        assertFalse(result.isSuccess)
        assertNull(result.audio)
        assertNotNull(result.error)
    }

    @Test
    fun anExternalEngineWithoutAKeyMeansTheEngineOfTheSystem() = runBlocking {
        val system = FakeSystemEngine()
        val transport = FakeTransport()
        val config = config(apiKey = "")
        val selector = TtsEngineSelector(system) { cfg -> RemoteTtsEngine(cfg, transport) }

        val engine = selector.select(config)

        assertSame(system, engine)
        assertEquals(0, transport.callCount)
        // The external engine refuses it as well: the counter stays at zero even when
        // it is asked directly.
        val result = RemoteTtsEngine(config, transport).synthesize(request())
        assertEquals(0, transport.callCount)
        assertFalse(result.isSuccess)
        assertNull(result.audio)
        assertNotNull(result.error)
    }

    @Test
    fun anExternalEngineThatIsOffMeansTheEngineOfTheSystem() {
        val system = FakeSystemEngine()
        val transport = FakeTransport()
        val selector = TtsEngineSelector(system) { config -> RemoteTtsEngine(config, transport) }

        val engine = selector.select(config(enabled = false))

        assertSame(system, engine)
        assertEquals(0, transport.callCount)
    }

    @Test
    fun theOfflineModeMeansTheEngineOfTheSystemAndNoRequest() = runBlocking {
        val system = FakeSystemEngine()
        val transport = FakeTransport()
        val config = config(offlineOnly = true)
        val selector = TtsEngineSelector(system) { cfg -> RemoteTtsEngine(cfg, transport) }

        val engine = selector.select(config)

        assertSame(system, engine)
        assertEquals(0, transport.callCount)
        // The external engine refuses it as well: the counter stays at zero even when
        // it is asked directly.
        val result = RemoteTtsEngine(config, transport).synthesize(request())
        assertEquals(0, transport.callCount)
        assertFalse(result.isSuccess)
        assertNull(result.audio)
        assertNotNull(result.error)
    }

    private fun config(
        enabled: Boolean = true,
        offlineOnly: Boolean = false,
        baseUrl: String = "https://speech.example.com",
        apiKey: String = "sk-secret-key-of-the-user",
        model: String = "test-model",
    ): TtsConfig = TtsConfig(
        enabled = enabled,
        offlineOnly = offlineOnly,
        baseUrl = baseUrl,
        apiKey = apiKey,
        model = model,
        voice = TtsVoice(id = "voice-1", name = "Alloy", language = "en-US"),
        language = "en-US",
    )

    private fun request(): TtsRequest = TtsRequest(
        text = "Hello world",
        voice = TtsVoice(id = "voice-1", name = "Alloy", language = "en-US"),
        language = "en-US",
    )

    /**
     * The engine of the system, without the engine of Android.
     */
    private class FakeSystemEngine : TtsEngine {

        // The literal and not the constant of the Android engine: the test runs on a
        // plain JVM, without the classes of Android on the classpath.
        override val id: String = "system"

        override val kind: TtsEngineKind = TtsEngineKind.SYSTEM

        override val requiresNetwork: Boolean = false

        override suspend fun synthesize(request: TtsRequest): TtsResult =
            TtsResult(
                audio = byteArrayOf(0x49, 0x44, 0x33),
                format = TtsAudioFormat.MP3,
                engineId = id,
            )
    }

    /**
     * The fake transport: it counts the calls and keeps the last request.
     */
    private class FakeTransport : TtsHttpTransport {

        var callCount: Int = 0

        var lastRequest: TtsHttpRequest? = null

        override fun execute(request: TtsHttpRequest): TtsHttpResponse {
            callCount++
            lastRequest = request
            return TtsHttpResponse(
                statusCode = 200,
                body = byteArrayOf(0x49, 0x44, 0x33, 0x04),
                headers = mapOf("Content-Type" to "audio/mpeg"),
            )
        }
    }
}
