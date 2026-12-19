/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.asr

import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.futo.inputmethod.latin.engine.ModelPackageManifest
import org.futo.inputmethod.latin.engine.models.ModelPackageDownloader
import org.futo.inputmethod.latin.engine.models.ModelPackageValidation
import org.futo.inputmethod.latin.engine.models.modelPackageManifestToJson
import org.futo.inputmethod.latin.engine.provider.ProviderHttpRequest
import org.futo.inputmethod.latin.engine.provider.ProviderHttpResponse
import org.futo.inputmethod.latin.engine.provider.ProviderHttpTransport
import org.futo.inputmethod.latin.engine.provider.ProviderLogger
import org.futo.inputmethod.latin.network.NetworkSwitch
import org.futo.inputmethod.latin.network.OfflineOnlyNetworkPolicy
import org.futo.voiceinput.shared.types.ModelFileFile
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests of the layer that chooses the backend of the voice input.
 *
 * The transport is always a fake: no test performs a real network call and no test loads
 * a real ggml model.
 */
class AsrProviderTest {

    @After
    fun tearDown() {
        // The state of the master switch is process wide: it is reset after every test.
        NetworkSwitch.setOfflineOnly(false)
    }

    // ------------------------------------------------ the manifest of an ASR package

    @Test
    fun aValidAsrManifestIsAccepted() {
        val result = AsrModelPackage.parseManifest(asrManifestJson().toString())

        assertTrue(result.errors.toString(), result.isValid)
        assertTrue(result.warnings.isEmpty())
        val manifest = (result as ModelPackageValidation.Valid).manifest
        assertEquals(PACKAGE_NAME, manifest.name)
        assertEquals(listOf("asr_v1"), manifest.features)
    }

    @Test
    fun aManifestWithAWrongChecksumIsRejected() {
        val json = manifestJson(put = mapOf("sha256" to JsonPrimitive("abc123")))

        val result = AsrModelPackage.parseManifest(json.toString())

        assertFalse(result.isValid)
        assertTrue(result.errors.any { it.contains("sha256") })
    }

    @Test
    fun aManifestWithAMissingFieldIsRejected() {
        val json = manifestJson(remove = setOf("tokenizer"))

        val result = AsrModelPackage.parseManifest(json.toString())

        assertFalse(result.isValid)
        assertTrue(result.errors.any { it.contains("tokenizer") })
    }

    @Test
    fun aManifestWithABadUrlIsRejected() {
        val json = manifestJson(put = mapOf("url" to JsonPrimitive("not a url")))

        val result = AsrModelPackage.parseManifest(json.toString())

        assertFalse(result.isValid)
        assertTrue(result.errors.any { it.contains("url") })
    }

    @Test
    fun aManifestWithAnUnknownFeatureIsRejected() {
        val json = manifestJson(put = mapOf(
            "features" to JsonArray(listOf(JsonPrimitive("asr_v1"), JsonPrimitive("time_travel"))),
        ))

        val result = AsrModelPackage.parseManifest(json.toString())

        assertFalse(result.isValid)
        assertTrue(result.errors.any { it.contains("time_travel") })
    }

    @Test
    fun aManifestWithoutTheAsrFeatureIsRejected() {
        val json = manifestJson(put = mapOf(
            "features" to JsonArray(listOf(JsonPrimitive("base_v1"))),
        ))

        val result = AsrModelPackage.parseManifest(json.toString())

        assertFalse(result.isValid)
        assertTrue(result.errors.any { it.contains("asr_v1") })
    }

    // ------------------------------------------------ the local path

