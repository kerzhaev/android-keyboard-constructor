/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.modelmanager

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.futo.inputmethod.latin.BuildConfig
import org.futo.inputmethod.latin.R
import org.futo.inputmethod.latin.engine.ModelPackageManifest
import org.futo.inputmethod.latin.engine.ModelPackagePurpose
import org.futo.inputmethod.latin.engine.models.ModelPackage
import org.futo.inputmethod.latin.engine.models.isCompatibleWithAppVersion
import org.futo.inputmethod.latin.engine.purpose
import org.futo.inputmethod.latin.xlm.InstalledModelResolver

/**
 * The diagnostic of a manager of the models that has no fetcher of a manifest.
 *
 * It is a TOKEN and not a sentence: the user reads the resource of the
 * application, and the token names the failure for the trace.
 */
private const val DIAGNOSTIC_NO_MANIFEST_FETCHER = "catalog_no_manifest_fetcher"

/**
 * The diagnostic of a resource of the application whose name is not known.
 *
 * It is a TOKEN and not a sentence: the user reads the resource of the
 * application, and the token names the failure for the trace.
 */
private const val DIAGNOSTIC_UNKNOWN_RESOURCE = "catalog_unknown_resource"

/**
 * The outcome of the installation of a package.
 *
 * @property installed true when the package is installed in the private storage.
 * @property message why the installation failed, null when it succeeded. The message
 *   of the downloader is kept as it is, so that the refusal of the offline mode is
 *   shown on the screen instead of being hidden.
 */
data class ModelInstallResult(
    val installed: Boolean,
    val message: String? = null,
)

/**
 * The seam between the screen of the catalog and the storage of the model packages.
 *
 * The production implementation delegates to the
 * [org.futo.inputmethod.latin.engine.models.ModelPackageDownloader]: the download, the
 * checksum, the resume and the atomic installation are never done a second time.
 */
interface ModelPackageGateway {

    /** The key of the package in the storage: the name and the version. */
    fun packageKey(manifest: ModelPackageManifest): String

    /**
     * Downloads the payload of the package and installs it.
     *
     * @param progress is called with the number of bytes that are on disk and the
     *   expected size of the payload.
     */
    suspend fun install(
        manifest: ModelPackageManifest,
        url: String,
        progress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ): ModelInstallResult

    /** The packages that are completely installed in the private storage. */
    fun installed(): List<ModelPackage>

    /** Deletes the package with the given key. */
    fun delete(key: String): Boolean
}

/**
 * The seam between the screen of the catalog and the model option setting of the
 * product, the setting `lmModelsByLanguage`.
 *
 * The values of the setting keep the format `<language>:<modelName>`, the name of
 * the model is the name of the manifest and never the key of the storage.
 */
interface ModelOptionStore {

    /** The values of the setting. */
    suspend fun options(): Set<String>

    /** Replaces the values of the setting. */
    suspend fun setOptions(options: Set<String>)
}

/**
 * The seam that reads the manifest of a package from a url that the user gave.
 */
interface ModelManifestFetcher {

    /**
     * Reads the manifest of a package.
     *
     * @throws java.io.IOException when the manifest could not be read.
     */
    suspend fun fetch(url: String): ModelPackageManifest
}

/**
 * The seam that gives the packages of the catalog that is built into the application.
 */
interface ModelCatalogProvider {

    /** The packages of the built in catalog. */
    suspend fun catalog(): List<ModelPackageManifest>
}

/**
 * The seam that gives the models of the device that are not packages of the
 * constructor: the built in models of the base keyboard, the files that the user
 * imported and the voice models.
 *
 * The provider reads the local storage only: it never touches the network.
 */
interface DeviceModelProvider {

    /** The models of the device that are not packages of the constructor. */
    suspend fun models(): List<DeviceModel>
}

/** A catalog that is empty: the screen shows nothing until a catalog is given. */
object EmptyModelCatalogProvider : ModelCatalogProvider {
    override suspend fun catalog(): List<ModelPackageManifest> = emptyList()
}

