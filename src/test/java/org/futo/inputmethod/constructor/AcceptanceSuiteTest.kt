/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.constructor

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.futo.inputmethod.latin.NgramContext
import org.futo.inputmethod.latin.SuggestedWords.SuggestedWordInfo
import org.futo.inputmethod.latin.common.ComposedData
import org.futo.inputmethod.latin.common.InputPointers
import org.futo.inputmethod.latin.engine.CandidateSource
import org.futo.inputmethod.latin.engine.EngineWiring
import org.futo.inputmethod.latin.engine.ModelPackageManifest
import org.futo.inputmethod.latin.engine.ProviderSettings
import org.futo.inputmethod.latin.engine.ProviderType
import org.futo.inputmethod.latin.engine.SuggestEngine
import org.futo.inputmethod.latin.engine.SuggestRequest
import org.futo.inputmethod.latin.engine.SuggestionCandidate
import org.futo.inputmethod.latin.engine.impl.LmSuggestionSource
import org.futo.inputmethod.latin.engine.impl.LocalLmEngine
import org.futo.inputmethod.latin.engine.impl.UserDictionarySource
import org.futo.inputmethod.latin.engine.models.ModelDownloadRequest
import org.futo.inputmethod.latin.engine.models.ModelDownloadResponse
import org.futo.inputmethod.latin.engine.models.ModelPackageDownloader
import org.futo.inputmethod.latin.engine.models.ModelPackageDownloadResult
import org.futo.inputmethod.latin.engine.models.ModelPackageLogger
import org.futo.inputmethod.latin.engine.models.ModelPackageTransport
import org.futo.inputmethod.latin.engine.models.UrlConnectionModelPackageTransport
import org.futo.inputmethod.latin.engine.policy.PolicySettingsReader
import org.futo.inputmethod.latin.engine.policy.SettingsKeyPolicySettingsSource
import org.futo.inputmethod.latin.engine.provider.ProviderConfig
import org.futo.inputmethod.latin.engine.provider.ProviderHttpRequest
import org.futo.inputmethod.latin.engine.provider.ProviderHttpResponse
import org.futo.inputmethod.latin.engine.provider.ProviderHttpTransport
import org.futo.inputmethod.latin.engine.provider.ProviderLogger
import org.futo.inputmethod.latin.engine.provider.ProviderRequestLog
import org.futo.inputmethod.latin.engine.provider.ProviderSettingsSource
import org.futo.inputmethod.latin.engine.provider.RemoteProviderEngine
import org.futo.inputmethod.latin.network.NetworkSwitch
import org.futo.inputmethod.latin.network.OfflineOnlyNetworkPolicy
import org.futo.inputmethod.latin.settings.SettingsValuesForSuggestion
import org.futo.inputmethod.latin.uix.SettingsKey
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URLDecoder
import java.net.Socket
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The acceptance suite of the constructor: the checklist of the priority scenario of the owner
 * (17.12.2026) as executable tests.
 *
 * The checklist, and the test that proves each of its items:
 *
 *  1. the provider is OFF by default, not a single network call
 *     -> item01_theProviderIsOffByDefault_soNotASingleNetworkCallHappens
 *     -> item01_theWiringOfTheKeyboardCallsNoNetworkWhenTheProviderIsOffByDefault
 *  2. the provider is ON, exactly N words of the context are sent, and only the last N
 *     -> item02_theProviderIsOn_sendsExactlyNWordsAndOnlyTheLastOnes
 *  3. the offline mode is ON, not a single network call, even with the provider ON
 *     -> item03_theOfflineModeIsOn_sendsNotASingleNetworkCallEvenWithTheProviderOn
 *  4. the provider fails (error, timeout, bad answer), the local suggestions stay intact
 *     -> item04_aFailingProvider_keepsTheLocalSuggestionsIntact
 *     -> item04_aProviderThatTimesOut_keepsTheLocalSuggestionsIntact
 *     -> item04_aProviderThatAnswersGarbage_keepsTheLocalSuggestionsIntact
 *  5. a broken model package (wrong sha256) is NOT installed
 *     -> item05_aBrokenPackageWithAWrongChecksum_isNotInstalledAndLeavesNoLeftover
 *  6. a package from the url of the user installs, and the checksum is checked
 *     -> item06_aPackageFromAUserUrl_isInstalledFromTheLocalServer
 *     -> item06_theChecksumOfTheDownloadedPayloadIsComparedWithTheManifest
 *  7. the per language threshold changes the result
 *     -> item07_thePerLanguageThresholdChangesTheResult
 *  8. the LOCAL mode has not changed, the local suggestions are the same
 *     -> item08_theLocalModeIsUnchanged_theLocalSuggestionsAreTheSameBeforeAndAfterTheWiring
 *  9. not a single network call by default (the trace on a fixture)
 *     -> item09_theDefaultTraceOfAFixtureHoldsNotASingleNetworkCall
 * 10. the SPDX headers and the NOTICE are correct
 *     -> item10_everySourceOfTheConstructorCarriesTheSpdxHeader
 *     -> item10_theNoticeDescribesTheLicensesOfTheTree
 *
 * The suite runs on a plain JVM: no Robolectric and no Android runtime. The seams are the ones
 * the product already has:
 *  - RemoteProviderEngine with its ProviderSettingsSource and its NetworkPolicy;
 *  - ModelPackageDownloader with its ModelPackageTransport;
 *  - SuggestionFusion and FusionPolicy through the merge of EngineWiring;
 *  - the frozen keys of ProviderSettings;
 *  - the wiring of the engines, EngineWiring.
 *
 * No test performs a real network call: the transport of the provider and the transport of the
 * downloader are fakes, and the only server the suite starts is a local HTTP server on a
 * loopback port, that serves the bytes of the test itself.
 */
class AcceptanceSuiteTest {

