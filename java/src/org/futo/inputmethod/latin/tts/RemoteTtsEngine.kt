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
import java.net.HttpURLConnection
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.futo.inputmethod.latin.engine.provider.ProviderEndpoint
import org.futo.inputmethod.latin.network.HttpTransportRules
import org.futo.inputmethod.latin.network.NetworkPolicy
import org.futo.inputmethod.latin.network.NetworkSwitch
import org.futo.inputmethod.latin.network.OfflineGuard

/**
 * One request of the synthesis.
 *
 * The body is BINARY: the answer of the speech service is an audio stream, so the
 * transport of the provider (which carries a text body) cannot be reused here.
 */
class TtsHttpRequest(
    val url: String,
    val method: String,
    val headers: Map<String, String>,
    val body: ByteArray,
    val timeoutMs: Int,
)

/**
 * One answer of the synthesis.
 *
 * The class is not a data class on purpose: the equality of two byte arrays is the
 * equality of their references, and a data class would hide it.
 */
class TtsHttpResponse(
    val statusCode: Int,
    val body: ByteArray,
    val headers: Map<String, String> = emptyMap(),
) {

    /** Whether the answer is a success. */
    val isSuccessful: Boolean get() = statusCode in 200..299

    companion object {

        /**
         * The status code of a request that the policy refused.
         *
         * The request never reached a server, so this is not an HTTP status: it only
         * tells the caller that nothing was sent.
         */
        const val REFUSED_STATUS_CODE: Int = 0

        /** The answer of a request that the policy of the network refused. */
        fun refused(): TtsHttpResponse = TtsHttpResponse(REFUSED_STATUS_CODE, ByteArray(0))
    }
}

/**
 * The transport of the synthesis.
 *
 * The engine depends on this interface only, so a test can substitute a fake and no real
 * network access happens in the test suite.
 */
fun interface TtsHttpTransport {

    /**
     * Executes [request] and returns the answer.
     *
     * @throws IOException when the request could not be delivered or the answer could
     * not be read.
     */
    @Throws(IOException::class)
    fun execute(request: TtsHttpRequest): TtsHttpResponse
}

/**
 * The transport of the production: HTTP over [HttpURLConnection].
 *
 * The rules of the connection live in [HttpTransportRules]: the rule of the redirects,
 * the rule of the timeouts and the rule of the lifecycle are decided there, once.
 *
 * The transport asks the policy of the network before it opens the connection, the way
 * the other two transports of the tree do it: the refusal happens before any name
 * resolution, so that no DNS query and no socket happen at all.
 */
class UrlConnectionTtsTransport(
    /**
     * The policy that decides whether a request may leave the device.
     *
     * It follows the master switch of the application by default.
     */
    private val policy: NetworkPolicy = NetworkSwitch.policy(),
    /**
     * Opens the connection of the request.
     *
     * The seam exists for the unit tests: a test can count how many connections were
     * opened without touching the network.
     */
    private val connectionFactory: (TtsHttpRequest) -> HttpURLConnection = { request ->
        URI(request.url).toURL().openConnection() as HttpURLConnection
    },
) : TtsHttpTransport {

    override fun execute(request: TtsHttpRequest): TtsHttpResponse {
        if (!OfflineGuard.isAllowed(policy)) {
            // The request is refused before the connection is opened: no name resolution,
            // no socket and no DNS query happen at all. The caller gets the same empty
            // answer as for any other failure of the engine.
            return TtsHttpResponse.refused()
        }
        val connection = connectionFactory(request)
        // The rules of the connection live in [HttpTransportRules]: the rule of the
        // redirects, the rule of the timeouts and the rule of the lifecycle are
        // decided there, once.
        return HttpTransportRules.useConnection(connection) { conn ->
            conn.requestMethod = request.method
            val kind = HttpTransportRules.Kind.CARRIES_SECRET
            val budget = HttpTransportRules.TimeoutBudget(requestDeadlineMs = request.timeoutMs)
            conn.connectTimeout = HttpTransportRules.connectTimeoutMs(kind, budget)
            conn.readTimeout = HttpTransportRules.readTimeoutMs(kind, budget)
            conn.useCaches = false
            conn.instanceFollowRedirects = HttpTransportRules.followRedirects(kind)
            for ((name, value) in request.headers) {
                conn.setRequestProperty(name, value)
            }
            conn.doOutput = true
            conn.outputStream.use { stream -> stream.write(request.body) }
            val statusCode = conn.responseCode
            val stream = if (statusCode in 200..299) {
                conn.inputStream
            } else {
                conn.errorStream
            }
            val bytes = stream?.use { input -> input.readBytes() } ?: ByteArray(0)
            TtsHttpResponse(statusCode, bytes, readHeaders(conn))
        }
    }

    /** The headers of the answer, one value per name. */
    private fun readHeaders(connection: HttpURLConnection): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        connection.headerFields?.forEach { entry ->
            val name = entry.key ?: return@forEach
            val value = entry.value?.firstOrNull() ?: return@forEach
            headers[name] = value
        }
        return headers
    }
}

