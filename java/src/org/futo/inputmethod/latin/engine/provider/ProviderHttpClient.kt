/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.provider

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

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
     */
    @Throws(IOException::class)
    fun execute(request: ProviderHttpRequest): ProviderHttpResponse
}

/**
 * Entry point of the provider HTTP stack.
 */
object ProviderHttpClient {

    /** Transport used in production. */
    val defaultTransport: ProviderHttpTransport = UrlConnectionProviderTransport()
}

/**
 * Blocking HTTP client based on [HttpURLConnection], in the spirit of the existing
 * BlockingHttpClient, but self-contained so that the provider package stays independent.
 *
 * This must never be called from the main thread; the engine calls it from Dispatchers.IO.
 */
class UrlConnectionProviderTransport : ProviderHttpTransport {

    override fun execute(request: ProviderHttpRequest): ProviderHttpResponse {
        val connection = URI(request.url).toURL().openConnection() as HttpURLConnection
        try {
            connection.requestMethod = request.method
            connection.connectTimeout = request.timeoutMs
            connection.readTimeout = request.timeoutMs
            connection.useCaches = false
            for ((name, value) in request.headers) {
                connection.setRequestProperty(name, value)
            }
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
            val text = stream?.use { input -> input.readBytes().toString(Charsets.UTF_8) } ?: ""
            return ProviderHttpResponse(statusCode, text)
        } finally {
            connection.disconnect()
        }
    }
}
