/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.network

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import org.futo.inputmethod.latin.engine.models.ModelDownloadRequest
import org.futo.inputmethod.latin.engine.models.UrlConnectionModelPackageTransport
import org.futo.inputmethod.latin.engine.provider.ProviderHttpClient
import org.futo.inputmethod.latin.engine.provider.ProviderHttpRequest
import org.futo.inputmethod.latin.engine.provider.UrlConnectionProviderTransport
import org.futo.inputmethod.latin.tts.TtsHttpRequest
import org.futo.inputmethod.latin.tts.TtsHttpResponse
import org.futo.inputmethod.latin.tts.UrlConnectionTtsTransport
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tests of the rules of the HTTP connections of the tree.
 *
 * The three transports of the tree (the provider of the suggestions, the service of the
 * speech and the download of the model packages) ask [HttpTransportRules] for the rule of
 * the redirects, the rule of the timeouts and the rule of the lifecycle. The tests below
 * drive the three transports with a fake connection and look at what the transports did
 * to it, so that they prove that the rules are really applied and not only written
 * down.
 *
 * No test of this file touches the network: the connection is a fake.
 */
class HttpTransportRulesTest {

    @After
    fun tearDown() {
        // The state of the master switch is process wide: it is reset after every test,
        // so that the other suites are not influenced by this one.
        NetworkSwitch.setOfflineOnly(false)
    }

    // ------------------------------------------------- the rule of the redirects

    @Test
    fun aRequestThatCarriesTheSecretIsNeverRedirected() {
        // The provider of the suggestions: the request may carry the key of the user.
        val provider = FakeConnection(PROVIDER_URL, body = "{}".toByteArray())

        val response = UrlConnectionProviderTransport(
            policy = allowed(),
            connectionFactory = { provider },
        ).execute(providerRequest())

        assertEquals(200, response.statusCode)
        assertFalse(
            "the request of the provider must never be redirected",
            provider.followsRedirects,
        )

        // The service of the speech: the request carries the key of the user too.
        val speech = FakeConnection(SPEECH_URL, body = byteArrayOf(0x49, 0x44, 0x33))

        val speechResponse = UrlConnectionTtsTransport(allowed()) { speech }
            .execute(speechRequest())

        assertEquals(200, speechResponse.statusCode)
        assertFalse(
            "the request of the speech must never be redirected",
            speech.followsRedirects,
        )
    }

    @Test
    fun theDownloadOfAModelPackageFollowsTheRedirects() {
        val connection = FakeConnection(PACKAGE_URL, body = PAYLOAD)

        val response = UrlConnectionModelPackageTransport(
            policy = allowed(),
            connectionFactory = { connection },
        ).open(ModelDownloadRequest(PACKAGE_URL))

        assertTrue(
            "the download of a model package must follow the redirects",
            connection.followsRedirects,
        )
        response.close()
    }

    // -------------------------------------------------- the rule of the timeouts

    @Test
    fun theTimeoutsAreTheDeadlineOfTheRequest() {
        val provider = FakeConnection(PROVIDER_URL, body = "{}".toByteArray())

        UrlConnectionProviderTransport(policy = allowed(), connectionFactory = { provider })
            .execute(providerRequest(timeoutMs = 1234))

        assertEquals(1234, provider.connectTimeout)
        assertEquals(1234, provider.readTimeout)

        val speech = FakeConnection(SPEECH_URL, body = byteArrayOf(0x49, 0x44, 0x33))

        UrlConnectionTtsTransport(allowed()) { speech }.execute(speechRequest(timeoutMs = 4321))

        assertEquals(4321, speech.connectTimeout)
        assertEquals(4321, speech.readTimeout)
    }

    @Test
    fun theDownloadOfAModelPackageHasItsOwnBudget() {
        val connection = FakeConnection(PACKAGE_URL, body = PAYLOAD)

        UrlConnectionModelPackageTransport(policy = allowed(), connectionFactory = { connection })
            .open(ModelDownloadRequest(PACKAGE_URL))
            .close()

        assertEquals(HttpTransportRules.PACKAGE_CONNECT_TIMEOUT_MS, connection.connectTimeout)
        assertEquals(HttpTransportRules.PACKAGE_READ_TIMEOUT_MS, connection.readTimeout)
    }

    // ----------------------------------------------- the rule of the lifecycle

