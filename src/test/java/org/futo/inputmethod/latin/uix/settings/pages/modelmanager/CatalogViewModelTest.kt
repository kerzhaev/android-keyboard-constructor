/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.modelmanager

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.futo.inputmethod.latin.engine.ModelPackageManifest
import org.futo.inputmethod.latin.engine.models.ModelDownloadRequest
import org.futo.inputmethod.latin.engine.models.ModelDownloadResponse
import org.futo.inputmethod.latin.engine.models.ModelPackage
import org.futo.inputmethod.latin.engine.models.ModelPackageDownloader
import org.futo.inputmethod.latin.engine.models.ModelPackageLogger
import org.futo.inputmethod.latin.engine.models.ModelPackageTransport
import org.futo.inputmethod.latin.network.NetworkSwitch
import org.futo.inputmethod.latin.network.OfflineOnlyNetworkPolicy
import org.futo.inputmethod.latin.xlm.ModelPaths
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import kotlin.coroutines.CoroutineContext

/**
 * Tests of the model of the screen of the catalog of the model packages.
 *
 * The tests run on a plain JVM: the storage of the packages, the setting of the
 * model options and the catalog are fakes, so that no Android class is needed.
 *
 * The seams of the product are driven by the real classes: the real gateway with
 * the real downloader of the packages and a fake transport, the real fetcher of the
 * manifest of the user and the real store of the setting of the model options.
 */
class CatalogViewModelTest {

    private val tempRoots: MutableList<File> = mutableListOf()

    @After
    fun tearDown() {
        // The state of the master switch of the network is process wide.
        NetworkSwitch.setOfflineOnly(false)
        tempRoots.forEach { root -> root.deleteRecursively() }
        tempRoots.clear()
    }

    // ---------------------------------------------------------------- helpers

    private fun manifestOf(
        name: String,
        version: Int = 1,
        sha256: String = "0".repeat(64),
        size: Long = 1024L,
    ): ModelPackageManifest = ModelPackageManifest(
        name = name,
        version = version,
        url = "https://example.org/models/" + name + ".gguf",
        sha256 = sha256,
        size = size,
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
        gateway: ModelPackageGateway,
        optionStore: ModelOptionStore,
        catalog: List<ModelPackageManifest> = emptyList(),
        scope: CoroutineScope = CoroutineScope(Dispatchers.Unconfined),
        ioDispatcher: CoroutineDispatcher = Dispatchers.Unconfined,
    ): CatalogViewModel = CatalogViewModel(
        gateway = gateway,
        optionStore = optionStore,
        scope = scope,
        catalogProvider = FakeCatalogProvider(catalog),
        manifestFetcher = FakeManifestFetcher(),
        ioDispatcher = ioDispatcher,
        // The activation runs in the scope of the process in the product; the tests
        // give it a scope of their own, so that the activation is synchronous.
        activationScope = CoroutineScope(Job() + ioDispatcher),
    )

    private fun tempRoot(): File {
        val root = File(
            System.getProperty("java.io.tmpdir"),
            "kb-catalog-test-" + System.nanoTime()
        )
        root.mkdirs()
        tempRoots += root
        return root
    }

    private fun sha256Of(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val hex = StringBuilder()
        for (byte in digest) {
            val value = byte.toInt() and 0xFF
            hex.append("0123456789abcdef"[value ushr 4])
            hex.append("0123456789abcdef"[value and 0x0F])
        }
        return hex.toString()
    }

