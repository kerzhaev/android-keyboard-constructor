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
import org.futo.inputmethod.latin.engine.ModelPackageManifest
import org.futo.inputmethod.latin.engine.ModelPackagePurpose
import org.futo.inputmethod.latin.engine.models.ModelPackage
import org.futo.inputmethod.latin.engine.models.isCompatibleWithAppVersion
import org.futo.inputmethod.latin.engine.purpose
import org.futo.inputmethod.latin.xlm.InstalledModelResolver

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

/** A catalog that is empty: the screen shows nothing until a catalog is given. */
object EmptyModelCatalogProvider : ModelCatalogProvider {
    override suspend fun catalog(): List<ModelPackageManifest> = emptyList()
}

/** A fetcher that cannot fetch: a real fetcher must be given to read a manifest. */
object EmptyModelManifestFetcher : ModelManifestFetcher {
    override suspend fun fetch(url: String): ModelPackageManifest =
        throw UnsupportedOperationException("no manifest fetcher was given")
}

/**
 * The model of the screen of the catalog of the model packages.
 *
 * The class does not depend on the Android framework: the storage of the packages,
 * the setting of the model options, the catalog and the manifests are injected, so
 * that the whole model can be tested on a plain JVM.
 *
 * Every action runs in a coroutine of the injected scope and the heavy work runs on
 * the injected dispatcher, which is the IO dispatcher in the product: a download
 * never runs on the main thread.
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
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /**
     * The scope that carries the activation of a package.
     *
     * The activation must not be lost when the screen leaves the composition: the
     * scope of the composition is cancelled at that moment and the body of a
     * coroutine that is started in it may never run at all. This scope outlives
     * the composition, therefore the activation always reaches the setting.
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
     * user gave; the installed packages are added to it when the state is built.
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
     */
    fun loadCatalog() {
        scope.launch {
            _state.update { it.copy(busy = true, errorMessage = null) }
            val manifests = if (_state.value.source == CatalogSource.BUILT_IN) {
                try {
                    catalogProvider.catalog()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    fail("the catalog could not be read: " + (e.message ?: e.javaClass.simpleName))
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
     */
    fun install(manifest: ModelPackageManifest) {
        val key = gateway.packageKey(manifest)
        scope.launch {
            _state.update { it.copy(busy = true, errorMessage = null) }
            if (!isCompatibleWithAppVersion(manifest, BuildConfig.VERSION_CODE)) {
                // The package needs a newer version of the application: it is
                // neither installed nor used, and the user is told why.
                _state.update {
                    it.copy(
                        busy = false,
                        errorMessage = "the package " + manifest.name
                            + " needs a newer version of the application",
                    )
                }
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
                _state.update { it.copy(busy = false, errorMessage = null) }
            } else {
                _state.update {
                    it.copy(
                        busy = false,
                        errorMessage = result.message ?: "the package could not be installed",
                    )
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
            _state.update { it.copy(busy = true, errorMessage = null) }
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
                _state.update {
                    it.copy(busy = false, errorMessage = "the package $key could not be deleted")
                }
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
            _state.update { it.copy(busy = true, errorMessage = null) }
            try {
                val purpose = manifest.purpose()
                if (purpose != ModelPackagePurpose.KEYBOARD_LM) {
                    // The purpose of the package decides: only a package of the
                    // language model of the keyboard may be assigned to a language.
                    throw IllegalStateException(
                        "the package " + manifest.name + " has the purpose " + purpose.name
                            + ": only a package of the language model of the keyboard may be"
                            + " assigned to a language"
                    )
                }
                if (!isCompatibleWithAppVersion(manifest, BuildConfig.VERSION_CODE)) {
                    // The package needs a newer version of the application: it is
                    // neither used nor assigned, and the user is told why.
                    throw IllegalStateException(
                        "the package " + manifest.name
                            + " needs a newer version of the application"
                    )
                }
                val value = InstalledModelResolver.format(language, manifest.name)
                val updated = withContext(ioDispatcher) {
                    if (!isInstalled(language, manifest)) {
                        throw IllegalStateException(
                            "the package " + manifest.name + " is not installed"
                        )
                    }
                    val current = optionStore.options()
                    val values = current.filter { languageOf(it) != language }.toMutableSet()
                    values.add(value)
                    optionStore.setOptions(values)
                    values
                }
                _state.update {
                    it.copy(busy = false, activeModels = activeModelsOf(updated))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        busy = false,
                        errorMessage = "the model could not be activated: "
                            + (e.message ?: e.javaClass.simpleName),
                    )
                }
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

    /** Changes the source of the packages and reads the catalog of the new source. */
    fun setSource(source: CatalogSource) {
        if (_state.value.source == source) {
            return
        }
        _state.update { it.copy(source = source, errorMessage = null) }
        if (source == CatalogSource.BUILT_IN) {
            loadCatalog()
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
     */
    fun loadCustomUrl() {
        val url = _state.value.customUrl.trim()
        if (url.isEmpty()) {
            _state.update { it.copy(errorMessage = "the url of the package is empty") }
            return
        }
        scope.launch {
            _state.update { it.copy(busy = true, errorMessage = null) }
            val manifest = try {
                withContext(ioDispatcher) { manifestFetcher.fetch(url) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        busy = false,
                        errorMessage = "the manifest could not be read: "
                            + (e.message ?: e.javaClass.simpleName),
                    )
                }
                return@launch
            }
            catalogManifests = listOf(manifest)
            publish(catalogManifests)
            _state.update { it.copy(busy = false) }
        }
    }

    /**
     * Rebuilds the list of the packages and the active models out of the storage and
     * out of the setting.
     */
    private suspend fun publish(manifests: List<ModelPackageManifest>) {
        val installed = withContext(ioDispatcher) { gateway.installed() }
        val options = withContext(ioDispatcher) { optionStore.options() }
        _state.update { current ->
            current.copy(
                packages = buildPackages(manifests, installed),
                activeModels = activeModelsOf(options),
            )
        }
    }

    /**
     * The packages of the screen: the packages of the catalog and the packages that
     * are installed, without a duplicate.
     */
    private fun buildPackages(
        manifests: List<ModelPackageManifest>,
        installed: List<ModelPackage>,
    ): List<CatalogPackage> {
        val all = LinkedHashMap<String, ModelPackageManifest>()
        manifests.forEach { all[cardKeyOf(it)] = it }
        installed.forEach { all.putIfAbsent(cardKeyOf(it.manifest), it.manifest) }
        val installedKeys = installed.map { cardKeyOf(it.manifest) }.toSet()
        return all.map { (key, manifest) -> CatalogPackage(manifest, key in installedKeys) }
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

    /** Puts a message of failure into the state. */
    private fun fail(message: String) {
        _state.update { it.copy(busy = false, errorMessage = message) }
    }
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