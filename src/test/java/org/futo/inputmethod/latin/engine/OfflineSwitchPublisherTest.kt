/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine

import org.futo.inputmethod.latin.network.NetworkSwitch
import org.futo.inputmethod.latin.network.OfflineGuard
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests of the publication of the master switch of the network.
 *
 * The tests run on a plain JVM: the reader of the setting is injected, no Android class is
 * used and no Robolectric is needed. The behaviour is always observed through
 * [NetworkSwitch], the single process wide holder of the state.
 */
class OfflineSwitchPublisherTest {

    @After
    fun tearDown() {
        // The state of the master switch is process wide: it is reset after every test.
        NetworkSwitch.setOfflineOnly(false)
    }

    @Test
    fun theStoredOfflineOnlyBlocksTheNetworkAfterThePublication() {
        OfflineSwitchPublisher.publish { true }

        // The stored value is true: the network is not allowed anymore.
        assertFalse(NetworkSwitch.isNetworkAllowed())
    }

    @Test
    fun theStoredOnlineStateKeepsTheNetworkAllowedAfterThePublication() {
        OfflineSwitchPublisher.publish { false }

        // The stored value is false: the network is still allowed.
        assertTrue(NetworkSwitch.isNetworkAllowed())
    }

    @Test
    fun aFailingReaderDoesNotBreakTheKeyboard() {
        val failure = runCatching {
            OfflineSwitchPublisher.publish {
                throw IllegalStateException("the settings are not ready")
            }
        }

        // The failure does not leave the publisher: the keyboard does not crash.
        assertNull(failure.exceptionOrNull())
    }

    @Test
    fun aFailingReaderDoesNotChangeThePublishedState() {
        NetworkSwitch.setOfflineOnly(true)

        OfflineSwitchPublisher.publish {
            throw IllegalStateException("the settings are not ready")
        }

        // The switch keeps its state: the keyboard does not open the network by accident.
        assertFalse(NetworkSwitch.isNetworkAllowed())
    }

    @Test
    fun aFailingReaderKeepsTheAllowedStateToo() {
        NetworkSwitch.setOfflineOnly(false)

        OfflineSwitchPublisher.publish {
            throw IllegalStateException("the settings are not ready")
        }

        // The switch keeps its state the other way round.
        assertTrue(NetworkSwitch.isNetworkAllowed())
    }

    @Test
    fun thePublishedStateIsReadBackThroughTheNetworkSwitch() {
        OfflineSwitchPublisher.publish { true }

        // The value is read back through the holder of the state, not through the publisher.
        assertFalse(NetworkSwitch.isNetworkAllowed())
        assertFalse(NetworkSwitch.policy().isNetworkAllowed())
        assertFalse(OfflineGuard.isNetworkAllowed())

        // A later publication replaces the state: the publisher keeps no copy of it.
        OfflineSwitchPublisher.publish { false }

        assertTrue(NetworkSwitch.isNetworkAllowed())
        assertTrue(NetworkSwitch.policy().isNetworkAllowed())
        assertTrue(OfflineGuard.isNetworkAllowed())
    }

    @Test
    fun thePublisherKeepsNoSecondCopyOfTheState() {
        val copies = OfflineSwitchPublisher::class.java.declaredFields.filter { field ->
            field.type == Boolean::class.javaPrimitiveType || field.type == Boolean::class.javaObjectType
        }

        // The state lives in NetworkSwitch only: the publisher holds no copy of it.
        assertTrue("the publisher must not keep a copy of the state: $copies", copies.isEmpty())
    }
}
