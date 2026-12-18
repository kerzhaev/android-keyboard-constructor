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
import org.futo.inputmethod.latin.uix.DataStoreHelper

/**
 * Publishes the state of the master switch of the network into [NetworkSwitch].
 *
 * The master switch is the frozen key [ProviderSettings.OfflineOnly] (`offline_only`). Its
 * state is published for the whole process, because the code that opens a connection has no
 * Context and cannot read the settings itself: the plain Java network stack asks exactly
 * that, before it opens the connection.
 *
 * The publication happens when the process starts, so that the promise of the contract
 * ("no network I/O at all in the offline mode") holds from the first moment of the
 * process, and not only after a path that happens to read the setting has run.
 */
object OfflineSwitchPublisher {

    /**
     * Publishes the state that the given reader returns.
     *
     * The reader is injected, so that the publisher can be tested on a plain JVM, without
     * Android and without Robolectric.
     *
     * The publication is best effort: a reader that throws leaves the published state at
     * its current value and the exception does not leave this function. The keyboard must
     * never crash at the start because of the master switch.
     */
    @JvmStatic
    fun publish(reader: () -> Boolean) {
        val offlineOnly = try {
            reader()
        } catch (e: Throwable) {
            // The setting could not be read: the published state stays as it is and the
            // failure does not reach the caller.
            return
        }

        NetworkSwitch.setOfflineOnly(offlineOnly)
    }

    /**
     * Publishes the state of the frozen key [ProviderSettings.OfflineOnly].
     *
     * The value is read through [DataStoreHelper.getSetting], which reads the cache of the
     * settings in memory: the publication does not block the main thread.
     */
    @JvmStatic
    fun publish() {
        publish { DataStoreHelper.getSetting(ProviderSettings.OfflineOnly) }
    }
}
