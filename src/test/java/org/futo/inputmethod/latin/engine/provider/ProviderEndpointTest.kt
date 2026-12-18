/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tests of the rule of the endpoint.
 *
 * The rule has ONE implementation, in [ProviderEndpoint]: the screen and the
 * engine use it, so that they cannot disagree.
 */
class ProviderEndpointTest {

    // ------------------------------------------------------------------ the https

    @Test
    fun httpsIsAllowedForAnyHost() {
        assertTrue(ProviderEndpoint.isAllowed("https://api.openai.com"))
        assertTrue(ProviderEndpoint.isAllowed("https://api.openai.com/v1"))
        assertTrue(ProviderEndpoint.isAllowed("https://example.org:8443/v1"))
        assertTrue(ProviderEndpoint.isAllowed("https://192.168.1.10:8080"))
        assertTrue(ProviderEndpoint.isAllowed("https://my-server.local"))
        // The scheme and the host are read without regard to the case.
        assertTrue(ProviderEndpoint.isAllowed("HTTPS://API.OPENAI.COM"))
    }

    // ------------------------------------------------------------------ the http

    @Test
    fun plainHttpIsOnlyAllowedForALocalServer() {
        assertTrue(ProviderEndpoint.isAllowed("http://localhost:11434"))
        assertTrue(ProviderEndpoint.isAllowed("http://127.0.0.1:8080"))
        assertTrue(ProviderEndpoint.isAllowed("http://[::1]:11434"))
        assertTrue(ProviderEndpoint.isAllowed("http://[0:0:0:0:0:0:0:1]:11434"))
        assertTrue(ProviderEndpoint.isAllowed("http://localhost"))

        assertFalse(ProviderEndpoint.isAllowed("http://api.openai.com"))
        assertFalse(ProviderEndpoint.isAllowed("http://example.org:8080/v1"))
        assertFalse(ProviderEndpoint.isAllowed("http://192.168.1.10:8080"))
        // A host that only starts like a local one is not local.
        assertFalse(ProviderEndpoint.isAllowed("http://localhost.evil.com"))
        assertFalse(ProviderEndpoint.isAllowed("http://127.0.0.1.evil.com"))
    }

    @Test
    fun theLoopbackHostsAreTheOnesOfTheContract() {
        assertTrue(ProviderEndpoint.isLoopbackHost("localhost"))
        assertTrue(ProviderEndpoint.isLoopbackHost("127.0.0.1"))
        assertTrue(ProviderEndpoint.isLoopbackHost("::1"))
        assertTrue(ProviderEndpoint.isLoopbackHost("0:0:0:0:0:0:0:1"))
        assertTrue(ProviderEndpoint.isLoopbackHost("[::1]"))
        assertTrue(ProviderEndpoint.isLoopbackHost("LOCALHOST"))

        assertFalse(ProviderEndpoint.isLoopbackHost("api.openai.com"))
        assertFalse(ProviderEndpoint.isLoopbackHost("192.168.1.10"))
        assertFalse(ProviderEndpoint.isLoopbackHost(""))
    }

    // -------------------------------------------------------------- the refusals

    @Test
    fun anUrlWithoutASchemeIsRefused() {
        assertFalse(ProviderEndpoint.isAllowed("api.openai.com"))
        assertFalse(ProviderEndpoint.isAllowed("//api.openai.com"))
        assertFalse(ProviderEndpoint.isAllowed("https:/api.openai.com"))
        assertFalse(ProviderEndpoint.isAllowed("api.openai.com/v1"))
        assertEquals(ProviderEndpoint.Verdict.NO_SCHEME, ProviderEndpoint.check("api.openai.com"))
    }

    @Test
    fun anUrlWithoutAHostIsRefused() {
        assertFalse(ProviderEndpoint.isAllowed("https://"))
        assertFalse(ProviderEndpoint.isAllowed("http://"))
        assertFalse(ProviderEndpoint.isAllowed("https://:8443"))
        assertFalse(ProviderEndpoint.isAllowed("https:///v1"))
        assertEquals(ProviderEndpoint.Verdict.EMPTY_HOST, ProviderEndpoint.check("https://"))
    }

    @Test
    fun anEmptyUrlIsRefused() {
        assertFalse(ProviderEndpoint.isAllowed(""))
        assertFalse(ProviderEndpoint.isAllowed("   "))
        assertEquals(ProviderEndpoint.Verdict.EMPTY, ProviderEndpoint.check(""))
    }

    @Test
    fun anUnsupportedSchemeIsRefused() {
        assertFalse(ProviderEndpoint.isAllowed("ftp://api.openai.com"))
        assertFalse(ProviderEndpoint.isAllowed("ws://api.openai.com"))
        assertEquals(
            ProviderEndpoint.Verdict.UNSUPPORTED_SCHEME,
            ProviderEndpoint.check("ftp://api.openai.com")
        )
    }

    @Test
    fun theVerdictOfAnInsecureEndpointIsInsecure() {
        assertEquals(
            ProviderEndpoint.Verdict.INSECURE,
            ProviderEndpoint.check("http://api.openai.com")
        )
        assertEquals(
            ProviderEndpoint.Verdict.ALLOWED,
            ProviderEndpoint.check("https://api.openai.com")
        )
    }

    // ------------------------------------------------------------------ the /v1

    @Test
    fun theV1SegmentIsOptional() {
        assertTrue(ProviderEndpoint.isAllowed("https://api.openai.com"))
        assertTrue(ProviderEndpoint.isAllowed("https://api.openai.com/v1"))

        assertEquals("https://api.openai.com/v1", ProviderEndpoint.v1Url("https://api.openai.com"))
        assertEquals("https://api.openai.com/v1", ProviderEndpoint.v1Url("https://api.openai.com/v1"))
        assertEquals("https://api.openai.com/v1", ProviderEndpoint.v1Url("https://api.openai.com/v1/"))
        assertEquals("http://localhost:11434/v1", ProviderEndpoint.v1Url("http://localhost:11434"))
    }

    // -------------------------------------------------------------- the reading

    @Test
    fun theHostIsRead() {
        assertEquals("api.openai.com", ProviderEndpoint.hostOf("https://api.openai.com/v1"))
        assertEquals("api.openai.com", ProviderEndpoint.hostOf("https://api.openai.com:443"))
        assertEquals("api.openai.com", ProviderEndpoint.hostOf("https://user:pass@api.openai.com"))
        assertEquals("::1", ProviderEndpoint.hostOf("http://[::1]:11434"))
        assertEquals("0:0:0:0:0:0:0:1", ProviderEndpoint.hostOf("http://[0:0:0:0:0:0:0:1]"))
        assertEquals("", ProviderEndpoint.hostOf("https://"))
    }

    @Test
    fun theSchemeIsRead() {
        assertEquals("https", ProviderEndpoint.schemeOf("https://api.openai.com"))
        assertEquals("http", ProviderEndpoint.schemeOf("HTTP://localhost"))
        assertNull(ProviderEndpoint.schemeOf("api.openai.com"))
    }

    @Test
    fun thePathIsRead() {
        assertEquals("/v1", ProviderEndpoint.pathOf("https://api.openai.com/v1"))
        assertEquals("/v1", ProviderEndpoint.pathOf("https://api.openai.com/v1?a=b"))
        assertEquals("", ProviderEndpoint.pathOf("https://api.openai.com"))
    }
}