/** A fetcher that cannot fetch: a real fetcher must be given to read a manifest. */
object EmptyModelManifestFetcher : ModelManifestFetcher {
    override suspend fun fetch(url: String): ModelPackageManifest =
        throw UnsupportedOperationException(DIAGNOSTIC_NO_MANIFEST_FETCHER)
}

/**
 * A device that holds no model beside the packages of the constructor.
 */
object EmptyDeviceModelProvider : DeviceModelProvider {
    override suspend fun models(): List<DeviceModel> = emptyList()
}

/**
 * The model of the screen of the manager of the models.
 *
 * The class does not depend on the Android framework: the storage of the packages,
 * the setting of the model options, the catalog, the models of the device and the
 * manifests are injected, so that the whole model can be tested on a plain JVM.
 *
 * Every action runs in a coroutine of the injected scope and the heavy work runs on
 * the injected dispatcher, which is the IO dispatcher in the product: a download
 * never runs on the main thread.
 *
 * The privacy of the manager is a rule of this class: the opening of the screen, the
 * listing of the catalog, the listing of the library, the reading of the information
 * of a model and the change of the view make NO network request. The only way to the
 * network is [install], which the user asks for, and [loadCustomUrl], which the user
 * asks for too. There is no automatic check of the updates and no automatic
 * download.
 *
 * The activation of a package is the one exception: it runs in the scope that
 * outlives the composition, because it must not be lost when the screen leaves
 * the composition.
 */
