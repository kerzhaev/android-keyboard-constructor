/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.asr

import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.futo.inputmethod.latin.engine.provider.AndroidProviderLogger
import org.futo.inputmethod.latin.engine.provider.ProviderEndpoint
import org.futo.inputmethod.latin.engine.provider.ProviderHttpClient
import org.futo.inputmethod.latin.engine.provider.ProviderHttpRequest
import org.futo.inputmethod.latin.engine.provider.ProviderHttpTransport
import org.futo.inputmethod.latin.engine.provider.ProviderLogger
import org.futo.inputmethod.latin.network.NetworkPolicy
import org.futo.inputmethod.latin.network.NetworkSwitch
import org.futo.inputmethod.latin.network.OfflineGuard

/**
 * The outcome of the recognition on the server of the user.
 *
 * The class never throws: the caller always gets an outcome.
 */
sealed class AsrTranscriptionOutcome {

    /** The server of the user recognized the speech. */
    data class Transcribed(val text: String) : AsrTranscriptionOutcome()

    /**
     * The request was refused before it was sent: nothing left the device.
     */
    data class Refused(val reason: String) : AsrTranscriptionOutcome()

    /**
     * The request was sent and the server of the user did not answer properly.
     */
    data class Failed(val reason: String) : AsrTranscriptionOutcome()
}

/**
 * Sends the audio of the speech to the server of the user and reads the text of the
 * answer.
 *
 * The request is the OpenAI compatible one of a transcription: a POST towards
 * `{base}/v1/audio/transcriptions` whose body is a `multipart/form-data` with the
 * audio of the speech (a WAV file), the model of the user and, when the user gave one,
 * the language of the speech.
 *
 * The rules, in the order in which they are asked, are the ones of the check of the
 * server ([AsrServerClient.probe]):
 *
 *  1. the rule of the endpoint has ONE implementation, in [ProviderEndpoint]: a refused
 *     endpoint gives a [AsrTranscriptionOutcome.Refused] and NOTHING is sent;
 *  2. a missing model gives a [AsrTranscriptionOutcome.Refused];
 *  3. the offline mode of the application gives a [AsrTranscriptionOutcome.Refused] and
 *     nothing leaves the device;
 *  4. only then the request is sent, with the deadline of the user.
 *
 * The transport can refuse the request before the connection is opened (the policy of the
 * network changed between the check and the call): the answer then carries
 * [ProviderHttpClient.REFUSED_STATUS_CODE] and the outcome is a
 * [AsrTranscriptionOutcome.Refused], NEVER a [AsrTranscriptionOutcome.Failed].
 *
 * The key of the user travels ONLY in the header `Authorization`: never in the body,
 * never in the url, never in a message and never in the text of an exception. The
 * class never logs the body of the request, the samples of the speech and nothing that
 * carries the key.
 *
 * The class is on the path of the product: the bridge of the product builds it out of
 * the settings of the user and the voice input asks it to recognize the speech.
 */
