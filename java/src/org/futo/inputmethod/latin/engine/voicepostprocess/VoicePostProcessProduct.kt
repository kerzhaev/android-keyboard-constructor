/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.voicepostprocess

import android.app.ActivityManager
import android.content.Context
import android.util.Log
import java.io.File
import org.futo.inputmethod.latin.BuildConfig
import org.futo.inputmethod.latin.engine.ProviderSettings
import org.futo.inputmethod.latin.engine.VoicePostProcessMode
import org.futo.inputmethod.latin.engine.models.ModelPackageDownloader
import org.futo.inputmethod.latin.engine.models.ModelPackageLogger
import org.futo.inputmethod.latin.engine.provider.ContextProviderSettingsSource
import org.futo.inputmethod.latin.engine.provider.ProviderSettingsSource
import org.futo.inputmethod.latin.network.NetworkPolicy
import org.futo.inputmethod.latin.network.OfflineGuard
import org.futo.inputmethod.latin.uix.getSetting
import org.futo.inputmethod.latin.xlm.MODEL_PACKAGE_DIRECTORY

/** The directory of the private storage where the instruct models the user imported live. */
const val VOICE_POST_PROCESS_MODEL_DIRECTORY: String = "voice-postprocess-models"

/** The least size of a model the product loads, whatever the memory of the device is. */
const val MIN_MODEL_BYTES: Long = 256L * 1024L * 1024L

/**
 * What the voice input has to do for the dictations that follow: the plan is
 * read once, when the window of the voice input opens, in the background.
 *
 * The plan holds everything a dictation needs, so that the end of a dictation
 * never waits for the settings: when the mode is "off" the [processor] is null
 * and the voice input types the text exactly as it did before the
 * post-processing existed.
 *
 * @param mode the mode the user chose
 * @param processor the cascade of the engines, or null when the mode is "off" or
 *        when the plan could not be made (the settings could not be read)
 * @param instruction the instruction of the user; empty means the built-in one
 * @param timeoutMs the deadline of the post-processing of one dictation
 * @param remoteAllowed whether the network provider may be asked
 * @param localModelAvailable whether an instruct model is installed on the device
 */
data class VoicePostProcessPlan(
    val mode: VoicePostProcessMode,
    val processor: VoicePostProcessor?,
    val instruction: String,
    val timeoutMs: Int,
    val remoteAllowed: Boolean,
    val localModelAvailable: Boolean,
) {
    /** True when nothing is to be done with a dictated text. */
    val isOff: Boolean get() = processor == null || mode == VoicePostProcessMode.OFF

    companion object {
        /** The plan that does nothing: the raw text of the recognition. */
        val OFF = VoicePostProcessPlan(
            mode = VoicePostProcessMode.OFF,
            processor = null,
            instruction = "",
            timeoutMs = ProviderSettings.VoicePostProcessTimeoutMs.default,
            remoteAllowed = false,
            localModelAvailable = false,
        )
    }
}

/**
 * The bridge between the post-processing and the product: the settings of the
 * user, the storage of the packages and the memory of the device.
 *
 * The bridge only READS: it writes no setting and it writes no state of the
 * process. Every failure to make a plan turns the post-processing off for the
 * dictations that follow: the voice input then types the raw text, exactly as
 * it does with the mode "off".
 */
object VoicePostProcessProduct {

    private const val TAG = "VoicePostProcess"

    /**
     * Reads the settings and builds the cascade for the dictations that follow.
     *
     * The call reads the datastore of the application: it is made in the
     * background, when the window of the voice input opens. It never throws.
     */
    fun plan(
        context: Context,
        generator: LocalInstructGenerator = LocalInstructNative(),
    ): VoicePostProcessPlan = try {
        build(context, generator)
    } catch (t: Throwable) {
        Log.e(TAG, "The plan of the voice post-processing could not be made, the raw text is typed: " +
            t.javaClass.simpleName)
        VoicePostProcessPlan.OFF
    }

