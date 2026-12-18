/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.provider

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob

/**
 * The scope that carries the writes of the settings of the provider.
 *
 * The scope of the composition of a screen is cancelled when the screen leaves the
 * composition. The datastore of the application applies a write IN THE CONTEXT OF THE
 * CALLER (the transformation `preferences[key] = value` runs inside
 * `withContext(callerContext)`), so a write that runs in a scope that is cancelled is
 * lost when the caller is cancelled before the transformation runs. The user would
 * believe that the endpoint or the API key was saved, and it was not.
 *
 * The writes of the provider therefore run in the scope of the PROCESS: it is never
 * cancelled, so a write that was started always reaches the datastore, whatever the
 * screen does afterwards.
 *
 * There is ONE scope for the whole process: nothing is created for every screen and
 * nothing has to be cancelled.
 */
object ProviderSettingsWrites {

    /**
     * The scope of the writes of the settings of the provider.
     *
     * It lives as long as the process and it is never cancelled: a write that was
     * started is never lost.
     */
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Starts a write of the settings of the provider in the scope of the PROCESS.
     *
     * This is the ONLY entry point of the product: a screen never carries a scope of
     * its own for a write, so a write can never die with the composition of the screen.
     */
    fun launch(block: suspend () -> Unit): Job = scope.launchProviderWrite(block)
}
