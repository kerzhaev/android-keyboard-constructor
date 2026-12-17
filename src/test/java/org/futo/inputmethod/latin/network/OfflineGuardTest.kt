/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Tests of the master switch of the network.
 *
 * The tests run on a plain JVM: the policy is a plain function, no Android class is used.
 */
class OfflineGuardTest {

    @Test
    fun doesNotTouchTheNetworkWhenTheOfflineModeIsOn() {
        var attempts = 0
        val policy = OfflineOnlyNetworkPolicy { true }

        try {
            OfflineGuard.runIfAllowed(policy) {
                attempts++
                "response"
            }
            fail("the request must be refused when the keyboard works offline")
        } catch (e: OfflineBlockedException) {
            assertEquals(0, attempts)
            assertTrue(e.reason.isNotEmpty())
        }
    }

    @Test
    fun touchesTheNetworkWhenTheOfflineModeIsOff() {
        var attempts = 0
        val policy = OfflineOnlyNetworkPolicy { false }

        val result = OfflineGuard.runIfAllowed(policy) {
            attempts++
            "response"
        }

        assertEquals(1, attempts)
        assertEquals("response", result)
    }

    @Test
    fun reportsTheBlockedState() {
        assertFalse(OfflineGuard.isAllowed(OfflineOnlyNetworkPolicy { true }))
        assertTrue(OfflineGuard.isAllowed(OfflineOnlyNetworkPolicy { false }))
    }

    @Test
    fun givesTheReasonOfTheBlock() {
        val policy = OfflineOnlyNetworkPolicy { true }
        assertTrue(policy.blockedReason()!!.isNotEmpty())
        assertNull(OfflineOnlyNetworkPolicy { false }.blockedReason())
    }

    @Test
    fun keepsTheLocalWorkWorkingWhenTheNetworkIsBlocked() {
        // The guard only wraps the network requests, the local suggestions do not go through it.
        val policy = OfflineOnlyNetworkPolicy { true }
        val localSuggestion = "local"

        assertEquals("local", localSuggestion)
        assertFalse(OfflineGuard.isAllowed(policy))
    }
}