    @Test
    fun theLocalSelectionWithoutAPackageUsesTheBuiltInPath() = runBlocking {
        val registry = AsrRegistry(
            packages = ModelPackageDownloader(tempRoot()),
            transport = RecordingTransport(),
        )

        val resolution = registry.resolve(AsrSelection())

        // The default selection is the existing Whisper path: the voice input keeps
        // working when the layer is not configured at all.
        assertEquals(AsrMode.LOCAL, resolution.mode)
        assertNull(resolution.localPackageKey)
        assertNull(resolution.server)
        assertFalse(resolution.usedFallback)
        assertNull(resolution.reason)
        assertEquals("asr_local", registry.local.id)
        assertFalse(registry.local.requiresNetwork)
        assertEquals("asr_server", registry.server.id)
        assertTrue(registry.server.requiresNetwork)
    }

    @Test
    fun theLocalSelectionWithAnInstalledPackageKeepsTheKey() = runBlocking {
        val root = tempRoot()
        val key = installPackage(root, withPayload = true)
        val registry = AsrRegistry(
            packages = ModelPackageDownloader(root),
            transport = RecordingTransport(),
        )

        val resolution = registry.resolve(AsrSelection(mode = AsrMode.LOCAL, localPackageKey = key))

        assertEquals(AsrMode.LOCAL, resolution.mode)
        assertEquals(key, resolution.localPackageKey)
        assertNull(resolution.server)
        assertFalse(resolution.usedFallback)
    }

    @Test
    fun aPackageThatIsNotInstalledFallsBackToTheBuiltInPath() = runBlocking {
        val root = tempRoot()
        // The payload of the package is missing: the package is not installed.
        val key = installPackage(root, withPayload = false)
        val registry = AsrRegistry(
            packages = ModelPackageDownloader(root),
            transport = RecordingTransport(),
        )

        val resolution = registry.resolve(AsrSelection(mode = AsrMode.LOCAL, localPackageKey = key))

        assertEquals(AsrMode.LOCAL, resolution.mode)
        assertNull(resolution.localPackageKey)
        assertTrue(resolution.usedFallback)
        assertNotNull(resolution.reason)
    }

    @Test
    fun theInstalledPackageBecomesAWhisperModelFile() = runBlocking {
        val root = tempRoot()
        val key = installPackage(root, withPayload = true)
        val registry = AsrRegistry(
            packages = ModelPackageDownloader(root),
            transport = RecordingTransport(),
        )

        val resolution = registry.resolve(AsrSelection(mode = AsrMode.LOCAL, localPackageKey = key))
        val loader = registry.modelLoader(resolution)

        // The payload of the package is opened by the loader of the existing voice input.
        assertNotNull(loader)
        assertTrue(loader is ModelFileFile)
        val payload = File(root, key).resolve(PAYLOAD_NAME)
        assertEquals(payload.absolutePath, (loader as ModelFileFile).file.absolutePath)
    }

    @Test
    fun theChosenPackageIsTheLoaderOfTheVoiceInput() {
        val root = tempRoot()
        val key = installPackage(root, withPayload = true)
        val registry = AsrRegistry(packages = ModelPackageDownloader(root))

        val loader = registry.modelLoaderFor(key)

        // The payload of the package is opened by the loader of the existing voice input.
        assertNotNull(loader)
        assertTrue(loader is ModelFileFile)
        val payload = File(root, key).resolve(PAYLOAD_NAME)
        assertEquals(payload.absolutePath, (loader as ModelFileFile).file.absolutePath)
    }

    @Test
    fun withoutAChoiceThereIsNoLoader() {
        val registry = AsrRegistry(packages = ModelPackageDownloader(tempRoot()))

        // Without a choice of the user the built in model of the device is used: the
        // voice input must not open any file of the packages.
        assertNull(registry.modelLoaderFor(null))
        assertNull(registry.modelLoaderFor(""))
    }

    @Test
    fun aPackageThatIsNotInstalledHasNoLoader() {
        val root = tempRoot()
        val key = installPackage(root, withPayload = false)
        val registry = AsrRegistry(packages = ModelPackageDownloader(root))

        assertNull(registry.modelLoaderFor(key))
    }

