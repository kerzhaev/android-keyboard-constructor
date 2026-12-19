/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */
package org.futo.inputmethod.latin.uix.settings.pages.modelmanager

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import org.futo.inputmethod.latin.BuildConfig
import org.futo.inputmethod.latin.engine.ModelPackageManifest
import org.futo.inputmethod.latin.engine.models.ModelPackage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The purpose of a package decides whether it may be assigned to a language.
 *
 * The refusal stands at three levels and every level has its own proof: the
 * interface does not offer the action, the activation refuses it and the resolver
 * never returns such a package. The version of the application decides at the
 * boundary of the use, and the built-in index is never dropped silently.
 *
 * The tests run on a plain JVM: the storage of the packages, the setting of the
 * model options and the catalog are fakes, so that no Android class is needed.
 */
class CatalogPurposeTest {

    // ---------------------------------------------------------------- helpers

    private fun manifestOf(
        name: String = "ml4_q6_k-en",
        version: Int = 1,
        features: List<String> = listOf("base_v1"),
        languages: List<String> = listOf("en"),
        minAppVersion: Int = 1,
    ): ModelPackageManifest = ModelPackageManifest(
        name = name,
        version = version,
        url = "https://example.org/models/" + name + ".gguf",
        sha256 = "0".repeat(64),
        size = 1024L,
        license = "MIT",
        author = "someone",
        languages = languages,
        features = features,
        tokenizer = "SentencePiece",
        minAppVersion = minAppVersion,
    )

    private fun packageOf(manifest: ModelPackageManifest): ModelPackage = ModelPackage(
        manifest = manifest,
        payloadPath = "/tmp/" + manifest.name + ".gguf",
        installed = true,
    )

    private fun modelOf(
        gateway: ModelPackageGateway = FakeGateway(),
        optionStore: ModelOptionStore = FakeOptionStore(),
        catalog: List<ModelPackageManifest> = emptyList(),
    ): CatalogViewModel = CatalogViewModel(
        gateway = gateway,
        optionStore = optionStore,
        scope = CoroutineScope(Dispatchers.Unconfined),
        catalogProvider = FakeCatalogProvider(catalog),
        manifestFetcher = FakeManifestFetcher(),
        ioDispatcher = Dispatchers.Unconfined,
        activationScope = CoroutineScope(Job() + Dispatchers.Unconfined),
    )

    // ------------------------------------------------------- the interface

    /**
     * The interface does not offer the action: a package of the speech has no
     * button that assigns it to a language.
     */
    @Test
    fun theInterfaceDoesNotOfferTheAssignmentOfAPackageOfTheSpeech() {
        val speech = manifestOf(features = listOf("asr_v1"))

        assertTrue(
            "the button of the assignment must not be offered",
            activationLanguagesOf(speech).isEmpty(),
        )
    }

    @Test
    fun theInterfaceOffersTheAssignmentOfAPackageOfTheLanguageModel() {
        val keyboard = manifestOf(features = listOf("base_v1"))

        assertEquals(listOf("en"), activationLanguagesOf(keyboard))
    }

    @Test
    fun theInterfaceOffersNothingForAPackageOfAnUndefinedOrContradictoryPurpose() {
        assertTrue(activationLanguagesOf(manifestOf(features = emptyList())).isEmpty())
        assertTrue(
            activationLanguagesOf(
                manifestOf(features = listOf("base_v1", "asr_v1"))
            ).isEmpty()
        )
    }

    /**
     * The name of a package decides nothing: two packages of different purposes
     * may carry the same name, and only the purpose tells them apart.
     */
    @Test
    fun theNameOfThePackageDecidesNothingAboutTheButton() {
        val speech = manifestOf(name = "whisper", features = listOf("asr_v1"))
        val keyboard = manifestOf(name = "whisper", features = listOf("base_v1"))

        assertTrue(activationLanguagesOf(speech).isEmpty())
        assertEquals(listOf("en"), activationLanguagesOf(keyboard))
    }

    // ------------------------------------------------------- the activation

    @Test
    fun theActivationOfAPackageOfTheSpeechFails() {
        val speech = manifestOf(features = listOf("asr_v1"))
        val gateway = FakeGateway(mutableListOf(packageOf(speech)))
        val optionStore = FakeOptionStore()

        val model = modelOf(gateway, optionStore)
        model.activate("en", speech)

        assertNull("nothing must be written", optionStore.written)
        val error = model.state.value.errorMessage
        assertNotNull("the refusal must be reported", error)
        assertTrue(error!!.contains("asr_v1") || error.contains("ASR"))
        assertTrue(model.state.value.activeModels.isEmpty())
    }

    @Test
    fun theActivationOfAPackageOfTheLanguageModelSucceeds() {
        val keyboard = manifestOf(features = listOf("base_v1"))
        val gateway = FakeGateway(mutableListOf(packageOf(keyboard)))
        val optionStore = FakeOptionStore()

        val model = modelOf(gateway, optionStore)
        model.activate("en", keyboard)

        assertEquals(setOf("en:ml4_q6_k-en"), optionStore.written)
        assertNull(model.state.value.errorMessage)
        assertEquals("ml4_q6_k-en", model.state.value.activeModels["en"])
    }

    // ---------------------------------------------------------- the version

