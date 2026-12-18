/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.tts

/**
 * What has to be spoken.
 *
 * The voice is optional: the engine of the system uses the voice of the system then.
 * The language and the speed belong to the engine of the system: the external service
 * is told the model of the user, the text and the name of the voice, and nothing else.
 */
data class TtsRequest(
    val text: String,
    val voice: TtsVoice? = null,
    val language: String,
    val speed: Float = 1.0f,
)

/**
 * The format of the audio that comes back.
 */
enum class TtsAudioFormat { MP3, UNKNOWN }

/**
 * The result of the synthesis.
 *
 * A failure is a result and not an exception: the caller never has to catch anything to
 * speak a text, and a failure of the engine never reaches the user as a crash.
 */
class TtsResult(
    val audio: ByteArray?,
    val format: TtsAudioFormat,
    val engineId: String,
    val error: String? = null,
) {
    val isSuccess: Boolean get() = error == null && audio != null && audio.isNotEmpty()
}
