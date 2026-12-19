/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.voiceinput.shared.types

/**
 * The seam of the voice input: the recognition on the server of the user.
 *
 * The voice input of the keyboard recognizes the speech ON THE DEVICE. The
 * speech of the user can also be recognized on the server of the user: the
 * samples that the recorder collected are handed to this interface and the
 * server does the work.
 *
 * The shape of this interface is frozen by the contract of the feature
 * ("The recognition on the server of the user", docs/parallel/contracts.md):
 * the names and the signatures do not change.
 */
interface RemoteTranscriber {
    /**
     * Recognizes the speech of the user on the server.
     *
     * @param samples the samples that the recorder collected: 16 kHz, mono, in
     *                the range -1..1.
     * @param sampleRate the rate of the samples, in Hz.
     * @return the text of the speech, or the reason of the failure. No
     *         exception escapes: the caller always gets an outcome.
     */
    suspend fun transcribe(samples: FloatArray, sampleRate: Int): RemoteTranscription
}

/**
 * The outcome of the recognition on the server of the user.
 */
sealed class RemoteTranscription {
    /** The server answered with the text of the speech. */
    data class Text(val text: String) : RemoteTranscription()

    /** The server could not be used: the reason of the failure. */
    data class Failed(val reason: String) : RemoteTranscription()
}
