/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.voicepostprocess

import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.futo.inputmethod.latin.engine.models.ModelPackage
import org.futo.inputmethod.latin.engine.models.ModelPackageDownloader
import org.futo.inputmethod.latin.engine.models.isCompatibleWithAppVersion

/**
 * The answer of the generator of the device.
 */
sealed class LocalInstructAnswer {

    /** The model generated a text (it may still be blank or nonsense: the caller judges). */
    data class Text(val text: String) : LocalInstructAnswer()

    /** The model did not answer: [reason] is a short stable identifier. */
    data class Failure(val reason: String) : LocalInstructAnswer()
}

/**
 * Runs an instruct model on the device.
 *
 * The generator is blocking and it is called on a background dispatcher by the
 * cleaner. It promises two things: it never throws at its caller's process
 * (an engine failure is a [LocalInstructAnswer.Failure]), and it returns before
 * its deadline within the time of one token.
 */
interface LocalInstructGenerator {

    /**
     * Lets the model of [modelPath] answer [userText] under [systemPrompt].
     *
     * @param maxTokens the most tokens the model may generate on top of the
     *        limit that follows from the length of the prompt
     * @param timeoutMs the deadline of the whole call, including the load of the model
     */
    fun generate(
        modelPath: String,
        systemPrompt: String,
        userText: String,
        maxTokens: Int,
        timeoutMs: Int,
    ): LocalInstructAnswer

    /** Unloads the model, if one is loaded. */
    fun release()
}

/**
 * Where the instruct model of the device is.
 */
sealed class LocalInstructModel {

    /**
     * The model is there.
     *
     * @param path the absolute path of the GGUF file
     * @param sizeBytes the size of the file
     */
    data class Installed(val path: String, val sizeBytes: Long) : LocalInstructModel()

    /** There is no model to use; [reason] is a short stable identifier. */
    data class Missing(val reason: String) : LocalInstructModel()
}

/**
 * Finds the instruct model the user chose.
 *
 * The choice of the user is a string: either the key of an installed model
 * package (`<name>@<version>`) or the path of a file the user imported. The
 * source tells what the string is worth right now: a package that was removed
 * and a file that was deleted are "missing", never an error.
 */
interface LocalInstructModelSource {

    /** The model the [selection] names, as it is right now. */
    fun lookup(selection: String): LocalInstructModel
}

/** The feature a model package declares when its payload is an instruct model for the voice. */
const val VOICE_POST_PROCESS_FEATURE: String = "voice_postprocess_v1"

/**
 * The model source of the product: the model packages of the constructor and
 * the files the user imported.
 *
 *  - A selection of the shape `<name>@<version>` is a package: it must be
 *    installed, declare [VOICE_POST_PROCESS_FEATURE] and not need a newer
 *    version of the application. The payload of the package is the model.
 *  - Anything else is the path of an imported file: the file must be inside
 *    [importedDirectory] (a path that points anywhere else is not followed,
 *    whatever wrote it into the settings) and must still be there.
 *
 * The list of the packages comes from the downloader of the packages, the same
 * machinery the catalog and the recognition use: there is no second reader of
 * the storage.
 *
 * @param downloader the machinery of the packages, for the keys of the packages
 * @param packages the packages of the storage; the downloader is the source in
 *        the product, the seam exists for the tests
 * @param appVersionCode the version code of the installed application
 * @param importedDirectory the directory the imported models live in
 */
class PackageOrImportedModelSource(
    private val downloader: ModelPackageDownloader?,
    private val packages: () -> List<ModelPackage> = { downloader?.installedPackages().orEmpty() },
    private val appVersionCode: Int,
    private val importedDirectory: File,
) : LocalInstructModelSource {

    override fun lookup(selection: String): LocalInstructModel {
        val key = selection.trim()
        if (key.isEmpty()) return LocalInstructModel.Missing(VoicePostProcessPolicy.REASON_LOCAL_MODEL_NOT_INSTALLED)

        if (isPackageKey(key)) {
            val pkg = packages().firstOrNull { packageKeyOf(it) == key }
                ?: return LocalInstructModel.Missing(VoicePostProcessPolicy.REASON_LOCAL_PACKAGE_NOT_INSTALLED)
            if (!pkg.installed) {
                return LocalInstructModel.Missing(VoicePostProcessPolicy.REASON_LOCAL_PACKAGE_NOT_INSTALLED)
            }
            if (VOICE_POST_PROCESS_FEATURE !in pkg.manifest.features) {
                // The package is of another purpose: its payload is no instruct model.
                return LocalInstructModel.Missing(VoicePostProcessPolicy.REASON_LOCAL_PACKAGE_WRONG_FEATURE)
            }
            if (!isCompatibleWithAppVersion(pkg.manifest, appVersionCode)) {
                return LocalInstructModel.Missing(VoicePostProcessPolicy.REASON_LOCAL_PACKAGE_NEEDS_NEWER_APP)
            }
            return installed(File(pkg.payloadPath))
        }

        val file = File(key)
        val inside = try {
            file.canonicalPath.startsWith(importedDirectory.canonicalPath + File.separator)
        } catch (t: Throwable) {
            false
        }
        if (!inside) {
            // A path is followed only inside the directory of the imported models.
            return LocalInstructModel.Missing(VoicePostProcessPolicy.REASON_LOCAL_FILE_OUTSIDE)
        }
        return installed(file)
    }

    private fun packageKeyOf(pkg: ModelPackage): String = if (downloader != null) {
        downloader.packageKey(pkg.manifest)
    } else {
        pkg.manifest.name + "@" + pkg.manifest.version
    }

    private fun installed(file: File): LocalInstructModel {
        val isFile = try {
            file.isFile
        } catch (t: Throwable) {
            false
        }
        if (!isFile) return LocalInstructModel.Missing(VoicePostProcessPolicy.REASON_LOCAL_FILE_MISSING)
        val size = try {
            file.length()
        } catch (t: Throwable) {
            0L
        }
        return LocalInstructModel.Installed(file.absolutePath, size)
    }

    private companion object {
        /** A key of a package has the name, the at sign and the version, and no separator of path. */
        fun isPackageKey(key: String): Boolean =
            key.length > 2 && key.indexOf('@') == key.lastIndexOf('@') && key.indexOf('@') > 0 &&
                key.none { it == '/' || it == '\\' } && !key.startsWith(".")
    }
}