/**
 * The body of a request of the speech.
 *
 * It carries the model of the user, the text and the name of the voice, and NOTHING
 * ELSE: no history, no context of the keyboard, no other data of the user.
 */
object TtsJson {

    /**
     * The body of a request of the speech, as bytes.
     *
     * The name of the voice is the name that the service knows, and not its local
     * identifier: the identifier is a handle of the settings, the name is the contract
     * with the service.
     */
    fun buildSpeechBody(model: String, text: String, voice: TtsVoice?): ByteArray {
        val body = buildJsonObject {
            put("model", model)
            put("input", text)
            if (voice != null) {
                put("voice", voice.name)
            }
        }
        return body.toString().toByteArray(Charsets.UTF_8)
    }
}

/**
 * The external engine of the synthesis: a service that speaks the text through the
 * OpenAI-compatible endpoint `/v1/audio/speech`.
 *
 * The rules implemented here:
 *  - the engine is off by default and it needs an address and a key: without them no
 *    request is ever sent;
 *  - in the offline mode nothing leaves the device: the transport is not called at all,
 *    and the transport itself refuses the request when the policy of the network forbids it,
 *    before it opens a connection;
 *  - the rule of the endpoint has ONE implementation, in [ProviderEndpoint]: the engine
 *    asks it and does not decide on its own whether a request may be sent;
 *  - the key of the user only travels in the `Authorization` header: it is never in the
 *    body, never in the url and never in the text of a failure;
 *  - a failure, a timeout, an answer outside of the 2xx range and an answer that cannot
 *    be read are all a result with the error set: no exception reaches the caller.
 */
