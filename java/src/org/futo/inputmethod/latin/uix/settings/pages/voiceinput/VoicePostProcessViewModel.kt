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
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.futo.inputmethod.latin.BuildConfig
import org.futo.inputmethod.latin.engine.VoicePostProcessMode
import org.futo.inputmethod.latin.engine.models.ModelPackage
import org.futo.inputmethod.latin.engine.models.ModelPackageDownloader
import org.futo.inputmethod.latin.engine.models.ModelPackageLogger
import org.futo.inputmethod.latin.engine.models.isCompatibleWithAppVersion
import org.futo.inputmethod.latin.engine.voicepostprocess.LocalInstructModel
import org.futo.inputmethod.latin.engine.voicepostprocess.LocalInstructModelSource
import org.futo.inputmethod.latin.engine.voicepostprocess.VOICE_POST_PROCESS_FEATURE
import org.futo.inputmethod.latin.engine.voicepostprocess.VoicePostProcessModelGuard
import org.futo.inputmethod.latin.engine.voicepostprocess.VoicePostProcessPolicy
import org.futo.inputmethod.latin.engine.voicepostprocess.VoicePostProcessProduct
import org.futo.inputmethod.latin.xlm.MODEL_PACKAGE_DIRECTORY

/** A file the user chose to import as an instruct model. */
class VoicePostProcessImportRequest(
    /** The name the file should take, with or without the extension. */
    val name: String?,
    /** Opens the file; null when it cannot be opened. The stream is closed by the import. */
    val open: () -> InputStream?,
)

/** What became of an import. */
sealed class VoicePostProcessImportOutcome {
    /** The file is a model now; [name] is the name it took. */
    data class Done(val name: String) : VoicePostProcessImportOutcome()

    data class Failed(
        val problem: VoicePostProcessImportProblem,
        /** The reason of the guard of the GGUF metadata, when the header was refused. */
        val reason: String? = null,
    ) : VoicePostProcessImportOutcome()
}

/**
 * The seam that gives the instruct models the user may choose.
 */
interface VoicePostProcessModels {

    /** The models that can be chosen right now: the packages and the imported files. */
    fun models(): List<VoicePostProcessModelItem>

    /** What the [selection] names right now: a model that is there, or the reason it is not. */
    fun lookup(selection: String): LocalInstructModel
}

/**
 * The models of the product: the packages of the storage of the constructor and
 * the files the user imported.
 *
 * A package is offered only when it declares the feature of the post-processing
 * and does not need a newer version of the application: the same rule the voice
 * input follows when it looks for the model. The imported files are the GGUF
 * files of the directory of the imported models.
 *
 * @param context the context of the application
 * @param packages the packages of the storage; null means the downloader of the
 *        product, the seam exists for the tests
 * @param appVersionCode the version code of the installed application
 */
class ProductVoicePostProcessModels(
    private val context: Context,
    private val packages: (() -> List<ModelPackage>)? = null,
    private val appVersionCode: Int = BuildConfig.VERSION_CODE,
) : VoicePostProcessModels {

    private val source: LocalInstructModelSource by lazy { VoicePostProcessProduct.modelSource(context) }

    private fun downloader(): ModelPackageDownloader = ModelPackageDownloader(
        storageRoot = File(appContext().filesDir, MODEL_PACKAGE_DIRECTORY),
        logger = ModelPackageLogger.NONE,
    )

    private fun appContext(): Context = context.applicationContext ?: context

    override fun models(): List<VoicePostProcessModelItem> {
        val installed = packages?.invoke() ?: downloader().installedPackages()
        val fromPackages = installed
            .filter { it.installed && VOICE_POST_PROCESS_FEATURE in it.manifest.features }
            .filter { isCompatibleWithAppVersion(it.manifest, appVersionCode) }
            .map { pkg ->
                VoicePostProcessModelItem(
                    selection = pkg.manifest.name + "@" + pkg.manifest.version,
                    name = pkg.manifest.name,
                    version = pkg.manifest.version,
                    sizeBytes = sizeOf(File(pkg.payloadPath)),
                    imported = false,
                )
            }
        val directory = VoicePostProcessProduct.importedDirectory(appContext())
        val fromFiles = directory.listFiles()
            ?.filter { it.isFile && it.name.endsWith(MODEL_EXTENSION, ignoreCase = true) }
            ?.sortedBy { it.name.lowercase() }
            ?.map { file ->
                VoicePostProcessModelItem(
                    selection = file.absolutePath,
                    name = file.nameWithoutExtension,
                    version = null,
                    sizeBytes = file.length(),
                    imported = true,
                )
            }
            .orEmpty()
        return fromPackages + fromFiles
    }

    override fun lookup(selection: String): LocalInstructModel = source.lookup(selection)

    private fun sizeOf(file: File): Long = try {
        file.length()
    } catch (t: Throwable) {
        0L
    }

    private companion object {
        const val MODEL_EXTENSION: String = ".gguf"
    }
}

