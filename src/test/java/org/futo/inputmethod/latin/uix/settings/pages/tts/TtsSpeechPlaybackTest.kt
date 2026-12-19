/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.tts

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.futo.inputmethod.latin.tts.RemoteTtsEngine
import org.futo.inputmethod.latin.tts.TtsAudioFormat
import org.futo.inputmethod.latin.tts.TtsEngine
import org.futo.inputmethod.latin.tts.TtsEngineKind
import org.futo.inputmethod.latin.tts.TtsHttpRequest
import org.futo.inputmethod.latin.tts.TtsHttpResponse
import org.futo.inputmethod.latin.tts.TtsHttpTransport
import org.futo.inputmethod.latin.tts.TtsRequest
import org.futo.inputmethod.latin.tts.TtsResult
import org.futo.inputmethod.latin.uix.SettingsKey
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The tests of the playback of the speech.
 *
 * They run on a plain JVM: the transport of the provider is always a fake and
 * the player is a fake too, so that no test performs a real network call and
 * no test needs a real player.
 *
 * The tests prove the BEHAVIOUR of the screen: the bytes of the answer of the
 * engine reach the player, and nothing reaches the player when the answer is
 * a failure.
 */
class TtsSpeechPlaybackTest {

    @Rule
    @JvmField
    val folder: TemporaryFolder = TemporaryFolder()

    // ------------------------------------------------------- the external engine

    @Test
    fun theAudioOfTheExternalEngineIsPlayed() = runBlocking {
        val audio = byteArrayOf(0x49, 0x44, 0x33, 0x04, 0x00, 0x7F)
        val transport = FakeTransport(
            TtsHttpResponse(200, audio, mapOf("Content-Type" to "audio/mpeg")),
        )
        val player = RecordingSpeechPlayer()
        val viewModel = viewModel(backend = remoteBackend(), transport = transport, player = player)
        viewModel.load()

        viewModel.check()

        // The bytes of the answer of the service reached the player.
        assertEquals(1, transport.callCount)
        assertEquals(1, player.played.size)
        assertArrayEquals(audio, player.played[0])
        assertEquals(TtsMessage.OK, viewModel.state.value.message)
        assertEquals("remote", viewModel.state.value.effectiveEngineId)
    }

    @Test
    fun nothingIsPlayedWhenTheAnswerOfTheExternalEngineIsAFailure() = runBlocking {
        val transport = FakeTransport(TtsHttpResponse(503, ByteArray(0)))
        val player = RecordingSpeechPlayer()
        val viewModel = viewModel(backend = remoteBackend(), transport = transport, player = player)
        viewModel.load()

        viewModel.check()

        // The service failed: the player heard nothing at all.
        assertEquals(1, transport.callCount)
        assertTrue(player.played.isEmpty())
        assertEquals(TtsMessage.FAILED, viewModel.state.value.message)
    }

    @Test
    fun theAudioOfTheLastAnswerIsPlayedAndNotTheOneBefore() = runBlocking {
        val first = byteArrayOf(1, 2, 3)
        val second = byteArrayOf(4, 5, 6)
        val transport = SequenceTransport(listOf(first, second))
        val player = RecordingSpeechPlayer()
        val viewModel = viewModel(backend = remoteBackend(), transport = transport, player = player)
        viewModel.load()

        viewModel.check()
        viewModel.check()

        assertEquals(2, player.played.size)
        assertArrayEquals(first, player.played[0])
        // The bytes of the answer before are NEVER played again.
        assertArrayEquals(second, player.played[1])
    }

    // -------------------------------------------------------- the engine of the system

    @Test
    fun theAudioOfTheEngineOfTheSystemIsPlayed() = runBlocking {
        val player = RecordingSpeechPlayer()
        val viewModel = viewModel(player = player)
        viewModel.load()

        viewModel.check()

        // The button of the check is not silent with the engine of the system:
        // the audio of its answer goes through the same seam.
        assertEquals(1, player.played.size)
        assertArrayEquals(SYSTEM_AUDIO, player.played[0])
        assertEquals(TtsMessage.OK, viewModel.state.value.message)
        assertEquals("system", viewModel.state.value.effectiveEngineId)
    }

    // ------------------------------------------------------------- the playback

    @Test
    fun theCheckIsNotASuccessWhenTheAudioCouldNotBePlayed() = runBlocking {
        val player = RecordingSpeechPlayer(answer = false)
        val viewModel = viewModel(backend = remoteBackend(), player = player)
        viewModel.load()

        viewModel.check()

        // The user heard nothing: the check is NOT a success.
        assertEquals(1, player.played.size)
        assertEquals(TtsMessage.ERROR, viewModel.state.value.message)
        assertNotNull(viewModel.state.value.detail)
    }

    // ------------------------------------------------------------- the file of the cache

    @Test
    fun theFileOfTheCacheHoldsTheAudioOfTheLastAnswerAndNothingElse() {
        val file = folder.newFile("tts-answer.audio")

        assertTrue(SpeechAudioFile.write(file, byteArrayOf(1, 2, 3)))
        assertTrue(SpeechAudioFile.write(file, byteArrayOf(4, 5)))

        // The file is REPLACED and never accumulated: it holds the audio of the
        // last answer and nothing else.
        assertArrayEquals(byteArrayOf(4, 5), file.readBytes())
    }

    @Test
    fun theFileOfTheCacheStaysEmptyForAnAnswerWithoutAudio() {
        val file = folder.newFile("tts-answer.audio")

        assertFalse(SpeechAudioFile.write(file, ByteArray(0)))
        assertEquals(0, file.length())
    }

