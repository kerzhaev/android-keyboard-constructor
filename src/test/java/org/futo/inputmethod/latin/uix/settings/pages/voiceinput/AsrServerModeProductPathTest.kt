/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.voiceinput

import java.io.File
import java.nio.file.Files
import kotlin.coroutines.Continuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.futo.inputmethod.latin.R
import org.futo.inputmethod.latin.engine.ModelPackageManifest
import org.futo.inputmethod.latin.engine.ProviderSettings
import org.futo.inputmethod.latin.engine.asr.AsrMode
import org.futo.inputmethod.latin.engine.asr.AsrModelPackage
import org.futo.inputmethod.latin.engine.asr.AsrRegistry
import org.futo.inputmethod.latin.engine.asr.AsrSelection
import org.futo.inputmethod.latin.engine.asr.AsrServerClient
import org.futo.inputmethod.latin.engine.asr.AsrServerConfig
import org.futo.inputmethod.latin.engine.asr.ReservedAsrPackageCatalogPath
import org.futo.inputmethod.latin.engine.asr.ServerAsrProvider
import org.futo.inputmethod.latin.engine.models.ModelPackageDownloader
import org.futo.inputmethod.latin.engine.models.modelPackageManifestToJson
import org.futo.inputmethod.latin.engine.provider.ProviderHttpRequest
import org.futo.inputmethod.latin.engine.provider.ProviderHttpResponse
import org.futo.inputmethod.latin.engine.provider.ProviderHttpTransport
import org.futo.inputmethod.latin.engine.provider.ProviderLogger
import org.futo.inputmethod.latin.network.OfflineOnlyNetworkPolicy
import org.futo.inputmethod.latin.uix.SettingsKey
import org.futo.voiceinput.shared.types.ModelFileFile
import org.futo.voiceinput.shared.types.ModelLoader
import org.futo.voiceinput.shared.types.RemoteTranscription
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The promise of the product path, pinned.
 *
 * The path of the product is: the snapshot of the settings of the user (the mode is
 * "server") -> [AsrModelProvider.planFor] -> the transcriber that the voice input
 * really uses, and the state of the screen of the choice.
 *
 * The promise is: in the mode "server" the product builds the transcriber out of the
 * settings of the user (the address, the key, the model and the deadline) and hands
 * it to the voice input. The transport of the server stays untouched until the user
 * speaks: nothing leaves the device before that.
 *
 * The tests of the layer itself live in the suite of the layer (`AsrProviderTest`):
 * they call `AsrRegistry.resolve`, the function that asks the server of the user
 * whether it can be used.
 *
 * The tests run on a plain JVM: the transport of the server is a fake that counts
 * the calls, therefore no network call happens and the counter proves that nothing
 * left the device.
 */
class AsrServerModeProductPathTest {

    // ------------------------------------------- the promise of the product path

    @Test
    fun theServerModeBuildsTheTranscriberOutOfTheSettingsOfTheUser() = runBlocking {
        // The settings of the user: the mode is "server" and the server is configured.
        val snapshot = AsrSettingsSnapshot(
            mode = "server",
            serverBaseUrl = "https://asr.example.org",
            serverApiKey = "the-key-of-the-user",
            serverModel = "whisper-1",
        )
        val transport = CountingTransport()
        val registry = registryOf(transport = transport)

        val plan = AsrModelProvider.planFor(
            snapshot = snapshot,
            registry = registry,
            deviceModel = null,
            serverTimeoutMs = ProviderSettings.AsrServerTimeoutMs.default,
        )

        // The mode of the user is the mode of the product: the speech is recognized
        // on the server of the user.
        assertEquals(AsrMode.SERVER, plan.mode)
        assertNotNull("the mode server must build a transcriber", plan.remoteTranscriber)

        // The transcriber is built out of the settings of the user: the address, the
        // key, the model and the deadline.
        val config = plan.serverConfig
        assertNotNull("the mode server must build a configuration", config)
        assertEquals("https://asr.example.org", config!!.baseUrl)
        assertEquals("the-key-of-the-user", config.apiKey)
        assertEquals("whisper-1", config.model)
        assertEquals(ProviderSettings.AsrServerTimeoutMs.default, config.timeoutMs)

        // The transport of the server stays untouched until the user speaks: nothing
        // left the device.
        assertEquals("the transport of the server must stay untouched", 0, transport.callCount)
        assertNull(transport.lastRequest)

        // When the user speaks, the request goes to the server of the user, and the
        // key of the user travels in the header of the request only.
        val outcome = plan.remoteTranscriber!!.transcribe(floatArrayOf(0f, 0.5f, -0.5f), 16000)
        assertTrue("the server must answer with the text: " + outcome, outcome is RemoteTranscription.Text)
        assertEquals("hello", (outcome as RemoteTranscription.Text).text)
        assertEquals(1, transport.callCount)
        val sent = transport.lastRequest
        assertNotNull(sent)
        assertEquals("https://asr.example.org/v1/audio/transcriptions", sent!!.url)
        assertEquals("Bearer the-key-of-the-user", sent.headers["Authorization"])
        assertNull(sent.body)
    }