    @Test
    fun theLocalResolutionNeverReachesTheNetwork() {
        val root = tempRoot()
        val key = installPackage(root, withPayload = true)
        val transport = RecordingTransport()
        val registry = AsrRegistry(
            packages = ModelPackageDownloader(root),
            transport = transport,
        )

        val resolution = registry.resolveLocal(
            AsrSelection(mode = AsrMode.LOCAL, localPackageKey = key)
        )

        assertEquals(AsrMode.LOCAL, resolution.mode)
        assertEquals(key, resolution.localPackageKey)
        assertFalse(resolution.usedFallback)
        // Nothing left the device.
        assertEquals(0, transport.callCount)
        assertNull(transport.lastRequest)
    }

    // ------------------------------------------------ the server of the user

    @Test
    fun theServerSelectionGivesTheServerOfTheUser() = runBlocking {
        val transport = RecordingTransport(response = modelsResponse("whisper-1"))
        val registry = AsrRegistry(transport = transport, logger = RecordingLogger())
        val config = AsrServerConfig(
            baseUrl = "https://asr.example.org",
            apiKey = API_KEY,
            model = "whisper-1",
        )

        val resolution = registry.resolve(AsrSelection(mode = AsrMode.SERVER, server = config))

        assertEquals(AsrMode.SERVER, resolution.mode)
        assertEquals(config, resolution.server)
        assertFalse(resolution.usedFallback)
        assertNull(resolution.localPackageKey)
        assertEquals(1, transport.callCount)
        val sent = transport.lastRequest
        assertNotNull(sent)
        // The request carries the url of the user.
        assertTrue(sent!!.url.startsWith("https://asr.example.org"))
        // The key of the user travels in the Authorization header.
        assertEquals("Bearer " + API_KEY, sent.headers["Authorization"])
    }

    @Test
    fun anUnreachableServerFallsBackToTheLocalPath() = runBlocking {
        val transport = RecordingTransport(failure = IOException("the network is down"))
        val registry = AsrRegistry(transport = transport, logger = RecordingLogger())

        var resolution: AsrResolution? = null
        val failure = runCatching {
            resolution = registry.resolve(serverSelection())
        }.exceptionOrNull()

        // No exception reaches the caller.
        assertNull(failure)
        assertNotNull(resolution)
        assertEquals(AsrMode.LOCAL, resolution!!.mode)
        assertTrue(resolution!!.usedFallback)
        assertNotNull(resolution!!.reason)
    }

    @Test
    fun aServerThatAnswersWithAnErrorFallsBackToTheLocalPath() = runBlocking {
        val transport = RecordingTransport(response = ProviderHttpResponse(500, "boom"))
        val registry = AsrRegistry(transport = transport, logger = RecordingLogger())

        val resolution = registry.resolve(serverSelection())

        assertEquals(AsrMode.LOCAL, resolution.mode)
        assertTrue(resolution.usedFallback)
        assertNotNull(resolution.reason)
        assertEquals(1, transport.callCount)
    }

    @Test
    fun aServerThatDoesNotAnswerWithinTheDeadlineFallsBackToTheLocalPath() = runBlocking {
        val transport = RecordingTransport(delayMs = 30_000L)
        val registry = AsrRegistry(transport = transport, logger = RecordingLogger())

        val startedAt = System.nanoTime()
        val resolution = registry.resolve(serverSelection(timeoutMs = 200))
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L

        // The deadline is held in time: the call does not wait for the hanging server.
        assertTrue("elapsed=" + elapsedMs + "ms", elapsedMs < 10_000L)
        assertEquals(AsrMode.LOCAL, resolution.mode)
        assertTrue(resolution.usedFallback)
        assertNotNull(resolution.reason)
    }