    // ----------------------------------------------------------------- the secret

    @Test
    fun theKeyNeverAppearsInTheStateAfterTheCheck() = runBlocking {
        val transport = FakeTransport(TtsHttpResponse(500, ByteArray(0)))
        val viewModel = viewModel(backend = remoteBackend(), transport = transport)
        viewModel.load()

        viewModel.check()

        val state = viewModel.state.value
        assertEquals(TtsMessage.FAILED, state.message)
        assertFalse(state.toString().contains(SECRET_KEY))
        assertFalse((state.detail ?: "").contains(SECRET_KEY))
    }

    // --------------------------------------------------------------------- helper

    /**
     * The view model of the tests.
     *
     * The engine is chosen by the real selector of the layer of the synthesis
     * and the external engine is the real one: only the transport is a fake,
     * so that the bytes of the answer travel the whole way to the player.
     */
    private fun viewModel(
        backend: RecordingBackend = RecordingBackend(),
        system: TtsEngine = FakeSystemEngine(),
        transport: TtsHttpTransport = FakeTransport(),
        player: SpeechPlayer = RecordingSpeechPlayer(),
    ): TtsViewModel {
        val store = TtsSettingsStore(backend)
        val provider = SelectorTtsEngineProvider(system) { config ->
            RemoteTtsEngine(config, transport)
        }
        return TtsViewModel(
            reader = store,
            writer = store,
            engineProvider = provider,
            systemVoices = TtsSystemVoiceProvider { emptyList() },
            player = player,
            ioDispatcher = Dispatchers.IO,
        )
    }

    /**
     * The values of a user who turned the external engine on.
     */
    private fun remoteBackend(): RecordingBackend {
        val backend = RecordingBackend()
        backend.values[TtsSettings.Engine] = "remote"
        backend.values[TtsSettings.BaseUrl] = "https://speech.example.com"
        backend.values[TtsSettings.ApiKey] = SECRET_KEY
        backend.values[TtsSettings.Model] = "the-model"
        return backend
    }

    /**
     * The player of the tests: it keeps every audio it received.
     */
    private class RecordingSpeechPlayer(
        private val answer: Boolean = true,
    ) : SpeechPlayer {

        /** Every audio the player received, in the order it received it. */
        val played: MutableList<ByteArray> = mutableListOf()

        override suspend fun play(bytes: ByteArray): Boolean {
            played.add(bytes)
            return answer
        }
    }

    /**
     * The engine of the system of the tests: it hands the bytes of its answer
     * over, like the engine of the system of the device does.
     */
    private class FakeSystemEngine(
        private val audio: ByteArray = SYSTEM_AUDIO,
        private val error: String? = null,
    ) : TtsEngine {

        override val id: String = "system"

        override val kind: TtsEngineKind = TtsEngineKind.SYSTEM

        override val requiresNetwork: Boolean = false

        /** Every request the engine received. */
        val requests: MutableList<TtsRequest> = mutableListOf()

        override suspend fun synthesize(request: TtsRequest): TtsResult {
            requests.add(request)
            val reason = error
            return if (reason != null) {
                TtsResult(audio = null, format = TtsAudioFormat.UNKNOWN, engineId = id, error = reason)
            } else {
                TtsResult(audio = audio, format = TtsAudioFormat.UNKNOWN, engineId = id)
            }
        }
    }

    /**
     * The transport of the tests: it counts the calls and it answers what the
     * test asks for.
     */
    private class FakeTransport(
        private val response: TtsHttpResponse = TtsHttpResponse(
            statusCode = 200,
            body = SERVICE_AUDIO,
            headers = mapOf("Content-Type" to "audio/mpeg"),
        ),
    ) : TtsHttpTransport {

        /** The number of calls the transport received. */
        var callCount: Int = 0

        /** The last request the transport received. */
        var lastRequest: TtsHttpRequest? = null

        override fun execute(request: TtsHttpRequest): TtsHttpResponse {
            callCount++
            lastRequest = request
            return response
        }
    }

    /**
     * The transport of the tests that answers with another audio at every call.
     */
    private class SequenceTransport(
        private val bodies: List<ByteArray>,
    ) : TtsHttpTransport {

        /** The number of calls the transport received. */
        var callCount: Int = 0

        override fun execute(request: TtsHttpRequest): TtsHttpResponse {
            val index = if (callCount < bodies.size) callCount else bodies.size - 1
            callCount++
            return TtsHttpResponse(
                statusCode = 200,
                body = bodies[index],
                headers = mapOf("Content-Type" to "audio/mpeg"),
            )
        }
    }

    /**
     * The datastore of the tests: it keeps the values.
     */
    private class RecordingBackend : TtsSettingsBackend {

        /** The values that are stored. */
        val values: MutableMap<SettingsKey<*>, Any?> = mutableMapOf()

        @Suppress("UNCHECKED_CAST")
        override fun <T> get(key: SettingsKey<T>): T {
            val stored = values[key] ?: return key.default
            return stored as T
        }

        override suspend fun <T> set(key: SettingsKey<T>, value: T) {
            values[key] = value
        }
    }

    companion object {

        /** The key of the user: it never leaves the header of the request. */
        private const val SECRET_KEY = "sk-secret-key-of-the-user"

        /** The audio of the answer of the service. */
        private val SERVICE_AUDIO = byteArrayOf(0x49, 0x44, 0x33, 0x04, 0x00, 0x7F)

        /** The audio of the answer of the engine of the system. */
        private val SYSTEM_AUDIO = byteArrayOf(0x52, 0x49, 0x46, 0x46, 0x00, 0x01)
    }
}