    @Test
    fun theServerModeUsesTheLocalPackageOfTheUserAndNeverReachesTheServer() {
        val root = tempRoot()
        val key = installPackage(root)
        val snapshot = AsrSettingsSnapshot(
            mode = "server",
            localPackageKey = key,
            serverBaseUrl = "https://asr.example.org",
            serverApiKey = "the-key-of-the-user",
            serverModel = "whisper-1",
        )
        val transport = CountingTransport()
        val registry = registryOf(root, transport)
        val deviceModel = deviceModel()

        val model = AsrModelProvider.modelFor(
            snapshot = snapshot,
            registry = registry,
            deviceModel = deviceModel,
        )

        // The package that the user chose is a local package: the speech is recognized
        // on the device, with the model of the package.
        assertNotNull(model)
        assertTrue("the model must be the payload of the package", model is ModelFileFile)
        val payload = File(root, key).resolve(PAYLOAD_NAME)
        assertEquals(payload.absolutePath, (model as ModelFileFile).file.absolutePath)

        // The server of the user is never asked: nothing left the device.
        assertEquals("the transport of the server must stay untouched", 0, transport.callCount)
        assertNull(transport.lastRequest)
    }

    @Test
    fun theLocalModeShowsNoTipAboutTheServer() {
        val state = screenStateOf(AsrSettingsSnapshot())

        // The tip belongs to the mode of the server: in the local mode the server of
        // the user is not even mentioned.
        assertEquals(AsrMode.LOCAL, state.mode)
        assertNull(state.serverNotConnectedTipRes)
    }

    @Test
    fun theServerModeWithAConnectedServerShowsNoTip() {
        // The server of the user is connected: the tip about the missing connection
        // is not shown any more.
        val state = AsrUiState(mode = AsrMode.SERVER, serverRecognitionConnected = true)

        assertEquals(AsrMode.SERVER, state.mode)
        assertNull(state.serverNotConnectedTipRes)
    }

    @Test
    fun theScreenDrawsTheTipThroughTheStateAndKeepsNoCopyOfTheCondition() {
        val source = screenSource()

        // The screen reads the tip from the state of the screen: there is ONE
        // condition, the one of the state.
        assertTrue(
            "the screen must draw the tip through the state of the screen",
            source.contains("state.serverNotConnectedTipRes"),
        )
        // The screen keeps no copy of the condition: a second copy could drift away
        // from the one of the state without anybody noticing.
        assertFalse(
            "the screen must not keep its own copy of the condition of the tip",
            source.filterNot { it.isWhitespace() }
                .contains(PRIVATE_CONDITION.filterNot { it.isWhitespace() }),
        )
    }

    // ------------------------------------------- the path of the server of the user

    @Test
    fun thePathOfTheServerIsConnectedAndCarriesNoMarkerOfAReservedPath() {
        // The path of the server is connected: the production code reaches it, the
        // entry points carry no marker of a reserved path any more.
        assertFalse(
            "the registry must not mark the entry point of the path of the server",
            AsrRegistry::class.java.getDeclaredMethod("providerFor", AsrMode::class.java)
                .isAnnotationPresent(ReservedAsrPackageCatalogPath::class.java),
        )
        assertFalse(
            "the registry must not mark the resolution of the path of the server",
            AsrRegistry::class.java.getDeclaredMethod(
                "resolve",
                AsrSelection::class.java,
                Continuation::class.java,
            ).isAnnotationPresent(ReservedAsrPackageCatalogPath::class.java),
        )
        assertFalse(
            "the registry must not mark the backend of the server of the user",
            AsrRegistry::class.java.getDeclaredMethod("getServer")
                .isAnnotationPresent(ReservedAsrPackageCatalogPath::class.java),
        )
        assertFalse(
            "the client of the server must not be marked as reserved",
            AsrServerClient::class.java.isAnnotationPresent(ReservedAsrPackageCatalogPath::class.java),
        )
        assertFalse(
            "the check of the server must not be marked as reserved",
            AsrServerClient::class.java.getDeclaredMethod(
                "probe",
                AsrServerConfig::class.java,
                Continuation::class.java,
            ).isAnnotationPresent(ReservedAsrPackageCatalogPath::class.java),
        )
        assertFalse(
            "the backend of the server must not be marked as reserved",
            ServerAsrProvider::class.java.isAnnotationPresent(ReservedAsrPackageCatalogPath::class.java),
        )
        // The parsing of the manifest of an ASR package is still reserved: it belongs
        // to the catalog of the packages of the voice input and the source of that
        // catalog is not decided yet.
        assertTrue(
            "the parsing of the manifest of an ASR package must be marked as reserved",
            AsrModelPackage::class.java.getDeclaredMethod("parseManifest", String::class.java)
                .isAnnotationPresent(ReservedAsrPackageCatalogPath::class.java),
        )
    }

    // ----------------------------------------------------------------- helpers

