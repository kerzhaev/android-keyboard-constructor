/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.network

import kotlinx.coroutines.runBlocking
import org.futo.inputmethod.latin.Dictionary
import org.futo.inputmethod.latin.NgramContext
import org.futo.inputmethod.latin.SuggestedWords.SuggestedWordInfo
import org.futo.inputmethod.latin.common.ComposedData
import org.futo.inputmethod.latin.common.InputPointers
import org.futo.inputmethod.latin.engine.CandidateSource
import org.futo.inputmethod.latin.engine.ModelPackageManifest
import org.futo.inputmethod.latin.engine.ProviderSettings
import org.futo.inputmethod.latin.engine.SuggestRequest
import org.futo.inputmethod.latin.engine.fusion.FusionPolicy
import org.futo.inputmethod.latin.engine.fusion.SuggestionFusion
import org.futo.inputmethod.latin.engine.impl.LocalDictionaryEngine
import org.futo.inputmethod.latin.engine.models.ModelDownloadResponse
import org.futo.inputmethod.latin.engine.models.ModelPackageDownloadResult
import org.futo.inputmethod.latin.engine.models.ModelPackageDownloader
import org.futo.inputmethod.latin.engine.models.ModelPackageLogger
import org.futo.inputmethod.latin.engine.models.ModelPackageTransport
import org.futo.inputmethod.latin.engine.provider.ProviderConfig
import org.futo.inputmethod.latin.engine.provider.ProviderHttpClient
import org.futo.inputmethod.latin.engine.provider.ProviderHttpRequest
import org.futo.inputmethod.latin.engine.provider.ProviderHttpResponse
import org.futo.inputmethod.latin.engine.provider.ProviderHttpTransport
import org.futo.inputmethod.latin.engine.provider.ProviderSettingsSource
import org.futo.inputmethod.latin.engine.provider.RemoteProviderEngine
import org.futo.inputmethod.latin.engine.provider.UrlConnectionProviderTransport
import org.futo.inputmethod.latin.settings.SettingsValuesForSuggestion
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

/**
 * Tests of the master switch of the network.
 *
 * The tests run on a plain JVM: the policy is a plain function, no Android class is used.
 * The acceptance tests drive the real paths (the provider transport, the model package
 * download and the local engine) with fakes that count what was attempted, so that they
 * fail when the guard is removed.
 */
class OfflineGuardTest {

    private val payload: ByteArray = "the payload of the model package".toByteArray(Charsets.UTF_8)

    private val tempRoots: MutableList<File> = mutableListOf()

    @After
    fun tearDown() {
        // The state of the master switch is process wide: it is reset after every test.
        NetworkSwitch.setOfflineOnly(false)
        tempRoots.forEach { root -> root.deleteRecursively() }
        tempRoots.clear()
    }

    // ------------------------------------------------------------ the guard itself

    @Test
    fun theGuardRefusesTheRequestWhenTheNetworkIsBlocked() {
        var attempts = 0
        val policy = OfflineOnlyNetworkPolicy { true }

        try {
            OfflineGuard.runIfAllowed(policy) {
                attempts++
                "response"
            }
            fail("the request must be refused when the keyboard works offline")
        } catch (e: OfflineBlockedException) {
            assertEquals(0, attempts)
            assertTrue(e.reason.isNotEmpty())
        }
    }

    @Test
    fun theGuardRunsTheRequestWhenTheNetworkIsAllowed() {
        var attempts = 0
        val policy = OfflineOnlyNetworkPolicy { false }

        val result = OfflineGuard.runIfAllowed(policy) {
            attempts++
            "response"
        }

        assertEquals(1, attempts)
        assertEquals("response", result)
    }

    @Test
    fun thePolicyFollowsTheMasterSwitch() {
        assertFalse(OfflineGuard.isAllowed(OfflineOnlyNetworkPolicy { true }))
        assertTrue(OfflineGuard.isAllowed(OfflineOnlyNetworkPolicy { false }))
    }

    @Test
    fun theBlockedReasonIsReported() {
        assertTrue(OfflineOnlyNetworkPolicy { true }.blockedReason()!!.isNotEmpty())
        assertNull(OfflineOnlyNetworkPolicy { false }.blockedReason())
    }

    @Test
    fun theDefaultSettingsDoNotBlockTheNetwork() {
        // The master switch is off by default, the provider is disabled by default and its
        // type is "off": a user who never touched the settings changes nothing.
        assertFalse(ProviderSettings.OfflineOnly.default)
        assertFalse(ProviderSettings.Enabled.default)
        assertEquals("off", ProviderSettings.Type.default)
        assertTrue(OfflineGuard.isNetworkAllowed())
    }

