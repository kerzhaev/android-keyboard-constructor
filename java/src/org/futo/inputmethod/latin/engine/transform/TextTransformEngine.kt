/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.transform

/**
 * The engine that rewrites a text the user handed over.
 *
 * The rewriting is an operation of its own: it is not a suggestion, it is never mixed
 * with the suggestion strip and it never sees the context of the keyboard.
 */
interface TextTransformEngine {

    /** The stable identifier of the engine. */
    val id: String

    /** Whether the engine needs the network to do its work. */
    val requiresNetwork: Boolean

    /**
     * Rewrites the text of [request].
     *
     * The implementation never lets a failure reach the caller: a failure is a result
     * whose transformed text is the original one and whose `changed` is false. The
     * cancellation of the caller is the one exception to that rule: it is kept and
     * propagated.
     */
    suspend fun transform(request: TextTransformRequest): TextTransformResult
}
