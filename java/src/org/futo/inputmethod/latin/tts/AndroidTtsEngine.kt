/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.tts

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.resume

/**
 * The engine of the system: the [TextToSpeech] of Android.
 *
 * The class is THIN on purpose: it wraps the engine of the system and it does nothing
 * else. It needs neither the network nor a key, so it is always available and it is the
 * default of the keyboard.
 *
 * The class is NOT covered by the unit tests of the repository: a real [TextToSpeech]
 * does not exist on a plain JVM. What is verified there is the choice of the engine, in
 * `TtsEngineSelectorTest`.
 *
 * The engine has to be built on the thread of the user interface: the engine of the
 * system of Android needs it.
 */
class AndroidTtsEngine(
    context: Context,
    /** The directory where the synthesis of the system writes its audio. */
    private val outputDirectory: File = context.cacheDir,
) : TtsEngine {

    override val id: String = ID

    override val kind: TtsEngineKind = TtsEngineKind.SYSTEM

    override val requiresNetwork: Boolean = false

    private val applicationContext = context.applicationContext

    private val ready = CompletableDeferred<Boolean>()

    private val textToSpeech: TextToSpeech? = try {
        TextToSpeech(applicationContext) { status ->
            ready.complete(status == TextToSpeech.SUCCESS)
        }
    } catch (e: Exception) {
        // The engine of the system refused to start: the synthesis fails with an error
        // instead of breaking the keyboard.
        ready.complete(false)
        null
    }

    override suspend fun synthesize(request: TtsRequest): TtsResult {
        val tts = textToSpeech ?: return failure("the engine of the system is not available")
        if (!awaitReady()) {
            return failure("the engine of the system did not start")
        }
        val locale = localeOf(request)
        val language = tts.setLanguage(locale)
        if (language == TextToSpeech.LANG_MISSING_DATA ||
            language == TextToSpeech.LANG_NOT_SUPPORTED
        ) {
            return failure("the engine of the system does not know the language " + locale.toLanguageTag())
        }
        applyVoice(tts, request)
        tts.setSpeechRate(request.speed.coerceIn(MIN_SPEECH_RATE, MAX_SPEECH_RATE))
        if (!outputDirectory.exists()) {
            outputDirectory.mkdirs()
        }
        val file = File(outputDirectory, "tts-" + UUID.randomUUID().toString() + ".mp3")
        val spoken = try {
            speak(tts, request.text, file)
        } catch (e: TimeoutCancellationException) {
            file.delete()
            return failure("the engine of the system did not answer in time")
        }
        if (!spoken) {
            file.delete()
            return failure("the engine of the system did not speak the text")
        }
        val audio = try {
            file.readBytes()
        } catch (e: IOException) {
            file.delete()
            return failure("the audio of the engine of the system could not be read")
        }
        // The file was only the way to get the bytes: the caller plays them.
        file.delete()
        if (audio.isEmpty()) {
            return failure("the engine of the system spoke nothing")
        }
        // The engine of the system does not say which format it writes, so the format
        // stays unknown.
        return TtsResult(audio = audio, format = TtsAudioFormat.UNKNOWN, engineId = id)
    }

    /** Releases the engine of the system. */
    fun close() {
        try {
            textToSpeech?.stop()
            textToSpeech?.shutdown()
        } catch (e: Exception) {
            // The engine is going away anyway.
        }
    }

    /**
     * Waits for the engine of the system to be ready.
     */
    private suspend fun awaitReady(): Boolean = try {
        withTimeout(INIT_TIMEOUT_MS) { ready.await() }
    } catch (e: TimeoutCancellationException) {
        false
    }

    /**
     * The locale of the request: the language of the voice when there is one, the
     * language of the request otherwise.
     */
    private fun localeOf(request: TtsRequest): Locale {
        val tag = request.voice?.language?.takeIf { it.isNotBlank() }
            ?: request.language.takeIf { it.isNotBlank() }
            ?: Locale.getDefault().toLanguageTag()
        return Locale.forLanguageTag(tag)
    }

    /**
     * The voice of the request.
     *
     * The voice is looked up in the voices of the engine of the system, and it is never
     * built by hand: the engine of the system may not know the voice of the user, and
     * the voice of the system is used then, so that the synthesis still works.
     */
    private fun applyVoice(tts: TextToSpeech, request: TtsRequest) {
        val voice = request.voice ?: return
        if (voice.name.isBlank()) return
        val known = tts.voices?.firstOrNull { it.name == voice.name }
        if (known != null) {
            tts.voice = known
        }
    }

    /**
     * Speaks [text] into [file] and waits for the end of the utterance.
     */
    private suspend fun speak(tts: TextToSpeech, text: String, file: File): Boolean =
        withTimeout(SYNTHESIS_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                val finished = AtomicBoolean(false)
                tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit

                    override fun onDone(utteranceId: String?) {
                        if (finished.compareAndSet(false, true)) {
                            continuation.resume(true)
                        }
                    }

                    @Suppress("DEPRECATION")
                    override fun onError(utteranceId: String?) {
                        if (finished.compareAndSet(false, true)) {
                            continuation.resume(false)
                        }
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        if (finished.compareAndSet(false, true)) {
                            continuation.resume(false)
                        }
                    }
                })
                val utteranceId = "tts-" + UUID.randomUUID().toString()
                val code = tts.synthesizeToFile(text, Bundle(), file, utteranceId)
                if (code != TextToSpeech.SUCCESS && finished.compareAndSet(false, true)) {
                    continuation.resume(false)
                }
            }
        }

    /**
     * A failure of the engine of the system: a result and not an exception.
     */
    private fun failure(reason: String): TtsResult = TtsResult(
        audio = null,
        format = TtsAudioFormat.UNKNOWN,
        engineId = id,
        error = reason,
    )

    companion object {
        /** Stable identifier of the engine. */
        const val ID: String = "system"

        private const val INIT_TIMEOUT_MS = 5000L
        private const val SYNTHESIS_TIMEOUT_MS = 10000L
        private const val MIN_SPEECH_RATE = 0.5f
        private const val MAX_SPEECH_RATE = 2.0f
    }
}
