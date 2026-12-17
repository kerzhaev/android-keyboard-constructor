/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.network

import android.content.Context
import org.futo.inputmethod.latin.engine.ProviderSettings
import org.futo.inputmethod.latin.uix.getSetting

/**
 * Raised when the offline mode forbids a network request.
 */
class OfflineBlockedException(val reason: String) : Exception(reason)

/**
 * The single point where the application decides whether a network request may be made.
 *
 * When the user switches the offline mode on, the application performs no network I/O at all:
 * the request is refused before the connection is opened. The keyboard itself keeps working, the
 * local suggestions are not affected.
 */
object OfflineGuard {

    /** Whether the network may be used under the given policy. */
    fun isAllowed(policy: NetworkPolicy): Boolean = policy.isNetworkAllowed()

    /**
     * Whether the network may be used at all, according to the master switch of the
     * application.
     */
    fun isNetworkAllowed(): Boolean = NetworkSwitch.isNetworkAllowed()

    /**
     * The policy of the process: it follows the master switch.
     *
     * The transports that open a connection use it: they have no Context and cannot read
     * the settings themselves.
     */
    fun policy(): NetworkPolicy = NetworkSwitch.policy()

    /**
     * Runs the request when the policy allows it.
     *
     * @throws OfflineBlockedException when the offline mode forbids the request
     */
    fun <T> runIfAllowed(policy: NetworkPolicy, request: () -> T): T {
        if (!policy.isNetworkAllowed()) {
            throw OfflineBlockedException(
                policy.blockedReason() ?: "The keyboard works offline, the network is switched off")
        }
        return request()
    }

    /**
     * The policy of the application, it follows the master switch of the settings.
     */
    fun policyOf(context: Context): NetworkPolicy = OfflineOnlyNetworkPolicy {
        val offlineOnly = context.getSetting(ProviderSettings.OfflineOnly)
        // The state is published for the whole process: the code that opens a connection
        // has no Context and cannot read the settings itself.
        NetworkSwitch.setOfflineOnly(offlineOnly)
        offlineOnly
    }
}
