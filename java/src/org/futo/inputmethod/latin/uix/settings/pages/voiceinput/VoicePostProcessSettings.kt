/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.voiceinput

import android.content.Context
import org.futo.inputmethod.latin.engine.ProviderSettings
import org.futo.inputmethod.latin.uix.SettingsKey
import org.futo.inputmethod.latin.uix.getSetting
import org.futo.inputmethod.latin.uix.setSetting

/**
 * The keys of the settings of the post-processing of the voice.
 *
 * The keys are NOT declared here: they live in the frozen object
 * [ProviderSettings], the only place of the tree where a key of the
 * constructor is declared. The names below are only the names of the screen:
 *
 *  - `voice_postprocess_mode`: the mode, "off", "rules", "local_llm", "remote" or "auto";
 *  - `voice_postprocess_prompt`: the instruction of the user, empty for the built-in one;
 *  - `voice_postprocess_local_package_key`: the model of the device, a key of a
 *    package or the path of an imported file;
 *  - `voice_postprocess_timeout_ms`: the deadline of one dictation, in milliseconds.
 */
object VoicePostProcessSettings {

    /** The mode of the post-processing. */
    val Mode = ProviderSettings.VoicePostProcessMode

    /** The instruction of the user; empty means the built-in one. */
    val Prompt = ProviderSettings.VoicePostProcessPrompt

    /** The instruct model of the device. */
    val LocalPackageKey = ProviderSettings.VoicePostProcessLocalPackageKey

    /** The deadline of the post-processing of one dictation, in milliseconds. */
    val TimeoutMs = ProviderSettings.VoicePostProcessTimeoutMs

    /** The master switch of the network: it is only read, to show the state of the provider. */
    val OfflineOnly = ProviderSettings.OfflineOnly
}

/**
 * The settings of the post-processing, read in one go.
 *
 * The defaults are the defaults of the keys, so that the snapshot and the
 * settings never disagree.
 */
data class VoicePostProcessSettingsSnapshot(
    val mode: String = VoicePostProcessSettings.Mode.default,
    val prompt: String = VoicePostProcessSettings.Prompt.default,
    val localPackageKey: String = VoicePostProcessSettings.LocalPackageKey.default,
    val timeoutMs: Int = VoicePostProcessSettings.TimeoutMs.default,
)

/** Reads the settings of the post-processing. */
interface VoicePostProcessSettingsReader {

    /** The values that are in the settings right now. */
    fun read(): VoicePostProcessSettingsSnapshot
}

/** Writes the settings of the post-processing. */
interface VoicePostProcessSettingsWriter {

    /** Writes the values that changed. */
    suspend fun write(snapshot: VoicePostProcessSettingsSnapshot)
}

/**
 * The place where the values of the settings really live.
 *
 * The production implementation writes to the datastore of the application; the
 * tests use a map, so that the rule of the writes can be checked on a plain JVM.
 */
interface VoicePostProcessSettingsBackend {

    /** The value of [key], or its default when it was never written. */
    fun <T> get(key: SettingsKey<T>): T

    /** Writes [value] into [key]. */
    suspend fun <T> set(key: SettingsKey<T>, value: T)
}

/** The production backend: the datastore of the application. */
class ContextVoicePostProcessSettingsBackend(
    private val context: Context,
) : VoicePostProcessSettingsBackend {

    override fun <T> get(key: SettingsKey<T>): T = context.getSetting(key)

    override suspend fun <T> set(key: SettingsKey<T>, value: T) = context.setSetting(key, value)
}

/**
 * The production store: the only place that touches the settings of the screen.
 *
 * Only the values that changed are written. The master switch of the network is
 * never written here.
 */
class VoicePostProcessSettingsStore(
    private val backend: VoicePostProcessSettingsBackend,
) : VoicePostProcessSettingsReader, VoicePostProcessSettingsWriter {

    /** The last known values, used to write only what changed. */
    private var lastSnapshot: VoicePostProcessSettingsSnapshot? = null

    override fun read(): VoicePostProcessSettingsSnapshot {
        val snapshot = VoicePostProcessSettingsSnapshot(
            mode = backend.get(VoicePostProcessSettings.Mode),
            prompt = backend.get(VoicePostProcessSettings.Prompt),
            localPackageKey = backend.get(VoicePostProcessSettings.LocalPackageKey),
            timeoutMs = backend.get(VoicePostProcessSettings.TimeoutMs),
        )
        lastSnapshot = snapshot
        return snapshot
    }

    override suspend fun write(snapshot: VoicePostProcessSettingsSnapshot) {
        // The first write compares with the values that are stored, so that only
        // the values that really changed are written.
        val previous = lastSnapshot ?: read()
        if (previous.mode != snapshot.mode) {
            backend.set(VoicePostProcessSettings.Mode, snapshot.mode)
        }
        if (previous.prompt != snapshot.prompt) {
            backend.set(VoicePostProcessSettings.Prompt, snapshot.prompt)
        }
        if (previous.localPackageKey != snapshot.localPackageKey) {
            backend.set(VoicePostProcessSettings.LocalPackageKey, snapshot.localPackageKey)
        }
        if (previous.timeoutMs != snapshot.timeoutMs) {
            backend.set(VoicePostProcessSettings.TimeoutMs, snapshot.timeoutMs)
        }
        // The values are only forgotten once they are written: a failed write is
        // written again with the next change.
        lastSnapshot = snapshot
    }
}

/**
 * The screen of the post-processing of the voice, under its route.
 *
 * The screen is registered apart from the six screens of the constructor, exactly
 * like the screen of the ASR model: the voice input owns it, and the menu of the
 * voice input opens it.
 */
object VoicePostProcessScreenRoute {

    /** The route that opens the screen. */
    const val route: String = "voicePostProcess"

    /** The name of the screen: its identity. */
    const val screenName: String = "VoicePostProcessSettingsScreen"

    /** The screen of the post-processing. */
    val screen: @androidx.compose.runtime.Composable () -> Unit = { VoicePostProcessSettingsScreen() }
}
