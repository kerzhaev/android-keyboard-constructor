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
import org.futo.inputmethod.latin.engine.ModelPackageManifest
import org.futo.inputmethod.latin.engine.models.ModelPackage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests of the model of the screen of the catalog of the model packages.
 *
 * The tests run on a plain JVM: the storage of the packages, the setting of the
 * model options and the catalog are fakes, so that no Android class is needed.
 */
class CatalogViewModelTest {

    private fun manifestOf(name: String, version: Int = 1): ModelPackageManifest =
        ModelPackageManifest(
            name = name,
            version = version,
            url = "https://example.org/models/" + name + ".gguf",
            sha256 = "0".repeat(64),
            size = 1024L,
            license = "MIT",
            author = "someone",
            languages = listOf("en"),
            features = listOf("base_v1"),
            tokenizer = "SentencePiece",
        )

    private fun packageOf(manifest: ModelPackageManifest): ModelPackage = ModelPackage(
        manifest = manifest,
        payloadPath = "/tmp/" + manifest.name + ".gguf",
        installed = true,
    )

    private fun modelOf(
        gateway: FakeGateway,
        optionStore: FakeOptionStore,
        catalog: List<ModelPackageManifest> = emptyList(),
    ): CatalogViewModel = CatalogViewModel(
        gateway = gateway,
        optionStore = optionStore,
        scope = CoroutineScope(Dispatchers.Unconfined),
        catalogProvider = FakeCatalogProvider(catalog),
        manifestFetcher = FakeManifestFetcher(),
        ioDispatcher = Dispatchers.Unconfined,
    )

    @Test
    fun theStateIsBuiltFromTheGateway() {
        val manifest = manifestOf("ml4_q6_k-en")
        val gateway = FakeGateway(mutableListOf(packageOf(manifest)))
        val optionStore = FakeOptionStore(setOf("en:ml4_q6_k-en"))

        val model = modelOf(gateway, optionStore, catalog = listOf(manifest))
        val state = model.state.value

        assertEquals(1, state.packages.size)
        assertEquals("ml4_q6_k-en", state.packages[0].manifest.name)
        assertEquals("ml4_q6_k-en@1", state.packages[0].key)
        assertTrue(state.packages[0].installed)
        assertEquals(1024L, state.packages[0].sizeBytes)
        assertEquals("MIT", state.packages[0].license)
        assertEquals(listOf("en"), state.packages[0].languages)
        assertEquals("ml4_q6_k-en", state.activeModels["en"])
        assertFalse(state.busy)
        assertNull(state.errorMessage)
    }

    @Test
    fun theProgressOfTheDownloadReachesTheState() {
        val manifest = manifestOf("ml4_q6_k-en")
        val gateway = FakeGateway()

        val model = modelOf(gateway, FakeOptionStore())
        model.install(manifest)

        val progress = model.state.value.progress["ml4_q6_k-en@1"]
        assertNotNull(progress)
        assertEquals(512L, progress!!.downloadedBytes)
        assertEquals(1024L, progress.totalBytes)
        assertEquals(1, gateway.installCalls)
        assertEquals(manifest.url, gateway.installedUrl)
        assertFalse(model.state.value.busy)
    }

    @Test
    fun theErrorOfAFailedInstallReachesTheState() {
        val gateway = FakeGateway()
        gateway.installResult = ModelInstallResult(
            installed = false,
            message = "the keyboard works offline, the network is switched off",
        )

        val model = modelOf(gateway, FakeOptionStore())
        model.install(manifestOf("ml4_q6_k-en"))

        assertEquals(
            "the keyboard works offline, the network is switched off",
            model.state.value.errorMessage,
        )
        assertFalse(model.state.value.busy)
    }

    @Test
    fun theActivationReplacesTheValueOfTheLanguage() {
        val optionStore = FakeOptionStore(setOf("en:old_model", "fr:other_model"))

        val model = modelOf(FakeGateway(), optionStore)
        model.activate("en", manifestOf("ml4_q6_k-en"))

        val written = optionStore.written
        assertNotNull(written)
        assertEquals(setOf("en:ml4_q6_k-en", "fr:other_model"), written)
        assertEquals(1, written!!.count { it.startsWith("en:") })
        assertEquals("ml4_q6_k-en", model.state.value.activeModels["en"])
        assertEquals("other_model", model.state.value.activeModels["fr"])
    }

    @Test
    fun theActivationKeepsOneValuePerLanguage() {
        val optionStore = FakeOptionStore(setOf("en:first", "en:second", "de:third"))

        val model = modelOf(FakeGateway(), optionStore)
        model.activate("en", manifestOf("ml4_q6_k-en"))

        val written = optionStore.written!!
        assertEquals(1, written.count { it.startsWith("en:") })
        assertTrue(written.contains("en:ml4_q6_k-en"))
        assertTrue(written.contains("de:third"))
    }

    @Test
    fun theDeleteGoesThroughTheGateway() {
        val manifest = manifestOf("ml4_q6_k-en")
        val gateway = FakeGateway(mutableListOf(packageOf(manifest)))

        val model = modelOf(gateway, FakeOptionStore(), catalog = listOf(manifest))
        model.delete("ml4_q6_k-en@1")

        assertEquals(listOf("ml4_q6_k-en@1"), gateway.deletedKeys)
        assertFalse(model.state.value.packages[0].installed)
        assertFalse(model.state.value.busy)
    }

    @Test
    fun theSourceAndTheUrlOfTheUserAreInTheState() {
        val model = modelOf(FakeGateway(), FakeOptionStore())

        model.setCustomUrl("https://example.org/manifest.json")
        model.setSource(CatalogSource.CUSTOM_URL)

        assertEquals(CatalogSource.CUSTOM_URL, model.state.value.source)
        assertEquals("https://example.org/manifest.json", model.state.value.customUrl)
    }

    /**
     * The storage of the packages: nothing is downloaded and nothing is deleted.
     */
    private class FakeGateway(
        private val packages: MutableList<ModelPackage> = mutableListOf(),
    ) : ModelPackageGateway {

        var installResult: ModelInstallResult = ModelInstallResult(installed = true)
        var installCalls: Int = 0
        var installedUrl: String? = null
        val deletedKeys: MutableList<String> = mutableListOf()

        override fun packageKey(manifest: ModelPackageManifest): String =
            manifest.name + "@" + manifest.version

        override suspend fun install(
            manifest: ModelPackageManifest,
            url: String,
            progress: (Long, Long) -> Unit,
        ): ModelInstallResult {
            installCalls++
            installedUrl = url
            progress(512L, 1024L)
            if (installResult.installed) {
                packages.add(
                    ModelPackage(
                        manifest = manifest,
                        payloadPath = "/tmp/" + manifest.name + ".gguf",
                        installed = true,
                    )
                )
            }
            return installResult
        }

        override fun installed(): List<ModelPackage> = packages.toList()

        override fun delete(key: String): Boolean {
            deletedKeys.add(key)
            return packages.removeAll { packageKey(it.manifest) == key }
        }
    }

    /**
     * The setting of the model options.
     */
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

    /**
     * The catalog that is built into the application.
     */
    private class FakeCatalogProvider(
        private val packages: List<ModelPackageManifest>,
    ) : ModelCatalogProvider {
        override suspend fun catalog(): List<ModelPackageManifest> = packages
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
}
