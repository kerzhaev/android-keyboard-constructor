/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.tts

import android.content.Context
import android.media.MediaPlayer
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The player of the production: the player of the media of the system plays
 * the bytes of the answer.
 *
 * The player of the system wants a source that it can open, so the bytes are
 * written into a file of the cache of the application. The file is replaced at
 * every answer and it is removed when the playback is over: nothing of the
 * audio of the user stays on the disk.
 *
 * The class is NOT covered by the unit tests of the repository: a real
 * [MediaPlayer] does not exist on a plain JVM. What is verified there is the
 * seam itself, in `TtsSpeechPlaybackTest`.
 */
class MediaPlayerSpeechPlayer(
    context: Context,
    /** The name of the file of the cache where the audio of an answer goes. */
    private val fileName: String = DEFAULT_FILE_NAME,
) : SpeechPlayer {

    /** The directory of the cache of the application. */
    private val cacheDirectory: File = context.applicationContext.cacheDir

    override suspend fun play(bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) {
            return false
        }
        val file = File(cacheDirectory, fileName)
        val written = withContext(Dispatchers.IO) {
            SpeechAudioFile.write(file, bytes)
        }
        if (!written) {
            return false
        }
        return playFile(file)
    }

    /**
     * Plays the file and waits until the player of the system is ready.
     *
     * The player of the system belongs to the thread of the user interface: it
     * is built and started there, and it is released as soon as the playback
     * is over.
     */
    private suspend fun playFile(file: File): Boolean =
        withContext(Dispatchers.Main.immediate) {
            val player = MediaPlayer()
            val ready = CompletableDeferred<Boolean>()
            try {
                player.setDataSource(file.absolutePath)
                player.setOnPreparedListener { ready.complete(true) }
                player.setOnErrorListener { _, _, _ ->
                    ready.complete(false)
                    true
                }
                player.setOnCompletionListener { finished ->
                    finished.release()
                    file.delete()
                }
                player.prepareAsync()
                if (!ready.await()) {
                    // The player of the system refused the audio: the caller is
                    // told that nothing was played.
                    player.release()
                    file.delete()
                    return@withContext false
                }
                player.start()
                true
            } catch (e: CancellationException) {
                // The caller went away: the cancellation is not a failure of the
                // player and it is propagated.
                player.release()
                file.delete()
                throw e
            } catch (e: Exception) {
                // The player of the system is not available: the check of the
                // screen must not break the keyboard.
                player.release()
                file.delete()
                false
            }
        }

    companion object {
        /** The name of the file of the cache where the audio of an answer goes. */
        const val DEFAULT_FILE_NAME: String = "tts-answer.audio"
    }
}