    /**
     * The registry of the product, over a fake transport that counts the calls.
     */
    private fun registryOf(
        root: File = tempRoot(),
        transport: ProviderHttpTransport,
    ): AsrRegistry = AsrRegistry(
        packages = ModelPackageDownloader(root),
        transport = transport,
        networkPolicy = OfflineOnlyNetworkPolicy { false },
        logger = RecordingLogger(),
    )

    /**
     * The root of the repository, the one the sources of the product live in.
     */
    private fun repoRoot(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            if (File(dir, SCREEN).isFile) {
                return dir
            }
            dir = dir.parentFile
        }
        throw AssertionError("the root of the repository was not found")
    }

    /** The source of the screen of the choice of the ASR model. */
    private fun screenSource(): String = File(repoRoot(), SCREEN).readText()

    /**
     * The state of the screen of the choice, for a snapshot of the settings.
     *
     * The path is the path of the product: the settings are read by the store of the
     * screen and the state is published by the view model of the screen.
     */
    private fun screenStateOf(snapshot: AsrSettingsSnapshot): AsrUiState = runBlocking {
        val backend = SnapshotBackend(snapshot)
        val store = AsrSettingsStore(backend)
        val viewModel = AsrProviderViewModel(store, store, NoPackages(), Dispatchers.Unconfined)
        viewModel.load()
        viewModel.state.value
    }

    /**
     * The model of the device: the file of the built in model of the keyboard.
     */
    private fun deviceModel(): ModelLoader {
        val file = File(tempRoot(), "built-in.bin")
        file.writeText("the built in model", Charsets.UTF_8)
        return ModelFileFile(R.string.settings_external_model_name, file)
    }

    /**
     * Writes an ASR package into the storage of the packages.
     *
     * The layout is the one of the downloader: a directory per package, the manifest
     * and the payload in it.
     */
    private fun installPackage(root: File, withPayload: Boolean = true): String {
        val manifest = ModelPackageManifest(
            name = PACKAGE_NAME,
            version = 1,
            url = PACKAGE_URL,
            sha256 = SHA256,
            size = 1024L,
            license = "MIT",
            author = "someone",
            languages = listOf("en"),
            features = listOf("asr_v1"),
            tokenizer = "none",
        )
        val key = PACKAGE_NAME + "@" + manifest.version
        val dir = File(root, key)
        dir.mkdirs()
        File(dir, "manifest.json").writeText(
            modelPackageManifestToJson(manifest).toString(),
            Charsets.UTF_8,
        )
        if (withPayload) {
            File(dir, PAYLOAD_NAME).writeText("the payload of the package", Charsets.UTF_8)
        }
        return key
    }

    private fun tempRoot(): File {
        val root = Files.createTempDirectory("asr-server-mode-test").toFile()
        root.deleteOnExit()
        return root
    }

    /**
     * The datastore of the tests: it holds exactly the values of the snapshot.
     */
    private class SnapshotBackend(snapshot: AsrSettingsSnapshot) : AsrSettingsBackend {

        private val values: MutableMap<SettingsKey<*>, Any?> = mutableMapOf(
            AsrSettings.Mode to snapshot.mode,
            AsrSettings.LocalPackageKey to snapshot.localPackageKey,
            AsrSettings.ServerBaseUrl to snapshot.serverBaseUrl,
            AsrSettings.ServerApiKey to snapshot.serverApiKey,
            AsrSettings.ServerModel to snapshot.serverModel,
            ProviderSettings.OfflineOnly to snapshot.offlineOnly,
        )

        @Suppress("UNCHECKED_CAST")
        override fun <T> get(key: SettingsKey<T>): T =
            (values[key] ?: key.default) as T

        override suspend fun <T> set(key: SettingsKey<T>, value: T) {
            values[key] = value
        }
    }

    /** The source of the packages of the tests: no package is installed. */
    private class NoPackages : AsrPackageSource {
        override fun installed(): List<AsrPackageItem> = emptyList()
    }

    /**
     * The fake transport of the server: it counts the calls and keeps the last request.
     */
    private class CountingTransport : ProviderHttpTransport {

        @Volatile
        var callCount: Int = 0
            private set

        @Volatile
        var lastRequest: ProviderHttpRequest? = null
            private set

        override fun execute(request: ProviderHttpRequest): ProviderHttpResponse {
            callCount++
            lastRequest = request
            return ProviderHttpResponse(200, "{\"data\":[{\"id\":\"whisper-1\"}],\"text\":\"hello\"}")
        }
    }

    /** The logger of the tests: it keeps the messages, it never writes them. */
    private class RecordingLogger : ProviderLogger {

        val messages: MutableList<String> = mutableListOf()

        override fun log(message: String) {
            messages.add(message)
        }
    }

    private companion object {
        private const val SCREEN =
            "java/src/org/futo/inputmethod/latin/uix/settings/pages/voiceinput/AsrProviderSettings.kt"
        private const val PRIVATE_CONDITION =
            "state.mode == AsrMode.SERVER && !state.serverRecognitionConnected"
        private const val SHA256 =
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
        private const val PACKAGE_NAME = "asr-en"
        private const val PACKAGE_URL = "https://example.org/models/asr-en.bin"
        private const val PAYLOAD_NAME = "asr-en.bin"
    }
}