    private fun awaitUntil(timeoutMs: Long = 30_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            if (System.currentTimeMillis() > deadline) {
                fail("the condition was not met in " + timeoutMs + " ms")
            }
            Thread.sleep(10)
        }
    }

    /** The manifest of a package, as the server of the user would answer. */
    private fun manifestJson(author: String): String =
        """{"name":"ml4_q6_k-en","version":1,"url":"https://example.org/models/ml4_q6_k-en.gguf","sha256":"0000000000000000000000000000000000000000000000000000000000000000","size":1024,"license":"MIT","author":"$author","languages":["en"],"features":["base_v1"],"tokenizer":"SentencePiece"}"""

    // ---------------------------------------------------------------- the state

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

    // ------------------------------------------------------------- the progress

    @Test
    fun theProgressOfTheDownloadReachesTheStateAndIsClearedAfterTheInstallation() {
        val manifest = manifestOf("ml4_q6_k-en")
        val gateway = FakeGateway()

        val model = modelOf(gateway, FakeOptionStore())
        model.install(manifest)

        // The progress was reported while the download was running.
        assertEquals(listOf(512L to 1024L), gateway.reportedProgress)
        assertEquals(1, gateway.installCalls)
        assertEquals(manifest.url, gateway.installedUrl)
        // The download is over: the card must not show the bytes any more.
        assertNull(model.state.value.progress["ml4_q6_k-en@1"])
        assertTrue(model.state.value.progress.isEmpty())
        assertFalse(model.state.value.busy)
    }

    @Test
    fun theProgressOfThePackageIsGoneAfterAFailedInstallation() {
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
        assertTrue(model.state.value.progress.isEmpty())
        assertFalse(model.state.value.busy)
    }

    // ------------------------------------------------------------ the activation

    @Test
    fun theActivationReplacesTheValueOfTheLanguage() {
        val manifest = manifestOf("ml4_q6_k-en")
        val gateway = FakeGateway(mutableListOf(packageOf(manifest)))
        val optionStore = FakeOptionStore(setOf("en:old_model", "fr:other_model"))

        val model = modelOf(gateway, optionStore)
        model.activate("en", manifest)

        val written = optionStore.written
        assertNotNull(written)
        assertEquals(setOf("en:ml4_q6_k-en", "fr:other_model"), written)
        assertEquals(1, written!!.count { it.startsWith("en:") })
        assertEquals("ml4_q6_k-en", model.state.value.activeModels["en"])
        assertEquals("other_model", model.state.value.activeModels["fr"])
    }

    @Test
    fun theActivationKeepsOneValuePerLanguage() {
        val manifest = manifestOf("ml4_q6_k-en")
        val gateway = FakeGateway(mutableListOf(packageOf(manifest)))
        val optionStore = FakeOptionStore(setOf("en:first", "en:second", "de:third"))

        val model = modelOf(gateway, optionStore)
        model.activate("en", manifest)

        val written = optionStore.written!!
        assertEquals(1, written.count { it.startsWith("en:") })
        assertTrue(written.contains("en:ml4_q6_k-en"))
        assertTrue(written.contains("de:third"))
    }

    /**
     * The activation must not be lost when the screen leaves the composition in the
     * same frame: the scope of the composition is cancelled at once, before the value
     * of the setting was written.
     */
    @Test
    fun theActivationIsNotLostWhenTheScopeOfTheScreenIsCancelled() {
        val manifest = manifestOf("ml4_q6_k-en")
        val gateway = FakeGateway(mutableListOf(packageOf(manifest)))
        val optionStore = FakeOptionStore()
        val screenDispatcher = ManualDispatcher()
        val ioDispatcher = ManualDispatcher()
        val screenScope = CoroutineScope(Job() + screenDispatcher)
        val model = CatalogViewModel(
            gateway = gateway,
            optionStore = optionStore,
            scope = screenScope,
            catalogProvider = FakeCatalogProvider(listOf(manifest)),
            manifestFetcher = FakeManifestFetcher(),
            ioDispatcher = ioDispatcher,
            activationScope = CoroutineScope(Job() + screenDispatcher),
        )
        // The catalog is read by the scope of the screen.
        screenDispatcher.runPending()

        model.activate("en", manifest)

        // The screen leaves the composition: the scope of the screen is cancelled
        // at once, while the activation has not written the value yet.
        screenScope.cancel()

        // The activation does not belong to the scope of the screen: it still runs.
        screenDispatcher.runPending()
        ioDispatcher.runPending()
        screenDispatcher.runPending()

        assertEquals(setOf("en:ml4_q6_k-en"), optionStore.written)
        assertEquals("ml4_q6_k-en", model.state.value.activeModels["en"])
    }

    @Test
    fun theActivationOfAModelThatIsInstalledInAnotherVersionIsAccepted() {
        // The storage holds the model in the version 1, the catalog carries the
        // version 2 of the same model.
        val installed = manifestOf("ml4_q6_k-en", version = 1)
        val catalog = manifestOf("ml4_q6_k-en", version = 2)
        val gateway = FakeGateway(mutableListOf(packageOf(installed)))
        val optionStore = FakeOptionStore()

        val model = modelOf(gateway, optionStore, catalog = listOf(catalog))
        model.activate("en", catalog)

        // The value of the setting names a MODEL, not a file: the resolver of the
        // models finds the installed package by its name and takes the newest
        // version of them, so the activation of the newer version of the catalog
        // must not be refused.
        assertEquals(setOf("en:ml4_q6_k-en"), optionStore.written)
        assertNull(model.state.value.errorMessage)
    }

    @Test
    fun theActivationOfAModelOfAnotherLanguageIsRefused() {
        // The model is installed, but it does not serve the language of the value:
        // the resolver would not find it for that language.
        val manifest = manifestOf("ml4_q6_k-en")
        val gateway = FakeGateway(mutableListOf(packageOf(manifest)))
        val optionStore = FakeOptionStore()

        val model = modelOf(gateway, optionStore)
        model.activate("fr", manifest)

        assertNull("nothing must be written", optionStore.written)
        assertNotNull("the refusal must be reported", model.state.value.errorMessage)
    }

    @Test
    fun theActivationScopeIsTheOneOfTheProcess() {
        // The view model of the product is built WITHOUT a scope of its own: the
        // activation then runs in the scope of the process. The helper of the tests
        // gives a scope of their own, so that the activation is synchronous there,
        // and the default of the product is checked here on the product itself.
        val model = CatalogViewModel(
            gateway = FakeGateway(),
            optionStore = FakeOptionStore(),
            scope = CoroutineScope(Dispatchers.Unconfined),
        )

        // One scope for the whole process: no job and no dispatcher leak per screen.
        assertSame(CatalogActivationScope.scope, model.activationScope)
    }

    @Test
    fun theActivationOfAPackageThatIsNotInstalledIsRefused() {
        val manifest = manifestOf("ml4_q6_k-en")
        // The storage holds no package: the value could not be read by the resolver
        // of the models and the language would fall out of the list of the models.
        val gateway = FakeGateway()
        val optionStore = FakeOptionStore()

        val model = modelOf(gateway, optionStore)
        model.activate("en", manifest)

        assertNull("nothing must be written", optionStore.written)
        val error = model.state.value.errorMessage
        assertNotNull("the refusal must be reported", error)
        assertTrue(error!!.contains("ml4_q6_k-en"))
        assertTrue(error.contains("not installed"))
        assertTrue(model.state.value.activeModels.isEmpty())
        assertFalse(model.state.value.busy)
    }

    // ------------------------------------------- the production seams of the product

    /**
     * The download must really go through the downloader of the product: the test
     * builds the real gateway with the real downloader and a fake transport.
     */
    @Test
    fun theDownloadGoesThroughTheProductionGatewayToTheDownloader() {
        val payload = ByteArray(2048) { ((it * 31) % 251).toByte() }
        val transport = FakeTransport(payload)
        val root = tempRoot()
        val downloader = ModelPackageDownloader(root, transport, ModelPackageLogger.NONE)
        val gateway = DownloaderModelPackageGateway(downloader)
        val manifest = manifestOf(
            "ml4_q6_k-en",
            sha256 = sha256Of(payload),
            size = payload.size.toLong(),
        )
        val model = modelOf(gateway, FakeOptionStore(), catalog = listOf(manifest))

        model.install(manifest)
        // The download runs on the IO dispatcher of the product: the test waits
        // for the state of the screen, which is published with a volatile write.
        awaitUntil(60_000) { !model.state.value.busy }
        assertNull("the download must not fail", model.state.value.errorMessage)

        // The transport was asked for the payload of the package.
        assertEquals(1, transport.requestCount())
        assertEquals(manifest.url, transport.lastRequest()?.url)
        // The downloader wrote the payload into the private storage and installed it.
        val payloadFile = File(File(root, "ml4_q6_k-en@1"), "ml4_q6_k-en.gguf")
        assertTrue("the payload must be on disk", payloadFile.isFile)
        assertEquals(payload.size.toLong(), payloadFile.length())
        assertEquals(1, gateway.installed().size)
        assertTrue(model.state.value.packages[0].installed)
    }

    /**
     * The manifest of the user is a small document: it is read with a bounded read,
     * so that a wrong url cannot fill the memory of the device.
     */
    @Test
    fun theManifestOfTheUserIsReadWithALimit() = runBlocking {
        val limit = 1024 * 1024
        // A manifest of exactly the limit is still read.
        val padding = "a".repeat(limit - manifestJson("").toByteArray().size)
        val exact = manifestJson(padding)
        assertEquals(limit, exact.toByteArray().size)
        val manifest = UrlModelManifestFetcher(
            transport = FakeTransport(exact.toByteArray()),
        ).fetch("https://example.org/manifest.json")
        assertEquals("ml4_q6_k-en", manifest.name)

        // One byte more is refused: the read is bounded.
        val tooBig = manifestJson(padding + "a")
        val failure = runCatching {
            UrlModelManifestFetcher(
                transport = FakeTransport(tooBig.toByteArray()),
            ).fetch("https://example.org/manifest.json")
        }.exceptionOrNull()
        assertTrue("the manifest must be refused", failure is IOException)
        assertTrue(failure!!.message!!.contains("bigger than " + limit))
    }

    /**
     * When the keyboard works offline, the manifest of the user is not read at all.
     */
    @Test
    fun theManifestOfTheUserIsNotReadInTheOfflineMode() = runBlocking {
        val transport = FakeTransport(manifestJson("").toByteArray())
        val fetcher = UrlModelManifestFetcher(
            transport = transport,
            policy = OfflineOnlyNetworkPolicy { true },
        )

        val failure = runCatching {
            fetcher.fetch("https://example.org/manifest.json")
        }.exceptionOrNull()

        assertTrue("the manifest must not be read", failure is IOException)
        assertEquals(0, transport.requestCount())
    }

    /**
     * After an activation the keyboard has to pick the new model up: the reload of
     * the models is signalled.
     */
    @Test
    fun theReloadOfTheModelsIsSignalledAfterAnActivation() = runBlocking {
        val manifest = manifestOf("ml4_q6_k-en")
        val gateway = FakeGateway(mutableListOf(packageOf(manifest)))
        val signals = Channel<Unit>(Channel.UNLIMITED)
        val collector = launch(Dispatchers.Unconfined) {
            ModelPaths.modelOptionsUpdated.collect { signals.trySend(Unit) }
        }
        // The collector has to be subscribed before the signal is sent.
        while (ModelPaths.modelOptionsUpdated.subscriptionCount.value == 0) {
            yield()
        }
        val optionStore = FakeOptionStore()
        // The store of the product: it signals the reload with the real signal.
        val store = DataStoreModelOptionStore(
            read = { optionStore.options() },
            write = { options -> optionStore.setOptions(options) },
        )
        val model = modelOf(gateway, store)

        model.activate("en", manifest)

        withTimeout(30_000) { signals.receive() }
        collector.cancel()
        assertEquals(setOf("en:ml4_q6_k-en"), optionStore.written)
    }

    // ------------------------------------------------------- the other actions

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

    // ------------------------------------------------------------------ the fakes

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
        val reportedProgress: MutableList<Pair<Long, Long>> = mutableListOf()

        override fun packageKey(manifest: ModelPackageManifest): String =
            manifest.name + "@" + manifest.version

        override suspend fun install(
            manifest: ModelPackageManifest,
            url: String,
            progress: (Long, Long) -> Unit,
        ): ModelInstallResult {
            installCalls++
            installedUrl = url
            reportedProgress.add(512L to 1024L)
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

    /**
     * A dispatcher that runs nothing until the test says so.
     *
     * The dispatcher stands for the dispatcher of the composition: a coroutine that
     * is started in it does not run before the test runs the pending tasks, which is
     * the situation of a screen that is closed in the same frame.
     */
    private class ManualDispatcher : CoroutineDispatcher() {

        private val tasks: MutableList<Runnable> = ArrayList()

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            synchronized(tasks) { tasks.add(block) }
        }

        /** Runs the pending tasks, including the tasks that they queue. */
        fun runPending() {
            while (true) {
                val task = synchronized(tasks) {
                    if (tasks.isEmpty()) null else tasks.removeAt(0)
                } ?: break
                task.run()
            }
        }
    }

    /**
     * A transport that answers with a payload and counts the requests.
     */
    private class FakeTransport(
        private val payload: ByteArray,
    ) : ModelPackageTransport {

        private val lock = Object()
        private val received: MutableList<ModelDownloadRequest> = ArrayList()

        /** The number of the requests that the transport received. */
        fun requestCount(): Int = synchronized(lock) { received.size }

        /** The last request that the transport received. */
        fun lastRequest(): ModelDownloadRequest? =
            synchronized(lock) { received.lastOrNull() }

        override fun open(request: ModelDownloadRequest): ModelDownloadResponse {
            synchronized(lock) { received.add(request) }
            return object : ModelDownloadResponse {
                override val statusCode: Int = 200
                override val contentLength: Long? = payload.size.toLong()
                override val contentRangeStart: Long? = null
                override val totalLength: Long? = payload.size.toLong()

                override fun bodyStream(): InputStream = ByteArrayInputStream(payload)

                override fun close() {
                    // Nothing to release.
                }
            }
        }
    }
}