    @Before
    fun setUp() {
        // The state of the master switch, of the wiring and of the journal of the provider is
        // process wide: it is reset before and after every test, so that the tests of the
        // other suites are not influenced by this one.
        EngineWiring.reset()
        ProviderRequestLog.erase()
        NetworkSwitch.setOfflineOnly(false)
    }

    @After
    fun tearDown() {
        EngineWiring.reset()
        ProviderRequestLog.erase()
        NetworkSwitch.setOfflineOnly(false)
    }

    // ===================================================================================
    // Item 1 of the checklist: the provider is OFF by default, not a single network call.
    // ===================================================================================

    /**
     * The provider is off out of the box: the frozen keys of the product say so, and the
     * transport of the provider is not called once.
     */
    @Test
    fun item01_theProviderIsOffByDefault_soNotASingleNetworkCallHappens() = runBlocking {
        val settings = DefaultProviderSettings()
        val config = settings.read()

        // The defaults of the frozen keys: the type is "off" and the provider is disabled.
        assertEquals(ProviderType.OFF.id, config.type)
        assertEquals(ProviderSettings.Type.default, config.type)
        assertFalse(config.enabled)
        assertFalse(ProviderSettings.Enabled.default)

        val transport = RecordingProviderTransport()
        val engine = RemoteProviderEngine(settings, transport, RecordingProviderLogger())

        val candidates = engine.suggest(request(ngramContextOf("hello", "world")))

        // The transport was never called: not a single network call.
        assertEquals(0, transport.callCount)
        assertNull(transport.lastRequest)
        assertTrue(candidates.isEmpty())
    }

    /**
     * The same proof on the path the keyboard uses: the wiring of the engines asks the network
     * engine, and the engine refuses to send anything while the provider is off.
     */
    @Test
    fun item01_theWiringOfTheKeyboardCallsNoNetworkWhenTheProviderIsOffByDefault() = runBlocking {
        val settings = DefaultProviderSettings()
        val transport = RecordingProviderTransport()
        EngineWiring.configure(
            settings,
            OfflineOnlyNetworkPolicy { settings.read().offlineOnly },
            RemoteProviderEngine(settings, transport, RecordingProviderLogger()),
        )

        val candidates = EngineWiring.remoteCandidates(request(ngramContextOf("hello", "world")))

        assertTrue(candidates.isEmpty())
        assertEquals(0, transport.callCount)
        assertNull(transport.lastRequest)
    }

    // ===================================================================================
    // Item 2 of the checklist: the provider is ON, exactly N words are sent, the last N.
    // ===================================================================================

    /**
     * The provider is on: the body of the request carries exactly N words, and they are the
     * last N words of the context. The number and the identity of the words are both checked.
     */
    @Test
    fun item02_theProviderIsOn_sendsExactlyNWordsAndOnlyTheLastOnes() = runBlocking {
        val words = listOf("one", "two", "three", "four", "five", "six", "seven")
        val maxContextTokens = 3
        val transport = RecordingProviderTransport(content = "alpha")
        val engine = RemoteProviderEngine(
            FakeProviderSettings(maxContextTokens = maxContextTokens),
            transport,
            RecordingProviderLogger(),
        )

        engine.suggest(request(ngramContextOf(*words.toTypedArray()), text = "typing now"))

        assertEquals(1, transport.callCount)
        val sent = transport.lastRequest
        assertNotNull(sent)
        val body = sent!!.body!!
        val sentWords = contentOf(body).split(" ").filter { word -> word.isNotBlank() }

        // Exactly N words are sent, not more and not less.
        assertEquals(maxContextTokens, sentWords.size)
        // And they are the LAST words of the context, in the order of the context.
        assertEquals(words.takeLast(maxContextTokens), sentWords)
        // The older words of the context never travel.
        for (older in words.dropLast(maxContextTokens)) {
            assertFalse("the word " + older + " must not travel", body.contains(older))
        }
        // The word that is being typed never travels.
        assertFalse(body.contains("typing now"))
        // The journal of the provider counts the words that were sent.
        val entry = ProviderRequestLog.entries().last()
        assertEquals(maxContextTokens, entry.requestWords)
    }

    // ===================================================================================
    // Item 3 of the checklist: the offline mode is ON, not a single network call.
    // ===================================================================================

    /**
     * The offline mode is the master switch: with the provider ON, the transport of the
     * provider is still never called.
     */
    @Test
    fun item03_theOfflineModeIsOn_sendsNotASingleNetworkCallEvenWithTheProviderOn() = runBlocking {
        val transport = RecordingProviderTransport()
        val settings = FakeProviderSettings(
            enabled = true,
            offlineOnly = true,
            type = ProviderType.OPENAI_COMPATIBLE.id,
        )
        val engine = RemoteProviderEngine(settings, transport, RecordingProviderLogger())

        val candidates = engine.suggest(request(ngramContextOf("hello", "world")))

        // The transport was not called at all: the request never left the device.
        assertEquals(0, transport.callCount)
        assertNull(transport.lastRequest)
        assertTrue(candidates.isEmpty())
    }

    /**
     * The same proof on the path of the wiring: the guard of the application refuses the
     * request before the engine is called.
     */
    @Test
    fun item03_theOfflineModeOfTheWiring_sendsNotASingleNetworkCallEvenWithTheProviderOn() =
        runBlocking {
            val transport = RecordingProviderTransport()
            val settings = FakeProviderSettings(
                enabled = true,
                offlineOnly = true,
                type = ProviderType.OPENAI_COMPATIBLE.id,
            )
            EngineWiring.configure(
                settings,
                OfflineOnlyNetworkPolicy { settings.read().offlineOnly },
                RemoteProviderEngine(settings, transport, RecordingProviderLogger()),
            )

            val candidates = EngineWiring.remoteCandidates(request(ngramContextOf("hello")))

            assertTrue(candidates.isEmpty())
            assertEquals(0, transport.callCount)
            assertNull(transport.lastRequest)
        }

    // ===================================================================================
    // Item 4 of the checklist: the provider fails, the local suggestions stay intact.
    // ===================================================================================