    @Test
    fun aServerThatDoesNotKnowTheModelFallsBackToTheLocalPath() = runBlocking {
        val transport = RecordingTransport(response = modelsResponse("base"))
        val registry = AsrRegistry(transport = transport, logger = RecordingLogger())

        val resolution = registry.resolve(serverSelection())

        assertEquals(AsrMode.LOCAL, resolution.mode)
        assertTrue(resolution.usedFallback)
        assertNotNull(resolution.reason)
    }

    // ------------------------------------------------ the offline mode

    @Test
    fun theOfflineModeNeverCallsTheTransport() = runBlocking {
        val transport = RecordingTransport(response = modelsResponse("whisper-1"))
        val registry = AsrRegistry(
            transport = transport,
            networkPolicy = OfflineOnlyNetworkPolicy { true },
            logger = RecordingLogger(),
        )

        val resolution = registry.resolve(serverSelection())

        assertEquals(0, transport.callCount)
        assertNull(transport.lastRequest)
        assertEquals(AsrMode.LOCAL, resolution.mode)
        assertTrue(resolution.usedFallback)
    }

    @Test
    fun theMasterSwitchOfTheApplicationKeepsTheSpeechLocal() = runBlocking {
        NetworkSwitch.setOfflineOnly(true)
        val transport = RecordingTransport(response = modelsResponse("whisper-1"))
        // The default policy follows the master switch of the application.
        val registry = AsrRegistry(transport = transport, logger = RecordingLogger())

        val resolution = registry.resolve(serverSelection())

        assertEquals(0, transport.callCount)
        assertNull(transport.lastRequest)
        assertEquals(AsrMode.LOCAL, resolution.mode)
        assertTrue(resolution.usedFallback)
    }

    // ------------------------------------------------ the key of the user

    @Test
    fun theApiKeyTravelsOnlyInTheAuthorizationHeader() = runBlocking {
        val transport = RecordingTransport(response = modelsResponse("whisper-1"))
        val logger = RecordingLogger()
        val registry = AsrRegistry(transport = transport, logger = logger)

        registry.resolve(serverSelection())

        val sent = transport.lastRequest
        assertNotNull(sent)
        // The key is in the Authorization header and nowhere else.
        assertEquals("Bearer " + API_KEY, sent!!.headers["Authorization"])
        assertEquals(1, sent.headers.entries.count { entry -> entry.value.contains(API_KEY) })
        assertNull(sent.body)
        assertFalse(sent.url.contains(API_KEY))
        assertTrue(logger.messages.none { message -> message.contains(API_KEY) })
    }

    @Test
    fun aFailureNeverLeaksTheApiKey() = runBlocking {
        val transport = RecordingTransport(failure = IOException("the request failed with " + API_KEY))
        val logger = RecordingLogger()
        val registry = AsrRegistry(transport = transport, logger = logger)

        val resolution = registry.resolve(serverSelection())

        assertTrue(resolution.usedFallback)
        // The text of the failure carries no secret.
        assertFalse(resolution.reason!!.contains(API_KEY))
        assertTrue(logger.messages.none { message -> message.contains(API_KEY) })
    }

    @Test
    fun theKeyOfTheUserIsNeverPrinted() {
        val config = AsrServerConfig(
            baseUrl = "https://asr.example.org",
            apiKey = API_KEY,
            model = "whisper-1",
        )
        val resolution = AsrResolution(
            mode = AsrMode.SERVER,
            localPackageKey = null,
            server = config,
            usedFallback = false,
            reason = null,
        )

        // The configuration of the server and the resolution are printed in a crash
        // report: the key of the user must not be a part of them.
        assertFalse(config.toString().contains(API_KEY))
        assertTrue(config.toString().contains("apiKey=***"))
        assertFalse(resolution.toString().contains(API_KEY))
        assertTrue(resolution.toString().contains("apiKey=***"))
    }

    // ------------------------------------------------ the rule of the endpoint