/**
 * The view model of the screen of the post-processing of the voice.
 *
 * It holds the state of the screen and decides what the screen deduces from the
 * choice of the user. It only talks to the injected reader, writer and source of
 * the models, so that all of it can be tested on a plain JVM.
 */
class VoicePostProcessViewModel(
    private val reader: VoicePostProcessSettingsReader,
    private val writer: VoicePostProcessSettingsWriter,
    private val modelSource: VoicePostProcessModels,
    private val providerStatus: () -> VoicePostProcessRemoteStatus,
    private val importedDirectory: File,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    private val _state = MutableStateFlow(VoicePostProcessUiState())

    /** The state of the screen. */
    val state: StateFlow<VoicePostProcessUiState> = _state.asStateFlow()

    /**
     * Reads the current values and publishes them.
     *
     * It is called when the screen opens, so that the user sees the values that
     * are in the settings and the models that can be chosen right now.
     */
    suspend fun load() {
        val available = withContext(dispatcher) { modelSource.models() }
        publish(stateOf(reader.read()).copy(models = available, remoteStatus = providerStatus()))
    }

    /** The user chose another mode. */
    suspend fun onModeSelected(mode: VoicePostProcessMode) {
        update { it.copy(mode = mode, remoteStatus = providerStatus()) }
    }

    /** The user chose another model of the device, or none (null). */
    suspend fun onModelSelected(selection: String?) {
        update { it.withModel(selection.orEmpty()) }
    }

    /** The user typed another instruction. */
    suspend fun onPromptChanged(prompt: String) {
        update { it.copy(prompt = prompt) }
    }

    /** The user asked for the built-in instruction. */
    suspend fun onPromptReset() {
        update { it.copy(prompt = "") }
    }

    /** The user typed another deadline; a text that is not a whole number changes nothing. */
    suspend fun onTimeoutChanged(text: String) {
        val timeoutMs = text.trim().toIntOrNull() ?: return
        update { it.copy(timeoutMs = timeoutMs, timeoutHeld = timeoutHeld(timeoutMs)) }
    }

    /** The user chose a file: it is copied into the storage of the application and chosen. */
    suspend fun import(request: VoicePostProcessImportRequest) {
        _state.update { it.copy(importing = true, importProblem = null, importRefusal = null) }
        try {
            val outcome = withContext(dispatcher) { copyIntoModels(request) }
            when (outcome) {
                is VoicePostProcessImportOutcome.Done -> {
                    val chosen = File(importedDirectory, outcome.name).absolutePath
                    val available = modelSource.models()
                    publish(
                        _state.value.copy(
                            localPackageKey = chosen,
                            models = available,
                            chosenModelAvailable = modelSource.lookup(chosen) is LocalInstructModel.Installed,
                        ),
                    )
                    writer.write(snapshotOf(_state.value))
                }
                is VoicePostProcessImportOutcome.Failed -> _state.update {
                    it.copy(importProblem = outcome.problem, importRefusal = outcome.reason)
                }
            }
        } finally {
            _state.update { it.copy(importing = false) }
        }
    }

    /** The user asked to remove an imported model. */
    suspend fun onImportedDeleted(item: VoicePostProcessModelItem) {
        withContext(dispatcher) {
            try {
                File(item.selection).delete()
            } catch (t: Throwable) {
                // A file that cannot be deleted stays in the list.
            }
        }
        val available = withContext(dispatcher) { modelSource.models() }
        val wasChosen = _state.value.localPackageKey == item.selection
        update { it.copy(models = available, localPackageKey = if (wasChosen) "" else it.localPackageKey) }
    }

    /** The user is told the models of the device changed elsewhere: the list is read again. */
    suspend fun refreshModels() {
        val available = withContext(dispatcher) { modelSource.models() }
        update { it.copy(models = available) }
    }

    /**
     * Copies the file into the directory of the imported models.
     *
     * The copy is checked by the guard of the instruct model BEFORE the file
     * takes its final name: a file the engine could not run, or on which it
     * would stop the process, never becomes a model, and the reason of the
     * guard is shown to the user.
     */
    private fun copyIntoModels(request: VoicePostProcessImportRequest): VoicePostProcessImportOutcome {
        val name = modelNameOf(request.name)
            ?: return VoicePostProcessImportOutcome.Failed(VoicePostProcessImportProblem.NAME_INVALID)
        try {
            if (!importedDirectory.isDirectory && !importedDirectory.mkdirs()) {
                return VoicePostProcessImportOutcome.Failed(VoicePostProcessImportProblem.WRITE_FAILED)
            }
        } catch (t: Throwable) {
            return VoicePostProcessImportOutcome.Failed(VoicePostProcessImportProblem.WRITE_FAILED)
        }
        val target = File(importedDirectory, name)
        val staging = File(importedDirectory, name + STAGING_SUFFIX)
        try {
            if (target.exists()) {
                return VoicePostProcessImportOutcome.Failed(VoicePostProcessImportProblem.EXISTS)
            }
            val input = try {
                request.open()
            } catch (t: Throwable) {
                null
            } ?: return VoicePostProcessImportOutcome.Failed(VoicePostProcessImportProblem.READ_FAILED)
            input.use { stream ->
                FileOutputStream(staging).use { output ->
                    var total = 0L
                    val buffer = ByteArray(BUFFER_BYTES)
                    var read = stream.read(buffer)
                    if (read < GGUF_MAGIC.size || !GGUF_MAGIC.indices.all { buffer[it] == GGUF_MAGIC[it] }) {
                        return VoicePostProcessImportOutcome.Failed(VoicePostProcessImportProblem.NOT_GGUF)
                    }
                    while (read >= 0) {
                        output.write(buffer, 0, read)
                        total += read
                        if (total > MAX_IMPORT_BYTES) {
                            return VoicePostProcessImportOutcome.Failed(VoicePostProcessImportProblem.WRITE_FAILED)
                        }
                        read = stream.read(buffer)
                    }
                    output.flush()
                    output.fd.sync()
                }
            }
            when (val verdict = VoicePostProcessModelGuard.validate(staging)) {
                VoicePostProcessModelGuard.Result.Valid -> Unit
                is VoicePostProcessModelGuard.Result.Invalid ->
                    return VoicePostProcessImportOutcome.Failed(VoicePostProcessImportProblem.REFUSED, verdict.reason)
            }
            if (!staging.renameTo(target)) {
                return VoicePostProcessImportOutcome.Failed(VoicePostProcessImportProblem.WRITE_FAILED)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (io: IOException) {
            return VoicePostProcessImportOutcome.Failed(VoicePostProcessImportProblem.WRITE_FAILED)
        } catch (t: Throwable) {
            return VoicePostProcessImportOutcome.Failed(VoicePostProcessImportProblem.READ_FAILED)
        } finally {
            try {
                if (staging.exists()) staging.delete()
            } catch (t: Throwable) {
                // A staging file that cannot be deleted is not a model: it has the
                // suffix of a staging file and is never listed.
            }
        }
        return VoicePostProcessImportOutcome.Done(name)
    }

    private fun stateOf(snapshot: VoicePostProcessSettingsSnapshot): VoicePostProcessUiState {
        val mode = VoicePostProcessMode.from(snapshot.mode)
        return VoicePostProcessUiState(
            mode = mode,
            prompt = snapshot.prompt,
            timeoutMs = snapshot.timeoutMs,
            timeoutHeld = timeoutHeld(snapshot.timeoutMs),
            localPackageKey = snapshot.localPackageKey,
            chosenModelAvailable = snapshot.localPackageKey.isNotBlank() &&
                modelSource.lookup(snapshot.localPackageKey) is LocalInstructModel.Installed,
            remoteStatus = providerStatus(),
        )
    }

    private fun VoicePostProcessUiState.withModel(selection: String): VoicePostProcessUiState =
        copy(
            localPackageKey = selection,
            chosenModelAvailable = selection.isNotBlank() && modelSource.lookup(selection) is LocalInstructModel.Installed,
        )

    private fun timeoutHeld(timeoutMs: Int): Boolean =
        timeoutMs in VoicePostProcessPolicy.MIN_TIMEOUT_MS..VoicePostProcessPolicy.MAX_TIMEOUT_MS

    private fun snapshotOf(state: VoicePostProcessUiState) = VoicePostProcessSettingsSnapshot(
        mode = state.mode.id,
        prompt = state.prompt,
        localPackageKey = state.localPackageKey,
        timeoutMs = state.timeoutMs,
    )

    private suspend fun update(transform: (VoicePostProcessUiState) -> VoicePostProcessUiState) {
        val next = transform(_state.value)
        publish(next)
        _state.update { it.copy(busy = true) }
        try {
            writer.write(snapshotOf(next))
        } finally {
            _state.update { it.copy(busy = false) }
        }
    }

    private fun publish(state: VoicePostProcessUiState) {
        _state.value = state
    }

    private companion object {
        const val STAGING_SUFFIX: String = ".part"
        const val BUFFER_BYTES: Int = 64 * 1024
        const val MAX_IMPORT_BYTES: Long = 2L * 1024L * 1024L * 1024L
        val GGUF_MAGIC: ByteArray = byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte())
        const val MODEL_EXTENSION: String = ".gguf"

        /** The name a model file takes: the name of the file, safe for the storage, with its extension. */
        fun modelNameOf(rawName: String?): String? {
            val trimmed = rawName?.trim().orEmpty()
            if (trimmed.isEmpty()) return null
            val withoutExtension = trimmed.removeSuffix(MODEL_EXTENSION).removeSuffix(MODEL_EXTENSION.uppercase())
            val safe = withoutExtension.map { c -> if (c.isLetterOrDigit() || c == '-' || c == '_' || c == '.') c else '_' }
                .joinToString(separator = "").take(120).trim('.', '_')
            if (safe.isEmpty() || safe == "." || safe == "..") return null
            return safe + MODEL_EXTENSION
        }
    }
}
