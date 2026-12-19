/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine

import androidx.datastore.preferences.core.Preferences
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

    /**
     * Publishes the given value of the master switch.
     *
     * The value comes from the part of the application that knows it: the screen of the
     * provider publishes it when the user turns the switch. The publication goes through
     * the publisher, so that the state of the process is written in ONE place only.
     */
    @JvmStatic
    fun publishValue(offlineOnly: Boolean) {
        publish { offlineOnly }
    }

    /**
     * Publishes the state of the master switch that the given preferences carry.
     *
     * The import of a configuration replaces the WHOLE set of the preferences: the state
     * of the process must follow the imported value at once, without a restart of the
     * process. The value is read from the imported preferences themselves and not from the
     * cache of the settings, so that the published state is exactly the state that the
     * datastore holds after the import.
     */
    @JvmStatic
    fun publishFrom(preferences: Preferences) {
        publishValue(
            preferences[ProviderSettings.OfflineOnly.key] ?: ProviderSettings.OfflineOnly.default
        )
    }

    /**
     * Publishes the default state of the master switch: the network is allowed.
     *
     * Only the path that forgets a configuration uses it: the reset of the wiring of the
     * engines. A configuration that is forgotten must not keep the network of the process
     * switched off.
     */
    @JvmStatic
    fun reset() {
        publish { false }
    }
}