    @Test
    fun theConnectionIsClosedExactlyOnceOnTheFailurePathToo() {
        // The provider of the suggestions: the answer breaks.
        val provider = FakeConnection(PROVIDER_URL, failure = IOException("the socket is dead"))

        val providerFailure = runCatching {
            UrlConnectionProviderTransport(policy = allowed(), connectionFactory = { provider })
                .execute(providerRequest())
        }.exceptionOrNull()

        assertTrue(
            "the request of the provider must fail: " + providerFailure,
            providerFailure is IOException,
        )
        assertEquals(
            "the connection of the provider must be closed exactly once",
            1L,
            provider.disconnectCount.toLong(),
        )

        // The service of the speech: the answer breaks.
        val speech = FakeConnection(SPEECH_URL, failure = IOException("the socket is dead"))

        val speechFailure = runCatching {
            UrlConnectionTtsTransport(allowed()) { speech }.execute(speechRequest())
        }.exceptionOrNull()

        assertTrue(
            "the request of the speech must fail: " + speechFailure,
            speechFailure is IOException,
        )
        assertEquals(
            "the connection of the speech must be closed exactly once",
            1L,
            speech.disconnectCount.toLong(),
        )

        // The download of a package: the connection breaks, and it breaks in a way that
        // is not an IOException. The rule closes the connection on EVERY failure path.
        val packageConnection = FakeConnection(
            PACKAGE_URL,
            failure = IllegalStateException("the connection is broken"),
        )

        val packageFailure = runCatching {
            UrlConnectionModelPackageTransport(
                policy = allowed(),
                connectionFactory = { packageConnection },
            ).open(ModelDownloadRequest(PACKAGE_URL))
        }.exceptionOrNull()

        assertTrue(
            "the download must fail: " + packageFailure,
            packageFailure is IllegalStateException,
        )
        assertEquals(
            "the connection of the download must be closed exactly once",
            1L,
            packageConnection.disconnectCount.toLong(),
        )
    }

    @Test
    fun theConnectionIsClosedExactlyOnceOnTheSuccessPathToo() {
        val provider = FakeConnection(PROVIDER_URL, body = "{}".toByteArray())

        UrlConnectionProviderTransport(policy = allowed(), connectionFactory = { provider })
            .execute(providerRequest())

        assertEquals(1L, provider.disconnectCount.toLong())

        val speech = FakeConnection(SPEECH_URL, body = byteArrayOf(0x49, 0x44, 0x33))

        UrlConnectionTtsTransport(allowed()) { speech }.execute(speechRequest())

        assertEquals(1L, speech.disconnectCount.toLong())

        // The download hands the connection over: the transport does not close it, the
        // owner of the connection closes it, and it closes it exactly once.
        val packageConnection = FakeConnection(PACKAGE_URL, body = PAYLOAD)

        val response = UrlConnectionModelPackageTransport(
            policy = allowed(),
            connectionFactory = { packageConnection },
        ).open(ModelDownloadRequest(PACKAGE_URL))

        assertEquals(
            "the transport must not close a connection it handed over",
            0L,
            packageConnection.disconnectCount.toLong(),
        )

        response.close()

        assertEquals(
            "the owner of the connection closes it exactly once",
            1L,
            packageConnection.disconnectCount.toLong(),
        )
    }

    // ---------------------------------------------------- the promise of the offline mode

    @Test
    fun theMasterSwitchKeepsTheCounterOfTheConnectionsAtZero() {
        // The master switch of the application is on: the keyboard works offline.
        NetworkSwitch.setOfflineOnly(true)
        var opened = 0

        val providerResponse = UrlConnectionProviderTransport(
            policy = NetworkSwitch.policy(),
            connectionFactory = {
                opened++
                FakeConnection(PROVIDER_URL)
            },
        ).execute(providerRequest())

        // No name resolution, no socket and no DNS query happened at all.
        assertEquals(0L, opened.toLong())
        assertEquals(ProviderHttpClient.REFUSED_STATUS_CODE, providerResponse.statusCode)

        val speechResponse = UrlConnectionTtsTransport(NetworkSwitch.policy()) {
            opened++
            FakeConnection(SPEECH_URL)
        }.execute(speechRequest())

        assertEquals(0L, opened.toLong())
        assertEquals(TtsHttpResponse.REFUSED_STATUS_CODE, speechResponse.statusCode)

        val packageFailure = runCatching {
            UrlConnectionModelPackageTransport(
                policy = NetworkSwitch.policy(),
                connectionFactory = {
                    opened++
                    FakeConnection(PACKAGE_URL)
                },
            ).open(ModelDownloadRequest(PACKAGE_URL))
        }.exceptionOrNull()

        assertEquals(0L, opened.toLong())
        assertTrue(
            "the download must be refused: " + packageFailure,
            packageFailure is IOException,
        )
    }