/**
 * The engine of the post-processing that runs an instruct model on the device.
 *
 * THE MODEL. The model is found through a [LocalInstructModelSource]: a model
 * that is not chosen, not installed, not of the purpose, too big for the
 * device, or whose file the [VoicePostProcessModelGuard] refuses is never given
 * to the native code. The engine stops the whole process, and with it the
 * keyboard, on a file it does not expect; the guard reads the file on the JVM
 * first, where a refusal costs nothing.
 *
 * THE SIZE. A model is refused when its file is bigger than [maxModelBytes]:
 * a model that does not fit in the memory of the device is taken from the
 * process by the system, and no fallback of the post-processing could bring
 * the keyboard back.
 *
 * THE ANSWER. The answer of the model is not judged here: the sanity guard of
 * the processor ([VoicePostProcessSanitizer]) decides. A blank answer and a
 * failure of the generator are a [VoiceCleanOutcome.Fallback]. Whatever the
 * native code throws (a link error, an out of memory error) is caught here: the
 * post-processing never throws at its caller.
 *
 * @param model the model to use, as the source found it
 * @param generator the generator of the device
 * @param maxModelBytes the biggest file of a model that is loaded
 * @param headerGuard the check of the file before the native code opens it: the
 *        reason of the refusal, or null when the engine may open the file. The
 *        guard of the instruct model by default
 */
class LocalLlmVoiceCleaner(
    private val model: LocalInstructModel,
    private val generator: LocalInstructGenerator,
    private val maxModelBytes: Long = DEFAULT_MAX_MODEL_BYTES,
    private val headerGuard: (File) -> String? = VoicePostProcessModelGuard::refusalReasonOf,
) : VoiceTextCleaner {

    override suspend fun clean(rawText: String, instruction: String, timeoutMs: Int): VoiceCleanOutcome {
        val installed = model as? LocalInstructModel.Installed
            ?: return VoiceCleanOutcome.Fallback((model as LocalInstructModel.Missing).reason)
        val file = File(installed.path)
        val size = try {
            file.length()
        } catch (t: Throwable) {
            return VoiceCleanOutcome.Fallback(VoicePostProcessPolicy.REASON_LOCAL_FILE_UNREADABLE)
        }
        if (size <= 0L) {
            return VoiceCleanOutcome.Fallback(VoicePostProcessPolicy.REASON_LOCAL_FILE_MISSING)
        }
        if (size > maxModelBytes) {
            return VoiceCleanOutcome.Fallback(VoicePostProcessPolicy.REASON_LOCAL_MODEL_TOO_LARGE)
        }
        val refusal = try {
            headerGuard(file)
        } catch (t: Throwable) {
            return VoiceCleanOutcome.Fallback(VoicePostProcessPolicy.REASON_LOCAL_HEADER_UNREADABLE)
        }
        if (refusal != null) {
            // The native code must not see the file: the reason goes to the caller.
            return VoiceCleanOutcome.Fallback(VoicePostProcessPolicy.REASON_LOCAL_MODEL_REFUSED + ": " + refusal)
        }

        val deadlineMs = VoicePostProcessPolicy.effectiveTimeoutMs(timeoutMs)
        val answer = withContext(Dispatchers.Default) {
            try {
                generator.generate(
                    modelPath = installed.path,
                    systemPrompt = VoicePostProcessPolicy.effectiveInstruction(instruction),
                    userText = rawText,
                    maxTokens = VoicePostProcessPolicy.MAX_OUTPUT_TOKENS,
                    timeoutMs = deadlineMs,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                // A link error, an out of memory error, anything the native
                // boundary raises: the dictated text is still the caller's.
                LocalInstructAnswer.Failure("error:" + t.javaClass.simpleName)
            }
        }
        return when (answer) {
            is LocalInstructAnswer.Failure -> VoiceCleanOutcome.Fallback(answer.reason)
            is LocalInstructAnswer.Text ->
                if (answer.text.isBlank()) {
                    VoiceCleanOutcome.Fallback(VoicePostProcessSanitizer.REASON_EMPTY)
                } else {
                    VoiceCleanOutcome.Success(answer.text, VoicePostProcessStage.LOCAL_LLM.engine)
                }
        }
    }

    companion object {
        /**
         * The biggest file of a model that is loaded by default: one gigabyte.
         *
         * The weights are mapped from the file, not read into the heap, so the
         * limit is a limit of sanity: a model of several gigabytes does not fit
         * the memory of a phone, and the compact instruct models the
         * post-processing is made for are far below it.
         */
        const val DEFAULT_MAX_MODEL_BYTES: Long = 1024L * 1024L * 1024L
    }
}