    // --------------------------------------------- the provider transport (acceptance)

    @Test
    fun theTransportRefusesTheRequestBeforeTheConnectionIsOpened() {
        var openedConnections = 0
        val transport = UrlConnectionProviderTransport(
            policy = OfflineOnlyNetworkPolicy { true },
            connectionFactory = { request ->
                openedConnections++
                FakeHttpURLConnection(request.url)
            },
        )

        val response = transport.execute(providerRequest())

        // The connection was never opened: no name resolution, no socket, no DNS query.
        assertEquals(0, openedConnections)
        // The caller gets the empty result of the engine, not an exception.
        assertEquals(ProviderHttpClient.REFUSED_STATUS_CODE, response.statusCode)
        assertEquals("", response.body)
    }

    @Test
    fun theTransportOpensTheConnectionWhenTheNetworkIsAllowed() {
        var openedConnections = 0
        val transport = UrlConnectionProviderTransport(
            policy = OfflineOnlyNetworkPolicy { false },
            connectionFactory = { request ->
                openedConnections++
                FakeHttpURLConnection(request.url)
            },
        )

        val failure = runCatching { transport.execute(providerRequest()) }.exceptionOrNull()

        // The connection was opened exactly once. The fake cannot answer, so the request
        // fails after the connection was opened.
        assertEquals(1, openedConnections)
        assertTrue(failure is IOException)
    }

    // ------------------------------------------- the model package download (acceptance)

    @Test
    fun theModelPackageDownloadIsRefusedWhenTheOfflineModeIsOn() = runBlocking {
        var attempts = 0
        val transport = ModelPackageTransport { request ->
            attempts++
            FakeModelDownloadResponse(payload)
        }
        val downloader = ModelPackageDownloader(
            storageRoot = tempRoot(),
            transport = transport,
            logger = ModelPackageLogger.NONE,
            policy = OfflineOnlyNetworkPolicy { true },
        )

        val result = downloader.download(manifest())

        // The download was refused before the transport was called.
        assertEquals(0, attempts)
        assertFalse(result.isSuccess)
        assertEquals(
            ModelPackageDownloadResult.Reason.TRANSPORT,
            (result as ModelPackageDownloadResult.Failed).reason,
        )
    }

    @Test
    fun theModelPackageDownloadRunsWhenTheOfflineModeIsOff() = runBlocking {
        var attempts = 0
        val transport = ModelPackageTransport { request ->
            attempts++
            FakeModelDownloadResponse(payload)
        }
        val downloader = ModelPackageDownloader(
            storageRoot = tempRoot(),
            transport = transport,
            logger = ModelPackageLogger.NONE,
            policy = OfflineOnlyNetworkPolicy { false },
        )

        val result = downloader.download(manifest())

        // The request was made exactly once and the package was installed.
        assertEquals(1, attempts)
        assertTrue(result.isSuccess)
    }

    // ------------------------------------------------ the local work (acceptance)

    @Test
    fun theLocalSuggestionsAreStillProducedWhenTheNetworkIsBlocked() = runBlocking {
        val dictionary = FakeDictionary(
            arrayListOf(wordInfo("hello", 120), wordInfo("help", 90))
        )
        val localEngine = LocalDictionaryEngine(dictionary)
        val remoteTransport = CountingTransport()
        val remoteEngine = RemoteProviderEngine(
            FakeSettings(offlineOnly = true),
            remoteTransport,
        )

        val local = localEngine.suggest(request())
        val remote = remoteEngine.suggest(request())

        // The network is blocked: nothing was sent.
        assertEquals(0, remoteTransport.callCount)
        assertTrue(remote.isEmpty())

        // The local work keeps working: the dictionary was asked and answered.
        assertEquals(1, dictionary.callCount)
        assertEquals(listOf("hello", "help"), local.map { candidate -> candidate.word })
        assertTrue(local.all { candidate -> candidate.source == CandidateSource.LOCAL_DICTIONARY })

        // The candidates of the keyboard hold the local suggestions.
        val fused = SuggestionFusion.fuse(local + remote, FusionPolicy.DEFAULT, 10)
        assertEquals(listOf("hello", "help"), fused.map { candidate -> candidate.word })
    }

    // ------------------------------------------------------------------- helpers