class AsrTranscriber(
    private val transport: ProviderHttpTransport = ProviderHttpClient.defaultTransport,
    private val networkPolicy: NetworkPolicy = NetworkSwitch.policy(),
    private val logger: ProviderLogger = AndroidProviderLogger,
) {

    /**
     * Recognizes the speech of [samples] on the server of the user.
     *
     * @param config the address, the key and the model of the server of the user
     * @param samples the audio of the speech, floats in the range -1..1
     * @param sampleRate the rate of the samples, 16000 by default
     * @param language the language of the speech, when the user gave one
     */
    suspend fun transcribe(
        config: AsrServerConfig,
        samples: FloatArray,
        sampleRate: Int = DEFAULT_SAMPLE_RATE,
        language: String? = null,
    ): AsrTranscriptionOutcome {
        // 1) The rule of the endpoint has ONE implementation: the client asks it and
        // does not decide on its own. A refused endpoint never reaches the transport.
        val verdict = ProviderEndpoint.check(config.baseUrl)
        if (verdict != ProviderEndpoint.Verdict.ALLOWED) {
            logger.log("asr: the endpoint of the server is refused, no request is sent")
            return AsrTranscriptionOutcome.Refused(reasonForVerdict(verdict))
        }
        // 2) The model of the user is needed: a request without a model is refused.
        if (config.model.isBlank()) {
            logger.log("asr: the model of the server is not configured, no request is sent")
            return AsrTranscriptionOutcome.Refused("the model of the server is not configured")
        }
        // 3) The policy of the application decides: the client never decides on its own
        // that the network is forbidden and it never keeps a second policy.
        if (!OfflineGuard.isAllowed(networkPolicy)) {
            logger.log("asr: the keyboard works offline, the server is not used")
            return AsrTranscriptionOutcome.Refused(
                "the keyboard works offline, the server is not used"
            )
        }
        // 4) The request is sent, with the deadline of the user.
        val request = buildRequest(config, samples, sampleRate, language)
        val response = try {
            withTimeout(effectiveTimeoutMs(config).toLong()) {
                // The transport is blocking: runInterruptible lets the deadline interrupt
                // the network read instead of waiting for a server that never answers.
                runInterruptible { transport.execute(request) }
            }
        } catch (e: TimeoutCancellationException) {
            logger.log("asr: the server of the user did not answer within the deadline")
            return AsrTranscriptionOutcome.Failed(
                "the server of the user did not answer within the deadline"
            )
        } catch (e: CancellationException) {
            // The caller went away: this is not a failure of the server, the
            // cancellation is kept.
            throw e
        } catch (e: Exception) {
            // The message of a low level failure may carry the details of the request,
            // therefore it is not propagated: the reason of the resolution is a text
            // without any secret.
            logger.log("asr: the server of the user is unreachable")
            return AsrTranscriptionOutcome.Failed("the server of the user is unreachable")
        }
        if (response.statusCode == ProviderHttpClient.REFUSED_STATUS_CODE) {
            // The transport refused the request before the connection was opened: nothing
            // left the device. A request that was NOT sent is NOT a failure of the
            // server: the server never saw it.
            logger.log("asr: the transport refused the request, nothing was sent")
            return AsrTranscriptionOutcome.Refused(
                "the request was refused, nothing was sent"
            )
        }
        if (!response.isSuccessful) {
            logger.log("asr: the server of the user answered with an error")
            return AsrTranscriptionOutcome.Failed(
                "the server of the user answered with the status " + response.statusCode
            )
        }
        val text = textOf(response.body)
        if (text == null) {
            logger.log("asr: the answer of the server of the user holds no text")
            return AsrTranscriptionOutcome.Failed(
                "the answer of the server of the user holds no text"
            )
        }
        return AsrTranscriptionOutcome.Transcribed(text)
    }

    /**
     * The request of the recognition.
     *
     * The body of the request is the bytes of a `multipart/form-data`: the audio, the
     * model of the user and, when the user gave one, the language of the speech. The
     * key of the user is not a part of it: it travels in the header `Authorization`.
     */
    private fun buildRequest(
        config: AsrServerConfig,
        samples: FloatArray,
        sampleRate: Int,
        language: String?,
    ): ProviderHttpRequest {
        val boundary = newBoundary()
        val headers = LinkedHashMap<String, String>()
        headers["Accept"] = "application/json"
        // The key travels only in this header: never in the body, never in the url.
        if (config.apiKey.isNotBlank()) {
            headers["Authorization"] = "Bearer " + config.apiKey
        }
        // The header carries the boundary of the multipart: the server has to find the
        // parts of the body.
        headers["Content-Type"] = "multipart/form-data; boundary=" + boundary
        return ProviderHttpRequest(
            url = ProviderEndpoint.v1Url(config.baseUrl) + TRANSCRIPTIONS_PATH,
            method = "POST",
            headers = headers,
            body = null,
            timeoutMs = effectiveTimeoutMs(config),
            bodyBytes = multipartBody(
                boundary = boundary,
                model = config.model,
                language = language,
                wav = AsrWavEncoder.encode(samples, sampleRate),
            ),
        )
    }

    /**
     * The body of the request: the parts of the multipart.
     *
     * The parts are always the audio and the model of the user. The language is a part
     * only when the user gave one.
     */
    private fun multipartBody(
        boundary: String,
        model: String,
        language: String?,
        wav: ByteArray,
    ): ByteArray {
        val body = ByteArrayOutputStream()
        // The audio of the speech: a WAV file, 16 kHz, mono, 16 bit signed.
        body.writeText("--" + boundary + "\r\n")
        body.writeText("Content-Disposition: form-data; name=\"file\"; filename=\"audio.wav\"\r\n")
        body.writeText("Content-Type: audio/wav\r\n\r\n")
        body.write(wav)
        body.writeText(CRLF)
        // The model of the user.
        body.writeText("--" + boundary + "\r\n")
        body.writeText("Content-Disposition: form-data; name=\"model\"\r\n\r\n")
        body.writeText(model + CRLF)
        // The language of the speech: only when the user gave one.
        if (!language.isNullOrBlank()) {
            body.writeText("--" + boundary + "\r\n")
            body.writeText("Content-Disposition: form-data; name=\"language\"\r\n\r\n")
            body.writeText(language + CRLF)
        }
        body.writeText("--" + boundary + "--" + CRLF)
        return body.toByteArray()
    }

    /**
     * The deadline of the request, in milliseconds.
     */
    private fun effectiveTimeoutMs(config: AsrServerConfig): Int =
        config.timeoutMs.coerceAtLeast(MIN_TIMEOUT_MS)

    /**
     * Why the endpoint of the server was refused.
     */
    private fun reasonForVerdict(verdict: ProviderEndpoint.Verdict): String = when (verdict) {
        ProviderEndpoint.Verdict.ALLOWED -> "the endpoint of the server is usable"
        ProviderEndpoint.Verdict.EMPTY -> "the endpoint of the server is empty"
        ProviderEndpoint.Verdict.NO_SCHEME -> "the endpoint of the server has no scheme"
        ProviderEndpoint.Verdict.EMPTY_HOST -> "the endpoint of the server has no host"
        ProviderEndpoint.Verdict.UNSUPPORTED_SCHEME ->
            "the endpoint of the server uses a scheme that is neither http nor https"
        ProviderEndpoint.Verdict.INSECURE ->
            "the plain http of the endpoint is only allowed towards a local server"
    }

    /**
     * The text of the answer of the server, or null when the answer holds none.
     *
     * The answer is a JSON object with the field `text`. An answer without a `text`,
     * with an empty one, or with a body that is not JSON at all, is a failure of the
     * server.
     */
    private fun textOf(body: String): String? {
        val root = try {
            json.parseToJsonElement(body) as? JsonObject
        } catch (e: Exception) {
            null
        } ?: return null
        val text = root["text"] as? JsonPrimitive ?: return null
        if (!text.isString) return null
        val content = text.content
        if (content.isBlank()) return null
        return content.trim()
    }

    private companion object {

        /** The path of the transcription of an OpenAI compatible server. */
        const val TRANSCRIPTIONS_PATH = "/audio/transcriptions"

        const val MIN_TIMEOUT_MS = 1

        /** The end of a line of a multipart: the parts of the body are separated by it. */
        const val CRLF = "\r\n"

        /** The rate of the audio of the keyboard, when the caller gives none. */
        const val DEFAULT_SAMPLE_RATE = 16000

        val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        /**
         * The boundary of the multipart of a request.
         *
         * It is unique for every request: the boundary is a part of the body, therefore
         * a boundary that is used twice could cut a part of the body in two.
         */
        fun newBoundary(): String =
            "----KeyBoardAsrBoundary" + UUID.randomUUID().toString().replace("-", "")
    }
}