class RemoteTtsEngine(
    private val config: TtsConfig,
    private val transport: TtsHttpTransport = UrlConnectionTtsTransport(),
) : TtsEngine {

    override val id: String = ID

    override val kind: TtsEngineKind = TtsEngineKind.REMOTE

    override val requiresNetwork: Boolean = true

    override suspend fun synthesize(request: TtsRequest): TtsResult {
        // The guards come first: nothing leaves the device when the user did not ask
        // for it.
        if (!config.enabled) {
            return failure(REASON_DISABLED)
        }
        if (config.offlineOnly) {
            return failure(REASON_OFFLINE)
        }
        if (config.baseUrl.isBlank()) {
            return failure(REASON_NO_ADDRESS)
        }
        if (config.apiKey.isBlank()) {
            return failure(REASON_NO_KEY)
        }
        // The rule of the endpoint has ONE implementation, in [ProviderEndpoint]: a
        // refused endpoint never reaches the transport.
        if (ProviderEndpoint.check(config.baseUrl) != ProviderEndpoint.Verdict.ALLOWED) {
            return failure(REASON_ENDPOINT)
        }
        val timeoutMs = config.timeoutMs.coerceAtLeast(1)
        val httpRequest = TtsHttpRequest(
            url = ProviderEndpoint.v1Url(config.baseUrl) + SPEECH_PATH,
            method = "POST",
            headers = buildHeaders(config.apiKey),
            body = TtsJson.buildSpeechBody(config.model, request.text, request.voice),
            timeoutMs = timeoutMs,
        )
        val response = try {
            withContext(Dispatchers.IO) {
                withTimeout(timeoutMs.toLong()) {
                    // The transport is blocking: runInterruptible lets the deadline of
                    // the request interrupt the read of the network.
                    runInterruptible { transport.execute(httpRequest) }
                }
            }
        } catch (e: TimeoutCancellationException) {
            return failure(REASON_TIMEOUT)
        } catch (e: CancellationException) {
            // The caller went away: the cancellation is not a failure of the engine and
            // it is propagated. A deadline that expires without its own exception is a
            // timeout all the same.
            if (currentCoroutineContext().isActive) {
                return failure(REASON_TIMEOUT)
            }
            throw e
        } catch (e: Exception) {
            // The message of a failure may carry the details of the request, so it is
            // NOT propagated: only the type of the failure is kept.
            return failure(REASON_FAILED, e)
        }
        if (response.statusCode == TtsHttpResponse.REFUSED_STATUS_CODE) {
            // The policy of the network refused the request: the transport never opened
            // a connection, so nothing left the device.
            return failure(REASON_OFFLINE)
        }
        if (!response.isSuccessful) {
            return failure(REASON_STATUS + response.statusCode)
        }
        val audio = response.body
        if (audio.isEmpty()) {
            return failure(REASON_NO_AUDIO)
        }
        return TtsResult(audio = audio, format = formatOf(response), engineId = id)
    }

    /**
     * The API key only travels in the `Authorization` header, never in the body and
     * never in the url.
     */
    private fun buildHeaders(apiKey: String): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        headers["Content-Type"] = "application/json; charset=utf-8"
        headers["Accept"] = "audio/mpeg"
        headers["Authorization"] = "Bearer $apiKey"
        return headers
    }

    /**
     * The format of the audio that came back.
     *
     * The service answers with an mp3 unless it says otherwise, but the engine does not
     * guess: the content type and the first bytes of the stream decide.
     */
    private fun formatOf(response: TtsHttpResponse): TtsAudioFormat {
        val contentType = response.headers.entries
            .firstOrNull { entry -> entry.key.equals("Content-Type", ignoreCase = true) }
            ?.value?.lowercase() ?: ""
        if (contentType.contains("mpeg") || contentType.contains("mp3")) {
            return TtsAudioFormat.MP3
        }
        val body = response.body
        if (body.size >= 3 &&
            body[0] == 'I'.code.toByte() &&
            body[1] == 'D'.code.toByte() &&
            body[2] == '3'.code.toByte()
        ) {
            return TtsAudioFormat.MP3
        }
        if (body.size >= 2) {
            val first = body[0].toInt() and 0xFF
            val second = body[1].toInt() and 0xFF
            if (first == 0xFF && (second and 0xE0) == 0xE0) {
                return TtsAudioFormat.MP3
            }
        }
        return TtsAudioFormat.UNKNOWN
    }

    /**
     * A failure of the engine: a result and not an exception.
     *
     * The text of the failure never carries the key of the user and never carries the
     * body of the request.
     */
    private fun failure(reason: String, cause: Throwable? = null): TtsResult {
        val type = cause?.javaClass?.simpleName?.takeIf { it.isNotEmpty() }
        val detail = if (type == null) "" else " ($type)"
        return TtsResult(
            audio = null,
            format = TtsAudioFormat.UNKNOWN,
            engineId = id,
            error = reason + detail,
        )
    }

    companion object {
        /** Stable identifier of the engine. */
        const val ID: String = "remote"

        /** The path of the speech, after the segment `/v1` of the endpoint. */
        private const val SPEECH_PATH = "/audio/speech"

        private const val REASON_DISABLED = "the external speech engine is turned off"
        private const val REASON_OFFLINE = "the keyboard works offline, no speech request is sent"
        private const val REASON_NO_ADDRESS = "the external speech engine has no address"
        private const val REASON_NO_KEY = "the external speech engine has no key"
        private const val REASON_ENDPOINT = "the address of the external speech engine is not usable"
        private const val REASON_TIMEOUT = "the external speech engine did not answer in time"
        private const val REASON_FAILED = "the external speech engine failed"
        private const val REASON_STATUS = "the external speech engine answered with the status "
        private const val REASON_NO_AUDIO = "the external speech engine answered with no audio"
    }
}