    private fun providerRequest(): ProviderHttpRequest = ProviderHttpRequest(
        url = "https://example.org/v1/chat/completions",
        method = "POST",
        headers = mapOf("Authorization" to "Bearer test"),
        body = "{}",
        timeoutMs = 1000,
    )

    private fun request(): SuggestRequest = SuggestRequest(
        text = "hel",
        cursorPosition = 3,
        language = "en",
        // The context holds a word: the remote engine would send a request for it, so the
        // test sees when the network was not blocked.
        ngramContext = NgramContext(NgramContext.WordInfo("hello")),
        proximityInfoHandle = 42L,
        limit = 10,
        deadlineMs = 1000L,
    )

    private fun manifest(): ModelPackageManifest = ModelPackageManifest(
        name = "test-model-en",
        version = 1,
        url = "https://example.org/models/test-model-en.gguf",
        sha256 = sha256Of(payload),
        size = payload.size.toLong(),
        license = "MIT",
        author = "the test",
        languages = listOf("en"),
        features = emptyList(),
        tokenizer = "none",
    )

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

    private fun tempRoot(): File {
        val root = File(
            System.getProperty("java.io.tmpdir"),
            "kb-offline-guard-test-" + System.nanoTime()
        )
        root.mkdirs()
        tempRoots += root
        return root
    }

    private fun wordInfo(word: String?, score: Int) = SuggestedWordInfo(
        word,
        "" /* prevWordsContext */,
        score,
        SuggestedWordInfo.KIND_CORRECTION,
        null /* sourceDict */,
        SuggestedWordInfo.NOT_AN_INDEX,
        SuggestedWordInfo.NOT_A_CONFIDENCE,
    )

    /**
     * A connection that cannot answer: the test only needs to know that it was opened.
     */
    private class FakeHttpURLConnection(url: String) : HttpURLConnection(URL(url)) {

        override fun connect() {
            throw IOException("the fake connection cannot connect")
        }

        override fun disconnect() {
            // Nothing to release.
        }

        override fun usingProxy(): Boolean = false

        override fun getOutputStream(): OutputStream =
            throw IOException("the fake connection cannot send")

        override fun getInputStream(): InputStream =
            throw IOException("the fake connection cannot answer")

        override fun getResponseCode(): Int =
            throw IOException("the fake connection cannot answer")
    }

    /**
     * A response that carries the payload of the model package.
     */
    private class FakeModelDownloadResponse(
        private val payload: ByteArray,
    ) : ModelDownloadResponse {

        override val statusCode: Int = 200

        override val contentLength: Long = payload.size.toLong()

        override val contentRangeStart: Long? = null

        override val totalLength: Long = payload.size.toLong()

        override fun bodyStream(): InputStream = ByteArrayInputStream(payload)

        override fun close() {
            // Nothing to release.
        }
    }

    /**
     * A transport that counts the requests it received.
     */
    private class CountingTransport : ProviderHttpTransport {

        var callCount: Int = 0
            private set

        override fun execute(request: ProviderHttpRequest): ProviderHttpResponse {
            callCount++
            return ProviderHttpResponse(200, "{}")
        }
    }

    /**
     * A dictionary that answers with a fixed list of suggestions.
     */
    private class FakeDictionary(
        private val suggestions: ArrayList<SuggestedWordInfo>? = arrayListOf(),
    ) : Dictionary(Dictionary.TYPE_MAIN, Locale.US) {

        var callCount: Int = 0

        override fun getNextValidCodePoints(composedData: ComposedData): ArrayList<Int>? = null

        override fun getSuggestions(
            composedData: ComposedData,
            ngramContext: NgramContext,
            proximityInfoHandle: Long,
            settingsValuesForSuggestion: SettingsValuesForSuggestion,
            sessionId: Int,
            weightForLocale: Float,
            inOutWeightOfLangModelVsSpatialModel: FloatArray,
        ): ArrayList<SuggestedWordInfo>? {
            callCount++
            return suggestions
        }

        override fun isInDictionary(word: String): Boolean = false
    }

    /**
     * The settings of the provider: the master switch is the only flag that matters here.
     */
    private class FakeSettings(
        private val enabled: Boolean = true,
        private val offlineOnly: Boolean = false,
        private val baseUrl: String = "http://127.0.0.1:11434",
    ) : ProviderSettingsSource {

        override fun read(): ProviderConfig = ProviderConfig(
            enabled = enabled,
            offlineOnly = offlineOnly,
            baseUrl = baseUrl,
            apiKey = "",
            model = "test-model",
            maxContextTokens = 32,
            timeoutMs = 1500,
            type = "openai_compatible",
        )
    }
}