/**
 * The encoder of the WAV file of the audio of the speech.
 *
 * The file is the one of a WAV file of PCM: 16 kHz, mono, 16 bit signed, with the
 * header of 44 bytes before the samples. The encoder is a pure function: the same
 * samples always give the same bytes.
 */
object AsrWavEncoder {

    /** The size of the header of the file, in bytes. */
    const val HEADER_BYTES: Int = 44

    /** The number of bits of a sample of the file. */
    const val BITS_PER_SAMPLE: Int = 16

    /** The number of channels of the file: the audio of the keyboard is mono. */
    const val CHANNELS: Int = 1

    /**
     * Encodes [samples] into a WAV file.
     *
     * @param samples the audio of the speech, floats in the range -1..1
     * @param sampleRate the rate of the samples, in hertz
     */
    fun encode(samples: FloatArray, sampleRate: Int): ByteArray {
        val rate = sampleRate.coerceAtLeast(1)
        val dataBytes = samples.size * 2
        val file = ByteArrayOutputStream(HEADER_BYTES + dataBytes)
        // The chunk of the file.
        file.writeBytes("RIFF".toByteArray(Charsets.US_ASCII))
        writeIntLe(file, 36 + dataBytes)
        file.writeBytes("WAVE".toByteArray(Charsets.US_ASCII))
        // The chunk of the format.
        file.writeBytes("fmt ".toByteArray(Charsets.US_ASCII))
        writeIntLe(file, 16)
        writeShortLe(file, 1)
        writeShortLe(file, CHANNELS)
        writeIntLe(file, rate)
        writeIntLe(file, rate * CHANNELS * BITS_PER_SAMPLE / 8)
        writeShortLe(file, CHANNELS * BITS_PER_SAMPLE / 8)
        writeShortLe(file, BITS_PER_SAMPLE)
        // The chunk of the samples.
        file.writeBytes("data".toByteArray(Charsets.US_ASCII))
        writeIntLe(file, dataBytes)
        for (sample in samples) {
            writeShortLe(file, toInt16(sample))
        }
        return file.toByteArray()
    }

    /**
     * The value of a sample in 16 bit signed, little endian.
     *
     * A sample outside of the range -1..1 is brought back into it: the file of a WAV
     * file holds no value that is bigger than the maximum of the format.
     */
    private fun toInt16(sample: Float): Int {
        val clamped = if (sample.isNaN()) 0f else sample.coerceIn(-1f, 1f)
        return Math.round(clamped * 32767.0).toInt()
    }

    private fun writeIntLe(file: ByteArrayOutputStream, value: Int) {
        file.write(value and 0xFF)
        file.write((value ushr 8) and 0xFF)
        file.write((value ushr 16) and 0xFF)
        file.write((value ushr 24) and 0xFF)
    }

    private fun writeShortLe(file: ByteArrayOutputStream, value: Int) {
        file.write(value and 0xFF)
        file.write((value ushr 8) and 0xFF)
    }
}

/**
 * Writes a text at the end of a body of bytes.
 */
private fun ByteArrayOutputStream.writeText(text: String) {
    write(text.toByteArray(Charsets.UTF_8))
}