class CatalogViewModel(
    private val gateway: ModelPackageGateway,
    private val optionStore: ModelOptionStore,
    private val scope: CoroutineScope,
    private val catalogProvider: ModelCatalogProvider = EmptyModelCatalogProvider,
    private val manifestFetcher: ModelManifestFetcher = EmptyModelManifestFetcher,
    /**
     * The models of the device that are not packages of the constructor: the built in
     * models of the base keyboard, the imported files and the voice models.
     */
    private val deviceModels: DeviceModelProvider = EmptyDeviceModelProvider,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /**
     * The scope that carries the activation of a package.
     *
     * The activation must not be lost when the screen leaves the composition: the
     * scope of the composition is cancelled at that moment and the body of a
     * coroutine that is started in it may never run at all. This scope outlives the
     * composition, therefore the activation always reaches the setting.
     *
     * It is the scope of the PROCESS: a scope that was created for every screen
     * would leak a job and a dispatcher every time the screen was opened.
     */
    internal val activationScope: CoroutineScope = CatalogActivationScope.scope,
) {

    private val _state = MutableStateFlow(CatalogUiState())

    /** The state of the screen. */
    val state: StateFlow<CatalogUiState> = _state.asStateFlow()

    /**
     * The manifests the screen shows, without the state of their installation.
     *
     * The list holds the packages of the built in catalog or the manifest that the
     * user gave.
     */
    private var catalogManifests: List<ModelPackageManifest> = emptyList()

    init {
        loadCatalog()
    }

    /**
     * Reads the catalog of the current source and refreshes the state.
     *
     * The catalog of the built in source is read from the catalog provider; the
     * catalog of the source of the user is the manifest that was fetched before.
     *
     * The reading of the built in index touches the local storage only: the screen
     * never asks the network whether a new version exists.
     */
    fun loadCatalog() {
        scope.launch {
            _state.update { it.copy(busy = true, errorMessage = null, message = null) }
            val manifests = if (_state.value.source == CatalogSource.BUILT_IN) {
                try {
                    catalogProvider.catalog()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    fail(
                        CatalogMessage(
                            R.string.catalog_error_the_catalog_could_not_be_read,
                            listOf(e.message ?: e.javaClass.simpleName),
                        )
                    )
                    return@launch
                }
            } else {
                catalogManifests
            }
            catalogManifests = manifests
            publish(manifests)
            _state.update { it.copy(busy = false) }
        }
    }

    /**
     * Downloads the package and installs it.
     *
     * The download goes through the gateway, which is the downloader of the product:
     * the checksum, the resume and the atomic installation are done there. The
     * progress of the download reaches the state while it runs.
     *
     * The download happens only when the user asks for it: the manager never checks
     * the updates of the models by itself.
     */
    fun install(manifest: ModelPackageManifest) {
        val key = gateway.packageKey(manifest)
        scope.launch {
            _state.update { it.copy(busy = true, errorMessage = null, message = null) }
            if (!isCompatibleWithAppVersion(manifest, BuildConfig.VERSION_CODE)) {
                // The package needs a newer version of the application: it is
                // neither installed nor used, and the user is told why.
                fail(
                    CatalogMessage(
                        R.string.catalog_refusal_package_needs_a_newer_version_of_the_application,
                        listOf(manifest.name),
                    )
                )
                return@launch
            }
            val result = try {
                withContext(ioDispatcher) {
                    gateway.install(manifest, manifest.url) { downloaded, total ->
                        _state.update { current ->
                            current.copy(
                                progress = current.progress + (key to CatalogProgress(downloaded, total))
                            )
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ModelInstallResult(
                    installed = false,
                    message = e.message ?: e.javaClass.simpleName,
                )
            }
            // The progress belongs to the running download: it is removed when the
            // download is over, so that the card does not keep the bytes of a
            // finished download. A download that was cancelled keeps its progress,
            // because the bytes that are on disk are resumed by the next attempt.
            _state.update { it.copy(progress = it.progress - key) }
            if (result.installed) {
                publish(catalogManifests)
                _state.update { it.copy(busy = false, errorMessage = null, message = null) }
            } else {
                val detail = result.message
                if (detail == null) {
                    fail(
                        CatalogMessage(
                            R.string.catalog_error_the_package_could_not_be_installed,
                            listOf(manifest.name),
                        )
                    )
                } else {
                    // The message of the downloader is kept as it is: the refusal of
                    // the offline mode has to reach the screen.
                    failWithDetail(detail)
                }
            }
        }
    }

    /**
     * Deletes the package with the given key.
     *
     * The deletion goes through the gateway, which is the downloader of the product.
     */
    fun delete(key: String) {
        scope.launch {
            _state.update { it.copy(busy = true, errorMessage = null, message = null) }
            val removed = try {
                withContext(ioDispatcher) { gateway.delete(key) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            if (removed) {
                publish(catalogManifests)
                _state.update { it.copy(busy = false) }
            } else {
                fail(
                    CatalogMessage(
                        R.string.catalog_error_the_package_could_not_be_deleted,
                        listOf(key),
                    )
                )
            }
        }
    }

    /**
     * Activates the package for a language.
     *
     * The value that is written is `<language>:<modelName>`, the name of the model
     * is the name of the manifest. The value that the language had before is
     * replaced: the setting keeps one activation per language, so that the result
     * does not depend on the order of the values.
     *
     * The package must really be installed: a value that points to a package that
     * is not installed cannot be read by the resolver of the models, therefore the
     * language would fall out of the list of the models. The activation is refused
     * and nothing is written when the package is not installed.
     *
     * The activation must not be lost when the screen leaves the composition: the
     * scope of the composition is cancelled at that moment and the body of a
     * coroutine that is started in it may never run at all. The activation therefore
     * runs in the scope that outlives the composition and it starts at once, so that
     * the write of the setting is on its way before the screen can disappear.
     */
    fun activate(language: String, manifest: ModelPackageManifest) {
        activationScope.launch(start = CoroutineStart.UNDISPATCHED) {
            _state.update { it.copy(busy = true, errorMessage = null, message = null) }
            try {
                val purpose = manifest.purpose()
                if (purpose != ModelPackagePurpose.KEYBOARD_LM) {
                    // The purpose of the package decides: only a package of the
                    // language model of the keyboard may be assigned to a language.
                    fail(
                        CatalogMessage(
                            R.string.catalog_refusal_package_has_the_purpose,
                            listOf(manifest.name, purpose.name),
                        )
                    )
                    return@launch
                }
                if (!isCompatibleWithAppVersion(manifest, BuildConfig.VERSION_CODE)) {
                    // The package needs a newer version of the application: it is
                    // neither used nor assigned, and the user is told why.
                    fail(
                        CatalogMessage(
                            R.string.catalog_refusal_package_needs_a_newer_version_of_the_application,
                            listOf(manifest.name),
                        )
                    )
                    return@launch
                }
                val value = InstalledModelResolver.format(language, manifest.name)
                val updated = withContext(ioDispatcher) {
                    if (!isInstalled(language, manifest)) {
                        null
                    } else {
                        val current = optionStore.options()
                        val values = current.filter { languageOf(it) != language }.toMutableSet()
                        values.add(value)
                        optionStore.setOptions(values)
                        values
                    }
                }
                if (updated == null) {
                    fail(
                        CatalogMessage(
                            R.string.catalog_refusal_package_is_not_installed,
                            listOf(manifest.name),
                        )
                    )
                    return@launch
                }
                _state.update {
                    it.copy(busy = false, activeModels = activeModelsOf(updated))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(
                    CatalogMessage(
                        R.string.catalog_error_the_model_could_not_be_activated,
                        listOf(e.javaClass.simpleName),
                    )
                )
            }
        }
    }

    /**
     * True when the model of the manifest is really installed in the private storage.
     *
     * The rule is the rule of the contract: the value of the setting names a MODEL,
     * not a file. The resolver of the models looks for an installed package with
     * that NAME, that serves the language, and it takes the newest version of them.
     * The refusal of the activation therefore compares the name and the language and
     * NOT the storage key `name@version`: a catalog that carries a newer version of a
     * model that is already installed must be able to activate it.
     *
     * The call reads the storage, therefore it must run on the IO dispatcher.
     */
    private fun isInstalled(language: String, manifest: ModelPackageManifest): Boolean {
        val wanted = primaryLanguage(language)
        return gateway.installed().any { installed ->
            // The name alone decides nothing: the purpose of the installed package
            // decides too, and the version of the application decides as well. Two
            // packages of different purposes may carry the same name.
            installed.manifest.name == manifest.name &&
                installed.manifest.purpose() == ModelPackagePurpose.KEYBOARD_LM &&
                isCompatibleWithAppVersion(installed.manifest, BuildConfig.VERSION_CODE) &&
                installed.manifest.languages.any { declared ->
                    primaryLanguage(declared) == wanted
                }
        }
    }

    /**
     * The language of a language tag, without the region: `en-US` is `en`.
     */
    private fun primaryLanguage(language: String): String =
        language.trim().lowercase().substringBefore('-').substringBefore('_')

    /**
     * Changes the source of the packages and reads the catalog of the new source.
     *
     * The change of the view touches no network: the built in index is read from the
     * assets of the application and the own source of the user is read only when the
     * user asks for it.
     */
    fun setSource(source: CatalogSource) {
        if (_state.value.source == source) {
            return
        }
        _state.update { it.copy(source = source, errorMessage = null, message = null) }
        if (source == CatalogSource.BUILT_IN) {
            loadCatalog()
        } else {
            // The own source of the user holds no package until the user asks for the
            // manifest of the url.
            _state.update { current ->
                current.copy(
                    emptyCatalogMessage = emptyMessageOf(source, current.catalogPackages),
                )
            }
        }
    }

    /** Remembers the url that the user typed. */
    fun setCustomUrl(url: String) {
        _state.update { it.copy(customUrl = url) }
    }

    /**
     * Reads the manifest of the package that the url of the user points to.
     *
     * The manifest gives the name, the size, the license, the languages and the
     * checksum of the package, therefore the url of the user must point to the
     * manifest of the package and not to its payload.
     *
     * The call touches the network only when the user asks for it: it is the one
     * action of the manager of the models that leaves the device, and the refusal of
     * the offline mode stays before the request.
     */
    fun loadCustomUrl() {
        val url = _state.value.customUrl.trim()
        if (url.isEmpty()) {
            fail(CatalogMessage(R.string.catalog_error_the_url_of_the_package_is_empty))
            return
        }
        scope.launch {
            _state.update { it.copy(busy = true, errorMessage = null, message = null) }
            val manifest = try {
                withContext(ioDispatcher) { manifestFetcher.fetch(url) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(
                    CatalogMessage(
                        R.string.catalog_error_the_manifest_could_not_be_read,
                        listOf(e.message ?: e.javaClass.simpleName),
                    )
                )
                return@launch
            }
            catalogManifests = listOf(manifest)
            publish(catalogManifests)
            _state.update { it.copy(busy = false) }
        }
    }

    /**
     * Rebuilds the two views of the screen out of the storage and out of the setting.
     *
     * The CATALOG holds the entries that the user can install, the LIBRARY holds the
     * models that the device holds right now. The two views are never one list.
     */
    private suspend fun publish(manifests: List<ModelPackageManifest>) {
        val installed = withContext(ioDispatcher) { gateway.installed() }
        val options = withContext(ioDispatcher) { optionStore.options() }
        val onDevice = withContext(ioDispatcher) { deviceModels.models() }
        _state.update { current ->
            val active = activeModelsOf(options)
            val catalog = catalogOf(manifests, installed)
            val library = libraryOf(installed, onDevice, active)
            current.copy(
                catalogSuggestions = catalog.filter { it.purpose == ModelPackagePurpose.KEYBOARD_LM },
                catalogSpeech = catalog.filter { it.purpose == ModelPackagePurpose.ASR },
                librarySuggestions = library.filter { it.purpose == ModelPackagePurpose.KEYBOARD_LM },
                librarySpeech = library.filter { it.purpose == ModelPackagePurpose.ASR },
                activeModels = active,
                emptyCatalogMessage = emptyMessageOf(current.source, catalog),
            )
        }
    }

    /**
     * The entries of the catalog: the packages of the source that the user can
     * install.
     *
     * The catalog does NOT offer the installation of a model that is already
     * installed: the library holds it, and the two views are never one list.
     *
     * The purpose decides in which list a package may appear: a package of the
     * suggestions and a package of the speech are listed apart, and a package whose
     * purpose is not defined may appear in neither of them.
     */
    private fun catalogOf(
        manifests: List<ModelPackageManifest>,
        installed: List<ModelPackage>,
    ): List<CatalogPackage> {
        val installedKeys = installed.map { cardKeyOf(it.manifest) }.toSet()
        return manifests
            .filter { manifest -> cardKeyOf(manifest) !in installedKeys }
            .filter { manifest ->
                val purpose = manifest.purpose()
                purpose == ModelPackagePurpose.KEYBOARD_LM || purpose == ModelPackagePurpose.ASR
            }
            .map { manifest -> CatalogPackage(manifest, installed = false) }
    }

    /**
     * The models of the device: the packages that are installed, the built in models
     * of the base keyboard, the imported files and the voice models.
     *
     * The library does NOT show a model of the catalog that is not on the device.
     */
    private fun libraryOf(
        installed: List<ModelPackage>,
        onDevice: List<DeviceModel>,
        active: Map<String, String>,
    ): List<DeviceModel> {
        val used = active.values.toSet()
        val packages = installed.map { pkg ->
            DeviceModel(
                name = pkg.manifest.name,
                purpose = pkg.manifest.purpose(),
                kind = DeviceModelKind.PACKAGE,
                state = stateOf(pkg, used),
                languages = pkg.manifest.languages,
                sizeBytes = pkg.manifest.size,
                license = pkg.manifest.license,
                author = pkg.manifest.author,
                key = gateway.packageKey(pkg.manifest),
                manifest = pkg.manifest,
            )
        }
        return (packages + onDevice).map { model ->
            if (model.state == DeviceModelState.USED) {
                model
            } else if (model.purpose == ModelPackagePurpose.KEYBOARD_LM && model.name in used) {
                // The model of the base keyboard and the imported files are used
                // through the setting of the model options, exactly like the
                // packages of the constructor.
                model.copy(state = DeviceModelState.USED)
            } else {
                model
            }
        }
    }

    /**
     * The state of a package of the device: used, installed or not used.
     *
     * A package that needs a newer version of the application is on the device, but
     * it cannot be used: its state is therefore NOT_USED.
     */
    private fun stateOf(pkg: ModelPackage, used: Set<String>): DeviceModelState {
        if (!isCompatibleWithAppVersion(pkg.manifest, BuildConfig.VERSION_CODE)) {
            return DeviceModelState.NOT_USED
        }
        if (pkg.manifest.purpose() == ModelPackagePurpose.KEYBOARD_LM && pkg.manifest.name in used) {
            return DeviceModelState.USED
        }
        return DeviceModelState.INSTALLED
    }

    /**
     * The message that the screen shows when the catalog of the current source holds
     * no package.
     *
     * The message of the built in index is the resource `catalog_empty_verified`: it
     * speaks about the catalog itself and names no language, because the built in
     * index holds no element until the models are chosen and verified, and no language
     * was ever looked at. It says that the models of the device and the own source are
     * available. It does not say that the catalog is broken.
     */
    private fun emptyMessageOf(
        source: CatalogSource,
        catalog: List<CatalogPackage>,
    ): CatalogMessage? {
        if (catalog.isNotEmpty()) {
            return null
        }
        return if (source == CatalogSource.BUILT_IN) {
            CatalogMessage(R.string.catalog_empty_verified)
        } else {
            CatalogMessage(R.string.catalog_empty)
        }
    }

    /**
     * The key of a package on the screen of the catalog.
     *
     * The key of the storage is the name and the version of the package. The name
     * alone decides nothing: two packages of different purposes may carry the same
     * name, therefore the key of the card holds the purpose too, so that one of them
     * does not hide the other on the screen.
     */
    private fun cardKeyOf(manifest: ModelPackageManifest): String =
        gateway.packageKey(manifest) + "#" + manifest.purpose().name

    /**
     * The model that is active for a language, by the language.
     *
     * A value that is not in the `<language>:<modelName>` format is ignored: the
     * setting of the product may hold a value that was written by an older version.
     */
    private fun activeModelsOf(options: Set<String>): Map<String, String> {
        val active = LinkedHashMap<String, String>()
        options.forEach { value ->
            val option = try {
                InstalledModelResolver.parse(value)
            } catch (e: IllegalArgumentException) {
                return@forEach
            }
            active[option.language] = option.modelName
        }
        return active
    }

    /** The language of a value of the setting, the part before the separator. */
    private fun languageOf(value: String): String = value.split(":", limit = 2)[0]

    /**
     * Puts a message of failure into the state.
     *
     * The text of the message is the resource of the application: the screen shows it
     * in the language of the device. The state keeps the identity of the message as
     * well, so that a failure can be traced without the text of the screen.
     */
    private fun fail(message: CatalogMessage) {
        _state.update {
            it.copy(busy = false, message = message, errorMessage = identityOf(message))
        }
    }

    /**
     * Puts the message of the transport into the state.
     *
     * The message of the downloader is kept as it is: the refusal of the offline
     * mode has to reach the screen instead of being hidden behind a text of the
     * fork.
     */
    private fun failWithDetail(detail: String) {
        _state.update { it.copy(busy = false, message = null, errorMessage = detail) }
    }
}

/**
 * The identity of a message: the name of the resource of the application and the
 * values that fill it.
 *
 * The identity is NOT the text of the screen: the text is the resource of the
 * application, and the screen shows it in the language of the device. The identity
 * names the refusal, so that a failure can be traced without the text of the screen.
 */
internal fun identityOf(message: CatalogMessage): String {
    val name = resourceNameOf(message.resource)
    if (message.args.isEmpty()) {
        return name
    }
    return name + " " + message.args.joinToString(" ")
}

/**
 * The name of a string resource of the application.
 *
 * The class of the resources holds the name of every string of the application: the
 * name is read from it, so that the code never repeats the name of the resource.
 */
private fun resourceNameOf(resource: Int): String {
    for (field in R.string::class.java.fields) {
        if (field.getInt(null) == resource) {
            return field.name.replace('_', ' ')
        }
    }
    return DIAGNOSTIC_UNKNOWN_RESOURCE + "_" + resource
}

/**
 * The scope that carries the activation of a package in the whole process.
 *
 * The activation must survive the closing of the screen, so its scope cannot be the
 * scope of the composition. A scope that was created for every screen would leak a job
 * and a dispatcher every time the screen was opened: one scope for the whole process
 * is enough, and it has nothing to cancel.
 */
internal object CatalogActivationScope {

    /** The scope of the activations of the whole process. */
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
}