    /**
     * The provider fails with an error: the engine answers with no candidate, it never throws,
     * and the local suggestions of the keyboard are the same objects with the same scores.
     */
    @Test
    fun item04_aFailingProvider_keepsTheLocalSuggestionsIntact() = runBlocking {
        val transport = RecordingProviderTransport(failure = IOException("the server is down"))
        val engine = RemoteProviderEngine(FakeProviderSettings(), transport, RecordingProviderLogger())

        val candidates = engine.suggest(request(ngramContextOf("hello")))

        // No exception escapes, no candidate is invented.
        assertTrue(candidates.isEmpty())
        assertEquals(1, transport.callCount)

        // The local suggestions of the keyboard survive the failure untouched.
        val local = localSuggestions()
        val merged = EngineWiring.merge(local, candidates)
        assertEquals(local.size, merged.size)
        for (index in local.indices) {
            assertSame(local[index], merged[index])
            assertEquals(local[index].mWord, merged[index].mWord)
            assertEquals(local[index].mScore, merged[index].mScore)
        }
    }

    /**
     * The provider times out: the answer that comes too late is dropped, and the local
     * suggestions stay intact.
     */
    @Test
    fun item04_aProviderThatTimesOut_keepsTheLocalSuggestionsIntact() = runBlocking {
        val transport = RecordingProviderTransport(delayMs = 5_000L)
        val engine = RemoteProviderEngine(
            FakeProviderSettings(timeoutMs = 100),
            transport,
            RecordingProviderLogger(),
        )

        val startedAt = System.nanoTime()
        val candidates = engine.suggest(request(ngramContextOf("hello")))
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L

        assertTrue(candidates.isEmpty())
        assertTrue("the deadline must hold: " + elapsedMs + "ms", elapsedMs < 4_000L)

        val local = localSuggestions()
        val merged = EngineWiring.merge(local, candidates)
        assertEquals(local.size, merged.size)
        assertSame(local[0], merged[0])
    }

    /**
     * The provider answers something that cannot be understood: the answer is dropped, and the
     * local suggestions stay intact.
     */
    @Test
    fun item04_aProviderThatAnswersGarbage_keepsTheLocalSuggestionsIntact() = runBlocking {
        val transport = RecordingProviderTransport(body = "this is not a chat completion")
        val engine = RemoteProviderEngine(FakeProviderSettings(), transport, RecordingProviderLogger())

        val candidates = engine.suggest(request(ngramContextOf("hello")))

        assertTrue(candidates.isEmpty())
        assertEquals(1, transport.callCount)

        val local = localSuggestions()
        val merged = EngineWiring.merge(local, candidates)
        assertEquals(local.size, merged.size)
        assertSame(local[0], merged[0])
    }

    /**
     * The same proof on the path of the wiring: a network engine that throws does not break
     * the suggestion path, the local suggestions are kept.
     */
    @Test
    fun item04_aBrokenNetworkEngine_doesNotBreakTheSuggestionPath() {
        val settings = FakeProviderSettings()
        EngineWiring.configure(
            settings,
            OfflineOnlyNetworkPolicy { false },
            FailingNetworkEngine(),
        )
        val local = localSuggestions()

        val added = EngineWiring.remoteSuggestions(local, requestContext())

        assertTrue(added.isEmpty())
        assertEquals(3, local.size)
        assertEquals("hello", local[0].mWord)
        assertEquals(120, local[0].mScore)
    }

    // ===================================================================================
    // Item 5 of the checklist: a broken package (wrong sha256) is NOT installed.
    // ===================================================================================

