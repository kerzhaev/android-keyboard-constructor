/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.constructor

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import org.futo.inputmethod.latin.BuildConfig
import org.futo.inputmethod.latin.R
import org.futo.inputmethod.latin.engine.BuiltInCatalogIndex
import org.futo.inputmethod.latin.engine.ModelPackageManifest
import org.futo.inputmethod.latin.engine.ModelPackagePurpose
import org.futo.inputmethod.latin.engine.models.ModelDownloadRequest
import org.futo.inputmethod.latin.engine.models.ModelDownloadResponse
import org.futo.inputmethod.latin.engine.models.ModelPackage
import org.futo.inputmethod.latin.engine.models.ModelPackageDownloader
import org.futo.inputmethod.latin.engine.models.ModelPackageLogger
import org.futo.inputmethod.latin.engine.models.ModelPackageTransport
import org.futo.inputmethod.latin.network.OfflineOnlyNetworkPolicy
import org.futo.inputmethod.latin.uix.settings.pages.modelmanager.CatalogSource
import org.futo.inputmethod.latin.uix.settings.pages.modelmanager.CatalogViewModel
import org.futo.inputmethod.latin.uix.settings.pages.modelmanager.DeviceModel
import org.futo.inputmethod.latin.uix.settings.pages.modelmanager.DeviceModelKind
import org.futo.inputmethod.latin.uix.settings.pages.modelmanager.DeviceModelProvider
import org.futo.inputmethod.latin.uix.settings.pages.modelmanager.DeviceModelState
import org.futo.inputmethod.latin.uix.settings.pages.modelmanager.DownloaderModelPackageGateway
import org.futo.inputmethod.latin.uix.settings.pages.modelmanager.ModelCatalogProvider
import org.futo.inputmethod.latin.uix.settings.pages.modelmanager.ModelInstallResult
import org.futo.inputmethod.latin.uix.settings.pages.modelmanager.ModelManifestFetcher
import org.futo.inputmethod.latin.uix.settings.pages.modelmanager.ModelOptionStore
import org.futo.inputmethod.latin.uix.settings.pages.modelmanager.ModelPackageGateway
import org.futo.inputmethod.latin.uix.settings.pages.modelmanager.UrlModelManifestFetcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream

/**
 * The manager of the models has three views: the models that the device holds, the
 * catalog of the models that the user can install, and the own sources of the user.
 *
 * The tests prove the rules of the wave 21:
 *
 *  - the library and the catalog are two different views, never one list;
 *  - the purpose of the package decides in which list a model may appear;
 *  - the manager of the models makes no network request when it opens, when it lists
 *    the catalog, when it lists the library and when the view changes;
 *  - the empty catalog says that no model is verified yet, and names no language;
 *  - every text of the manager is a resource of the application.
 *
 * The tests run on a plain JVM: the storage of the packages, the setting of the
 * model options, the catalog and the models of the device are fakes, and the
 * transport of the downloader counts the requests instead of touching the network.
 */
class CatalogViewsTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    // ===================================================================================
    // The two views: the library and the catalog are never one list.
    // ===================================================================================

    /**
     * The catalog does not offer the installation of a model that is already
     * installed: the library holds it.
     */
    @Test
    fun theCatalogDoesNotOfferAModelThatIsAlreadyInstalled() {
        val manifest = manifestOf("ml4_q6_k-en")
        val gateway = FakeGateway(mutableListOf(packageOf(manifest)))

        val state = modelOf(gateway, FakeOptionStore(), catalog = listOf(manifest)).state.value

        assertTrue(
            "the catalog must not offer the model that is on the device",
            state.catalogPackages.isEmpty(),
        )
        assertEquals(1, state.libraryPackages.size)
        assertEquals("ml4_q6_k-en", state.libraryPackages[0].name)
        assertTrue(state.libraryPackages[0].installed)
    }

    /**
     * The library does not show a model of the catalog that is not on the device.
     */
    @Test
    fun theLibraryDoesNotShowAModelOfTheCatalogThatIsNotOnTheDevice() {
        val manifest = manifestOf("ml4_q6_k-en")
        val gateway = FakeGateway()

        val state = modelOf(gateway, FakeOptionStore(), catalog = listOf(manifest)).state.value

        assertEquals(1, state.catalogPackages.size)
        assertEquals("ml4_q6_k-en", state.catalogPackages[0].name)
        assertTrue(
            "the library must not show a model that is not on the device",
            state.libraryModels.isEmpty(),
        )
    }

    // ===================================================================================
    // The purpose decides in which list a model may appear.
    // ===================================================================================

    /**
     * The models of the two purposes are listed apart in the library: a model of the
     * speech never appears among the models of the suggestions.
     */
    @Test
    fun theLibrarySeparatesTheModelsOfTheSuggestionsFromTheModelsOfTheSpeech() {
        val keyboard = manifestOf("ml4_q6_k-en", features = listOf("base_v1"))
        val speech = manifestOf("whisper", features = listOf("asr_v1"))
        val gateway = FakeGateway(mutableListOf(packageOf(keyboard), packageOf(speech)))
        val device = FakeDeviceModelProvider(
            listOf(
                DeviceModel(
                    name = "ml4_q6_k",
                    purpose = ModelPackagePurpose.KEYBOARD_LM,
                    kind = DeviceModelKind.BUILT_IN,
                    state = DeviceModelState.INSTALLED,
                ),
                DeviceModel(
                    name = "the voice model of the upstream",
                    purpose = ModelPackagePurpose.ASR,
                    kind = DeviceModelKind.VOICE,
                    state = DeviceModelState.INSTALLED,
                ),
            ),
        )

        val state = modelOf(gateway, FakeOptionStore(), deviceModels = device).state.value

        assertTrue(
            "a model of the speech appears among the models of the suggestions",
            state.librarySuggestions.none { it.purpose == ModelPackagePurpose.ASR },
        )
        assertTrue(
            "a model of the suggestions appears among the models of the speech",
            state.librarySpeech.none { it.purpose == ModelPackagePurpose.KEYBOARD_LM },
        )
        assertTrue(state.librarySuggestions.any { it.name == "ml4_q6_k-en" })
        assertTrue(state.librarySuggestions.any { it.name == "ml4_q6_k" })
        assertTrue(state.librarySpeech.any { it.name == "whisper" })
        assertTrue(state.librarySpeech.any { it.name == "the voice model of the upstream" })
    }

    /**
     * The models of the two purposes are listed apart in the catalog too.
     */
    @Test
    fun theCatalogSeparatesTheModelsOfTheSuggestionsFromTheModelsOfTheSpeech() {
        val keyboard = manifestOf("ml4_q6_k-en", features = listOf("base_v1"))
        val speech = manifestOf("whisper", features = listOf("asr_v1"))

        val state = modelOf(
            FakeGateway(),
            FakeOptionStore(),
            catalog = listOf(keyboard, speech),
        ).state.value

        assertEquals(1, state.catalogSuggestions.size)
        assertEquals(1, state.catalogSpeech.size)
        assertEquals("ml4_q6_k-en", state.catalogSuggestions[0].name)
        assertEquals("whisper", state.catalogSpeech[0].name)
    }

    /**
     * A package whose purpose is not defined may appear in neither of the two lists:
     * the purpose decides in which list a model may appear.
     */
    @Test
    fun aPackageWithoutAPurposeAppearsInNoList() {
        val undefined = manifestOf("mystery", features = listOf("something_else"))

        val state = modelOf(
            FakeGateway(),
            FakeOptionStore(),
            catalog = listOf(undefined),
        ).state.value

        assertTrue(state.catalogPackages.isEmpty())
    }

    // ===================================================================================
    // The state of every model of the library.
    // ===================================================================================

    /**
     * Every model of the library shows its state: used, installed or not used.
     */
    @Test
    fun theStateOfEveryModelOfTheLibraryIsShown() {
        val used = manifestOf("ml4_q6_k-en")
        val idle = manifestOf("other_model")
        val tooNew = manifestOf("new_model", minAppVersion = BuildConfig.VERSION_CODE + 1)
        val gateway = FakeGateway(
            mutableListOf(packageOf(used), packageOf(idle), packageOf(tooNew)),
        )
        val optionStore = FakeOptionStore(setOf("en:ml4_q6_k-en"))

        val state = modelOf(gateway, optionStore).state.value

        val states = state.libraryModels.associate { model -> model.name to model.state }
        assertEquals(DeviceModelState.USED, states["ml4_q6_k-en"])
        assertEquals(DeviceModelState.INSTALLED, states["other_model"])
        assertEquals(DeviceModelState.NOT_USED, states["new_model"])
    }

    // ===================================================================================
    // The privacy of the manager of the models.
    // ===================================================================================

    /**
     * The opening of the manager, the listing of the catalog, the listing of the
     * library, the reading of the information of a model and the change of the view
     * make NO network request: the count of the calls of the transport stays at zero.
     *
     * The manager is built with the real downloader and the real reader of the
     * manifest of the user, and the built in index of the product is the one that is
     * read: a request of the network would be counted by the transport.
     */
    @Test
    fun theManagerOfTheModelsMakesNoNetworkRequest() {
        val transport = RecordingTransport()
        val model = managerWithTheRealDownloader(transport)

        // The catalog is read: the built in index of the product.
        assertEquals(0, transport.requestCount())
        // The library is read.
        assertTrue(model.state.value.libraryModels.isEmpty())
        assertEquals(0, transport.requestCount())
        // The view changes: the own source of the user, and the built in catalog.
        model.setSource(CatalogSource.CUSTOM_URL)
        assertEquals(0, transport.requestCount())
        model.setSource(CatalogSource.BUILT_IN)
        assertEquals(0, transport.requestCount())
        // The information of a model is read.
        model.state.value.catalogPackages.forEach { pkg -> pkg.manifest }
        model.state.value.libraryModels.forEach { deviceModel -> deviceModel.manifest }
        assertEquals(0, transport.requestCount())
    }

    /**
     * The download happens only after an explicit action of the user: the manager
     * never checks the updates of the models by itself, and it never downloads a new
     * version without being asked.
     */
    @Test
    fun theManagerOfTheModelsDownloadsNothingWithoutAnActionOfTheUser() {
        val transport = RecordingTransport()
        val model = managerWithTheRealDownloader(transport)

        assertEquals(0, transport.requestCount())
        // The catalog holds the models of the built in index: the catalog names the
        // address of a model, and yet NOTHING was downloaded. The reading of the index
        // is not a download.
        assertTrue(
            "the catalog must hold the model of the built in index",
            model.state.value.catalogPackages.isNotEmpty(),
        )
        assertEquals(0, transport.requestCount())
    }

    // ===================================================================================
    // The empty catalog speaks the truth.
    // ===================================================================================

    /**
     * The empty catalog says that there is no verified model yet, and that the models
     * of the device and the own source are available. It does not say that the catalog
     * is broken.
     */
    @Test
    fun theEmptyCatalogSaysThatNoModelIsVerifiedYet() {
        val state = modelOf(FakeGateway(), FakeOptionStore(), catalog = emptyList()).state.value

        val empty = state.emptyCatalogMessage
        assertNotNull("the empty catalog must say something", empty)
        assertEquals(R.string.catalog_empty_verified, empty!!.resource)

        val text = resourceValueOf("catalog_empty_verified")
        assertTrue(
            "the message of the empty catalog does not say that no model is verified yet: " + text,
            text.contains("verified"),
        )
        assertTrue(
            "the message of the empty catalog does not offer the own source: " + text,
            text.contains("own source"),
        )
        assertFalse(
            "the message of the empty catalog says that the catalog is broken: " + text,
            text.contains("broken"),
        )
    }

    /**
     * The message of the empty catalog speaks about the catalog itself and names no
     * language: the built in index holds no element at all, so no language was ever
     * looked at.
     *
     * The second sentence of the message stays: the models of the device and the own
     * source are available.
     */
    @Test
    fun theMessageOfTheEmptyCatalogNamesNoLanguage() {
        val text = resourceValueOf("catalog_empty_verified")

        assertFalse(
            "the message of the empty catalog names a language, but the built in index holds no element at all: " + text,
            text.lowercase().contains("language"),
        )
        assertTrue(
            "the message of the empty catalog does not speak about the catalog itself: " + text,
            text.contains("catalog"),
        )
        assertTrue(
            "the message of the empty catalog does not offer the models of the device and the own source: " + text,
            text.contains("The models of the device and your own source are available."),
        )
    }

    /**
     * The catalog of the own source of the user says that it holds no package: the
     * message of the built in index is not shown for the source of the user.
     */
    @Test
    fun theOwnSourceSaysThatItHoldsNoPackage() {
        val model = modelOf(FakeGateway(), FakeOptionStore(), catalog = emptyList())
        model.setSource(CatalogSource.CUSTOM_URL)

        val empty = model.state.value.emptyCatalogMessage
        assertNotNull(empty)
        assertEquals(R.string.catalog_empty, empty!!.resource)
    }

    // ===================================================================================
    // The texts of the manager are resources of the application.
    // ===================================================================================

    /**
     * The texts that the manager shows are resources of the application: none of them
     * is a literal of the files of the manager.
     */
    @Test
    fun theTextsOfTheManagerAreResourcesOfTheApplication() {
        for (file in FILES_OF_THE_MANAGER) {
            val code = codeOf(file)
            for (text in OLD_TEXTS) {
                assertFalse(
                    "the text \"" + text + "\" is still a literal of " + file,
                    code.contains(text),
                )
            }
        }
        for (name in NAMES_OF_THE_RESOURCES) {
            assertTrue(
                "the resource " + name + " is not a resource of the application",
                resourceValueOf(name).isNotEmpty(),
            )
        }
    }

    // ===================================================================================
    // The helpers of the tests.
    // ===================================================================================

    /**
     * The manifest of a package of the test.
     */
    private fun manifestOf(
        name: String,
        version: Int = 1,
        features: List<String> = listOf("base_v1"),
        minAppVersion: Int = 1,
    ): ModelPackageManifest = ModelPackageManifest(
        name = name,
        version = version,
        url = "https://example.org/models/" + name + ".gguf",
        sha256 = "0".repeat(64),
        size = 1024L,
        license = "MIT",
        author = "someone",
        languages = listOf("en"),
        features = features,
        tokenizer = "SentencePiece",
        minAppVersion = minAppVersion,
    )

    /**
     * A package that is installed in the private storage of the test.
     */
    private fun packageOf(manifest: ModelPackageManifest): ModelPackage = ModelPackage(
        manifest = manifest,
        payloadPath = "/tmp/" + manifest.name + ".gguf",
        installed = true,
    )

    /**
     * The model of the screen, built with the fakes of the test.
     */
    private fun modelOf(
        gateway: ModelPackageGateway,
        optionStore: ModelOptionStore,
        catalog: List<ModelPackageManifest> = emptyList(),
        deviceModels: DeviceModelProvider = FakeDeviceModelProvider(emptyList()),
    ): CatalogViewModel = CatalogViewModel(
        gateway = gateway,
        optionStore = optionStore,
        scope = CoroutineScope(Dispatchers.Unconfined),
        catalogProvider = FakeCatalogProvider(catalog),
        manifestFetcher = FakeManifestFetcher(),
        deviceModels = deviceModels,
        ioDispatcher = Dispatchers.Unconfined,
        activationScope = CoroutineScope(Job() + Dispatchers.Unconfined),
    )

    /**
     * The manager of the models, built with the real downloader of the product and
     * with the real reader of the manifest of the user. The transport of the test
     * counts the requests: the network is never touched.
     */
    private fun managerWithTheRealDownloader(transport: RecordingTransport): CatalogViewModel {
        val root = temporaryFolder.newFolder("model-packages")
        val downloader = ModelPackageDownloader(root, transport, ModelPackageLogger.NONE)
        return CatalogViewModel(
            gateway = DownloaderModelPackageGateway(downloader),
            optionStore = FakeOptionStore(),
            scope = CoroutineScope(Dispatchers.Unconfined),
            catalogProvider = BuiltInIndexProvider(),
            manifestFetcher = UrlModelManifestFetcher(
                transport = transport,
                policy = OfflineOnlyNetworkPolicy { false },
            ),
            deviceModels = FakeDeviceModelProvider(emptyList()),
            ioDispatcher = Dispatchers.Unconfined,
            activationScope = CoroutineScope(Job() + Dispatchers.Unconfined),
        )
    }

    /**
     * The code of a file of the manager: the comments are stripped, because a comment
     * is not a text of the screen.
     *
     * The comments are removed by a scan that knows the strings of the code: a url
     * that holds two slashes is not a comment.
     */
    private fun codeOf(file: String): String {
        val source = File(repoRoot(), DIRECTORY + "/" + file).readText()
        val out = StringBuilder()
        var index = 0
        var inString = false
        while (index < source.length) {
            val character = source[index]
            if (inString) {
                out.append(character)
                if (character == '\\') {
                    if (index + 1 < source.length) {
                        out.append(source[index + 1])
                    }
                    index += 2
                    continue
                }
                if (character == '"') {
                    inString = false
                }
                index++
                continue
            }
            if (character == '"') {
                inString = true
                out.append(character)
                index++
                continue
            }
            if (character == '/' && index + 1 < source.length && source[index + 1] == '*') {
                val end = source.indexOf("*/", index + 2)
                index = if (end < 0) source.length else end + 2
                out.append(' ')
                continue
            }
            if (character == '/' && index + 1 < source.length && source[index + 1] == '/') {
                val end = source.indexOf('\n', index)
                index = if (end < 0) source.length else end
                out.append(' ')
                continue
            }
            out.append(character)
            index++
        }
        return out.toString()
    }

    /**
     * The value of a string resource of the application, read from the file of the
     * resources of the repository.
     */
    private fun resourceValueOf(name: String): String {
        val file = File(repoRoot(), "java/res/values/strings.xml")
        val pattern = Regex(
            "<string name=\"" + Regex.escape(name) + "\">(.*?)</string>",
            RegexOption.DOT_MATCHES_ALL,
        )
        val match = pattern.find(file.readText())
        assertNotNull("the resource " + name + " is not in the file of the resources", match)
        return match!!.groupValues[1]
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&amp;", "&")
    }

    /**
     * The root of the repository, the one the sources of the product live in.
     */
    private fun repoRoot(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            if (File(dir, "NOTICE").isFile && File(dir, DIRECTORY).isDirectory) {
                return dir
            }
            dir = dir.parentFile
        }
        throw AssertionError("the root of the repository was not found")
    }

    // ------------------------------------------------------------------ the fakes

    /**
     * The storage of the packages: nothing is downloaded and nothing is deleted.
     */
    private class FakeGateway(
        private val packages: MutableList<ModelPackage> = mutableListOf(),
    ) : ModelPackageGateway {

        override fun packageKey(manifest: ModelPackageManifest): String =
            manifest.name + "@" + manifest.version

        override suspend fun install(
            manifest: ModelPackageManifest,
            url: String,
            progress: (Long, Long) -> Unit,
        ): ModelInstallResult {
            packages.add(
                ModelPackage(
                    manifest = manifest,
                    payloadPath = "/tmp/" + manifest.name + ".gguf",
                    installed = true,
                )
            )
            return ModelInstallResult(installed = true)
        }

        override fun installed(): List<ModelPackage> = packages.toList()

        override fun delete(key: String): Boolean =
            packages.removeAll { pkg -> pkg.manifest.name + "@" + pkg.manifest.version == key }
    }

    /**
     * The setting of the model options.
     */
    private class FakeOptionStore(
        private var values: Set<String> = setOf(),
    ) : ModelOptionStore {

        override suspend fun options(): Set<String> = values

        override suspend fun setOptions(options: Set<String>) {
            values = options
        }
    }

    /**
     * The catalog of the current source.
     */
    private class FakeCatalogProvider(
        private val packages: List<ModelPackageManifest>,
    ) : ModelCatalogProvider {
        override suspend fun catalog(): List<ModelPackageManifest> = packages
    }

    /**
     * The models of the device that are not packages of the constructor.
     */
    private class FakeDeviceModelProvider(
        private val models: List<DeviceModel>,
    ) : DeviceModelProvider {
        override suspend fun models(): List<DeviceModel> = models
    }

    /**
     * The manifest that the url of the user points to.
     */
    private class FakeManifestFetcher : ModelManifestFetcher {
        override suspend fun fetch(url: String): ModelPackageManifest =
            ModelPackageManifest(
                name = "ml4_q6_k-en",
                version = 1,
                url = url,
                sha256 = "0".repeat(64),
                size = 1024L,
                license = "MIT",
                author = "someone",
                languages = listOf("en"),
                features = listOf("base_v1"),
                tokenizer = "SentencePiece",
            )
    }

    /**
     * The catalog that is built into the application: the file of the product is
     * read, exactly as the product reads it.
     */
    private class BuiltInIndexProvider : ModelCatalogProvider {
        override suspend fun catalog(): List<ModelPackageManifest> {
            val file = File(repoRootOfTheTest(), "java/assets/model-catalog.json")
            return BuiltInCatalogIndex.manifests(file.readText())
        }
    }

    /**
     * A transport that counts the requests and never touches the network.
     */
    private class RecordingTransport : ModelPackageTransport {

        private val lock = Object()
        private val received: MutableList<ModelDownloadRequest> = ArrayList()

        /** The number of the requests that the transport received. */
        fun requestCount(): Int = synchronized(lock) { received.size }

        override fun open(request: ModelDownloadRequest): ModelDownloadResponse {
            synchronized(lock) { received.add(request) }
            return object : ModelDownloadResponse {
                override val statusCode: Int = 200
                override val contentLength: Long? = 0L
                override val contentRangeStart: Long? = null
                override val totalLength: Long? = 0L

                override fun bodyStream(): InputStream = ByteArrayInputStream(ByteArray(0))

                override fun close() {
                    // Nothing to release.
                }
            }
        }
    }

    private companion object {

        /** The directory of the files of the manager. */
        const val DIRECTORY = "java/src/org/futo/inputmethod/latin/uix/settings/pages/modelmanager"

        /**
         * The files of the manager: the model of the screen, its state and the screen
         * itself.
         */
        val FILES_OF_THE_MANAGER = listOf(
            "CatalogViewModel.kt",
            "CatalogUiState.kt",
            "CatalogList.kt",
        )

        /**
         * The texts that the manager held as literals before the wave of the texts of
         * the screens. They are resources of the application now.
         */
        val OLD_TEXTS = listOf(
            "the catalog could not be read: ",
            "the package could not be installed",
            "could not be deleted",
            "the model could not be activated",
            "the url of the package is empty",
            "the manifest could not be read: ",
            "is not installed",
            "needs a newer version of the application",
            "has the purpose",
        )

        /**
         * The resources that hold the texts of the manager.
         */
        val NAMES_OF_THE_RESOURCES = listOf(
            "catalog_empty_verified",
            "catalog_refusal_package_is_not_installed",
            "catalog_refusal_package_needs_a_newer_version_of_the_application",
            "catalog_refusal_package_has_the_purpose",
            "catalog_error_the_catalog_could_not_be_read",
            "catalog_error_the_url_of_the_package_is_empty",
            "catalog_error_the_manifest_could_not_be_read",
            "catalog_error_the_package_could_not_be_installed",
            "catalog_error_the_package_could_not_be_deleted",
            "catalog_error_the_model_could_not_be_activated",
            "catalog_model_kind",
            "catalog_model_state",
            "catalog_package_domain",
        )

        /**
         * The root of the repository, for the readers that are not methods of the
         * test.
         */
        fun repoRootOfTheTest(): File {
            var dir: File? = File("").absoluteFile
            while (dir != null) {
                if (File(dir, "NOTICE").isFile &&
                    File(dir, "java/src/org/futo/inputmethod/latin/engine").isDirectory
                ) {
                    return dir
                }
                dir = dir.parentFile
            }
            throw AssertionError("the root of the repository was not found")
        }
    }
}
