/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.network

/**
 * The network policy of the application.
 *
 * The policy is asked before every outgoing request. It does not depend on the Android
 * framework, so it can be substituted in a unit test.
 */
interface NetworkPolicy {

    /** Whether the application may talk to the network at all. */
    fun isNetworkAllowed(): Boolean

    /** The reason the network is blocked, shown to the user. */
    fun blockedReason(): String? = null
}

/**
 * The policy that follows the master switch of the settings.
 *
 * The switch is the frozen key `offline_only`. The value is read through the injected
 * reader, so that the class stays testable on a plain JVM.
 */
class OfflineOnlyNetworkPolicy(
    private val offlineOnly: () -> Boolean,
) : NetworkPolicy {

    override fun isNetworkAllowed(): Boolean = !offlineOnly()

    override fun blockedReason(): String? =
        if (offlineOnly()) "The keyboard works offline, the network is switched off" else null
}
