/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.voiceinput.shared.types

import org.futo.voiceinput.shared.whisper.isBlankResult

/**
 * What the voice input knows when it must decide what it delivers.
 */
sealed class VoiceDeliveryStage {
    /** There is no server of the user: the mode is local. */
    object NoServer : VoiceDeliveryStage()

    /** The server of the user answered. */
    data class Server(
        val remote: RemoteTranscriber,
        val outcome: RemoteTranscription,
    ) : VoiceDeliveryStage()

    /** The local model answered. */
    data class Device(val text: String) : VoiceDeliveryStage()
}

/**
 * What the voice input delivers to its listener.
 */
sealed class VoiceDeliveryPlan {
    /** The text of the speech: the listener receives finished(text). */
    data class Text(val text: String) : VoiceDeliveryPlan()

    /** The failure: the listener receives modelLoadingFailed(). */
    object Failure : VoiceDeliveryPlan()

    /** The local model must recognize the VERY SAME samples of the recorder. */
    data class Device(val samples: FloatArray) : VoiceDeliveryPlan()
}

/**
 * The delivery of the voice input: the decision is a PURE function, without Android,
 * therefore it is tested on a plain JVM.
 *
 * The promise is frozen by the contract of the feature ("The wave 12: the promises that
 * the review RV11 found unproven", docs/parallel/contracts.md): the voice input NEVER
 * stays silent. Every path ends with one of the two events of the listener: the text of
 * the speech (finished) or the failure (modelLoadingFailed). There is no third path that
 * returns without an event.
 *
 * The rules:
 *
 * - the server answered with the text of the speech: the text is delivered;
 * - the server failed and a local model exists: the device takes the VERY SAME samples
 *   that the recorder collected: no second recording, no second array, no copy of the
 *   floats;
 * - the server failed and there is no local model at all: the failure is delivered to the
 *   listener;
 * - the local model answered with an empty result: the event finished("") is still
 *   delivered: an empty text is not a silence;
 * - there is no server at all: the device does the work, and the failure is delivered
 *   when the device holds no model.
 *
 * The rule of the recognition (who recognizes the speech) belongs to TranscriptionPolicy:
 * this policy keeps no second copy of it, it asks it.
 */
object VoiceDeliveryPolicy {

    /**
     * Decides what the voice input delivers.
     *
     * @param stage what the voice input knows: the answer of the server of the user, or
     *             the answer of the local model.
     * @param localModelExists a local Whisper model exists on the device.
     * @param samples the samples that the recorder collected: 16 kHz, mono, in the
     *                range -1..1. The decision hands them back as they are.
     */
    fun decide(
        stage: VoiceDeliveryStage,
        localModelExists: Boolean,
        samples: FloatArray,
    ): VoiceDeliveryPlan = when (stage) {
        // There is no server of the user: the device does the work. The mode of
        // upstream does not change, but the voice input never stays silent: without a
        // model on the device the failure is delivered.
        is VoiceDeliveryStage.NoServer ->
            if (localModelExists) VoiceDeliveryPlan.Device(samples) else VoiceDeliveryPlan.Failure

        // The server of the user answered.
        is VoiceDeliveryStage.Server -> when (val outcome = stage.outcome) {
            // The server answered with the text of the speech: the text is delivered.
            is RemoteTranscription.Text -> VoiceDeliveryPlan.Text(outcome.text.trim())

            // The server failed: the policy of the recognition decides who takes the
            // speech of the user.
            is RemoteTranscription.Failed -> when (
                TranscriptionPolicy.decide(
                    remote = stage.remote,
                    localModelExists = localModelExists,
                    remoteFailedReason = outcome.reason,
                )
            ) {
                // The device takes the VERY SAME samples of the recorder.
                is TranscriptionDecision.Local -> VoiceDeliveryPlan.Device(samples)
                // Neither the server nor the device: the failure is delivered, the
                // voice input NEVER stays silent.
                is TranscriptionDecision.Fail -> VoiceDeliveryPlan.Failure
                // The server failed: it can never be the one that does the work.
                is TranscriptionDecision.Remote -> VoiceDeliveryPlan.Failure
            }
        }

        // The local model answered: the text of the speech is delivered, even when it
        // is empty. An empty text is not a silence.
        is VoiceDeliveryStage.Device -> VoiceDeliveryPlan.Text(textOfTheDevice(stage.text))
    }

    /**
     * The text that the local model produced: a blank result is an empty text, the
     * rule of upstream.
     */
    private fun textOfTheDevice(text: String): String {
        val trimmed = text.trim()
        return if (isBlankResult(trimmed)) "" else trimmed
    }
}
