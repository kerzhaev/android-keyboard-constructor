/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.voicepostprocess

import androidx.annotation.Keep
import org.futo.inputmethod.latin.utils.JniUtils

/**
 * The native methods of the instruct model of the device.
 *
 * The names are registered by `register_LocalInstructNative` in the native
 * library of the keyboard; the class must keep its name, hence [Keep].
 */
@Keep
object LocalInstructNativeJni {

    /**
     * Lets the model answer. Blocking.
     *
     * @return a pair of strings: the status (`ok`, `deadline`, `error`) and
     *         the text of the answer or the reason of the failure. Null when the
     *         reply itself could not be made.
     */
    @JvmStatic
    external fun generateNative(
        modelPath: String,
        systemPrompt: String,
        userText: String,
        maxTokens: Int,
        timeoutMs: Int,
    ): Array<String>?

    /** Unloads the model, if one is loaded. */
    @JvmStatic
    external fun releaseNative()

    /** Whether a model is loaded right now. */
    @JvmStatic
    external fun isLoadedNative(): Boolean
}

/**
 * The generator of the device: the native module through its methods.
 *
 * The native library is loaded the way the rest of the keyboard loads it
 * ([JniUtils]). Whatever happens at the boundary (the library did not load,
 * the methods were not registered, the call raised an error of the linker or of
 * the memory) is turned into a [LocalInstructAnswer.Failure]: the caller never
 * sees an exception from here.
 *
 * @param loadLibrary makes sure the native library is loaded; the seam exists
 *        for the tests, which have no native library
 */
class LocalInstructNative(
    private val loadLibrary: () -> Unit = { JniUtils.loadNativeLibrary() },
) : LocalInstructGenerator {

    override fun generate(
        modelPath: String,
        systemPrompt: String,
        userText: String,
        maxTokens: Int,
        timeoutMs: Int,
    ): LocalInstructAnswer = try {
        loadLibrary()
        val reply = LocalInstructNativeJni.generateNative(modelPath, systemPrompt, userText, maxTokens, timeoutMs)
            ?: return LocalInstructAnswer.Failure(REASON_NO_REPLY)
        when (reply[0]) {
            STATUS_OK -> LocalInstructAnswer.Text(reply[1])
            STATUS_DEADLINE -> LocalInstructAnswer.Failure(VoicePostProcessPolicy.REASON_TIMEOUT)
            else -> LocalInstructAnswer.Failure(reply.getOrElse(1) { reply[0] })
        }
    } catch (t: Throwable) {
        LocalInstructAnswer.Failure("error:" + t.javaClass.simpleName)
    }

    override fun release() {
        try {
            loadLibrary()
            LocalInstructNativeJni.releaseNative()
        } catch (t: Throwable) {
            // Nothing can be done about a model that cannot be released: the
            // native watch releases it after the idle time anyway.
        }
    }

    /** Whether the native module holds a model right now; false when it cannot be asked. */
    fun isLoaded(): Boolean = try {
        loadLibrary()
        LocalInstructNativeJni.isLoadedNative()
    } catch (t: Throwable) {
        false
    }

    private companion object {
        const val STATUS_OK: String = "ok"
        const val STATUS_DEADLINE: String = "deadline"

        /** The native code made no reply at all. */
        const val REASON_NO_REPLY: String = "native_no_reply"
    }
}
