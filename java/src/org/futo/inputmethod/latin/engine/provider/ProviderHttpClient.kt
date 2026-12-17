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
     * caller that nothing was sent. The engine turns it into the usual empty result.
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
        try {
            configure(connection, request)
            val body = request.body
            if (body != null) {
                connection.doOutput = true
                connection.outputStream.use { stream ->
                    stream.write(body.toByteArray(Charsets.UTF_8))
                }
            }
            val statusCode = connection.responseCode
            val stream = if (statusCode in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }
            val text = stream?.use { input -> ProviderHttpClient.readResponseBody(input) } ?: ""
            return ProviderHttpResponse(statusCode, text)
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Applies [request] to [connection].
     *
     * The redirects are not followed: the body carries the context words and the API key
     * must never be forwarded to a host chosen by the provider.
     *
     * The connect and read timeouts come from the effective deadline of the request, so a
     * slow server cannot hold the call longer than the deadline.
     */
    fun configure(connection: HttpURLConnection, request: ProviderHttpRequest) {
        connection.requestMethod = request.method
        connection.connectTimeout = request.timeoutMs
        connection.readTimeout = request.timeoutMs
        connection.useCaches = false
        connection.instanceFollowRedirects = false
        for ((name, value) in request.headers) {
            connection.setRequestProperty(name, value)
        }
    }
}
