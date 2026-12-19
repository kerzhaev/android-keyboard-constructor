/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.voiceinput

import org.futo.inputmethod.latin.engine.asr.AsrServerConfig
import org.futo.inputmethod.latin.engine.asr.AsrTranscriber
import org.futo.inputmethod.latin.engine.asr.AsrTranscriptionOutcome
import org.futo.voiceinput.shared.types.RemoteTranscriber
import org.futo.voiceinput.shared.types.RemoteTranscription

/**
 * The adapter between the engine of the recognition and the voice input.
 *
 * The voice input speaks the seam of the frozen contract
 * (`RemoteTranscriber.transcribe`), the engine of the constructor speaks its own
 * outcome (`AsrTranscriptionOutcome`). The adapter translates the one into the
 * other: it decides no rule, it holds no state and it adds nothing.
 *
 * The reason of a failure is the text of the engine, and the engine never writes the
 * key of the user into a reason: the text that reaches the voice input carries no
 * secret.
 */
class ServerAsrTranscriber(
    private val config: AsrServerConfig,
    private val engine: AsrTranscriber = AsrTranscriber(),
) : RemoteTranscriber {

    /**
     * Recognizes the speech of the user on the server of the user.
     *
     * @param samples the samples that the recorder collected: 16 kHz, mono, in
     *                the range -1..1.
     * @param sampleRate the rate of the samples, in Hz.
     */
    override suspend fun transcribe(samples: FloatArray, sampleRate: Int): RemoteTranscription =
        when (val outcome = engine.transcribe(config, samples, sampleRate)) {
            is AsrTranscriptionOutcome.Transcribed -> RemoteTranscription.Text(outcome.text)
            is AsrTranscriptionOutcome.Refused -> RemoteTranscription.Failed(outcome.reason)
            is AsrTranscriptionOutcome.Failed -> RemoteTranscription.Failed(outcome.reason)
        }
}
