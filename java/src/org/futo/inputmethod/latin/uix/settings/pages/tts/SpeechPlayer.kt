/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.tts

import java.io.File
import java.io.IOException

/**
 * Plays the audio of a synthesis.
 *
 * The seam is in the SCREEN and not in the layer of the synthesis: the engine
 * hands the bytes of its answer over and the caller plays them. The engine
 * knows nothing about the playback, so the same bytes are played by the player
 * of the system in the application and by a fake in the tests, and the
 * behaviour is verified on a plain JVM.
 */
interface SpeechPlayer {

    /**
     * Plays [bytes].
     *
     * @return true when the playback of the audio started, false when the audio
     * could not be played at all.
     */
    suspend fun play(bytes: ByteArray): Boolean
}

/**
 * The file of the cache where the audio of an answer is written before it is
 * played.
 *
 * The player of the system of the device wants a source that it can open, so
 * the bytes go to a file of the cache of the application. The file is REPLACED
 * at every answer: it never keeps the audio of an answer before, and it holds
 * the audio of the answer and nothing else.
 */
object SpeechAudioFile {

    /**
     * Writes [bytes] into [file] and replaces what was there.
     *
     * The stream truncates the file: the bytes of the answer replace the bytes
     * of the answer before, they are never added to them.
     *
     * @return true when the bytes are on the disk.
     */
    fun write(file: File, bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) {
            // An answer without audio is not written at all.
            return false
        }
        return try {
            file.parentFile?.mkdirs()
            file.outputStream().use { stream -> stream.write(bytes) }
            true
        } catch (e: IOException) {
            // The disk is full or the file is not writable: the caller is told
            // that the audio could not be played.
            false
        }
    }
}
