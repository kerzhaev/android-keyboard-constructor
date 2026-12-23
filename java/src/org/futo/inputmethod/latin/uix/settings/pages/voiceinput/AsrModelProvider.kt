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
import org.futo.inputmethod.latin.R
import org.futo.inputmethod.latin.engine.ProviderSettings
import org.futo.inputmethod.latin.engine.asr.AsrMode
import org.futo.inputmethod.latin.engine.asr.AsrRegistry
import org.futo.inputmethod.latin.engine.asr.AsrSelection
import org.futo.inputmethod.latin.engine.asr.AsrServerConfig
import org.futo.inputmethod.latin.engine.asr.SherpaOnnxAsrPackage
import org.futo.inputmethod.latin.engine.asr.SherpaOnnxAsrTranscriber
import org.futo.inputmethod.latin.engine.models.ModelPackageDownloader
import org.futo.inputmethod.latin.engine.models.ModelPackageLogger
import org.futo.inputmethod.latin.uix.getSetting
import org.futo.inputmethod.latin.xlm.MODEL_PACKAGE_DIRECTORY
import org.futo.voiceinput.shared.ModelDoesNotExistException
import org.futo.voiceinput.shared.ggml.WhisperGGML
import org.futo.voiceinput.shared.types.ModelLoader
import org.futo.voiceinput.shared.types.RemoteTranscriber
import java.io.File

/**
 * What the voice input must use, for the settings of the user.
 *
 * The model on the device is the model of the voice input: it is the path that serves
 * the user when the server of the user cannot be used. The transcriber of the server
 * of the user is there only in the mode "server": in the mode "local" it is null and
 * the server of the user is never asked.
 */
data class AsrVoiceInputPlan(
    /** Where the speech is recognized: on the device or on the server of the user. */
    val mode: AsrMode,
    /** The model on the device, null when the device holds none. */
    val model: ModelLoader?,
    /** The transcriber of the server of the user, null in the mode "local". */
    val remoteTranscriber: RemoteTranscriber?,
    /** The configuration of the server of the user, null in the mode "local". */
    val serverConfig: AsrServerConfig?,
)

/**
 * The bridge between the screen of the choice of the ASR model and the voice input.
 *
 * The object reads the choice of the user (the mode, the package of the device and
 * the configuration of the server of the user) and it gives the voice input what it
 * needs: the model on the device and, in the mode "server", the transcriber that
 * recognizes the speech on the server of the user.
 *
 * The rule of the endpoint and the offline mode are NOT decided here: the engine asks
 * them (the engine refuses before anything leaves the device).
 *
 * The promises of this bridge are pinned by the tests of the product path:
 * `AsrServerModeProductPathTest` and `ServerAsrTranscriberTest`.
 */
object AsrModelProvider {

    /**
     * The model of the voice input.
     *
     * The package that the user chose is the model of the voice input. When nothing
     * was chosen, or when the chosen package is not installed any more, the model of
     * the device is used, exactly as before the choice of the model existed.
     *
     * The model on the device is the path that serves the user in the mode "server"
     * too: it is the path of the fallback, when the server of the user cannot be
     * used.
     */
    fun modelFor(
        snapshot: AsrSettingsSnapshot,
        registry: AsrRegistry,
        deviceModel: ModelLoader?,
    ): ModelLoader? {
        val selection = AsrSelection(
            mode = AsrMode.LOCAL,
            localPackageKey = snapshot.localPackageKey.takeIf { it.isNotBlank() },
        )
        val resolution = registry.resolveLocal(selection)
        return registry.modelLoader(resolution) ?: deviceModel
    }

    /**
     * The plan of the voice input: the model on the device and the transcriber of the
     * server of the user.
     *
     * In the mode "server" the transcriber is built out of the settings of the user:
     * the address, the key, the model and the deadline. The transport of the server
     * stays untouched: nothing leaves the device before the user speaks.
     *
     * @param snapshot the choice of the user, read in one go.
     * @param registry the layer of the ASR, over the storage of the packages.
     * @param deviceModel the model of the device, when the device holds one.
     * @param serverTimeoutMs the deadline of the recognition on the server of the
     *                        user, in milliseconds: it is the value of the frozen key
     *                        `asr_server_timeout_ms`.
     */
    fun planFor(
        snapshot: AsrSettingsSnapshot,
        registry: AsrRegistry,
        deviceModel: ModelLoader?,
        serverTimeoutMs: Int,
    ): AsrVoiceInputPlan {
        val mode = AsrProviderViewModel.modeOf(snapshot.mode)
        val model = modelFor(snapshot, registry, deviceModel)
        if (mode != AsrMode.SERVER) {
            val installedPkg = registry.installedLocalPackage(snapshot.localPackageKey)
            if (installedPkg != null && SherpaOnnxAsrPackage.isOnnxArchive(installedPkg.payloadPath)) {
                // Local sherpa-onnx ASR package (e.g., GigaAM v4): runs completely offline
                // on the device through the AudioRecognizer transcriber seam.
                return AsrVoiceInputPlan(
                    mode = mode,
                    model = null,
                    remoteTranscriber = SherpaOnnxAsrTranscriber(File(installedPkg.payloadPath)),
                    serverConfig = null,
                )
            }
            // The mode "local": the speech is recognized on the device, the server of
            // the user is never asked.
            return AsrVoiceInputPlan(
                mode = mode,
                model = model,
                remoteTranscriber = null,
                serverConfig = null,
            )
        }
        val config = AsrServerConfig(
            baseUrl = snapshot.serverBaseUrl,
            apiKey = snapshot.serverApiKey,
            model = snapshot.serverModel,
            timeoutMs = serverTimeoutMs,
        )
        return AsrVoiceInputPlan(
            mode = mode,
            model = model,
            remoteTranscriber = ServerAsrTranscriber(config, registry.transcriber()),
            serverConfig = config,
        )
    }

    /**
     * The deadline of the recognition on the server of the user, read from the frozen
     * key.
     *
     * The deadline of the upload of the audio is NOT the deadline of the provider of
     * the words: the recognition has its own one.
     */
    fun readServerTimeoutMs(context: Context): Int =
        context.getSetting(ProviderSettings.AsrServerTimeoutMs)

    /**
     * The choice of the user, as it is in the settings right now.
     */
    fun readSnapshot(context: Context): AsrSettingsSnapshot =
        AsrSettingsStore(ContextAsrSettingsBackend(context)).read()

    /**
     * The layer of the ASR, over the storage of the packages of the application.
     *
     * The storage root is the one of the catalog of the models: there is no second
     * place where the packages of the constructor live.
     */
    fun registry(context: Context): AsrRegistry = AsrRegistry(
        packages = ModelPackageDownloader(
            storageRoot = File(context.filesDir, MODEL_PACKAGE_DIRECTORY),
            logger = ModelPackageLogger.NONE,
        ),
    )
}

/**
 * The model on the device that does not exist.
 *
 * In the mode "server" the speech is recognized by the server of the user: the device
 * may hold no Whisper model at all and the voice input must not refuse to start
 * because of it. The configuration of the voice input needs a model, therefore this
 * one is given to it: it does not exist, it is never loaded and the voice input never
 * falls back to it.
 */
object AsrNoLocalModel : ModelLoader {

    override val name: Int = R.string.settings_external_model_name

    override fun exists(context: Context): Boolean = false

    override fun getRequiredDownloadList(context: Context): List<String> = emptyList()

    override fun loadGGML(context: Context): WhisperGGML =
        throw ModelDoesNotExistException(listOf(this))

    override fun key(context: Context): Any = "AsrNoLocalModel"
}