    private fun build(context: Context, generator: LocalInstructGenerator): VoicePostProcessPlan {
        val appContext = context.applicationContext ?: context
        val mode = VoicePostProcessMode.from(appContext.getSetting(ProviderSettings.VoicePostProcessMode))
        if (mode == VoicePostProcessMode.OFF) return VoicePostProcessPlan.OFF

        val instruction = appContext.getSetting(ProviderSettings.VoicePostProcessPrompt)
        val timeoutMs = appContext.getSetting(ProviderSettings.VoicePostProcessTimeoutMs)

        // The policy of the network is the one of the application: the bridge
        // asks it and never decides whether a request may leave the device.
        val networkPolicy: NetworkPolicy = OfflineGuard.policyOf(appContext)
        val settingsSource: ProviderSettingsSource = ContextProviderSettingsSource(appContext)
        val remoteAllowed = VoicePostProcessPolicy.remoteAllowed(settingsSource.read(), OfflineGuard.isAllowed(networkPolicy))

        val lookup = modelSource(appContext).lookup(appContext.getSetting(ProviderSettings.VoicePostProcessLocalPackageKey))
        val local = if (lookup is LocalInstructModel.Installed) {
            LocalLlmVoiceCleaner(lookup, generator, maxModelBytes(appContext))
        } else {
            null
        }
        val processor = VoicePostProcessor(
            rules = RuleBasedFillerCleaner,
            remote = RemoteVoiceCleaner(settingsSource, networkPolicy = networkPolicy),
            local = local,
        )
        return VoicePostProcessPlan(
            mode = mode,
            processor = processor,
            instruction = instruction,
            timeoutMs = timeoutMs,
            remoteAllowed = remoteAllowed,
            localModelAvailable = lookup is LocalInstructModel.Installed,
        )
    }

    /**
     * The source of the instruct models of the product.
     *
     * The packages come from the storage root of the catalog of the models:
     * there is no second place where the packages of the constructor live.
     */
    fun modelSource(context: Context): LocalInstructModelSource {
        val appContext = context.applicationContext ?: context
        return PackageOrImportedModelSource(
            downloader = ModelPackageDownloader(
                storageRoot = File(appContext.filesDir, MODEL_PACKAGE_DIRECTORY),
                logger = ModelPackageLogger.NONE,
            ),
            appVersionCode = BuildConfig.VERSION_CODE,
            importedDirectory = importedDirectory(appContext),
        )
    }

    /** The directory of the imported instruct models; it is made when it is not there. */
    fun importedDirectory(context: Context): File {
        val appContext = context.applicationContext ?: context
        val directory = File(appContext.filesDir, VOICE_POST_PROCESS_MODEL_DIRECTORY)
        try {
            if (!directory.isDirectory) directory.mkdirs()
        } catch (t: Throwable) {
            // The directory is reported as missing by whoever lists it.
        }
        return directory
    }

    /**
     * The biggest model the device can hold: a quarter of its memory, never
     * less than [MIN_MODEL_BYTES] and never more than
     * [LocalLlmVoiceCleaner.DEFAULT_MAX_MODEL_BYTES].
     *
     * The weights are mapped from the file, so the memory that counts is the
     * memory the device can spare for the file: beyond that the system takes
     * the process, and no fallback could bring the keyboard back.
     */
    fun maxModelBytes(context: Context): Long {
        val appContext = context.applicationContext ?: context
        val total = try {
            val manager = appContext.getSystemService(ActivityManager::class.java)
            if (manager == null) {
                0L
            } else {
                val info = ActivityManager.MemoryInfo()
                manager.getMemoryInfo(info)
                info.totalMem
            }
        } catch (t: Throwable) {
            0L
        }
        val quarter = total / 4L
        return quarter.coerceIn(MIN_MODEL_BYTES, LocalLlmVoiceCleaner.DEFAULT_MAX_MODEL_BYTES)
    }
}
