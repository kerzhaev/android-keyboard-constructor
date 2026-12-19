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
import org.futo.inputmethod.latin.engine.asr.ReservedAsrServerPath
import org.futo.inputmethod.latin.engine.asr.ServerAsrProvider
import org.futo.inputmethod.latin.engine.models.ModelPackageDownloader
import org.futo.inputmethod.latin.engine.models.modelPackageManifestToJson
import org.futo.inputmethod.latin.engine.provider.ProviderHttpRequest
import org.futo.inputmethod.latin.engine.provider.ProviderHttpResponse
import org.futo.inputmethod.latin.engine.provider.ProviderHttpTransport
import org.futo.inputmethod.latin.engine.provider.ProviderLogger
import org.futo.inputmethod.latin.uix.SettingsKey
import org.futo.voiceinput.shared.types.ModelFileFile
import org.futo.voiceinput.shared.types.ModelLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The promise of the product path of the recognition, pinned.
 *
 * The path of the product is: the snapshot of the settings of the user (the mode is
 * "server") -> [AsrModelProvider.modelFor] -> the model that the voice input really
 * uses, and the state of the screen of the choice.
 *
 * The promise is: the mode "server" of the user does NOT recognize the speech on the
 * server of the user yet. The speech is recognized on the device, the server of the
 * user is never asked, and the screen says so to the user (the tip
 * `asr_server_not_connected`).
 *
 * The tests of the reserved path itself live in the suite of the layer
 * (`AsrProviderTest`): they call `AsrRegistry.resolve`, a function that the
 * product never calls, therefore they prove that the prepared code is correct, not
 * that the product honours it. This suite proves the opposite: the product does NOT
 * reach the reserved path.
 *
 * The tests run on a plain JVM: the transport of the server is a fake that counts
 * the calls, therefore no network call happens and the counter proves that nothing
 * left the device.
 */
class AsrServerModeProductPathTest {

    // ------------------------------------------- the promise of the product path

    @Test
    fun theServerModeUsesTheModelOfTheDeviceAndNeverReachesTheServer() {
        // The settings of the user: the mode is "server" and the server is configured.
        val snapshot = AsrSettingsSnapshot(
            mode = "server",
            serverBaseUrl = "https://asr.example.org",
            serverApiKey = "the-key-of-the-user",
            serverModel = "whisper-1",
        )
        val transport = CountingTransport()
        val registry = registryOf(transport = transport)
        val deviceModel = deviceModel()

        val model = AsrModelProvider.modelFor(
            snapshot = snapshot,
            registry = registry,
            deviceModel = deviceModel,
        )

        // The product uses the model of the device: the mode "server" is not connected
        // yet, the speech is recognized on the device.
        assertSame("the model of the device must be used", deviceModel, model)

        // The server of the user is never asked: nothing left the device.
        assertEquals("the transport of the server must stay untouched", 0, transport.callCount)
        assertNull(transport.lastRequest)

        // The screen says that the mode of the server is not connected.
        val state = screenStateOf(snapshot)
        assertEquals(AsrMode.SERVER, state.mode)
        assertEquals(
            "the screen must show the tip that says that the server mode is not connected",
            R.string.asr_server_not_connected,
            state.serverNotConnectedTipRes,
        )
        assertFalse("the recognition on the server is not connected", state.serverRecognitionConnected)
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

    // ------------------------------------------------ the reserved path itself

    @Test
    fun theReservedServerPathIsMarkedAsReservedInTheCode() {
        // The path exists and it is prepared, but no production code reaches it: the
        // marker in the code says so, so that the path cannot rot silently.
        assertTrue(
            "the registry must mark the entry point of the reserved path",
            AsrRegistry::class.java.getDeclaredMethod("providerFor", AsrMode::class.java)
                .isAnnotationPresent(ReservedAsrServerPath::class.java),
        )
        assertTrue(
            "the registry must mark the resolution of the reserved path",
            AsrRegistry::class.java.getDeclaredMethod(
                "resolve",
                AsrSelection::class.java,
                Continuation::class.java,
            ).isAnnotationPresent(ReservedAsrServerPath::class.java),
        )
        assertTrue(
            "the registry must mark the backend of the server of the user",
            AsrRegistry::class.java.getDeclaredMethod("getServer")
                .isAnnotationPresent(ReservedAsrServerPath::class.java),
        )
        assertTrue(
            "the client of the server must be marked as reserved",
            AsrServerClient::class.java.isAnnotationPresent(ReservedAsrServerPath::class.java),
        )
        assertTrue(
            "the check of the server must be marked as reserved",
            AsrServerClient::class.java.getDeclaredMethod(
                "probe",
                AsrServerConfig::class.java,
                Continuation::class.java,
            ).isAnnotationPresent(ReservedAsrServerPath::class.java),
        )
        assertTrue(
            "the backend of the server must be marked as reserved",
            ServerAsrProvider::class.java.isAnnotationPresent(ReservedAsrServerPath::class.java),
        )
        assertTrue(
            "the parsing of the manifest of an ASR package must be marked as reserved",
            AsrModelPackage::class.java.getDeclaredMethod("parseManifest", String::class.java)
                .isAnnotationPresent(ReservedAsrServerPath::class.java),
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
            return ProviderHttpResponse(200, "{\"data\":[{\"id\":\"whisper-1\"}]}")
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
