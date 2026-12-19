/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.provider

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import org.futo.inputmethod.latin.network.HttpTransportRules
import org.futo.inputmethod.latin.network.NetworkPolicy
import org.futo.inputmethod.latin.network.NetworkSwitch
import org.futo.inputmethod.latin.network.OfflineGuard

/**
 * Performs the HTTP call towards the provider.
 *
 * The engine only depends on this interface, so unit tests can substitute a fake transport and
 * no real network access happens in the test suite.
 */
fun interface ProviderHttpTransport {

    /**
     * Executes [request] and returns the response.
     *
     * @throws IOException when the request could not be delivered.
     * @throws ProviderResponseTooLargeException when the answer is bigger than
     * [ProviderHttpClient.MAX_RESPONSE_BYTES].
     */
    @Throws(IOException::class)
    fun execute(request: ProviderHttpRequest): ProviderHttpResponse
}

/**
 * Entry point of the provider HTTP stack.
 */
object ProviderHttpClient {

    /**
     * Maximum size of a provider answer that is read, in bytes.
     *
     * The answer of a suggestion request is a few hundred bytes, so one megabyte leaves a very
     * large margin while keeping a broken or hostile server from exhausting the heap of the
     * keyboard process.
     */
    const val MAX_RESPONSE_BYTES: Int = 1024 * 1024

    /**
     * The status code of a request that the policy refused.
     *
     * The request never reached a server, so this is not an HTTP status: it only tells the
     * caller that nothing was sent. The caller turns it into a refusal: a request that was
     * NOT sent is not a failure of the server.
     */
    const val REFUSED_STATUS_CODE: Int = 0

    /** Transport used in production. */
    val defaultTransport: ProviderHttpTransport = UrlConnectionProviderTransport()

    /**
     * Reads at most [limitBytes] bytes of [input] and decodes them as UTF-8.
     *
     * @throws ProviderResponseTooLargeException when the answer is bigger than the limit.
     */
    fun readResponseBody(input: InputStream, limitBytes: Int = MAX_RESPONSE_BYTES): String {
        val buffer = ByteArray(READ_BUFFER_BYTES)
        val content = ByteArrayOutputStream()
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (total + read > limitBytes) {
                throw ProviderResponseTooLargeException(limitBytes)
            }
            content.write(buffer, 0, read)
            total += read
        }
        return String(content.toByteArray(), Charsets.UTF_8)
    }

    private const val READ_BUFFER_BYTES = 8 * 1024
}

/**
 * Blocking HTTP client based on [HttpURLConnection], in the spirit of the existing
 * BlockingHttpClient, but self-contained so that the provider package stays independent.
 *
 * This must never be called from the main thread; the engine calls it from Dispatchers.IO.
 */
class UrlConnectionProviderTransport(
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
    private val connectionFactory: (ProviderHttpRequest) -> HttpURLConnection = { request ->
        URI(request.url).toURL().openConnection() as HttpURLConnection
    },
) : ProviderHttpTransport {

    override fun execute(request: ProviderHttpRequest): ProviderHttpResponse {
        // The body of a request is EITHER a text OR a sequence of bytes: a request
        // that carries both is a programming error. The transport refuses it instead
        // of choosing one of them by chance.
        if (request.body != null && request.bodyBytes != null) {
            throw IllegalArgumentException(
                "the request carries a text body and a body of bytes: exactly one of them is allowed"
            )
        }
        if (!OfflineGuard.isAllowed(policy)) {
            // The request is refused before the connection is opened: no name resolution,
            // no socket and no DNS query happen at all. The caller gets the same empty
            // result as for any other failure of the provider.
            return ProviderHttpResponse(
                statusCode = ProviderHttpClient.REFUSED_STATUS_CODE,
                body = "",
            )
        }
        val connection = connectionFactory(request)
        // The rules of the connection live in [HttpTransportRules]: the rule of the
        // redirects, the rule of the timeouts and the rule of the lifecycle are
        // decided there, once.
        return HttpTransportRules.useConnection(connection) { conn ->
            configure(conn, request)
            // The body is written once: either the bytes of the request or its
            // text, never both and never twice.
            val bodyBytes = request.bodyBytes
            if (bodyBytes != null) {
                conn.doOutput = true
                conn.outputStream.use { stream ->
                    stream.write(bodyBytes)
                }
            } else {
                val body = request.body
                if (body != null) {
                    conn.doOutput = true
                    conn.outputStream.use { stream ->
                        stream.write(body.toByteArray(Charsets.UTF_8))
                    }
                }
            }
            val statusCode = conn.responseCode
            val stream = if (statusCode in 200..299) {
                conn.inputStream
            } else {
                conn.errorStream
            }
            val text = stream?.use { input -> ProviderHttpClient.readResponseBody(input) } ?: ""
            ProviderHttpResponse(statusCode, text)
        }
    }

    /**
     * Applies [request] to [connection].
     *
     * The rules of the connection live in [HttpTransportRules]: the rule of the
     * redirects and the rule of the timeouts are decided there, once, and this method
     * only asks. A request of the provider may carry the key of the user, therefore it
     * is a request of the kind [HttpTransportRules.Kind.CARRIES_SECRET].
     */
    fun configure(connection: HttpURLConnection, request: ProviderHttpRequest) {
        connection.requestMethod = request.method
        val kind = HttpTransportRules.Kind.CARRIES_SECRET
        val budget = HttpTransportRules.TimeoutBudget(requestDeadlineMs = request.timeoutMs)
        connection.connectTimeout = HttpTransportRules.connectTimeoutMs(kind, budget)
        connection.readTimeout = HttpTransportRules.readTimeoutMs(kind, budget)
        connection.useCaches = false
        connection.instanceFollowRedirects = HttpTransportRules.followRedirects(kind)
        for ((name, value) in request.headers) {
            connection.setRequestProperty(name, value)
        }
    }
}