    @Test
    fun theActivationOfAPackageThatNeedsANewerVersionIsRefused() {
        val manifest = manifestOf(minAppVersion = BuildConfig.VERSION_CODE + 1)
        val gateway = FakeGateway(mutableListOf(packageOf(manifest)))
        val optionStore = FakeOptionStore()

        val model = modelOf(gateway, optionStore)
        model.activate("en", manifest)

        assertNull("nothing must be written", optionStore.written)
        val error = model.state.value.errorMessage
        assertNotNull("the refusal must be reported", error)
        assertTrue(error!!.contains("newer version of the application"))
    }

    @Test
    fun theInstallOfAPackageThatNeedsANewerVersionIsRefused() {
        val manifest = manifestOf(minAppVersion = BuildConfig.VERSION_CODE + 1)
        val gateway = FakeGateway()

        val model = modelOf(gateway, FakeOptionStore())
        model.install(manifest)

        assertEquals("the package must not be downloaded", 0, gateway.installCalls)
        val error = model.state.value.errorMessage
        assertNotNull("the refusal must be reported", error)
        assertTrue(error!!.contains("newer version of the application"))
    }

    @Test
    fun theInterfaceOffersNothingForAPackageThatNeedsANewerVersion() {
        val manifest = manifestOf(minAppVersion = BuildConfig.VERSION_CODE + 1)

        assertTrue(activationLanguagesOf(manifest).isEmpty())
    }

    // ------------------------------------------------ the built-in index

    /**
     * The built-in index is checked strictly: a broken element is refused as a
     * whole, it is never dropped silently.
     */
    @Test
    fun theBuiltInIndexIsCheckedStrictlyAndNoElementIsDropped() {
        val failure = runCatching { parseCatalog(BROKEN_INDEX) }.exceptionOrNull()

        assertTrue("the broken index must be refused", failure is IllegalArgumentException)
        assertTrue(failure!!.message!!.contains("element[0]"))

        // A valid index keeps every one of its elements.
        assertEquals(2, parseCatalog(VALID_INDEX).size)
    }

    /**
     * A broken built-in index is shown to the user: it is not an empty catalog that
     * looks like a catalog without a package.
     */
    @Test
    fun aBrokenBuiltInIndexIsShownAsAnError() {
        val model = CatalogViewModel(
            gateway = FakeGateway(),
            optionStore = FakeOptionStore(),
            scope = CoroutineScope(Dispatchers.Unconfined),
            catalogProvider = object : ModelCatalogProvider {
                override suspend fun catalog(): List<ModelPackageManifest> =
                    throw IllegalArgumentException(
                        "the built-in index of the model packages is broken: element[0]"
                    )
            },
            ioDispatcher = Dispatchers.Unconfined,
            activationScope = CoroutineScope(Job() + Dispatchers.Unconfined),
        )

        val error = model.state.value.errorMessage
        assertNotNull("the error must be shown", error)
        assertTrue(error!!.contains("the built-in index of the model packages is broken"))
        assertTrue(model.state.value.packages.isEmpty())
    }

    // ------------------------------------------------------------------ the fakes

    /** The storage of the packages: nothing is downloaded and nothing is deleted. */
    private class FakeGateway(
        private val packages: MutableList<ModelPackage> = mutableListOf(),
    ) : ModelPackageGateway {

        var installCalls: Int = 0

        override fun packageKey(manifest: ModelPackageManifest): String =
            manifest.name + "@" + manifest.version

        override suspend fun install(
            manifest: ModelPackageManifest,
            url: String,
            progress: (Long, Long) -> Unit,
        ): ModelInstallResult {
            installCalls++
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
            packages.removeAll { packageKey(it.manifest) == key }
    }

    /** The setting of the model options. */
    private class FakeOptionStore(
        private var values: Set<String> = setOf(),
    ) : ModelOptionStore {

        var written: Set<String>? = null

        override suspend fun options(): Set<String> = values

        override suspend fun setOptions(options: Set<String>) {
            values = options
            written = options
        }
    }

    /** The catalog that is built into the application. */
    private class FakeCatalogProvider(
        private val packages: List<ModelPackageManifest>,
    ) : ModelCatalogProvider {
        override suspend fun catalog(): List<ModelPackageManifest> = packages
    }

    /** The manifest that the url of the user points to. */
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

    private companion object {

        /** The checksum of a manifest of the test. */
        const val SHA256 = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"

        /**
         * A built-in index with a broken element: the checksum is too short.
         */
        val BROKEN_INDEX = """{"packages":[{"name":"ml4_q6_k-en","version":1,"url":"https://example.org/models/ml4_q6_k-en.gguf","sha256":"abc","size":1024,"license":"MIT","author":"someone","languages":["en"],"features":["base_v1"],"tokenizer":"SentencePiece"}]}"""

        /**
         * A built-in index with two valid elements of different purposes.
         */
        val VALID_INDEX = """{"packages":[{"name":"ml4_q6_k-en","version":1,"url":"https://example.org/models/ml4_q6_k-en.gguf","sha256":"$SHA256","size":1024,"license":"MIT","author":"someone","languages":["en"],"features":["base_v1"],"tokenizer":"SentencePiece"},{"name":"whisper","version":1,"url":"https://example.org/models/whisper.gguf","sha256":"$SHA256","size":2048,"license":"MIT","author":"someone","languages":["en"],"features":["asr_v1"],"tokenizer":"Whisper"}]}"""
    }
}
