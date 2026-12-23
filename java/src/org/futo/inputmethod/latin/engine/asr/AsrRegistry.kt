/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.asr

import org.futo.inputmethod.latin.engine.models.ModelPackageDownloader
import org.futo.inputmethod.latin.engine.provider.AndroidProviderLogger
import org.futo.inputmethod.latin.engine.provider.ProviderHttpClient
import org.futo.inputmethod.latin.engine.provider.ProviderHttpTransport
import org.futo.inputmethod.latin.engine.provider.ProviderLogger
import org.futo.inputmethod.latin.network.NetworkPolicy
import org.futo.inputmethod.latin.network.NetworkSwitch
import org.futo.voiceinput.shared.types.ModelLoader

/**
 * The name of the task that the reserved path of the catalog of the packages of the
 * voice input waits for.
 *
 * RESERVED: the source of the catalog of the packages of the voice input is not
 * decided yet. The path of the recognition on the server of the user is CONNECTED:
 * the production code reaches it, the product builds the transcriber out of the
 * settings of the user and the voice input uses it.
 */
const val RESERVED_ASR_PACKAGE_CATALOG_TASK: String =
    "the source of the catalog of the packages of the voice input (asr-package-catalog)"

/**
 * Marks a member of the reserved path of the catalog of the packages of the voice
 * input.
 *
 * RESERVED: the member belongs to the catalog of the packages of the voice input:
 * the source of that catalog is not decided yet, therefore the member waits for the
 * task [RESERVED_ASR_PACKAGE_CATALOG_TASK].
 *
 * The path of the recognition on the server of the user is CONNECTED: it carries no
 * marker any more, the production code reaches it.
 *
 * The marker changes no behaviour: it only says what waits.
 */
@Retention(AnnotationRetention.RUNTIME)
@Target(
    AnnotationTarget.CLASS,
    AnnotationTarget.FUNCTION,
    AnnotationTarget.PROPERTY,
    AnnotationTarget.PROPERTY_GETTER,
)
annotation class ReservedAsrPackageCatalogPath

/**
 * The registry of the backends of the voice input.
 *
 * The registry is the entry point of the layer: it holds the local backend and the
 * backend of the server of the user and gives the backend of the mode of a selection.
 *
 * The registry does not read the settings: the caller builds the [AsrSelection] and
 * hands it over. It does not read the datastore either, therefore the keys of the
 * settings of the voice input belong to the task of the user interface.
 *
 * The path of the server of the user is CONNECTED: the production code reaches it.
 * The product builds the transcriber out of the settings of the user and the voice
 * input uses it (see `AsrModelProvider`). The only reserved path of the layer is the
 * catalog of the packages of the voice input: its members carry the marker
 * [ReservedAsrPackageCatalogPath].
 */
class AsrRegistry(
    /**
     * The machinery of the model packages.
     *
     * It is null when the packages are not wired: a local selection with a package key
     * then falls back to the built in Whisper model.
     */
    private val packages: ModelPackageDownloader? = null,
    private val transport: ProviderHttpTransport = ProviderHttpClient.defaultTransport,
    private val networkPolicy: NetworkPolicy = NetworkSwitch.policy(),
    private val logger: ProviderLogger = AndroidProviderLogger,
) : AsrProvider {

    /**
     * The backend that recognizes the speech on the device.
     *
     * The concrete type is kept here: the local path is resolved without a coroutine,
     * therefore the voice input can ask for the model of the device at once.
     */
    private val localProvider: LocalAsrProvider = LocalAsrProvider(packages)

    /** The backend that recognizes the speech on the device. */
    val local: AsrProvider = localProvider

    /**
     * The backend that recognizes the speech on the server of the user.
     *
     * The backend is used by the product: it checks that the server of the user
     * answers before the speech is sent to it.
     */
    val server: AsrProvider = ServerAsrProvider(AsrServerClient(transport, networkPolicy, logger))

    /**
     * The engine that recognizes the speech on the server of the user.
     *
     * The engine is built with the transport, the policy of the network and the
     * logger of the registry: there is ONE HTTP stack and ONE policy of the network
     * in the tree.
     *
     * The configuration of the user (the address, the key, the model and the
     * deadline) is given to the engine by the caller, at every request: it is the
     * bridge of the product that reads it (see `AsrModelProvider`).
     */
    fun transcriber(): AsrTranscriber = AsrTranscriber(transport, networkPolicy, logger)

    override val id: String = ID

    /**
     * The registry may use the server of the user, therefore the speech may leave the
     * device. The backend of a mode tells whether that mode needs the network.
     */
    override val requiresNetwork: Boolean = true

    /**
     * The backend of a mode.
     *
     * The product asks for the backend of the mode of the user: the local backend
     * for the mode "local", the backend of the server of the user for the mode
     * "server".
     */
    fun providerFor(mode: AsrMode): AsrProvider = when (mode) {
        AsrMode.LOCAL -> local
        AsrMode.SERVER -> server
    }

    /**
     * The resolution of a selection, through the backend of its mode.
     *
     * The resolution of the mode "server" asks the server of the user whether it can
     * be used: a server that does not answer degrades to the local path, so that the
     * voice input of the keyboard keeps working.
     */
    override suspend fun resolve(selection: AsrSelection): AsrResolution =
        providerFor(selection.mode).resolve(selection)

    /**
     * The Whisper loader of a local resolution, or null when the built in model is used.
     *
     * This is the bridge to the existing voice input: the payload of an installed ASR
     * package is opened by the loader of the voice input, therefore the recognition code
     * is not touched at all.
     */
    fun modelLoader(resolution: AsrResolution): ModelLoader? =
        modelLoaderFor(resolution.localPackageKey)

    /**
     * The Whisper loader of the package that the user chose, or null when the built in
     * model of the device must be used.
     *
     * The rule is the one of the local backend: a package that is not installed is not
     * used, the built in model of the device is used instead.
     */
    fun modelLoaderFor(localPackageKey: String?): ModelLoader? {
        val pkg = installedLocalPackage(localPackageKey) ?: return null
        if (SherpaOnnxAsrPackage.isOnnxArchive(pkg.payloadPath)) {
            return null
        }
        return AsrModelPackage.modelFileFile(pkg)
    }

    /**
     * The installed local ASR package for [localPackageKey], or null when none
     * is installed.
     */
    fun installedLocalPackage(
        localPackageKey: String?,
    ): org.futo.inputmethod.latin.engine.models.ModelPackage? {
        val key = localPackageKey?.takeIf { it.isNotBlank() } ?: return null
        return packages?.let { AsrModelPackage.installedPackage(it, key) }
    }

    /**
     * The resolution of the local path of a selection.
     *
     * The local path never needs the network: the resolution is made at once, so that
     * the voice input can ask for the model of the device without a coroutine and
     * without ever reaching the server of the user.
     */
    fun resolveLocal(selection: AsrSelection): AsrResolution =
        localProvider.resolveLocal(selection.localPackageKey)

    companion object {
        /** Stable identifier of the layer. */
        const val ID: String = "asr"
    }
}
