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

/**
 * The state of the master switch of the network, for the whole process.
 *
 * The code that opens a connection usually has no Context: the transports are built
 * without one and the upstream network stack is plain Java. Such a code cannot read the
 * settings itself, so the state of the switch is published here by the publisher
 * (engine/OfflineSwitchPublisher.kt), which is its ONLY writer: the engines, the wiring and
 * the guard ASK the policy, they never write the state of the process.
 *
 * The state is process wide on purpose: the master switch is a setting of the
 * application, not of a single component.
 */
object NetworkSwitch {

    @Volatile
    private var offlineOnly: Boolean = false

    /**
     * Whether the application may talk to the network at all.
     *
     * This is what the plain Java network stack asks: it cannot reach the settings
     * without a Context.
     */
    @JvmStatic
    fun isNetworkAllowed(): Boolean = !offlineOnly

    /**
     * Publishes the state of the master switch.
     *
     * The publisher is its only caller: the state of the process is written in ONE place,
     * so that no path of the tree can disagree with another one about it.
     *
     * Every policy that follows the switch reads the state again when it is asked, so the
     * switch can be turned on and off while the application runs.
     */
    @JvmStatic
    fun setOfflineOnly(offlineOnly: Boolean) {
        this.offlineOnly = offlineOnly
    }

    /**
     * The policy that follows the published state of the master switch.
     *
     * The policy reads the state when it is asked, so a policy that was obtained once
     * stays correct when the user switches the offline mode on.
     */
    @JvmStatic
    fun policy(): NetworkPolicy = OfflineOnlyNetworkPolicy { this.offlineOnly }
}
