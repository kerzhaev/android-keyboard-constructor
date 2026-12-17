/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine

import org.futo.inputmethod.latin.NgramContext

/** CONTRACT-FROZEN. See docs/parallel/contracts.md. */
data class SuggestRequest(
    val text: String,
    val cursorPosition: Int,
    val language: String,
    val ngramContext: NgramContext,
    val proximityInfoHandle: Long,
    val limit: Int,
    val deadlineMs: Long,
    /**
     * The geometry of the gesture of the request.
     *
     * It is null when the request has no gesture (a word that was typed) or when the caller
     * does not expose the pointers. The field is additive: an engine that does not need the
     * geometry ignores it, and the `composedDataProvider` seam of the local engines keeps
     * working as before.
     *
     * The producer fills it with the real geometry of the request: the native spatial mixing
     * of the local language model needs a non-empty geometry, with an empty one it returns no
     * candidate at all.
     */
    val pointerCoordinates: PointerCoordinates? = null,
)

/**
 * CONTRACT-FROZEN. See docs/parallel/contracts.md.
 *
 * The samples of the pointers of a gesture: where the pointer was, when and which pointer it
 * was. The four arrays have the same length, the n-th element of each of them belongs to the
 * same sample. The times are in milliseconds.
 *
 * The class does not depend on the Android framework, so it can be built and compared in a
 * plain JVM test.
 */
class PointerCoordinates(
    val xCoordinates: IntArray,
    val yCoordinates: IntArray,
    val times: IntArray,
    val pointerIds: IntArray,
) {
    init {
        require(xCoordinates.size == yCoordinates.size) {
            "the x and the y coordinates must have the same length"
        }
        require(xCoordinates.size == times.size) {
            "the coordinates and the times must have the same length"
        }
        require(xCoordinates.size == pointerIds.size) {
            "the coordinates and the pointer ids must have the same length"
        }
    }

    /** The number of the samples of the gesture. */
    val size: Int get() = xCoordinates.size

    /** Whether the gesture has no sample at all. */
    val isEmpty: Boolean get() = xCoordinates.isEmpty()

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PointerCoordinates) return false
        return xCoordinates.contentEquals(other.xCoordinates) &&
            yCoordinates.contentEquals(other.yCoordinates) &&
            times.contentEquals(other.times) &&
            pointerIds.contentEquals(other.pointerIds)
    }

    override fun hashCode(): Int {
        var result = xCoordinates.contentHashCode()
        result = 31 * result + yCoordinates.contentHashCode()
        result = 31 * result + times.contentHashCode()
        result = 31 * result + pointerIds.contentHashCode()
        return result
    }

    override fun toString(): String = "PointerCoordinates(size=" + size + ")"

    companion object {
        /** The geometry of a request that has no gesture. */
        @JvmField
        val EMPTY = PointerCoordinates(IntArray(0), IntArray(0), IntArray(0), IntArray(0))

        /**
         * Builds the geometry from the arrays of a gesture.
         *
         * The arrays are cut to their common length: a gesture whose arrays do not have the
         * same length is broken, and a broken gesture must not reach the native code. The
         * arrays are copied, so the caller may reuse its own.
         */
        @JvmStatic
        fun of(
            xCoordinates: IntArray,
            yCoordinates: IntArray,
            times: IntArray,
            pointerIds: IntArray,
        ): PointerCoordinates {
            val length = minOf(
                xCoordinates.size, yCoordinates.size, times.size, pointerIds.size,
            )
            return PointerCoordinates(
                xCoordinates.copyOf(length),
                yCoordinates.copyOf(length),
                times.copyOf(length),
                pointerIds.copyOf(length),
            )
        }
    }
}