    // --------------------------------------------------------- the rules themselves

    @Test
    fun theRulesAreStatedInOnePlace() {
        // The rule of the redirects.
        assertFalse(
            "a request that carries the secret is never redirected",
            HttpTransportRules.followRedirects(HttpTransportRules.Kind.CARRIES_SECRET),
        )
        assertTrue(
            "the download of a model package follows the redirects",
            HttpTransportRules.followRedirects(HttpTransportRules.Kind.MODEL_PACKAGE_DOWNLOAD),
        )

        // The rule of the timeouts.
        val request = HttpTransportRules.TimeoutBudget(requestDeadlineMs = 1234)
        assertEquals(
            1234,
            HttpTransportRules.connectTimeoutMs(HttpTransportRules.Kind.CARRIES_SECRET, request),
        )
        assertEquals(
            1234,
            HttpTransportRules.readTimeoutMs(HttpTransportRules.Kind.CARRIES_SECRET, request),
        )
        val download = HttpTransportRules.TimeoutBudget(
            packageConnectTimeoutMs = 11,
            packageReadTimeoutMs = 22,
        )
        assertEquals(
            11,
            HttpTransportRules.connectTimeoutMs(
                HttpTransportRules.Kind.MODEL_PACKAGE_DOWNLOAD,
                download,
            ),
        )
        assertEquals(
            22,
            HttpTransportRules.readTimeoutMs(
                HttpTransportRules.Kind.MODEL_PACKAGE_DOWNLOAD,
                download,
            ),
        )
    }

    // --------------------------------------------------------------- the helpers

    /** A policy that allows the network. */
    private fun allowed(): NetworkPolicy = OfflineOnlyNetworkPolicy { false }

    /** The request of the provider of the suggestions. */
    private fun providerRequest(timeoutMs: Int = 1000): ProviderHttpRequest = ProviderHttpRequest(
        url = PROVIDER_URL,
        method = "POST",
        headers = mapOf("Authorization" to "Bearer sk-secret-of-the-user"),
        body = "{}",
        timeoutMs = timeoutMs,
    )

    /** The request of the service of the speech. */
    private fun speechRequest(timeoutMs: Int = 5000): TtsHttpRequest = TtsHttpRequest(
        url = SPEECH_URL,
        method = "POST",
        headers = mapOf("Authorization" to "Bearer sk-secret-of-the-user"),
        body = byteArrayOf(0x7B, 0x7D),
        timeoutMs = timeoutMs,
    )

    /**
     * A connection that answers what the test needs and counts what was done to it.
     *
     * The class never touches the network: it is a plain object that the transports
     * configure and read.
     */
    private class FakeConnection(
        url: String,
        private val statusCode: Int = 200,
        private val body: ByteArray = ByteArray(0),
        private val failure: Throwable? = null,
    ) : HttpURLConnection(URL(url)) {

        /** Whether the transport asked the connection to follow the redirects. */
        var followsRedirects: Boolean = false
            private set

        /** How many times the connection was closed. */
        var disconnectCount: Int = 0
            private set

        override fun setInstanceFollowRedirects(follow: Boolean) {
            // The value is kept per connection: the static of the platform is left alone,
            // so that the test cannot change the behaviour of the other tests.
            followsRedirects = follow
        }

        override fun connect() {
            failure?.let { throw it }
        }

        override fun disconnect() {
            disconnectCount++
        }

        override fun usingProxy(): Boolean = false

        override fun getOutputStream(): OutputStream = ByteArrayOutputStream()

        override fun getInputStream(): InputStream {
            failure?.let { throw it }
            return ByteArrayInputStream(body)
        }

        override fun getErrorStream(): InputStream? = null

        override fun getResponseCode(): Int {
            failure?.let { throw it }
            return statusCode
        }
    }

    private companion object {
        private const val PROVIDER_URL = "https://example.org/v1/chat/completions"
        private const val SPEECH_URL = "https://example.org/v1/audio/speech"
        private const val PACKAGE_URL = "https://example.org/models/test-model-en.gguf"
        private val PAYLOAD = "the payload of the model package".toByteArray(Charsets.UTF_8)
    }
}