    @Test
    fun aRefusedEndpointNeverReachesTheTransport() = runBlocking {
        val refused = listOf(
            "asr.example.org",
            "https://",
            "http://asr.example.org",
        )

        for (url in refused) {
            val transport = RecordingTransport(response = modelsResponse("whisper-1"))
            val registry = AsrRegistry(transport = transport, logger = RecordingLogger())

            val resolution = registry.resolve(
                AsrSelection(
                    mode = AsrMode.SERVER,
                    server = AsrServerConfig(url, API_KEY, "whisper-1"),
                )
            )

            assertEquals("the endpoint " + url + " must not reach the transport", 0, transport.callCount)
            assertNull(transport.lastRequest)
            assertEquals(AsrMode.LOCAL, resolution.mode)
            assertTrue(resolution.usedFallback)
            assertNotNull(resolution.reason)
        }
    }

    // ------------------------------------------------ the helpers

    private fun serverSelection(timeoutMs: Int = 1500): AsrSelection = AsrSelection(
        mode = AsrMode.SERVER,
        server = AsrServerConfig(
            baseUrl = "https://asr.example.org",
            apiKey = API_KEY,
            model = "whisper-1",
            timeoutMs = timeoutMs,
        ),
    )

    private fun modelsResponse(vararg models: String): ProviderHttpResponse {
        val ids = models.joinToString(",") { model -> "{\"id\":\"" + model + "\"}" }
        return ProviderHttpResponse(200, "{\"data\":[" + ids + "]}")
    }

    private fun asrManifestJson(): JsonObject = buildJsonObject {
        put("name", JsonPrimitive(PACKAGE_NAME))
        put("version", JsonPrimitive(1))
        put("url", JsonPrimitive(PACKAGE_URL))
        put("sha256", JsonPrimitive(SHA256))
        put("size", JsonPrimitive(1024L))
        put("license", JsonPrimitive("MIT"))
        put("author", JsonPrimitive("someone"))
        put("languages", JsonArray(listOf(JsonPrimitive("en"))))
        put("features", JsonArray(listOf(JsonPrimitive("asr_v1"))))
        put("tokenizer", JsonPrimitive("none"))
    }

    private fun manifestJson(
        remove: Set<String> = emptySet(),
        put: Map<String, JsonElement> = emptyMap(),
    ): JsonObject {
        val map = asrManifestJson().toMutableMap()
        remove.forEach { key -> map.remove(key) }
        map.putAll(put)
        return JsonObject(map)
    }

    /**
     * Writes an ASR package into the storage of the packages.
     *
     * The layout is the one of the downloader: a directory per package, the manifest and
     * the payload in it.
     */
    private fun installPackage(root: File, withPayload: Boolean): String {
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
        val root = Files.createTempDirectory("asr-provider-test").toFile()
        root.deleteOnExit()
        return root
    }

    /**
     * The fake transport: it counts the calls and keeps the last request.
     */
    private class RecordingTransport(
        private val response: ProviderHttpResponse = ProviderHttpResponse(200, "{}"),
        private val failure: Throwable? = null,
        private val delayMs: Long = 0L,
    ) : ProviderHttpTransport {

        @Volatile
        var callCount: Int = 0
            private set

        @Volatile
        var lastRequest: ProviderHttpRequest? = null
            private set

        override fun execute(request: ProviderHttpRequest): ProviderHttpResponse {
            callCount++
            lastRequest = request
            if (delayMs > 0L) {
                Thread.sleep(delayMs)
            }
            failure?.let { throw it }
            return response
        }
    }

    private class RecordingLogger : ProviderLogger {

        val messages: MutableList<String> = mutableListOf()

        override fun log(message: String) {
            messages.add(message)
        }
    }

    private companion object {
        private const val SHA256 =
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
        private const val PACKAGE_NAME = "asr-en"
        private const val PACKAGE_URL = "https://example.org/models/asr-en.bin"
        private const val PAYLOAD_NAME = "asr-en.bin"
        private const val API_KEY = "super-secret-api-key"
    }
}
