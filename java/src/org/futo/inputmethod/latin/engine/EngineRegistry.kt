/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine

import java.util.concurrent.CopyOnWriteArrayList

/** CONTRACT-FROZEN. See docs/parallel/contracts.md. */
object EngineRegistry {

    private val engines = CopyOnWriteArrayList<SuggestEngine>()

    fun register(engine: SuggestEngine) {
        engines.removeAll { it.id == engine.id }
        engines.add(engine)
    }

    fun unregister(id: String) {
        engines.removeAll { it.id == id }
    }

    fun all(): List<SuggestEngine> = engines.toList()

    fun get(id: String): SuggestEngine? = engines.firstOrNull { it.id == id }
}