    /**
     * The payload that does not match the checksum of the manifest is not installed, and the
     * storage holds no half installed package: no package directory, no payload, no manifest
     * and no temporary file.
     */
    @Test
    fun item05_aBrokenPackageWithAWrongChecksum_isNotInstalledAndLeavesNoLeftover() = runBlocking {
        val root = temporaryStorage()
        try {
            val transport = FakeModelPackageTransport(packagePayload())
            val downloader = ModelPackageDownloader(root, transport, ModelPackageLogger.NONE)
            val broken = manifest(sha256 = "0".repeat(64))

            val result = downloader.download(broken)

            // The download failed on the checksum, not on the transport: the bytes were there.
            assertFalse("the package must not be installed", result.isSuccess)
            val failure = result as ModelPackageDownloadResult.Failed
            assertEquals(ModelPackageDownloadResult.Reason.CHECKSUM_MISMATCH, failure.reason)
            assertEquals(1, transport.callCount)

            // The package is not in the registry.
            assertTrue(downloader.installedPackages().isEmpty())
            assertNull(downloader.installedPackage(downloader.packageKey(broken)))

            // The storage holds no half installed package.
            assertFalse(downloader.packageDir(broken).exists())
            assertFalse(File(downloader.packageDir(broken), "manifest.json").exists())
            val leftovers = root.listFiles()?.map { file -> file.name }?.sorted() ?: emptyList()
            assertTrue("the storage must be empty, it holds " + leftovers, leftovers.isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    // ===================================================================================
    // Item 6 of the checklist: a package from the url of the user installs.
    // ===================================================================================

    /**
     * The url of the user points at a local server of the test: the package is downloaded
     * through the production transport, the checksum of the manifest is verified, and the
     * package is installed in the private storage.
     *
     * The server of the test listens on a loopback port that the operating system chose, it
     * answers the bytes of the test itself, and it is stopped at the end of the test.
     */
    @Test
    fun item06_aPackageFromAUserUrl_isInstalledFromTheLocalServer() = runBlocking {
        val payload = packagePayload()
        val server = LocalModelServer(payload)
        server.start()
        val root = temporaryStorage()
        try {
            val userUrl = server.url("/models/ml4_q6_k-en.gguf")
            val downloader = ModelPackageDownloader(
                root,
                UrlConnectionModelPackageTransport(),
                ModelPackageLogger.NONE,
            )
            val manifest = manifest(url = userUrl, sha256 = sha256Of(payload))

            val result = downloader.download(manifest)

            // The download went through the real transport, to the local server only.
            assertTrue("the package must be installed", result.isSuccess)
            assertEquals(1, server.requestCount)
            assertEquals("/models/ml4_q6_k-en.gguf", server.lastPath)
            assertTrue(userUrl.startsWith("http://127.0.0.1:"))

            // The package is installed, and the registry knows it.
            val installed = downloader.installedPackage(downloader.packageKey(manifest))
            assertNotNull(installed)
            assertTrue(installed!!.installed)
            assertEquals(1, downloader.installedPackages().size)

            // The payload on disk is the one the server sent, and its sha256 is the one of
            // the manifest: the checksum was checked before the payload took its final name.
            val payloadFile = File(installed.payloadPath)
            assertTrue(payloadFile.isFile)
            val installedBytes = payloadFile.readBytes()
            assertEquals(payload.size, installedBytes.size)
            assertEquals(manifest.sha256, sha256Of(installedBytes))
        } finally {
            root.deleteRecursively()
            server.stop()
        }
    }

    /**
     * The checksum of the manifest is really compared with the checksum of the downloaded
     * bytes: the same server, the same bytes, a wrong checksum in the manifest, and the
     * package is not installed.
     */
    @Test
    fun item06_theChecksumOfTheDownloadedPayloadIsComparedWithTheManifest() = runBlocking {
        val payload = packagePayload()
        val server = LocalModelServer(payload)
        server.start()
        val root = temporaryStorage()
        try {
            val downloader = ModelPackageDownloader(
                root,
                UrlConnectionModelPackageTransport(),
                ModelPackageLogger.NONE,
            )
            val manifest = manifest(
                url = server.url("/models/ml4_q6_k-en.gguf"),
                sha256 = "1".repeat(64),
            )

            val result = downloader.download(manifest)

            assertFalse("the package must not be installed", result.isSuccess)
            val failure = result as ModelPackageDownloadResult.Failed
            assertEquals(ModelPackageDownloadResult.Reason.CHECKSUM_MISMATCH, failure.reason)
            assertEquals(1, server.requestCount)
            assertTrue(downloader.installedPackages().isEmpty())
            val leftovers = root.listFiles()?.map { file -> file.name }?.sorted() ?: emptyList()
            assertTrue("the storage must be empty, it holds " + leftovers, leftovers.isEmpty())
        } finally {
            root.deleteRecursively()
            server.stop()
        }
    }

    // ===================================================================================
    // Item 7 of the checklist: the per language threshold changes the result.
    // ===================================================================================

    /**
     * Two languages, two thresholds, two results: the override of the language wins over the
     * common value, the threshold reaches the call of the model, and the candidate whose
     * confidence does not reach the threshold is kept for one language and dropped for the
     * other one.
     *
     * The native model itself cannot be loaded in a JVM test: the proof stops at the value
     * the model call receives and at its effect on the list of the candidates.
     */
    @Test
    fun item07_thePerLanguageThresholdChangesTheResult() = runBlocking {
        val reader = FakePolicyReader(mapOf(
            "policy_autocorrect_threshold" to 4.0f,
            "policy_autocorrect_overrides" to """{"en": 4.5, "de": 3.8}""",
            "policy_relative_ratio" to 2.5f,
            "policy_min_context_len" to 1,
            "policy_personal_weight" to 1.0f,
            "policy_enable_local_lm" to true,
        ))
        val source = SettingsKeyPolicySettingsSource(reader)

        // The threshold of a language is the override of that language.
        assertEquals(4.5f, source.autocorrectThreshold("en"), 0.0001f)
        assertEquals(3.8f, source.autocorrectThreshold("de"), 0.0001f)
        // A language without an override keeps the common value.
        assertEquals(4.0f, source.autocorrectThreshold("fr"), 0.0001f)
        assertNotEquals(source.autocorrectThreshold("en"), source.autocorrectThreshold("de"))

        // The threshold of the language of the model reaches the call of the model.
        val enModel = ThresholdModelSource(Locale.forLanguageTag("en"))
        val deModel = ThresholdModelSource(Locale.forLanguageTag("de"))
        assertEquals(
            4.5f,
            LocalLmEngine.thresholdProvider(source, enModel).invoke(),
            0.0001f,
        )
        assertEquals(
            3.8f,
            LocalLmEngine.thresholdProvider(source, deModel).invoke(),
            0.0001f,
        )

        // And the result is different: the candidate of a confidence of 4.0 reaches the
        // threshold of "de" and does not reach the threshold of "en".
        val enEngine = LocalLmEngine(
            source = enModel,
            userDictionarySource = EmptyUserDictionary(),
            autocorrectThresholdProvider = LocalLmEngine.thresholdProvider(source, enModel),
            bannedWordsProvider = { arrayOf() },
        )
        val deEngine = LocalLmEngine(
            source = deModel,
            userDictionarySource = EmptyUserDictionary(),
            autocorrectThresholdProvider = LocalLmEngine.thresholdProvider(source, deModel),
            bannedWordsProvider = { arrayOf() },
        )

        val enCandidates = enEngine.suggest(request(language = "en", deadlineMs = 1_000L))
        val deCandidates = deEngine.suggest(request(language = "de", deadlineMs = 1_000L))

        assertTrue("the candidate must not reach the threshold of en", enCandidates.isEmpty())
        assertEquals(listOf("hallo"), deCandidates.map { candidate -> candidate.word })
        assertEquals(4.5f, enModel.askedThreshold!!, 0.0001f)
        assertEquals(3.8f, deModel.askedThreshold!!, 0.0001f)
    }

    // ===================================================================================
    // Item 8 of the checklist: the LOCAL mode has not changed.
    // ===================================================================================

    /**
     * The local path of the keyboard is the same before and after the wiring of the
     * constructor: the local suggestions are the same objects, in the same order, with the
     * same scores, and the wiring never asks the local engines a second time.
     */
    @Test
    fun item08_theLocalModeIsUnchanged_theLocalSuggestionsAreTheSameBeforeAndAfterTheWiring() {
        val local = localSuggestions()
        val localEngine = CountingLocalEngine()
        EngineWiring.registerEngine(localEngine)

        // The merge of the wiring, with a network candidate and without one.
        val withoutNetwork = EngineWiring.merge(local, emptyList(), 40)
        val withNetwork = EngineWiring.merge(
            local,
            listOf(SuggestionCandidate("alpha", 2f, CandidateSource.REMOTE)),
            40,
        )

        // The local suggestions are the same objects, in the same order, with the same scores.
        for (index in local.indices) {
            assertSame(local[index], withoutNetwork[index])
            assertEquals(local[index].mScore, withoutNetwork[index].mScore)
        }
        assertEquals(listOf("hello", "help", "hell"), withoutNetwork.map { info -> info.mWord })
        assertEquals(listOf(120, 90, 60), withoutNetwork.map { info -> info.mScore })

        // The local suggestions keep their order between them when a network word is added.
        val localWordsInMerged = withNetwork.filter { info -> info.mWord in local.map { it.mWord } }
        assertEquals(listOf("hello", "help", "hell"), localWordsInMerged.map { info -> info.mWord })
        assertSame(local[0], localWordsInMerged[0])
        assertSame(local[1], localWordsInMerged[1])
        assertSame(local[2], localWordsInMerged[2])

        // The wiring never asks the local engines: the local path is not computed twice.
        assertEquals(0, localEngine.callCount)
    }

    /**
     * The whole path of the keyboard: the local suggestions are an input of the merge, and the
     * words of the network are only added, so that the local path is left alone.
     */
    @Test
    fun item08_theWordsOfTheNetworkAreOnlyAddedToTheLocalSuggestions() = runBlocking {
        val transport = RecordingProviderTransport(content = "alpha, beta")
        val settings = FakeProviderSettings()
        EngineWiring.configure(
            settings,
            OfflineOnlyNetworkPolicy { false },
            RemoteProviderEngine(settings, transport, RecordingProviderLogger()),
        )
        val local = localSuggestions()

        val added = EngineWiring.remoteSuggestions(local, requestContext())

        // The network engine was asked, and its words are new suggestions.
        assertEquals(1, transport.callCount)
        assertEquals(listOf("alpha", "beta"), added.map { info -> info.mWord })
        for (info in added) {
            assertFalse("the local path must not be touched", local.contains(info))
        }
        // The local suggestions of the caller are the same list, unchanged.
        assertEquals(listOf("hello", "help", "hell"), local.map { info -> info.mWord })
        assertEquals(listOf(120, 90, 60), local.map { info -> info.mScore })
    }

    // ===================================================================================
    // Item 9 of the checklist: not a single network call by default (the trace on a fixture).
    // ===================================================================================

    /**
     * The trace of a request made with the default configuration holds no network call: the
     * journal of the provider says that the request was refused before it was sent, it holds
     * no word and no status code, and the transport was never called.
     */
    @Test
    fun item09_theDefaultTraceOfAFixtureHoldsNotASingleNetworkCall() = runBlocking {
        val transport = RecordingProviderTransport()
        val engine = RemoteProviderEngine(
            DefaultProviderSettings(),
            transport,
            RecordingProviderLogger(),
        )

        engine.suggest(request(ngramContextOf("hello", "world")))

        // The trace of the run.
        val entries = ProviderRequestLog.entries()
        assertEquals(1, entries.size)
        val entry = entries[0]
        assertEquals(ProviderRequestLog.REASON_OFF, entry.reason)
        assertEquals(0, entry.requestWords)
        assertEquals(0, entry.requestChars)
        assertNull(entry.httpStatus)
        assertNull(entry.requestContent)
        assertNull(entry.responseContent)

        // And the network was never touched.
        assertEquals(0, transport.callCount)
        assertNull(transport.lastRequest)
    }

    // ===================================================================================
    // Item 10 of the checklist: the SPDX headers and the NOTICE are correct.
    // ===================================================================================

    /**
     * Every source file of the constructor carries the SPDX header.
     *
     * The working notes of the tree (the documents under docs/build and docs/parallel) and the
     * files of the harness of the agents (tools/agent) are reported, but they do not make the
     * test fail: they are not sources of the product, they are notes and a worktree harness.
     * A source file of the constructor without the header does make the test fail, and the
     * message names it.
     */
    @Test
    fun item10_everySourceOfTheConstructorCarriesTheSpdxHeader() {
        val root = repoRoot()

        val sources = constructorSourceFiles(root)
        assertTrue("the sources of the constructor were not found", sources.isNotEmpty())
        val sourcesWithoutHeader = sources.filter { file -> !hasSpdxHeader(file) }
        assertTrue(
            "these files of the constructor have no SPDX header: "
                + sourcesWithoutHeader.joinToString(", ") { file -> relative(root, file) },
            sourcesWithoutHeader.isEmpty(),
        )

        // The documents of the tree are reported: the working notes are allowed to have no
        // header, a document that is not a working note is not.
        val documentsWithoutHeader = documentationFiles(root).filter { file -> !hasSpdxHeader(file) }
        val unexpected = documentsWithoutHeader.filter { file -> relative(root, file) !in WORKING_NOTES }
        assertTrue(
            "these documents are not working notes and have no SPDX header: "
                + unexpected.joinToString(", ") { file -> relative(root, file) },
            unexpected.isEmpty(),
        )

        // The harness of the agents is reported only: it is not a source of the product and
        // not a document of the product, therefore it does not make the test fail.
        val toolsWithoutHeader = toolFiles(root).filter { file -> !hasSpdxHeader(file) }
        println(
            "the files of the tree without the SPDX header: "
                + (documentsWithoutHeader + toolsWithoutHeader)
                    .joinToString(", ") { file -> relative(root, file) },
        )
    }

    /**
     * The NOTICE describes the licenses of the tree: the license of the upstream code, the
     * license of the files the constructor added, and the header they carry.
     */
    @Test
    fun item10_theNoticeDescribesTheLicensesOfTheTree() {
        val root = repoRoot()
        val notice = File(root, "NOTICE")
        assertTrue("the NOTICE is missing", notice.isFile)
        val text = notice.readText()

        // The notice of the modification, as the license of the upstream requires it.
        assertTrue(text.contains("modified version of FUTO Keyboard"))
        assertTrue(text.contains("FUTO Source First License"))
        // The license of the files the constructor added.
        assertTrue(text.contains("SPDX-License-Identifier: Apache-2.0"))
        assertTrue(text.contains("java/src/org/futo/inputmethod/latin/engine/**"))
        assertTrue(text.contains("tools/agent/**"))
        assertTrue(text.contains("docs/**"))
        // The text of the Apache License 2.0 is in the file.
        assertTrue(text.contains("Apache License"))
        assertTrue(text.contains("Version 2.0"))
        // The license of the upstream code is in the tree.
        assertTrue(File(root, "LICENSE.md").isFile)
    }

    // ===================================================================================
    // The helpers
    // ===================================================================================

    /**
     * The local suggestions of the keyboard, in the order of the strip.
     */
    private fun localSuggestions(): List<SuggestedWordInfo> = listOf(
        wordInfo("hello", 120),
        wordInfo("help", 90),
        wordInfo("hell", 60),
    )

    private fun wordInfo(word: String, score: Int): SuggestedWordInfo = SuggestedWordInfo(
        word,
        "" /* prevWordsContext */,
        score,
        SuggestedWordInfo.KIND_CORRECTION,
        null /* sourceDict */,
        SuggestedWordInfo.NOT_AN_INDEX,
        SuggestedWordInfo.NOT_A_CONFIDENCE,
    )

    /**
     * The request of the engines, built by hand: the request of the wiring needs a composed
     * data of the caller.
     */
    private fun request(
        ngramContext: NgramContext = ngramContextOf("hello"),
        text: String = "typing now",
        language: String = "en",
        limit: Int = 10,
        deadlineMs: Long = 0L,
        proximityInfoHandle: Long = 4242L,
    ): SuggestRequest = SuggestRequest(
        text = text,
        cursorPosition = text.length,
        language = language,
        ngramContext = ngramContext,
        proximityInfoHandle = proximityInfoHandle,
        limit = limit,
        deadlineMs = deadlineMs,
    )

    private fun requestContext(): EngineWiring.RequestContext = EngineWiring.RequestContext(
        composedData = ComposedData(InputPointers(0), false, "hel"),
        ngramContext = ngramContextOf("hello"),
        proximityInfoHandle = 4242L,
        settingsValuesForSuggestion = SettingsValuesForSuggestion(false, false),
        sessionId = 7,
        locale = Locale.US,
        weightForLocale = 1.0f,
    )

    /**
     * The context of the request: the words are given in the chronological order, the context
     * keeps the most recent word first.
     */
    private fun ngramContextOf(vararg words: String): NgramContext {
        val infos = words.reversed().map { word -> NgramContext.WordInfo(word) }.toTypedArray()
        return NgramContext(*infos)
    }

    /**
     * The content of the message of a chat completion request.
     */
    private fun contentOf(body: String): String {
        val root = JSON.parseToJsonElement(body).jsonObject
        val messages = root["messages"]!!.jsonArray
        val message = messages[0].jsonObject
        return message["content"]!!.jsonPrimitive.content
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

    private fun packagePayload(): ByteArray = ByteArray(4096) { ((it * 31) % 251).toByte() }

    private fun manifest(
        url: String = "https://example.org/models/ml4_q6_k-en.gguf",
        sha256: String = sha256Of(packagePayload()),
        size: Long = packagePayload().size.toLong(),
    ): ModelPackageManifest = ModelPackageManifest(
        name = "ml4_q6_k-en",
        version = 3,
        url = url,
        sha256 = sha256,
        size = size,
        license = "MIT",
        author = "the constructor",
        languages = listOf("en"),
        features = listOf("base_v1"),
        tokenizer = "SentencePiece",
        baseModel = "ml4_q6_k",
        adapter = null,
        minAppVersion = 1,
    )

    private fun temporaryStorage(): File {
        val root = File(
            System.getProperty("java.io.tmpdir"),
            "kb-constructor-acceptance-" + System.nanoTime(),
        )
        root.mkdirs()
        return root
    }

    // ---------------------------------------------------------------- the files of the tree

    /**
     * The root of the repository, the one the sources of the product live in.
     *
     * The root is searched from the working directory of the test and from the place of the
     * classes of the test: the test must not depend on the directory it is started from.
     */
    private fun repoRoot(): File {
        val starts = listOf(File("").absoluteFile, codeLocation())
        for (start in starts) {
            var dir: File? = start
            while (dir != null) {
                if (File(dir, "NOTICE").isFile &&
                    File(dir, "java/src/org/futo/inputmethod/latin/engine").isDirectory
                ) {
                    return dir
                }
                dir = dir.parentFile
            }
        }
        throw AssertionError("the root of the repository was not found")
    }

    /**
     * The place of the classes of the test, the directory of the build of the tree.
     */
    private fun codeLocation(): File? = try {
        val location = AcceptanceSuiteTest::class.java.protectionDomain.codeSource?.location
        if (location == null) null else File(URLDecoder.decode(location.path, "UTF-8"))
    } catch (e: Exception) {
        null
    }

    private fun relative(root: File, file: File): String =
        file.absolutePath.removePrefix(root.absolutePath).trimStart('/', '\\').replace('\\', '/')

    /**
     * The source files of the constructor.
     *
     * The directories that hold only files of the constructor are scanned as a whole. The
     * directories that also hold files of the upstream keyboard (the network package and the
     * model manager) are named file by file, so that the files of the upstream are not
     * mistaken for files of the constructor.
     */
    private fun constructorSourceFiles(root: File): List<File> {
        val files = ArrayList<File>()
        for (directory in CONSTRUCTOR_SOURCE_DIRECTORIES) {
            val dir = File(root, directory)
            assertTrue("the directory of the constructor is missing: " + directory, dir.isDirectory)
            files.addAll(dir.walkTopDown().filter { file -> file.isFile }.toList())
        }
        for (path in CONSTRUCTOR_SOURCE_FILES) {
            val file = File(root, path)
            assertTrue("the file of the constructor is missing: " + path, file.isFile)
            files.add(file)
        }
        return files.sortedBy { file -> file.path }
    }

    /**
     * The documents of the constructor.
     */
    private fun documentationFiles(root: File): List<File> {
        val dir = File(root, "docs")
        assertTrue("the documents of the constructor are missing", dir.isDirectory)
        return dir.walkTopDown().filter { file -> file.isFile }.toList().sortedBy { file -> file.path }
    }

    /**
     * The harness of the parallel agents. It is not a source file of the product: the files
     * are reported, they do not make the test fail.
     */
    private fun toolFiles(root: File): List<File> {
        val dir = File(root, "tools/agent")
        assertTrue("the harness of the agents is missing", dir.isDirectory)
        return dir.walkTopDown().filter { file -> file.isFile }.toList().sortedBy { file -> file.path }
    }

    /**
     * Whether the file carries the SPDX header, somewhere in its first lines.
     */
    private fun hasSpdxHeader(file: File): Boolean {
        val head = file.useLines { lines -> lines.take(SPDX_HEADER_LINES).toList() }.joinToString("\n")
        return head.contains("SPDX-License-Identifier")
    }

    // ------------------------------------------------------------------------- the fakes

    /**
     * The settings of the provider, read from the frozen keys of the product with their
     * default values: this is the configuration the user gets when nothing was touched.
     */
    private class DefaultProviderSettings : ProviderSettingsSource {
        override fun read(): ProviderConfig = ProviderConfig(
            enabled = ProviderSettings.Enabled.default,
            offlineOnly = ProviderSettings.OfflineOnly.default,
            baseUrl = ProviderSettings.BaseUrl.default,
            apiKey = ProviderSettings.ApiKey.default,
            model = ProviderSettings.Model.default,
            maxContextTokens = ProviderSettings.MaxContextTokens.default,
            timeoutMs = ProviderSettings.TimeoutMs.default,
            type = ProviderSettings.Type.default,
            logWriteContent = ProviderSettings.LogWriteContent.default,
        )
    }

    /**
     * The settings of the provider, written by hand for the tests that need a provider that
     * is on.
     */
    private class FakeProviderSettings(
        private val enabled: Boolean = true,
        private val offlineOnly: Boolean = false,
        private val baseUrl: String = "http://127.0.0.1:11434",
        private val apiKey: String = "",
        private val model: String = "test-model",
        private val maxContextTokens: Int = 32,
        private val timeoutMs: Int = 1500,
        private val type: String = ProviderType.OPENAI_COMPATIBLE.id,
    ) : ProviderSettingsSource {
        override fun read(): ProviderConfig = ProviderConfig(
            enabled = enabled,
            offlineOnly = offlineOnly,
            baseUrl = baseUrl,
            apiKey = apiKey,
            model = model,
            maxContextTokens = maxContextTokens,
            timeoutMs = timeoutMs,
            type = type,
        )
    }

    /**
     * The transport of the provider: it counts the calls, it never touches the network.
     */
    private class RecordingProviderTransport(
        private val content: String = "alpha, beta",
        private val body: String? = null,
        private val failure: Throwable? = null,
        private val delayMs: Long = 0L,
    ) : ProviderHttpTransport {

        var callCount: Int = 0
            private set

        var lastRequest: ProviderHttpRequest? = null
            private set

        override fun execute(request: ProviderHttpRequest): ProviderHttpResponse {
            callCount++
            lastRequest = request
            if (delayMs > 0L) {
                try {
                    Thread.sleep(delayMs)
                } catch (e: InterruptedException) {
                    // The deadline of the request interrupted the call.
                    throw IOException("the call was interrupted")
                }
            }
            failure?.let { throw it }
            val responseBody = body
                ?: """{"choices":[{"message":{"role":"assistant","content":"$content"}}]}"""
            return ProviderHttpResponse(statusCode = 200, body = responseBody)
        }
    }

    /**
     * The logger of the provider: it keeps the messages, so that a test can look at them.
     */
    private class RecordingProviderLogger : ProviderLogger {
        val messages: MutableList<String> = mutableListOf()
        override fun log(message: String) {
            messages.add(message)
        }
    }

    /**
     * The transport of the downloader: it serves the bytes of the test, it never touches the
     * network.
     */
    private class FakeModelPackageTransport(private val payload: ByteArray) : ModelPackageTransport {

        var callCount: Int = 0
            private set

        override fun open(request: ModelDownloadRequest): ModelDownloadResponse {
            callCount++
            return object : ModelDownloadResponse {
                override val statusCode: Int = 200
                override val contentLength: Long = payload.size.toLong()
                override val contentRangeStart: Long? = null
                override val totalLength: Long = payload.size.toLong()
                override fun bodyStream(): InputStream = ByteArrayInputStream(payload)
                override fun close() {}
            }
        }
    }

    /**
     * A network engine that fails: the wiring must turn the failure into no candidate.
     */
    private class FailingNetworkEngine : SuggestEngine {
        override val id: String = "failing_remote"
        override val requiresNetwork: Boolean = true
        override suspend fun suggest(request: SuggestRequest): List<SuggestionCandidate> {
            throw IOException("the provider is broken")
        }
    }

    /**
     * A local engine that counts the calls: the wiring must never ask it a second time.
     */
    private class CountingLocalEngine : SuggestEngine {
        override val id: String = "local_dictionary"
        override val requiresNetwork: Boolean = false
        var callCount: Int = 0
            private set

        override suspend fun suggest(request: SuggestRequest): List<SuggestionCandidate> {
            callCount++
            return emptyList()
        }
    }

    /**
     * The model of the language model, with the rule of the selection of the native code: a
     * candidate is kept when its confidence reaches the threshold.
     */
    private class ThresholdModelSource(
        override val modelLocale: Locale,
    ) : LmSuggestionSource {

        var askedThreshold: Float? = null
            private set

        override suspend fun getSuggestions(
            composedData: ComposedData,
            ngramContext: NgramContext,
            proximityInfoHandle: Long,
            autocorrectThreshold: Float,
            personalDictionary: List<String>,
            bannedWords: Array<String>,
        ): ArrayList<SuggestedWordInfo>? {
            askedThreshold = autocorrectThreshold
            val word = if (modelLocale.language == "de") "hallo" else "hello"
            val confidence = 4.0f
            if (confidence < autocorrectThreshold) {
                return ArrayList()
            }
            return arrayListOf(
                SuggestedWordInfo(
                    word,
                    "",
                    100,
                    SuggestedWordInfo.KIND_PREDICTION,
                    null,
                    0,
                    0,
                ),
            )
        }
    }

    /**
     * The user dictionary of the test: it is empty.
     */
    private class EmptyUserDictionary : UserDictionarySource {
        override fun getWords(locales: List<Locale>): List<String> = emptyList()
    }

    /**
     * The reader of the settings of the policy: it knows the frozen keys only.
     */
    private class FakePolicyReader(private val values: Map<String, Any>) : PolicySettingsReader {
        @Suppress("UNCHECKED_CAST")
        override fun <T> get(key: SettingsKey<T>): T {
            val name = key.key.name
            val value = values[name] ?: throw AssertionError("unknown settings key: " + name)
            return value as T
        }
    }

    /**
     * The local server of the test: it listens on a loopback port of the operating system, it
     * answers the bytes of the test, and it is stopped at the end of the test.
     *
     * The server is a plain socket of the JDK: the test needs no library, and the port is a
     * loopback port, so that the test never reaches the network.
     */
    private class LocalModelServer(private val payload: ByteArray) {

        private var server: ServerSocket? = null
        private val paths = CopyOnWriteArrayList<String>()

        val requestCount: Int get() = paths.size

        val lastPath: String? get() = paths.lastOrNull()

        fun start() {
            val created = ServerSocket(0, 1, InetAddress.getByName(LOOPBACK))
            server = created
            val thread = Thread {
                while (!created.isClosed) {
                    try {
                        answer(created.accept())
                    } catch (e: IOException) {
                        // The socket was closed: the server is stopped.
                        break
                    }
                }
            }
            thread.isDaemon = true
            thread.start()
        }

        fun url(path: String): String =
            "http://" + LOOPBACK + ":" + server!!.localPort + path

        fun stop() {
            try {
                server?.close()
            } catch (e: IOException) {
                // The socket was already closed.
            }
            server = null
        }

        /**
         * Answers one request of the client with the bytes of the test.
         */
        private fun answer(client: Socket) {
            client.use { socket ->
                val reader = BufferedReader(
                    InputStreamReader(socket.getInputStream(), Charsets.ISO_8859_1),
                )
                val requestLine = reader.readLine() ?: return
                // The headers of the request end with an empty line.
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                }
                val target = requestLine.split(" ").getOrNull(1) ?: "/"
                paths.add(target)
                val head = (
                    "HTTP/1.1 200 OK\r\n" +
                        "Content-Type: application/octet-stream\r\n" +
                        "Content-Length: " + payload.size + "\r\n" +
                        "Connection: close\r\n" +
                        "\r\n"
                    )
                val out = socket.getOutputStream()
                out.write(head.toByteArray(Charsets.ISO_8859_1))
                out.write(payload)
                out.flush()
            }
        }
    }

    private companion object {

        /** The host of the local server of the test: a loopback address, never the network. */
        const val LOOPBACK = "127.0.0.1"

        /** The number of lines the header of a file may use. */
        const val SPDX_HEADER_LINES = 20

        val JSON = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        /**
         * The directories that hold only files of the constructor.
         */
        val CONSTRUCTOR_SOURCE_DIRECTORIES = listOf(
            "java/src/org/futo/inputmethod/latin/engine",
            "java/src/org/futo/inputmethod/latin/uix/settings/pages/constructor",
            "java/src/org/futo/inputmethod/latin/uix/settings/pages/provider",
            "java/src/org/futo/inputmethod/latin/uix/settings/pages/quality",
            "src/test/java/org/futo/inputmethod",
        )

        /**
         * The files of the constructor that live in a directory that also holds files of the
         * upstream keyboard.
         */
        val CONSTRUCTOR_SOURCE_FILES = listOf(
            "java/src/org/futo/inputmethod/latin/network/NetworkPolicy.kt",
            "java/src/org/futo/inputmethod/latin/network/OfflineGuard.kt",
            "java/src/org/futo/inputmethod/latin/uix/settings/pages/modelmanager/CatalogList.kt",
            "java/src/org/futo/inputmethod/latin/uix/settings/pages/modelmanager/CatalogUiState.kt",
            "java/src/org/futo/inputmethod/latin/uix/settings/pages/modelmanager/CatalogViewModel.kt",
            "java/src/org/futo/inputmethod/latin/xlm/InstalledModelResolver.kt",
        )

        /**
         * The working notes of the tree: they are notes, not sources of the product, and they
         * are allowed to have no SPDX header. The test reports them and does not fail on them.
         */
        val WORKING_NOTES = setOf(
            "docs/build/baseline.md",
            "docs/build/status.md",
            "docs/parallel/contracts.md",
        )
    }
}
