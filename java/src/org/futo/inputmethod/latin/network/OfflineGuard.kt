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
     *
     * It is a pure read: the setting is read when the policy is asked, and nothing is
     * written anywhere. The state of the master switch of the process belongs to the
     * publisher of the application.
     */
    fun policyOf(context: Context): NetworkPolicy = policyOf {
        context.getSetting(ProviderSettings.OfflineOnly)
    }

    /**
     * The policy of the master switch, read through the given reader.
     *
     * The reader is injected, so that the rule can be checked on a plain JVM, without
     * Android. The policy asks the reader every time it is asked, so it always follows
     * the setting of the moment.
     */
    fun policyOf(reader: () -> Boolean): NetworkPolicy = OfflineOnlyNetworkPolicy {
        reader()
    }
}
