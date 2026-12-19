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
 * The decision: who recognizes the speech of the user.
 */
sealed class TranscriptionDecision {
    /** The model on the device does the work. */
    object Local : TranscriptionDecision()

    /** The server of the user does the work. */
    object Remote : TranscriptionDecision()

    /** Neither of them: the failure is reported, the voice input never stays silent. */
    data class Fail(val reason: String) : TranscriptionDecision()
}

/**
 * The policy of the recognition: the decision is a PURE function, without
 * Android, therefore it is tested on a plain JVM.
 *
 * The rules are frozen by the contract of the feature ("The recognition on the
 * server of the user", docs/parallel/contracts.md):
 *
 * - there is no server: the local mode keeps the behaviour of upstream,
 *   nothing changes;
 * - there is a server and it did not fail: the server does the work;
 * - there is a server and it failed and a local model exists: the speech is
 *   recognized on the device;
 * - there is a server and it failed and there is no local model at all: the
 *   failure is reported, the voice input NEVER stays silent.
 */
object TranscriptionPolicy {

    /**
     * Decides who recognizes the speech.
     *
     * @param remote the transcriber of the server of the user, null when the
     *               mode is local.
     * @param localModelExists a local Whisper model exists on the device.
     * @param remoteFailedReason the reason of the failure of the server, null
     *                            when the server did not fail.
     */
    fun decide(
        remote: RemoteTranscriber?,
        localModelExists: Boolean,
        remoteFailedReason: String? = null,
    ): TranscriptionDecision {
        // There is no server: the local mode, the behaviour of upstream.
        if (remote == null) return TranscriptionDecision.Local

        // The server did not fail: the server does the work.
        if (remoteFailedReason == null) return TranscriptionDecision.Remote

        // The server failed: the device takes the speech, when it can.
        if (localModelExists) return TranscriptionDecision.Local

        // The server failed and there is no local model: the failure is reported.
        return TranscriptionDecision.Fail(remoteFailedReason)
    }
}
