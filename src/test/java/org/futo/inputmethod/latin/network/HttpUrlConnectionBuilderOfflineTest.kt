/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.network

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.net.URLConnection
import java.net.URLStreamHandler

/**
 * The proof that the UPSTREAM network stack refuses the request BEFORE the connection
 * is opened.
 *
 * The upstream class [HttpUrlConnectionBuilder] asks the master switch of the network
 * ([NetworkSwitch]) and throws an [IOException] before it opens the connection. That
 * behaviour was known only by reading the code: the only test of it upstream lives in an
 * instrumented test project (tests/AndroidManifest.xml), that never runs on this machine
 * and that is not part of :testUnstableDebugUnitTest.
 *
 * The test below is the real proof. The URL of the request carries a handler that COUNTS
 * how many times the connection was opened:
 *
 *  - when the keyboard works offline, the count must stay at zero: no name resolution,
 *    no socket and no DNS query happened at all, the request never left the device;
 *  - when the network is allowed, the count must be exactly one: the stack opens the
 *    connection of the URL when it is allowed to.
 *
 * The test runs on a plain JVM: no Android class is called and nothing touches the
 * network. The URL is put into the builder through the reflection, because
 * [HttpUrlConnectionBuilder.setUrl] calls `android.text.TextUtils`, that is not mocked
 * in a unit test.
 */
class HttpUrlConnectionBuilderOfflineTest {

    /**
     * The state of the master switch before the test: it is put back at the end of the
     * test, so that this suite cannot leave the process offline for the other ones.
     */
    private var offlineOnlyBeforeTheTest: Boolean = false

    @Before
    fun setUp() {
        offlineOnlyBeforeTheTest = !NetworkSwitch.isNetworkAllowed()
    }

    @After
    fun tearDown() {
        // The state of the master switch is process wide: it is put back, so that the
        // other suites are not influenced by this one.
        NetworkSwitch.setOfflineOnly(offlineOnlyBeforeTheTest)
    }

    // ------------------------------------------------------- the refusal of the request

    @Test
    fun theUpstreamStackRefusesTheRequestBeforeTheConnectionIsOpened() {
        // The master switch of the application is on: the keyboard works offline.
        val wasOfflineOnly = !NetworkSwitch.isNetworkAllowed()
        val handler = RecordingHandler()
        val builder = builderWith(handler.url())

        val failure = try {
            NetworkSwitch.setOfflineOnly(true)
            val thrown = runCatching { builder.build() }.exceptionOrNull()
            thrown
        } finally {
            // The state of the switch is put back: the test cannot leave the process
            // offline for the other tests.
            NetworkSwitch.setOfflineOnly(wasOfflineOnly)
        }

        // The request was refused with an IOException.
        assertTrue(
            "the request must be refused when the keyboard works offline: " + failure,
            failure is IOException,
        )
        assertTrue(
            "the refusal must be the one of the master switch: " + failure,
            failure!!.message!!.contains("offline"),
        )
        // And nothing left the device: the connection was NEVER opened, so there was no
        // name resolution, no socket and no DNS query.
        assertEquals(
            "the connection must not be opened when the keyboard works offline",
            0,
            handler.openConnectionCalls,
        )
    }

    // -------------------------------------------------------- the opening of the request

    @Test
    fun theUpstreamStackOpensTheConnectionWhenTheNetworkIsAllowed() {
        // The master switch of the application is off: the network is allowed.
        val wasOfflineOnly = !NetworkSwitch.isNetworkAllowed()
        val handler = RecordingHandler()
        val builder = builderWith(handler.url())

        val connection = try {
            NetworkSwitch.setOfflineOnly(false)
            builder.build()
        } finally {
            // The state of the switch is put back: the test cannot leave the process
            // offline for the other tests.
            NetworkSwitch.setOfflineOnly(wasOfflineOnly)
        }

        // The connection of the URL was opened exactly once.
        assertEquals(
            "the connection must be opened exactly once when the network is allowed",
            1,
            handler.openConnectionCalls,
        )
        // And the builder handed that connection to the caller.
        assertSame(
            "the builder must return the connection of the URL",
            handler.connection,
            connection,
        )
    }

    // --------------------------------------------------------------------- the helpers

    /**
     * A builder whose URL is the one of the handler.
     *
     * The URL is put into the builder through the reflection: [HttpUrlConnectionBuilder.setUrl]
     * calls `android.text.TextUtils`, that is not mocked in a unit test, so it cannot be
     * called here.
     */
    private fun builderWith(url: URL): HttpUrlConnectionBuilder {
        val builder = HttpUrlConnectionBuilder()
        val field = HttpUrlConnectionBuilder::class.java.getDeclaredField("mUrl")
        field.setAccessible(true)
        field.set(builder, url)
        return builder
    }

    /**
     * The handler of the URL of the test: it counts how many times the connection was
     * opened and it hands a fake connection to the caller.
     *
     * The handler never touches the network: the host of the URL is not resolved and the
     * connection it returns cannot answer.
     */
    private class RecordingHandler : URLStreamHandler() {

        /** How many times the connection of the URL was opened. */
        var openConnectionCalls: Int = 0
            private set

        /** The connection of the last opening: it is null while nothing was opened. */
        var connection: HttpURLConnection? = null
            private set

        /** The URL of the test: the handler of this URL is this handler. */
        @Suppress("DEPRECATION")
        fun url(): URL = URL("https", "example.invalid", -1, "/v1/chat", this)

        override fun openConnection(u: URL): URLConnection {
            openConnectionCalls++
            val opened = FakeConnection(u)
            connection = opened
            return opened
        }

        /** The host of the URL is never resolved: the test must not touch the DNS. */
        override fun getHostAddress(c: URL): InetAddress = InetAddress.getLoopbackAddress()

        override fun equals(u1: URL, u2: URL): Boolean = u1 === u2
    }

    /**
     * The connection of the test: it cannot answer, the test only counts the openings.
     */
    private class FakeConnection(url: URL) : HttpURLConnection(url) {

        override fun connect() {
            throw IOException("the fake connection cannot connect")
        }

        override fun disconnect() {
            // Nothing to release.
        }

        override fun usingProxy(): Boolean = false

        override fun getOutputStream(): OutputStream =
            throw IOException("the fake connection cannot send")

        override fun getInputStream(): InputStream =
            throw IOException("the fake connection cannot answer")

        override fun getResponseCode(): Int =
            throw IOException("the fake connection cannot answer")
    }
}
