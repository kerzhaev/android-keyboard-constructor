/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.constructor

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.futo.inputmethod.latin.NgramContext
import org.futo.inputmethod.latin.R
import org.futo.inputmethod.latin.SuggestedWords.SuggestedWordInfo
import org.futo.inputmethod.latin.common.ComposedData
import org.futo.inputmethod.latin.common.InputPointers
import org.futo.inputmethod.latin.engine.AutocorrectThresholdMigration
import org.futo.inputmethod.latin.engine.BuiltInCatalogIndex
import org.futo.inputmethod.latin.engine.CandidateSource
import org.futo.inputmethod.latin.engine.EngineWiring
import org.futo.inputmethod.latin.engine.ModelPackageManifest
import org.futo.inputmethod.latin.engine.ModelPackagePurpose
import org.futo.inputmethod.latin.engine.ProviderSettings
import org.futo.inputmethod.latin.engine.ProviderType
import org.futo.inputmethod.latin.engine.SuggestEngine
import org.futo.inputmethod.latin.engine.SuggestRequest
import org.futo.inputmethod.latin.engine.SuggestionCandidate
import org.futo.inputmethod.latin.engine.asr.AsrMode
import org.futo.inputmethod.latin.engine.asr.AsrModelPackage
import org.futo.inputmethod.latin.engine.asr.AsrRegistry
import org.futo.inputmethod.latin.engine.asr.AsrSelection
import org.futo.inputmethod.latin.engine.asr.AsrServerConfig
import org.futo.inputmethod.latin.engine.impl.LmSuggestionSource
import org.futo.inputmethod.latin.engine.impl.LocalLmEngine
import org.futo.inputmethod.latin.engine.impl.UserDictionarySource
import org.futo.inputmethod.latin.engine.models.ModelDownloadRequest
import org.futo.inputmethod.latin.engine.models.ModelDownloadResponse
import org.futo.inputmethod.latin.engine.models.ModelPackage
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
import org.futo.inputmethod.latin.engine.purpose
import org.futo.inputmethod.latin.engine.transform.RemoteTransformEngine
import org.futo.inputmethod.latin.engine.transform.TextTransformEngine
import org.futo.inputmethod.latin.engine.transform.TextTransformRequest
import org.futo.inputmethod.latin.engine.transform.TransformKind
import org.futo.inputmethod.latin.network.NetworkPolicy
import org.futo.inputmethod.latin.network.NetworkSwitch
import org.futo.inputmethod.latin.network.OfflineOnlyNetworkPolicy
import org.futo.inputmethod.latin.settings.SettingsValuesForSuggestion
import org.futo.inputmethod.latin.tts.RemoteTtsEngine
import org.futo.inputmethod.latin.tts.TtsAudioFormat
import org.futo.inputmethod.latin.tts.TtsConfig
import org.futo.inputmethod.latin.tts.TtsEngine
import org.futo.inputmethod.latin.tts.TtsEngineKind
import org.futo.inputmethod.latin.tts.TtsEngineSelector
import org.futo.inputmethod.latin.tts.TtsHttpRequest
import org.futo.inputmethod.latin.tts.TtsHttpResponse
import org.futo.inputmethod.latin.tts.TtsHttpTransport
import org.futo.inputmethod.latin.tts.TtsRequest
import org.futo.inputmethod.latin.tts.TtsResult
import org.futo.inputmethod.latin.tts.TtsVoice
import org.futo.inputmethod.latin.uix.SettingsExporter
import org.futo.inputmethod.latin.uix.SettingsKey
import org.futo.inputmethod.latin.uix.settings.AsrProviderScreenRoute
import org.futo.inputmethod.latin.uix.settings.navigationTargetOf
import org.futo.inputmethod.latin.uix.settings.pages.VoiceInputMenu
import org.futo.inputmethod.latin.uix.settings.pages.constructor.ConstructorMenu
import org.futo.inputmethod.latin.uix.settings.pages.constructor.ConstructorNavGraph
import org.futo.inputmethod.latin.uix.settings.pages.constructor.ConstructorRoutes
import org.futo.inputmethod.latin.uix.settings.pages.constructor.ConstructorScreen
import org.futo.inputmethod.latin.uix.settings.pages.constructor.ConstructorScreens
import org.futo.inputmethod.latin.uix.settings.pages.modelmanager.CatalogViewModel
import org.futo.inputmethod.latin.uix.settings.pages.modelmanager.ModelInstallResult
import org.futo.inputmethod.latin.uix.settings.pages.modelmanager.ModelOptionStore
import org.futo.inputmethod.latin.uix.settings.pages.modelmanager.ModelPackageGateway
import org.futo.inputmethod.latin.uix.settings.pages.tts.SpeechPlayer
import org.futo.inputmethod.latin.uix.settings.pages.tts.TtsEngineChoice
import org.futo.inputmethod.latin.uix.settings.pages.tts.TtsEngineProvider
import org.futo.inputmethod.latin.uix.settings.pages.tts.TtsMessage
import org.futo.inputmethod.latin.uix.settings.pages.tts.TtsSettings
import org.futo.inputmethod.latin.uix.settings.pages.tts.TtsSettingsBackend
import org.futo.inputmethod.latin.uix.settings.pages.tts.TtsSettingsSnapshot
import org.futo.inputmethod.latin.uix.settings.pages.tts.TtsSettingsStore
import org.futo.inputmethod.latin.uix.settings.pages.tts.TtsSystemVoiceProvider
import org.futo.inputmethod.latin.uix.settings.pages.tts.TtsUiState
import org.futo.inputmethod.latin.uix.settings.pages.tts.TtsViewModel
import org.futo.inputmethod.latin.uix.settings.pages.voiceinput.AsrModelProvider
import org.futo.inputmethod.latin.uix.settings.pages.voiceinput.AsrPackageItem
import org.futo.inputmethod.latin.uix.settings.pages.voiceinput.AsrPackageSource
import org.futo.inputmethod.latin.uix.settings.pages.voiceinput.AsrProviderViewModel
import org.futo.inputmethod.latin.uix.settings.pages.voiceinput.AsrServerProbe
import org.futo.inputmethod.latin.uix.settings.pages.voiceinput.AsrSettings
import org.futo.inputmethod.latin.uix.settings.pages.voiceinput.AsrSettingsBackend
import org.futo.inputmethod.latin.uix.settings.pages.voiceinput.AsrSettingsSnapshot
import org.futo.inputmethod.latin.uix.settings.pages.voiceinput.AsrSettingsStore
import org.futo.inputmethod.latin.uix.settings.pages.voiceinput.AsrUiState
import org.futo.inputmethod.latin.uix.settings.pages.voiceinput.AsrWarning
import org.futo.inputmethod.latin.uix.settings.pages.voiceinput.serverConnectedTipRes
import org.futo.inputmethod.latin.uix.settings.pages.voiceinput.serverNotConnectedTipRes
import org.futo.inputmethod.latin.xlm.InstalledModelResolver
import org.futo.inputmethod.latin.xlm.ModelNotInstalledException
import org.futo.inputmethod.latin.xlm.ModelOptionsResolver
import org.futo.voiceinput.shared.types.ModelFileFile
import org.futo.voiceinput.shared.types.RemoteTranscription
import org.futo.voiceinput.shared.types.TranscriptionDecision
import org.futo.voiceinput.shared.types.TranscriptionPolicy
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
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
 * 11. the RECOGNITION of the speech: the mode of the user, the local path that sends
 *     nothing, the rule of the endpoint, the offline mode, the key of the user and the
 *     package that is not installed
 *     -> item11_theModeOfTheRecognitionIsTheOneTheUserChose
 *     -> item11_theLocalModeUsesTheBuiltInModelOrAnInstalledPackage
 *     -> item11_theLocalModeSendsNotASingleRequest
 *     -> item11_theServerIsReachedOnlyWhenTheEndpointPassesTheRule
 *     -> item11_theOfflineModeNeverReachesTheServer
 *     -> item11_theKeyOfTheUserIsNeverPrintedNorJournaled
 *     -> item11_aChosenPackageThatIsNotInstalledIsRefusedAndReported
 * 12. the SYNTHESIS of the speech: the engine of the user, the engine of the system that
 *     sends nothing, the address and the key that are needed, the offline mode, the rule
 *     of the endpoint and the body of the request
 *     -> item12_theEngineOfTheSynthesisIsTheOneTheUserChose
 *     -> item12_theSystemModeSendsNotASingleRequest
 *     -> item12_theExternalModeNeedsAnAddressAndAKey
 *     -> item12_theOfflineModeNeverReachesTheExternalEngine
 *     -> item12_theEndpointOfTheExternalEnginePassesTheSameRule
 *     -> item12_onlyTheModelTheTextAndTheNameOfTheVoiceLeaveTheDevice
 * 13. the REWRITING of a text: what leaves the device, the failures that give the
 *     original text back, the requests that are refused and the suggestions that are
 *     never touched
 *     -> item13_onlyTheTextAndTheKindOfTheOperationLeaveTheDevice
 *     -> item13_aFailureATimeoutAndAnUnreadableAnswerGiveTheOriginalTextBack
 *     -> item13_aRewritingWithoutAnInstructionIsRefused
 *     -> item13_theOfflineModeADisabledProviderAndARefusedEndpointAreRefused
 *     -> item13_theRewritingNeverTouchesTheSuggestionsOfTheKeyboard
 * 14. the new SCREENS are reachable and open their own screen
 *     -> item14_everyRouteOfTheConstructorOpensItsOwnScreen
 *     -> item14_theScreenOfTheModelOfTheVoiceInputIsRegisteredUnderItsOwnRoute
 *     -> item14_everyScreenOfTheConstructorMenuReceivesTheNavigatorOfTheSettings
 * 15. the RECOGNITION on the server of the user: the path of the product, the deadline of
 *     the frozen key, the promise of the offline mode, the secret of the user, the
 *     fallback of the device and the truth of the screen
 *     -> item15_theServerModeBuildsTheTranscriberOutOfTheSettingsOfTheUser
 *     -> item15_theLocalModeKeepsTheBehaviourOfUpstream
 *     -> item15_theDeadlineOfTheRecognitionComesFromTheFrozenKey
 *     -> item15_theOfflineModeLeavesNotASingleByteOnTheDevice
 *     -> item15_theKeyOfTheUserTravelsInTheHeaderOfTheRequestOnly
 *     -> item15_theFailureOfTheServerFallsBackToTheDeviceAndIsReported
 *     -> item15_theScreenShowsTheTipOfTheServerOnlyWhenTheServerDidNotAnswer
 * 16. a package has a purpose: the activation refuses the package of the speech and the
 *     resolver never returns it, even when the stored setting names it
 *     -> item16_aPackageOfTheSpeechIsNeverAssignedToALanguage
 * 17. the built-in index is checked strictly: every element of the file of the product is
 *     valid and no element is dropped silently
 *     -> item17_theBuiltInIndexOfTheProductIsCheckedStrictly
 * 18. the threshold of the autocorrection is migrated once, in the store and in the
 *     import of the settings
 *     -> item18_theThresholdOfTheAutocorrectionIsMigratedOnce
 *
 * The suite runs on a plain JVM: no Robolectric and no Android runtime. The seams are the ones
 * the product already has:
 *  - RemoteProviderEngine with its ProviderSettingsSource and its NetworkPolicy;
 *  - ModelPackageDownloader with its ModelPackageTransport;
 *  - SuggestionFusion and FusionPolicy through the merge of EngineWiring;
 *  - the frozen keys of ProviderSettings;
 *  - the wiring of the engines, EngineWiring;
 *  - the layer of the voice input, AsrRegistry, with its transport and its policy;
 *  - the bridge of the product of the voice input, AsrModelProvider, with the adapter of
 *    the server of the user, ServerAsrTranscriber;
 *  - the policy of the voice input, TranscriptionPolicy, and the check of the server of
 *    the screen, AsrServerProbe;
 *  - the layer of the synthesis, TtsEngineSelector and RemoteTtsEngine, with its
 *    transport;
 *  - the layer of the rewriting, RemoteTransformEngine, with its transport;
 *  - the screens of the settings, through the stores of their settings and through the
 *    graph of the navigator;
 *  - the purpose of a package, ModelPackagePurpose, with the activation of the catalog,
 *    CatalogViewModel, and the resolver of the models, InstalledModelResolver;
 *  - the checker of the built-in index, BuiltInCatalogIndex;
 *  - the migration of the threshold, AutocorrectThresholdMigration, with the import of
 *    the settings, SettingsExporter.
 *
 * No test performs a real network call: the transport of the provider, the transport of
 * the downloader, the transport of the speech and the transport of the rewriting are
 * fakes, and the only server the suite starts is a local HTTP server on a loopback port,
 * that serves the bytes of the test itself.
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
     * The working notes of the tree (the documents under docs/build and docs/parallel) are
     * reported, but they do not make the test fail: they are notes, not sources of the product.
     * A source file of the constructor without the header does make the test fail, and the
     * message names it. The files of the harness of the agents (tools/agent) carry the header
     * as well: a file of the harness without it does make the test fail, and the message
     * names it.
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

        // The harness of the agents carries the SPDX header as well: a file of the harness
        // without the header makes the test fail, and the message names it.
        val toolsWithoutHeader = toolFiles(root).filter { file -> !hasSpdxHeader(file) }
        assertTrue(
            "these files of the harness of the agents have no SPDX header: "
                + toolsWithoutHeader.joinToString(", ") { file -> relative(root, file) },
            toolsWithoutHeader.isEmpty(),
        )

        // The report of the tree: the working notes are the only files that are allowed to
        // have no SPDX header, the test reports them and does not fail on them.
        println(
            "the documents of the tree without the SPDX header: "
                + documentsWithoutHeader.joinToString(", ") { file -> relative(root, file) },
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
    // Item 11 of the checklist: the recognition of the speech.
    // ===================================================================================

    /**
     * The mode of the recognition is the one the user chose, and it is read from the
     * settings: the model on the device and the server of the user are two different
     * modes, with two different backends.
     */
    @Test
    fun item11_theModeOfTheRecognitionIsTheOneTheUserChose() = runBlocking {
        // The settings of the user say "local": the screen of the choice shows the
        // model on the device.
        val local = asrScreenOf(AsrSettingsSnapshot(mode = AsrProviderViewModel.MODE_LOCAL))
        assertEquals(AsrMode.LOCAL, local.state.value.mode)

        // The settings say "server": the screen shows the server of the user.
        val server = asrScreenOf(
            AsrSettingsSnapshot(
                mode = AsrProviderViewModel.MODE_SERVER,
                serverBaseUrl = "https://asr.example.org",
                serverModel = "whisper-1",
            ),
        )
        assertEquals(AsrMode.SERVER, server.state.value.mode)

        // The two modes are two different backends of the layer of the voice input.
        val registry = asrRegistry()
        assertEquals("asr_local", registry.local.id)
        assertFalse(registry.local.requiresNetwork)
        assertEquals("asr_server", registry.server.id)
        assertTrue(registry.server.requiresNetwork)
        assertNotSame(registry.local, registry.server)

        // And the mode of the settings is the mode that the layer really serves.
        val localResolution = registry.resolve(asrSelectionOf(local.state.value))
        assertEquals(AsrMode.LOCAL, localResolution.mode)
        val serverResolution = registry.resolve(asrSelectionOf(server.state.value))
        assertEquals(AsrMode.SERVER, serverResolution.mode)
    }

    /**
     * The model on the device is the built in one or an installed package: both of
     * them are on the device and neither of them sends anything.
     */
    @Test
    fun item11_theLocalModeUsesTheBuiltInModelOrAnInstalledPackage() = runBlocking {
        val root = temporaryStorage()
        try {
            val transport = RecordingProviderTransport()
            val downloader = ModelPackageDownloader(
                root,
                FakeModelPackageTransport(packagePayload()),
                ModelPackageLogger.NONE,
            )
            val asrManifest = manifest(
                name = "whisper-asr",
                features = listOf(AsrModelPackage.FEATURE),
            )
            assertTrue("the package of the test must install", downloader.download(asrManifest).isSuccess)
            val key = downloader.packageKey(asrManifest)
            val registry = asrRegistry(packages = downloader, transport = transport)

            // The built in model: no package was chosen.
            val builtIn = registry.resolve(AsrSelection(mode = AsrMode.LOCAL))
            assertEquals(AsrMode.LOCAL, builtIn.mode)
            assertNull(builtIn.localPackageKey)
            assertFalse(builtIn.usedFallback)

            // The installed package: the key of the package is the one of the settings.
            val installed = registry.resolve(
                AsrSelection(mode = AsrMode.LOCAL, localPackageKey = key),
            )
            assertEquals(AsrMode.LOCAL, installed.mode)
            assertEquals(key, installed.localPackageKey)
            assertFalse(installed.usedFallback)

            // And none of them sent anything.
            assertEquals(0, transport.callCount)
        } finally {
            root.deleteRecursively()
        }
    }

    /**
     * The local mode sends nothing: the model on the device is the one that serves and
     * not a single request leaves the device.
     */
    @Test
    fun item11_theLocalModeSendsNotASingleRequest() = runBlocking {
        val transport = RecordingProviderTransport()
        val registry = asrRegistry(transport = transport)
        val screen = asrScreenOf(AsrSettingsSnapshot(mode = AsrProviderViewModel.MODE_LOCAL))

        val resolution = registry.resolve(asrSelectionOf(screen.state.value))

        // The model on the device is the one that serves.
        assertEquals(AsrMode.LOCAL, resolution.mode)
        assertNull(resolution.localPackageKey)
        assertNull(resolution.server)
        assertFalse(resolution.usedFallback)
        // And no request left the device.
        assertEquals(0, transport.callCount)
        assertNull(transport.lastRequest)
    }

    /**
     * The server of the user is reached only when the endpoint passes the one rule of
     * the project: an https url, or an http url to a local server. A refused endpoint
     * is refused before the transport is touched.
     */
    @Test
    fun item11_theServerIsReachedOnlyWhenTheEndpointPassesTheRule() = runBlocking {
        val refused = listOf(
            "http://asr.example.org", // a plain http towards a host that is not local
            "ftp://asr.example.org", // a scheme that is neither http nor https
            "asr.example.org", // no scheme at all
            "", // no endpoint at all
        )
        for (endpoint in refused) {
            val transport = RecordingProviderTransport()
            val registry = asrRegistry(transport = transport)
            val screen = asrScreenOf(
                AsrSettingsSnapshot(
                    mode = AsrProviderViewModel.MODE_SERVER,
                    serverBaseUrl = endpoint,
                    serverModel = "whisper-1",
                ),
            )

            val resolution = registry.resolve(asrSelectionOf(screen.state.value))

            // The endpoint is refused: the model on the device is the one that serves
            // and the user is told why.
            assertEquals(
                "the endpoint " + endpoint + " must be refused",
                AsrMode.LOCAL,
                resolution.mode,
            )
            assertTrue(
                "the endpoint " + endpoint + " must be refused",
                resolution.usedFallback,
            )
            assertNotNull(resolution.reason)
            // And the transport was never touched.
            assertEquals(
                "the endpoint " + endpoint + " must not be reached",
                0,
                transport.callCount,
            )
        }

        // An endpoint that passes the rule is reached: the rule is the discriminator.
        val transport = RecordingProviderTransport()
        val registry = asrRegistry(transport = transport)
        val screen = asrScreenOf(
            AsrSettingsSnapshot(
                mode = AsrProviderViewModel.MODE_SERVER,
                serverBaseUrl = "https://asr.example.org",
                serverModel = "whisper-1",
            ),
        )
        val resolution = registry.resolve(asrSelectionOf(screen.state.value))
        assertEquals(AsrMode.SERVER, resolution.mode)
        assertEquals(1, transport.callCount)
    }

    /**
     * The offline mode: the server of the user is not reached at all, the model on the
     * device serves the user.
     */
    @Test
    fun item11_theOfflineModeNeverReachesTheServer() = runBlocking {
        val transport = RecordingProviderTransport()
        val registry = asrRegistry(
            transport = transport,
            networkPolicy = OfflineOnlyNetworkPolicy { true },
        )
        val screen = asrScreenOf(
            AsrSettingsSnapshot(
                mode = AsrProviderViewModel.MODE_SERVER,
                serverBaseUrl = "https://asr.example.org",
                serverModel = "whisper-1",
            ),
        )

        val resolution = registry.resolve(asrSelectionOf(screen.state.value))

        // The keyboard works offline: the model on the device is the one that serves.
        assertEquals(AsrMode.LOCAL, resolution.mode)
        assertTrue(resolution.usedFallback)
        assertNotNull(resolution.reason)
        assertTrue(resolution.reason!!.contains("offline"))
        // And no request left the device.
        assertEquals(0, transport.callCount)
        assertNull(transport.lastRequest)
    }

    /**
     * The key of the user is never printed, never written to the journal and never
     * shown: the printed form of the settings hides it and it travels in the header of
     * the request only.
     */
    @Test
    fun item11_theKeyOfTheUserIsNeverPrintedNorJournaled() = runBlocking {
        val transport = RecordingProviderTransport()
        val logger = RecordingProviderLogger()
        val registry = asrRegistry(transport = transport, logger = logger)
        val screen = asrScreenOf(
            AsrSettingsSnapshot(
                mode = AsrProviderViewModel.MODE_SERVER,
                serverBaseUrl = "https://asr.example.org",
                serverApiKey = USER_KEY,
                serverModel = "whisper-1",
            ),
        )

        registry.resolve(asrSelectionOf(screen.state.value))

        // The printed form of the settings hides the key.
        assertFalse(AsrSettingsSnapshot(serverApiKey = USER_KEY).toString().contains(USER_KEY))
        assertFalse(screen.state.value.toString().contains(USER_KEY))
        // And the field of the key of the screen is always masked.
        assertTrue(screen.state.value.apiKeyMasked)
        // The key travels in the header of the request only: never in the body, never
        // in the url and never in a message.
        val sent = transport.lastRequest
        assertNotNull(sent)
        assertEquals("Bearer " + USER_KEY, sent!!.headers["Authorization"])
        assertNull(sent.body)
        assertFalse(sent.url.contains(USER_KEY))
        for (message in logger.messages) {
            assertFalse("the key must not be in a message: " + message, message.contains(USER_KEY))
        }
        // The journal of the provider holds nothing about the voice input, and above
        // all not the key of the user.
        assertEquals(0, ProviderRequestLog.entries().size)
    }

    /**
     * A package that is chosen but not installed is refused, and the refusal is
     * reported: the built in model is used instead and the user is told why.
     */
    @Test
    fun item11_aChosenPackageThatIsNotInstalledIsRefusedAndReported() = runBlocking {
        val root = temporaryStorage()
        try {
            val transport = RecordingProviderTransport()
            val registry = asrRegistry(
                packages = ModelPackageDownloader(
                    root,
                    FakeModelPackageTransport(packagePayload()),
                    ModelPackageLogger.NONE,
                ),
                transport = transport,
            )
            val screen = asrScreenOf(
                AsrSettingsSnapshot(
                    mode = AsrProviderViewModel.MODE_LOCAL,
                    localPackageKey = "whisper-asr@3",
                ),
            )

            val resolution = registry.resolve(asrSelectionOf(screen.state.value))

            // The package is not installed: it is refused.
            assertEquals(AsrMode.LOCAL, resolution.mode)
            assertNull(resolution.localPackageKey)
            assertTrue(resolution.usedFallback)
            assertNotNull(resolution.reason)
            assertTrue(resolution.reason!!.contains("not installed"))
            // And the screen of the choice warns the user about it.
            assertTrue(screen.state.value.warnings.contains(AsrWarning.LOCAL_PACKAGE_MISSING))
            // Nothing left the device.
            assertEquals(0, transport.callCount)
        } finally {
            root.deleteRecursively()
        }
    }

    // ===================================================================================
    // Item 12 of the checklist: the synthesis of the speech.
    // ===================================================================================

    /**
     * The engine of the synthesis is the one the user chose, and it is read from the
     * settings: the engine of the system of the device and the external service are two
     * different engines.
     */
    @Test
    fun item12_theEngineOfTheSynthesisIsTheOneTheUserChose() = runBlocking {
        val system = RecordingSystemTtsEngine()
        val provider = ttsEngineProvider(system, RecordingTtsTransport())

        // The settings of the user say "system": the engine of the system speaks.
        val systemScreen = ttsScreenOf(
            TtsSettingsSnapshot(engine = TtsEngineChoice.SYSTEM.id),
            provider,
        )
        assertEquals(TtsEngineChoice.SYSTEM, systemScreen.state.value.engine)
        assertEquals(system.id, systemScreen.state.value.effectiveEngineId)
        assertEquals(
            TtsEngineKind.SYSTEM,
            provider.select(TtsViewModel.configOf(systemScreen.state.value)).kind,
        )

        // The settings say "remote": the external service speaks.
        val remoteScreen = ttsScreenOf(
            TtsSettingsSnapshot(
                engine = TtsEngineChoice.REMOTE.id,
                baseUrl = "https://speech.example.org",
                apiKey = USER_KEY,
                model = "voice-1",
            ),
            provider,
        )
        assertEquals(TtsEngineChoice.REMOTE, remoteScreen.state.value.engine)
        assertEquals(RemoteTtsEngine.ID, remoteScreen.state.value.effectiveEngineId)
        assertTrue(remoteScreen.state.value.remoteUsable)
        assertEquals(
            TtsEngineKind.REMOTE,
            provider.select(TtsViewModel.configOf(remoteScreen.state.value)).kind,
        )
    }

    /**
     * The audio of the answer of the external engine is PLAYED: it is not
     * downloaded and thrown away. The bytes of the answer of the service reach
     * the player of the screen, so that the user hears the check of the engine.
     */
    @Test
    fun item12_theAudioOfTheExternalEngineIsPlayed() = runBlocking {
        val system = RecordingSystemTtsEngine()
        val transport = RecordingTtsTransport()
        val provider = ttsEngineProvider(system, transport)
        val player = RecordingSpeechPlayer()
        val screen = ttsScreenOf(
            TtsSettingsSnapshot(
                engine = TtsEngineChoice.REMOTE.id,
                baseUrl = "https://speech.example.org",
                apiKey = USER_KEY,
                model = "voice-1",
            ),
            provider,
            player,
        )

        screen.check()

        // The service was asked and its answer was played.
        assertEquals(1, transport.callCount)
        assertEquals(1, player.played.size)
        assertArrayEquals(transport.audio, player.played[0])

        // And the user heard it: the check of the engine is a success.
        assertEquals(TtsMessage.OK, screen.state.value.message)
    }

    /**
     * The engine of the system sends nothing: it speaks on the device and not a single
     * request leaves it.
     */
    @Test
    fun item12_theSystemModeSendsNotASingleRequest() = runBlocking {
        val system = RecordingSystemTtsEngine()
        val transport = RecordingTtsTransport()
        val provider = ttsEngineProvider(system, transport)
        val screen = ttsScreenOf(
            TtsSettingsSnapshot(engine = TtsEngineChoice.SYSTEM.id),
            provider,
        )

        // The engine of the system is the one that serves the user.
        val engine = provider.select(TtsViewModel.configOf(screen.state.value))
        assertEquals(TtsEngineKind.SYSTEM, engine.kind)
        assertEquals(system.id, engine.id)

        // It speaks on the device.
        val result = engine.synthesize(ttsRequest())
        assertTrue(result.isSuccess)
        assertEquals(1, system.callCount)

        // And the external engine was never even built: no request left the device.
        assertEquals(0, provider.remoteEnginesBuilt)
        assertEquals(0, transport.callCount)
        assertNull(transport.lastRequest)
    }

    /**
     * The external engine needs an address and a key: without one of them the request
     * is refused before the transport is touched.
     */
    @Test
    fun item12_theExternalModeNeedsAnAddressAndAKey() = runBlocking {
        val transport = RecordingTtsTransport()

        // No address: the request is refused before the transport is touched.
        val withoutAddress = RemoteTtsEngine(
            TtsConfig(enabled = true, baseUrl = "", apiKey = USER_KEY, model = "voice-1"),
            transport,
        )
        val addressResult = withoutAddress.synthesize(ttsRequest())
        assertFalse(addressResult.isSuccess)
        assertNotNull(addressResult.error)
        assertTrue(addressResult.error!!.contains("address"))

        // No key: the request is refused before the transport is touched.
        val withoutKey = RemoteTtsEngine(
            TtsConfig(
                enabled = true,
                baseUrl = "https://speech.example.org",
                apiKey = "",
                model = "voice-1",
            ),
            transport,
        )
        val keyResult = withoutKey.synthesize(ttsRequest())
        assertFalse(keyResult.isSuccess)
        assertNotNull(keyResult.error)
        assertTrue(keyResult.error!!.contains("key"))

        // And the external engine was never reached at all.
        assertEquals(0, transport.callCount)
        assertNull(transport.lastRequest)

        // The engine of the system serves the user in the two cases.
        val system = RecordingSystemTtsEngine()
        val provider = ttsEngineProvider(system, transport)
        val noAddress = provider.select(
            TtsConfig(enabled = true, baseUrl = "", apiKey = USER_KEY),
        )
        val noKey = provider.select(
            TtsConfig(enabled = true, baseUrl = "https://speech.example.org", apiKey = ""),
        )
        assertEquals(TtsEngineKind.SYSTEM, noAddress.kind)
        assertEquals(TtsEngineKind.SYSTEM, noKey.kind)
        assertEquals(0, provider.remoteEnginesBuilt)
        assertEquals(0, transport.callCount)
    }

    /**
     * The offline mode: the external engine is not reached at all, the engine of the
     * system serves the user.
     */
    @Test
    fun item12_theOfflineModeNeverReachesTheExternalEngine() = runBlocking {
        val transport = RecordingTtsTransport()
        val offline = RemoteTtsEngine(
            TtsConfig(
                enabled = true,
                offlineOnly = true,
                baseUrl = "https://speech.example.org",
                apiKey = USER_KEY,
                model = "voice-1",
            ),
            transport,
        )

        val result = offline.synthesize(ttsRequest())

        assertFalse(result.isSuccess)
        assertNotNull(result.error)
        assertTrue(result.error!!.contains("offline"))
        assertEquals(0, transport.callCount)
        assertNull(transport.lastRequest)

        // And the engine of the system is the one that serves.
        val system = RecordingSystemTtsEngine()
        val provider = ttsEngineProvider(system, transport)
        val engine = provider.select(
            TtsConfig(
                enabled = true,
                offlineOnly = true,
                baseUrl = "https://speech.example.org",
                apiKey = USER_KEY,
            ),
        )
        assertEquals(TtsEngineKind.SYSTEM, engine.kind)
        assertEquals(0, provider.remoteEnginesBuilt)
    }

    /**
     * The endpoint of the external engine passes the same one rule of the project: an
     * https url, or an http url to a local server.
     */
    @Test
    fun item12_theEndpointOfTheExternalEnginePassesTheSameRule() = runBlocking {
        val transport = RecordingTtsTransport()
        val refused = RemoteTtsEngine(
            TtsConfig(
                enabled = true,
                baseUrl = "http://speech.example.org",
                apiKey = USER_KEY,
                model = "voice-1",
            ),
            transport,
        )

        val refusedResult = refused.synthesize(ttsRequest())

        assertFalse(refusedResult.isSuccess)
        assertNotNull(refusedResult.error)
        // The transport was never touched.
        assertEquals(0, transport.callCount)
        assertNull(transport.lastRequest)

        // An endpoint that passes the rule is reached, and a local one as well.
        for (endpoint in listOf("https://speech.example.org", "http://127.0.0.1:8080")) {
            val allowed = RemoteTtsEngine(
                TtsConfig(
                    enabled = true,
                    baseUrl = endpoint,
                    apiKey = USER_KEY,
                    model = "voice-1",
                ),
                transport,
            )
            val allowedResult = allowed.synthesize(ttsRequest())
            assertTrue("the endpoint " + endpoint + " must be reached", allowedResult.isSuccess)
        }
        assertEquals(2, transport.callCount)
    }

    /**
     * Only the model, the text and the name of the voice leave the device: the key of
     * the user does not go into the body of the request and the printed form of the
     * settings hides it.
     */
    @Test
    fun item12_onlyTheModelTheTextAndTheNameOfTheVoiceLeaveTheDevice() = runBlocking {
        val transport = RecordingTtsTransport()
        val engine = RemoteTtsEngine(
            TtsConfig(
                enabled = true,
                baseUrl = "https://speech.example.org",
                apiKey = USER_KEY,
                model = "voice-1",
            ),
            transport,
        )

        val result = engine.synthesize(
            ttsRequest(
                voice = TtsVoice(id = "local-voice", name = "alloy", language = "en-US"),
            ),
        )
        assertTrue(result.isSuccess)

        val sent = transport.lastRequest
        assertNotNull(sent)
        val body = sent!!.body.toString(Charsets.UTF_8)
        val root = JSON.parseToJsonElement(body).jsonObject

        // The body holds the model, the text and the name of the voice, and nothing else.
        assertEquals(setOf("model", "input", "voice"), root.keys.toSet())
        assertEquals("voice-1", root["model"]!!.jsonPrimitive.content)
        assertEquals("hello world", root["input"]!!.jsonPrimitive.content)
        assertEquals("alloy", root["voice"]!!.jsonPrimitive.content)

        // The key of the user does not go into the body: it travels in the header.
        assertFalse(body.contains(USER_KEY))
        assertEquals("Bearer " + USER_KEY, sent.headers["Authorization"])

        // And the printed form of the settings hides it.
        assertFalse(TtsSettingsSnapshot(apiKey = USER_KEY).toString().contains(USER_KEY))
        assertFalse(TtsUiState(apiKey = USER_KEY).toString().contains(USER_KEY))
    }

    // ===================================================================================
    // Item 13 of the checklist: the rewriting of a text.
    // ===================================================================================

    /**
     * Only the text of the user and the kind of the operation leave the device: the
     * key of the user does not go into the body of the request.
     */
    @Test
    fun item13_onlyTheTextAndTheKindOfTheOperationLeaveTheDevice() = runBlocking {
        val transport = RecordingProviderTransport(content = "HELLO WORLD")
        val engine = RemoteTransformEngine(
            FakeProviderSettings(baseUrl = "https://provider.example.org", apiKey = USER_KEY),
            transport,
            RecordingProviderLogger(),
        )

        val result = engine.transform(transformRequest(text = "hello world"))

        assertEquals("HELLO WORLD", result.transformed)
        val sent = transport.lastRequest
        assertNotNull(sent)
        val body = sent!!.body!!
        // The body holds the kind of the operation and the text of the user.
        val content = contentOf(body)
        assertTrue(content.contains("operation: fix"))
        assertTrue(content.contains("hello world"))
        // The key of the user does not go into the body: it travels in the header.
        assertFalse(body.contains(USER_KEY))
        assertEquals("Bearer " + USER_KEY, sent.headers["Authorization"])
    }

    /**
     * A failure, a timeout and an answer that cannot be read give the original text
     * back, and no failure reaches the caller.
     */
    @Test
    fun item13_aFailureATimeoutAndAnUnreadableAnswerGiveTheOriginalTextBack() = runBlocking {
        // The server fails.
        val failing = RemoteTransformEngine(
            FakeProviderSettings(),
            RecordingProviderTransport(failure = IOException("the server is down")),
            RecordingProviderLogger(),
        )
        val failureResult = failing.transform(transformRequest(text = "hello world"))
        assertEquals("hello world", failureResult.original)
        assertEquals("hello world", failureResult.transformed)
        assertFalse(failureResult.changed)

        // The server does not answer in time.
        val slow = RemoteTransformEngine(
            FakeProviderSettings(timeoutMs = 100),
            RecordingProviderTransport(delayMs = 5_000L),
            RecordingProviderLogger(),
        )
        val timeoutResult = slow.transform(
            transformRequest(text = "hello world", deadlineMs = 100L),
        )
        assertEquals("hello world", timeoutResult.transformed)
        assertFalse(timeoutResult.changed)

        // The answer of the server cannot be read.
        val garbage = RemoteTransformEngine(
            FakeProviderSettings(),
            RecordingProviderTransport(body = "this is not a chat completion"),
            RecordingProviderLogger(),
        )
        val garbageResult = garbage.transform(transformRequest(text = "hello world"))
        assertEquals("hello world", garbageResult.transformed)
        assertFalse(garbageResult.changed)
    }

    /**
     * A rewriting without an instruction and a translation without a target language
     * are refused before the transport is touched.
     */
    @Test
    fun item13_aRewritingWithoutAnInstructionIsRefused() = runBlocking {
        val transport = RecordingProviderTransport()
        val engine = RemoteTransformEngine(
            FakeProviderSettings(),
            transport,
            RecordingProviderLogger(),
        )

        // A rewriting without an instruction: there is nothing to rewrite.
        val custom = engine.transform(
            transformRequest(text = "hello world", kind = TransformKind.CUSTOM, instruction = "  "),
        )
        assertEquals("hello world", custom.transformed)
        assertFalse(custom.changed)

        // A translation without a target language: there is nowhere to translate to.
        val translation = engine.transform(
            transformRequest(text = "hello world", kind = TransformKind.TRANSLATE),
        )
        assertEquals("hello world", translation.transformed)
        assertFalse(translation.changed)

        // And the transport was never touched.
        assertEquals(0, transport.callCount)
        assertNull(transport.lastRequest)
    }

    /**
     * The offline mode, a disabled provider, an unknown type of the provider and a
     * refused endpoint are all refused before the transport is touched.
     */
    @Test
    fun item13_theOfflineModeADisabledProviderAndARefusedEndpointAreRefused() = runBlocking {
        val refused = listOf(
            "the offline mode" to FakeProviderSettings(offlineOnly = true),
            "a disabled provider" to FakeProviderSettings(enabled = false),
            "a provider of the type off" to FakeProviderSettings(type = ProviderType.OFF.id),
            "an unknown type of the provider" to FakeProviderSettings(type = "not_a_provider"),
            "a refused endpoint" to FakeProviderSettings(baseUrl = "http://provider.example.org"),
        )

        for ((name, settings) in refused) {
            val transport = RecordingProviderTransport()
            val engine = RemoteTransformEngine(settings, transport, RecordingProviderLogger())

            val result = engine.transform(transformRequest(text = "hello world"))

            // The original text comes back and nothing was claimed to have changed.
            assertEquals(name + ": the text must not change", "hello world", result.transformed)
            assertFalse(name + ": the text must not change", result.changed)
            // And the transport was never touched.
            assertEquals(name + ": no request may be sent", 0, transport.callCount)
            assertNull(name + ": no request may be sent", transport.lastRequest)
            // The master switch of the process goes back to its default.
            NetworkSwitch.setOfflineOnly(false)
        }
    }

    /**
     * The rewriting never touches the suggestions of the keyboard: it is a separate
     * operation and not a suggestion.
     */
    @Test
    fun item13_theRewritingNeverTouchesTheSuggestionsOfTheKeyboard() = runBlocking {
        val transport = RecordingProviderTransport(content = "HELLO WORLD")
        val engine: TextTransformEngine = RemoteTransformEngine(
            FakeProviderSettings(),
            transport,
            RecordingProviderLogger(),
        )
        val local = localSuggestions()
        val before = local.toList()

        val result = engine.transform(transformRequest(text = "hello world"))

        // The text of the user was rewritten...
        assertEquals("HELLO WORLD", result.transformed)
        // ...and the suggestions of the keyboard are the same objects as before.
        assertEquals(before.size, local.size)
        for (index in before.indices) {
            assertSame(before[index], local[index])
        }
        assertEquals(listOf("hello", "help", "hell"), local.map { info -> info.mWord })
        // The rewritten text is not a suggestion of the strip.
        assertTrue(local.none { info -> info.mWord == result.transformed })
        // And the rewriting is not one of the engines of the suggestions: the wiring
        // can never ask it for a candidate.
        assertFalse(engine is SuggestEngine)
    }

    // ===================================================================================
    // Item 14 of the checklist: the new screens are reachable.
    // ===================================================================================

    /**
     * Every route of the constructor opens its own screen: the six routes of the menu
     * are bound to six different screens, and a swap of two screens fails the test.
     */
    @Test
    fun item14_everyRouteOfTheConstructorOpensItsOwnScreen() {
        // The six routes of the constructor, with the screen that each of them opens.
        // The table is the expectation of the test: it is written here and it is not
        // taken from the product.
        val expected = listOf(
            "constructor/provider" to R.string.constructor_provider_title,
            "constructor/catalog" to R.string.constructor_catalog_title,
            "constructor/providerLog" to R.string.constructor_provider_log_title,
            "constructor/quality" to R.string.constructor_quality_title,
            "constructor/transform" to R.string.constructor_transform_title,
            "constructor/tts" to R.string.tts_menu_title,
        )

        // The routes of the product are the expected ones.
        assertEquals(expected.map { it.first }, ConstructorRoutes.ALL)

        // The graph of the navigator registers every route once.
        assertEquals(expected.size, ConstructorNavGraph.size)
        for ((route, title) in expected) {
            val bound = ConstructorNavGraph.filter { it.first == route }
            assertEquals("the route " + route + " is not registered once", 1, bound.size)

            // The route opens the screen of its own title...
            val screens = ConstructorScreens.filter { it.route == route }
            assertEquals("the route " + route + " has not one screen", 1, screens.size)
            assertEquals("the route " + route + " opens another screen", title, screens.first().title)
        }

        // No screen is under two routes.
        val screens = ConstructorNavGraph.map { it.second }
        assertEquals(screens.size, screens.toSet().size)
    }

    /**
     * The screen of the model of the voice input is registered under its own route,
     * and the menu of the voice input holds the item of that screen.
     */
    @Test
    fun item14_theScreenOfTheModelOfTheVoiceInputIsRegisteredUnderItsOwnRoute() {
        // The route of the screen of the model of the voice input is its own.
        assertEquals("asrProvider", AsrProviderScreenRoute.route)
        // The item of the menu of the voice input opens THAT route: the route of the
        // registration and the route of the item are two different paths of the
        // product, so their comparison is a proof and not a tautology.
        // It is not a route of the constructor.
        assertFalse(ConstructorRoutes.ALL.contains(AsrProviderScreenRoute.route))

        // The menu of the voice input holds one item of the model of the voice input,
        // and it is the item of that screen.
        val items = VoiceInputMenu.settings.filter { it.name == R.string.asr_settings_title }
        assertEquals(
            "the menu of the voice input has not one item of the model of the voice input",
            1,
            items.size,
        )
        assertEquals(
            "the item of the model of the voice input opens another route",
            AsrProviderScreenRoute.route,
            navigationTargetOf(items.first()),
        )
        assertEquals(R.string.asr_settings_tip, items.first().subtitle)
    }

    /**
     * Every screen of the constructor menu receives the navigator of the settings, and
     * the menu of the constructor is the parent of the six routes: the arrow "back"
     * returns to it.
     */
    @Test
    fun item14_everyScreenOfTheConstructorMenuReceivesTheNavigatorOfTheSettings() {
        // The screen of a route of the constructor is a function of the navigator of
        // the settings: the arrow of the title needs it to go back to the menu.
        val signature = screenSignature()
        assertTrue(
            "the screen of a route of the constructor does not take the navigator: " + signature,
            signature.contains(NAVIGATOR_CLASS_NAME),
        )

        for (screen in ConstructorScreens) {
            // The route of the screen is registered once in the graph of the navigator.
            // WHICH composable stands behind the route cannot be proven on a plain JVM
            // without rendering it, so the test does not pretend to prove it: it says
            // what it knows and what it does not know.
            val bound = ConstructorNavGraph.filter { it.first == screen.route }
            assertEquals("the route " + screen.route + " is not registered once", 1, bound.size)
        }

        // The menu of the constructor is a destination of the same navigator...
        assertTrue(ConstructorMenu.registerNavPath)
        assertTrue(ConstructorMenu.navPath.isNotEmpty())
        assertFalse(ConstructorRoutes.ALL.contains(ConstructorMenu.navPath))
        // ...and it is the parent of the six routes of the screens.
        for (route in ConstructorRoutes.ALL) {
            assertTrue(
                "the route " + route + " is not under the menu of the constructor",
                route.startsWith(ConstructorMenu.navPath + "/"),
            )
        }
    }

    // ===================================================================================
    // Item 15 of the checklist: the recognition on the server of the user.
    // ===================================================================================

    /**
     * The path of the product of the mode "server": the bridge of the product builds
     * the transcriber out of the settings of the user and the voice input receives it.
     *
     * The bridge is [AsrModelProvider], the adapter is the one of the product
     * (ServerAsrTranscriber) and the seam of the voice input is [RemoteTranscriber]:
     * the test walks the very path of the product, from the settings of the user to the
     * request that leaves the device.
     */
    @Test
    fun item15_theServerModeBuildsTheTranscriberOutOfTheSettingsOfTheUser() = runBlocking {
        val transport = RecordingProviderTransport(body = """{"text":"hello world"}""")
        val registry = asrRegistry(transport = transport)
        val snapshot = serverSnapshotOfTheUser()

        // The bridge of the product builds the plan of the voice input.
        val plan = AsrModelProvider.planFor(
            snapshot = snapshot,
            registry = registry,
            deviceModel = null,
            serverTimeoutMs = snapshot.serverTimeoutMs,
        )

        // The mode of the user is the mode of the product.
        assertEquals(AsrMode.SERVER, plan.mode)
        // The transcriber of the server of the user is built out of the settings of the user.
        val config = plan.serverConfig
        assertNotNull("the mode server must build a configuration of the server", config)
        assertEquals("https://asr.example.org", config!!.baseUrl)
        assertEquals(USER_KEY, config.apiKey)
        assertEquals("whisper-1", config.model)
        assertNotNull("the mode server must build a transcriber", plan.remoteTranscriber)
        // Nothing left the device before the user speaks.
        assertEquals(
            "nothing must leave the device before the user speaks",
            0,
            transport.callCount,
        )

        // The voice input receives the transcriber: it asks it and it gets the text of
        // the speech of the server of the user.
        val outcome = plan.remoteTranscriber!!.transcribe(floatArrayOf(0f, 0.5f, -0.5f), 16000)
        assertTrue(
            "the server must answer with the text: " + outcome,
            outcome is RemoteTranscription.Text,
        )
        assertEquals("hello world", (outcome as RemoteTranscription.Text).text)

        // The request really went to the server of the user.
        assertEquals(1, transport.callCount)
        val sent = transport.lastRequest
        assertNotNull(sent)
        assertEquals("https://asr.example.org/v1/audio/transcriptions", sent!!.url)
        assertEquals("POST", sent.method)
        // And the voice input decides with the transcriber of the plan: the server of
        // the user does the work.
        val decision = TranscriptionPolicy.decide(
            remote = plan.remoteTranscriber,
            localModelExists = false,
        )
        assertTrue(
            "the server of the user must do the work: " + decision,
            decision is TranscriptionDecision.Remote,
        )
    }

    /**
     * The mode "local" keeps the behaviour of upstream: the model of the device does
     * the work, the server of the user is never asked and nothing leaves the device.
     */
    @Test
    fun item15_theLocalModeKeepsTheBehaviourOfUpstream() = runBlocking {
        val transport = RecordingProviderTransport()
        val registry = asrRegistry(transport = transport)
        val snapshot = AsrSettingsSnapshot(mode = AsrProviderViewModel.MODE_LOCAL)

        val plan = AsrModelProvider.planFor(
            snapshot = snapshot,
            registry = registry,
            deviceModel = null,
            serverTimeoutMs = snapshot.serverTimeoutMs,
        )

        // The mode of the device: there is no transcriber of the server of the user.
        assertEquals(AsrMode.LOCAL, plan.mode)
        assertNull("the mode local must build no transcriber", plan.remoteTranscriber)
        assertNull("the mode local must build no configuration of the server", plan.serverConfig)
        // The voice input keeps the behaviour of upstream: the model of the device does
        // the work.
        val decision = TranscriptionPolicy.decide(
            remote = plan.remoteTranscriber,
            localModelExists = true,
        )
        assertTrue(
            "the model of the device must do the work: " + decision,
            decision is TranscriptionDecision.Local,
        )
        // And nothing left the device.
        assertEquals("nothing must leave the device", 0, transport.callCount)
        assertNull(transport.lastRequest)
    }

    /**
     * The deadline of the recognition comes from the frozen key
     * `asr_server_timeout_ms`.
     *
     * The key is read through the store of the screen of the choice, it travels to the
     * configuration of the server of the user and it is the deadline of the request that
     * leaves the device.
     */
    @Test
    fun item15_theDeadlineOfTheRecognitionComesFromTheFrozenKey() = runBlocking {
        // The frozen key of the deadline of the recognition.
        assertEquals("asr_server_timeout_ms", ProviderSettings.AsrServerTimeoutMs.key.name)
        assertEquals(20000, ProviderSettings.AsrServerTimeoutMs.default)

        // The settings of the user hold the deadline: the store of the screen reads it
        // from the frozen key.
        val deadline = 4321
        val backend = FakeSettingsBackend(
            mutableMapOf<String, Any?>(ProviderSettings.AsrServerTimeoutMs.key.name to deadline),
        )
        val store = AsrSettingsStore(backend)
        val snapshot = store.read()
        assertEquals(deadline, snapshot.serverTimeoutMs)

        // The bridge of the product gives the deadline to the request of the recognition.
        val transport = RecordingProviderTransport(body = """{"text":"hello"}""")
        val plan = AsrModelProvider.planFor(
            snapshot = snapshot.copy(
                mode = AsrProviderViewModel.MODE_SERVER,
                serverBaseUrl = "https://asr.example.org",
                serverModel = "whisper-1",
            ),
            registry = asrRegistry(transport = transport),
            deviceModel = null,
            serverTimeoutMs = snapshot.serverTimeoutMs,
        )
        assertEquals(deadline, plan.serverConfig!!.timeoutMs)
        plan.remoteTranscriber!!.transcribe(floatArrayOf(0f, 0.5f), 16000)
        assertEquals(
            "the deadline of the request must come from the frozen key",
            deadline,
            transport.lastRequest!!.timeoutMs,
        )

        // And the default of the frozen key is the deadline of the request too.
        val defaultTransport = RecordingProviderTransport(body = """{"text":"hello"}""")
        val defaultPlan = AsrModelProvider.planFor(
            snapshot = serverSnapshotOfTheUser(),
            registry = asrRegistry(transport = defaultTransport),
            deviceModel = null,
            serverTimeoutMs = ProviderSettings.AsrServerTimeoutMs.default,
        )
        defaultPlan.remoteTranscriber!!.transcribe(floatArrayOf(0f, 0.5f), 16000)
        assertEquals(
            ProviderSettings.AsrServerTimeoutMs.default,
            defaultTransport.lastRequest!!.timeoutMs,
        )
    }

    /**
     * The promise of the offline mode: with the master switch on, the counter of the
     * transport of the server stays at ZERO. Nothing leaves the device, neither when the
     * user speaks nor when the screen checks the server of the user.
     */
    @Test
    fun item15_theOfflineModeLeavesNotASingleByteOnTheDevice() = runBlocking {
        // The master switch of the network is on.
        NetworkSwitch.setOfflineOnly(true)
        try {
            val transport = RecordingProviderTransport(body = """{"text":"hello"}""")
            // The registry of the product follows the master switch of the application.
            val registry = asrRegistry(
                transport = transport,
                networkPolicy = NetworkSwitch.policy(),
            )
            val snapshot = serverSnapshotOfTheUser()

            val plan = AsrModelProvider.planFor(
                snapshot = snapshot,
                registry = registry,
                deviceModel = null,
                serverTimeoutMs = snapshot.serverTimeoutMs,
            )
            assertEquals(AsrMode.SERVER, plan.mode)

            // The user speaks: the request is refused before the connection is opened.
            val outcome = plan.remoteTranscriber!!.transcribe(floatArrayOf(0f, 0.5f), 16000)
            assertTrue(
                "the server of the user must not be used: " + outcome,
                outcome is RemoteTranscription.Failed,
            )

            // Nothing left the device: the counter of the transport of the server is at zero.
            assertEquals("nothing must leave the device", 0, transport.callCount)
            assertNull(transport.lastRequest)

            // The screen of the choice does not ask the server of the user either: the
            // check is not sent when the master switch is on.
            val probe = FakeAsrServerProbe(answer = true)
            val screen = asrScreenWithProbe(snapshot.copy(offlineOnly = true), probe)
            assertTrue("the check of the server must not be sent", probe.asked.isEmpty())
            assertFalse(screen.state.value.serverRecognitionConnected)
            assertEquals("nothing must leave the device", 0, transport.callCount)
            assertNull(transport.lastRequest)
        } finally {
            NetworkSwitch.setOfflineOnly(false)
        }
    }

    /**
     * The secret of the user: the key travels in the header `Authorization` only. It is
     * never in the body of the request, never in the url, never in a message and never
     * in the printed form of the configuration, of the plan or of the resolution.
     */
    @Test
    fun item15_theKeyOfTheUserTravelsInTheHeaderOfTheRequestOnly() = runBlocking {
        val transport = RecordingProviderTransport(body = """{"text":"hello"}""")
        val logger = RecordingProviderLogger()
        val registry = asrRegistry(transport = transport, logger = logger)
        val snapshot = serverSnapshotOfTheUser()

        val plan = AsrModelProvider.planFor(
            snapshot = snapshot,
            registry = registry,
            deviceModel = null,
            serverTimeoutMs = snapshot.serverTimeoutMs,
        )
        plan.remoteTranscriber!!.transcribe(floatArrayOf(0f, 0.5f), 16000)

        val sent = transport.lastRequest
        assertNotNull(sent)
        // The key travels in the header of the request.
        assertEquals("Bearer " + USER_KEY, sent!!.headers["Authorization"])
        // Never in the body: the body is the audio of the speech and the model of the user.
        assertNull(sent.body)
        val body = sent.bodyBytes
        assertNotNull("the request must carry the body of the recognition", body)
        assertFalse(
            "the key must not be in the body of the request",
            String(body!!, Charsets.ISO_8859_1).contains(USER_KEY),
        )
        // Never in the url.
        assertFalse("the key must not be in the url", sent.url.contains(USER_KEY))
        // Never in a message of the logger.
        for (message in logger.messages) {
            assertFalse("the key must not be in a message: " + message, message.contains(USER_KEY))
        }
        // Never in the printed form of the configuration of the server.
        assertFalse("the key must not be printed", plan.serverConfig!!.toString().contains(USER_KEY))
        assertFalse("the key must not be printed", plan.toString().contains(USER_KEY))
        // Never in the printed form of the resolution of the layer.
        val resolution = registry.resolve(
            AsrSelection(
                mode = AsrMode.SERVER,
                server = AsrServerConfig(
                    baseUrl = snapshot.serverBaseUrl,
                    apiKey = snapshot.serverApiKey,
                    model = snapshot.serverModel,
                ),
            ),
        )
        assertEquals(AsrMode.SERVER, resolution.mode)
        assertFalse("the key must not be printed", resolution.toString().contains(USER_KEY))
        assertFalse("the key must not be printed", resolution.server!!.toString().contains(USER_KEY))
    }

    /**
     * The fallback: when the server of the user fails, the speech is recognized on the
     * device when a local model exists, and the failure is REPORTED when there is none.
     * The voice input never stays silent.
     */
    @Test
    fun item15_theFailureOfTheServerFallsBackToTheDeviceAndIsReported() = runBlocking {
        // The server of the user fails: it answers with an answer that holds no text.
        val transport = RecordingProviderTransport(body = """{"text":""}""")
        val registry = asrRegistry(transport = transport)
        val snapshot = serverSnapshotOfTheUser()

        // The device holds a model of the voice input.
        val deviceModel = deviceModelOfTheTest()
        val plan = AsrModelProvider.planFor(
            snapshot = snapshot,
            registry = registry,
            deviceModel = deviceModel,
            serverTimeoutMs = snapshot.serverTimeoutMs,
        )

        val outcome = plan.remoteTranscriber!!.transcribe(floatArrayOf(0f, 0.5f), 16000)
        assertTrue(
            "the server of the user must fail: " + outcome,
            outcome is RemoteTranscription.Failed,
        )
        val reason = (outcome as RemoteTranscription.Failed).reason
        assertTrue("the reason of the failure must not be empty", reason.isNotBlank())
        // The plan carries the model of the device: the speech can be recognized on it.
        assertNotNull("the plan must carry the model of the device", plan.model)

        // The voice input holds a model of the device: the device takes the speech.
        val withDevice = TranscriptionPolicy.decide(
            remote = plan.remoteTranscriber,
            localModelExists = true,
            remoteFailedReason = reason,
        )
        assertTrue(
            "the device must take the speech: " + withDevice,
            withDevice is TranscriptionDecision.Local,
        )

        // The device holds no model at all: the failure is REPORTED to the listener of
        // the voice input, it never stays silent.
        val planWithoutDevice = AsrModelProvider.planFor(
            snapshot = snapshot,
            registry = registry,
            deviceModel = null,
            serverTimeoutMs = snapshot.serverTimeoutMs,
        )
        assertNull("the plan must carry no model of the device", planWithoutDevice.model)
        val withoutDevice = TranscriptionPolicy.decide(
            remote = planWithoutDevice.remoteTranscriber,
            localModelExists = false,
            remoteFailedReason = reason,
        )
        assertTrue(
            "the failure must be reported: " + withoutDevice,
            withoutDevice is TranscriptionDecision.Fail,
        )
        assertEquals(reason, (withoutDevice as TranscriptionDecision.Fail).reason)
    }

    /**
     * The screen of the choice tells the truth: the tip of the server that did not answer
     * appears only when the server did not answer.
     *
     * The check of the server of the user is a seam of the screen ([AsrServerProbe]):
     * the test gives the screen the answer of a server that answered and the answer of a
     * server that did not, and it looks at the state that the screen draws.
     */
    @Test
    fun item15_theScreenShowsTheTipOfTheServerOnlyWhenTheServerDidNotAnswer() = runBlocking {
        // The server of the user answers: the screen says that the speech is recognized
        // on the server of the user and it does not warn the user.
        val probe = FakeAsrServerProbe(answer = true)
        val connected = asrScreenWithProbe(serverSnapshotOfTheUser(), probe)
        assertTrue(
            "the screen must know that the server answered",
            connected.state.value.serverRecognitionConnected,
        )
        assertNull(
            "the tip of the server that did not answer must not be shown",
            connected.state.value.serverNotConnectedTipRes,
        )
        assertEquals(R.string.asr_server_connected, connected.state.value.serverConnectedTipRes)
        // The check was asked with the settings of the user.
        assertEquals(1, probe.asked.size)
        assertEquals("https://asr.example.org", probe.asked[0].baseUrl)
        assertEquals("whisper-1", probe.asked[0].model)

        // The server of the user does not answer: the screen warns the user.
        val silent = FakeAsrServerProbe(answer = false)
        val notConnected = asrScreenWithProbe(serverSnapshotOfTheUser(), silent)
        assertFalse(notConnected.state.value.serverRecognitionConnected)
        assertEquals(R.string.asr_server_not_connected, notConnected.state.value.serverNotConnectedTipRes)
        assertNull(
            "the message of the server that answered must not be shown",
            notConnected.state.value.serverConnectedTipRes,
        )
        assertEquals(1, silent.asked.size)

        // The local mode: the server of the user is not even mentioned.
        val local = asrScreenWithProbe(
            AsrSettingsSnapshot(mode = AsrProviderViewModel.MODE_LOCAL),
            FakeAsrServerProbe(answer = true),
        )
        assertNull(local.state.value.serverNotConnectedTipRes)
        assertNull(local.state.value.serverConnectedTipRes)
    }

    // ===================================================================================
    // Item 16 of the checklist: a package has a purpose.
    // ===================================================================================

    /**
     * A package of the speech is never assigned to a language, and the resolver that
     * answers which package serves a language never returns it, even when the stored
     * setting names it.
     *
     * The purpose is the one of the product ([ModelPackagePurpose]): it is computed from
     * the features that the manifest declares, never from the name of the package.
     *
     * The proof walks the two paths of the product: the activation of the catalog
     * ([CatalogViewModel]) refuses the package, and the resolver of the models
     * ([InstalledModelResolver]) never serves a language with it.
     *
     * The last part of the proof is the one that matters for the user: a WRONG setting
     * that is already on the device must not break the language. The setting names the
     * package of the speech, the resolver refuses it, and the built-in model of the
     * language serves the language as before.
     */
    @Test
    fun item16_aPackageOfTheSpeechIsNeverAssignedToALanguage() {
        // The package of the speech is really on the device: it carries its payload.
        val storage = temporaryStorage()
        val directory = File(storage, "whisper-en@3")
        directory.mkdirs()
        val payload = File(directory, "whisper-en.gguf")
        payload.writeText("the payload of the package of the speech", Charsets.UTF_8)

        val speech = manifest(
            name = "whisper-en",
            url = "https://example.org/models/whisper-en.bin",
            features = listOf(AsrModelPackage.FEATURE),
        )
        val installed = ModelPackage(
            manifest = speech,
            payloadPath = payload.absolutePath,
            installed = true,
        )

        // The purpose of the package is the one of the product: the feature of the speech
        // alone gives the purpose ASR, and the name of the package decides nothing.
        assertEquals(ModelPackagePurpose.ASR, speech.purpose())
        assertEquals("asr_v1", AsrModelPackage.FEATURE)

        // The activation refuses the package: nothing is written into the setting of the
        // models and the refusal is reported.
        val optionStore = RecordingModelOptionStore()
        val viewModel = CatalogViewModel(
            gateway = FakeModelPackageGateway(listOf(installed)),
            optionStore = optionStore,
            scope = CoroutineScope(Dispatchers.Unconfined),
            ioDispatcher = Dispatchers.Unconfined,
            activationScope = CoroutineScope(Job() + Dispatchers.Unconfined),
        )
        viewModel.activate("en", speech)

        assertNull("nothing must be written into the setting", optionStore.written)
        val refusal = viewModel.state.value.errorMessage
        assertNotNull("the refusal must be reported", refusal)
        assertTrue("the refusal must name the purpose: " + refusal, refusal!!.contains("ASR"))
        assertTrue("no model must be active", viewModel.state.value.activeModels.isEmpty())

        // The resolver never returns the package of the speech: it is not a candidate and
        // it is not found, even though it is installed and it declares the language.
        val resolver = InstalledModelResolver(storage, listOf(installed))
        assertTrue(
            "the package of the speech must not serve a language",
            resolver.candidates("en").isEmpty(),
        )
        assertNull(
            "the package of the speech must not be found",
            resolver.findInstalledModel("en", speech.name),
        )
        val failure = runCatching { resolver.resolve("en", speech.name) }.exceptionOrNull()
        assertTrue(
            "the resolver must refuse the package of the speech: " + failure,
            failure is ModelNotInstalledException,
        )

        // The setting that is already on the device names the package of the speech.
        val modelDirectory = File(storage, "models")
        modelDirectory.mkdirs()
        val builtIn = File(modelDirectory, speech.name + ".gguf")
        builtIn.writeText("the built-in model of the language", Charsets.UTF_8)

        val resolved = ModelOptionsResolver.resolve(
            values = listOf("en:" + speech.name),
            modelDirectory = modelDirectory,
            storageRoot = storage,
            installedPackages = { listOf(installed) },
        )

        // The language of the wrong setting still works: it is served by the built-in
        // model of the keyboard and it does not break.
        val model = resolved["en"]
        assertNotNull("the language of the wrong setting must still work", model)
        assertEquals(
            "the built-in model must serve the language",
            builtIn.absolutePath,
            model!!.file.absolutePath,
        )
    }

    // ===================================================================================
    // Item 17 of the checklist: the built-in index is checked strictly.
    // ===================================================================================

    /**
     * The built-in index of the model packages is checked strictly: every element of the
     * file of the product is valid, and a broken element is refused AS A WHOLE with the
     * errors of the elements that failed. No element is ever dropped silently.
     *
     * The file `java/assets/model-catalog.json` is a DECLARATION of the product: the
     * product reads it and the checker of the product checks it. Therefore reading that
     * very file in the test is the PROOF and not a shortcut: the test does not build the
     * file of the product, it reads the file that the product ships. A broken element
     * that would be added to it would break this test.
     *
     * The broken index is built inside the test: it is a fixture of the test and not a
     * file of the product.
     */
    @Test
    fun item17_theBuiltInIndexOfTheProductIsCheckedStrictly() {
        // The file of the product.
        val file = File(repoRoot(), "java/assets/model-catalog.json")
        assertTrue("the built-in index of the product is missing", file.isFile)
        val index = file.readText()

        // Every element of the file of the product is valid.
        val errors = BuiltInCatalogIndex.check(index)
        assertTrue(
            "the built-in index of the product is broken: " + errors.joinToString("; "),
            errors.isEmpty(),
        )

        // No element is dropped silently: the number of the elements of the file is the
        // number of the elements that the checker accepted.
        assertEquals(
            "an element of the built-in index was dropped silently",
            elementCountOf(index),
            BuiltInCatalogIndex.manifests(index).size,
        )

        // A broken index is refused AS A WHOLE, with the errors of the elements that
        // failed: the good element does not save the broken one.
        val broken = brokenIndexOfTheTest()
        val brokenErrors = BuiltInCatalogIndex.check(broken)
        assertTrue("the broken index must be refused", brokenErrors.isNotEmpty())
        assertTrue(
            "the error must name the element that failed: " + brokenErrors,
            brokenErrors.any { error -> error.contains("element[1]") },
        )

        val failure = runCatching { BuiltInCatalogIndex.manifests(broken) }.exceptionOrNull()
        assertTrue(
            "the broken index must be refused as a whole",
            failure is IllegalArgumentException,
        )
        assertTrue(
            "the refusal must carry the errors of the elements: " + failure?.message,
            failure!!.message!!.contains("element[1]"),
        )
    }

    // ===================================================================================
    // Item 18 of the checklist: the threshold of the autocorrection is migrated once.
    // ===================================================================================

    /**
     * The threshold of the autocorrection is migrated once: the old key of the upstream is
     * transferred into the frozen key when the frozen key is absent, the frozen key wins
     * when it is present, and the old key is removed by the transfer itself, so that the
     * repeated execution changes nothing.
     *
     * The migration is the one of the product ([AutocorrectThresholdMigration]) and it is
     * the SAME transform in the two paths: the migration of the permanent store and the
     * import of the settings ([SettingsExporter]). The import transfers the threshold
     * without a restart of the application, and the publication of `offline_only` after
     * the import still happens.
     */
    @Test
    fun item18_theThresholdOfTheAutocorrectionIsMigratedOnce() = runBlocking {
        val oldKey = ProviderSettings.LegacyAutocorrectThreshold.key
        val newKey = ProviderSettings.AutocorrectThreshold.key

        // The old key of the upstream is transferred into the frozen key when the frozen
        // key is absent.
        val transferred = AutocorrectThresholdMigration.transform(
            mutablePreferencesOf(oldKey to 6.5f),
        )
        assertTrue("the frozen key must be written", transferred.contains(newKey))
        assertEquals(6.5f, thresholdOf(transferred), 0.0f)
        // The old key is removed by the transfer itself.
        assertFalse("the old key must be removed", transferred.contains(oldKey))

        // The frozen key wins when it is present, even when it holds the default that was
        // written explicitly.
        val frozen = AutocorrectThresholdMigration.transform(
            mutablePreferencesOf(oldKey to 6.5f, newKey to 4.0f),
        )
        assertEquals(4.0f, thresholdOf(frozen), 0.0f)
        assertFalse("the old key must be removed", frozen.contains(oldKey))

        // The transfer is ONE-TIME: the repeated execution has nothing to transfer any
        // more and changes nothing.
        val again = AutocorrectThresholdMigration.transform(transferred)
        assertEquals(
            "the repeated execution must not change the set",
            transferred.asMap().size,
            again.asMap().size,
        )
        assertEquals(6.5f, thresholdOf(again), 0.0f)
        assertFalse("the old key must stay gone", again.contains(oldKey))

        // The import of the settings transfers the threshold as well, without a restart of
        // the application.
        val datastore = FakePreferencesDataStore()
        val imported = mutablePreferencesOf(
            oldKey to 6.5f,
            ProviderSettings.OfflineOnly.key to true,
        )

        // The state of the process before the import: the network is allowed.
        assertTrue(NetworkSwitch.isNetworkAllowed())

        SettingsExporter.applyImportedPreferences(imported, datastore)

        val written = datastore.current
        assertTrue("the threshold must be written under the frozen key", written.contains(newKey))
        assertEquals(6.5f, thresholdOf(written), 0.0f)
        assertFalse("the old key must be removed", written.contains(oldKey))

        // The publication of `offline_only` after the import still happens: the state of
        // the process follows the imported set at once, without a restart.
        assertFalse(
            "the offline mode must be published after the import",
            NetworkSwitch.isNetworkAllowed(),
        )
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
        name: String = "ml4_q6_k-en",
        features: List<String> = listOf("base_v1"),
    ): ModelPackageManifest = ModelPackageManifest(
        name = name,
        version = 3,
        url = url,
        sha256 = sha256,
        size = size,
        license = "MIT",
        author = "the constructor",
        languages = listOf("en"),
        features = features,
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
     * directories that also hold files of the upstream keyboard (the network package, the
     * model manager and the actions of the keyboard) are named file by file, so that the files
     * of the upstream are not mistaken for files of the constructor.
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
     * The harness of the parallel agents. It is not a source file of the product, but every
     * file of it carries the SPDX header: a file without it makes the test fail.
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

    // --------------------------------------------- the helpers of the new capabilities

    /**
     * The screen of the choice of the model of the voice input, with the settings of
     * the user in it.
     *
     * The settings are read through the store of the product, so that the promise
     * "the choice is read from the settings" is proved on the way of the product.
     */
    private suspend fun asrScreenOf(snapshot: AsrSettingsSnapshot): AsrProviderViewModel {
        val backend = FakeSettingsBackend(
            mutableMapOf<String, Any?>(
                AsrSettings.Mode.key.name to snapshot.mode,
                AsrSettings.LocalPackageKey.key.name to snapshot.localPackageKey,
                AsrSettings.ServerBaseUrl.key.name to snapshot.serverBaseUrl,
                AsrSettings.ServerApiKey.key.name to snapshot.serverApiKey,
                AsrSettings.ServerModel.key.name to snapshot.serverModel,
                ProviderSettings.OfflineOnly.key.name to snapshot.offlineOnly,
            ),
        )
        val store = AsrSettingsStore(backend)
        val viewModel = AsrProviderViewModel(store, store, EmptyAsrPackages())
        viewModel.load()
        return viewModel
    }

    /**
     * The choice of the user for the server of the user: the mode is the server of the
     * user, the address, the key and the model of the user are given.
     */
    private fun serverSnapshotOfTheUser(): AsrSettingsSnapshot = AsrSettingsSnapshot(
        mode = AsrProviderViewModel.MODE_SERVER,
        serverBaseUrl = "https://asr.example.org",
        serverApiKey = USER_KEY,
        serverModel = "whisper-1",
    )

    /**
     * The screen of the choice of the model of the voice input, with the check of the
     * server of the user in it.
     *
     * The check of the server is the seam of the screen: the test gives it the answer of
     * a server that answered and the answer of a server that did not, and the state of
     * the screen is what the screen draws.
     */
    private suspend fun asrScreenWithProbe(
        snapshot: AsrSettingsSnapshot,
        probe: AsrServerProbe,
    ): AsrProviderViewModel {
        val backend = FakeSettingsBackend(
            mutableMapOf<String, Any?>(
                AsrSettings.Mode.key.name to snapshot.mode,
                AsrSettings.LocalPackageKey.key.name to snapshot.localPackageKey,
                AsrSettings.ServerBaseUrl.key.name to snapshot.serverBaseUrl,
                AsrSettings.ServerApiKey.key.name to snapshot.serverApiKey,
                AsrSettings.ServerModel.key.name to snapshot.serverModel,
                ProviderSettings.AsrServerTimeoutMs.key.name to snapshot.serverTimeoutMs,
                ProviderSettings.OfflineOnly.key.name to snapshot.offlineOnly,
            ),
        )
        val store = AsrSettingsStore(backend)
        val viewModel = AsrProviderViewModel(
            store,
            store,
            EmptyAsrPackages(),
            Dispatchers.Unconfined,
            probe,
        )
        viewModel.load()
        return viewModel
    }

    /**
     * The model of the device: the built in model of the keyboard, as a file of the test.
     */
    private fun deviceModelOfTheTest(): ModelFileFile {
        val root = temporaryStorage()
        val file = File(root, "built-in-whisper.bin")
        file.writeText("the built in model of the device", Charsets.UTF_8)
        return ModelFileFile(R.string.settings_external_model_name, file)
    }

    /**
     * The selection of the voice input, built from the state of the screen of the
     * choice: the state is what the settings of the user hold.
     */
    private fun asrSelectionOf(state: AsrUiState): AsrSelection = AsrSelection(
        mode = state.mode,
        localPackageKey = state.localPackageKey,
        server = if (state.mode == AsrMode.SERVER) {
            AsrServerConfig(
                baseUrl = state.serverBaseUrl,
                apiKey = state.serverApiKey,
                model = state.serverModel,
            )
        } else {
            null
        },
    )

    /**
     * The registry of the backends of the voice input, with the transport of the test.
     */
    private fun asrRegistry(
        packages: ModelPackageDownloader? = null,
        transport: ProviderHttpTransport = RecordingProviderTransport(),
        networkPolicy: NetworkPolicy = OfflineOnlyNetworkPolicy { false },
        logger: ProviderLogger = RecordingProviderLogger(),
    ): AsrRegistry = AsrRegistry(
        packages = packages,
        transport = transport,
        networkPolicy = networkPolicy,
        logger = logger,
    )

    /**
     * The number of the elements of a built-in index: the number of the packages that the
     * file declares.
     *
     * The number is read from the file itself, therefore the comparison with the number
     * of the accepted elements is a proof and not a tautology.
     */
    private fun elementCountOf(index: String): Int {
        val root = JSON.parseToJsonElement(index).jsonObject
        return root["packages"]!!.jsonArray.size
    }

    /**
     * A broken built-in index, built inside the test.
     *
     * The first element is valid and the second one is broken: the checker has a good
     * element that it could drop, and the refusal must name the element that failed.
     * The checksum of the second element is not the checksum of a file.
     */
    private fun brokenIndexOfTheTest(): String {
        val good = """{"name":"ml4_q6_k-en","version":3,""" +
            """"url":"https://example.org/models/ml4_q6_k-en.gguf",""" +
            """"sha256":"0000000000000000000000000000000000000000000000000000000000000000","size":1024,"license":"MIT",""" +
            """"author":"the constructor","languages":["en"],"features":["base_v1"],""" +
            """"tokenizer":"SentencePiece"}"""
        val broken = """{"name":"ml4_q6_k-de","version":3,""" +
            """"url":"https://example.org/models/ml4_q6_k-de.gguf",""" +
            """"sha256":"not-the-checksum-of-a-file","size":1024,"license":"MIT",""" +
            """"author":"the constructor","languages":["de"],"features":["base_v1"],""" +
            """"tokenizer":"SentencePiece"}"""
        return """{"packages":[$good,$broken]}"""
    }

    /**
     * The threshold that the product uses for the given set: the value of the frozen key,
     * or the default of the product when the key is not there.
     */
    private fun thresholdOf(preferences: Preferences): Float =
        preferences[ProviderSettings.AutocorrectThreshold.key]
            ?: ProviderSettings.AutocorrectThreshold.default

    /**
     * The screen of the choice of the engine of the synthesis, with the settings of
     * the user in it.
     *
     * The player of the audio is a fake: the test can look at the audio that was
     * played, and no test needs a real player of the device.
     */
    private suspend fun ttsScreenOf(
        snapshot: TtsSettingsSnapshot,
        provider: TtsEngineProvider,
        player: SpeechPlayer = RecordingSpeechPlayer(),
    ): TtsViewModel {
        val backend = FakeSettingsBackend(
            mutableMapOf<String, Any?>(
                TtsSettings.Engine.key.name to snapshot.engine,
                TtsSettings.BaseUrl.key.name to snapshot.baseUrl,
                TtsSettings.ApiKey.key.name to snapshot.apiKey,
                TtsSettings.Model.key.name to snapshot.model,
                TtsSettings.VoiceId.key.name to snapshot.voiceId,
                ProviderSettings.OfflineOnly.key.name to snapshot.offlineOnly,
            ),
        )
        val store = TtsSettingsStore(backend)
        val viewModel = TtsViewModel(store, store, provider, NoSystemVoices(), player)
        viewModel.load()
        return viewModel
    }

    /**
     * The provider of the engine of the speech: it is the selector of the layer of the
     * synthesis, and it counts the external engines that were built.
     */
    private fun ttsEngineProvider(
        systemEngine: TtsEngine,
        transport: TtsHttpTransport,
    ): RecordingTtsEngineProvider = RecordingTtsEngineProvider(systemEngine, transport)

    /**
     * The request of the synthesis, built by hand.
     */
    private fun ttsRequest(voice: TtsVoice? = null): TtsRequest = TtsRequest(
        text = "hello world",
        voice = voice,
        language = "en-US",
    )

    /**
     * The request of the rewriting, built by hand.
     */
    private fun transformRequest(
        text: String = "hello world",
        kind: TransformKind = TransformKind.FIX,
        language: String = "en",
        targetLanguage: String? = null,
        instruction: String? = null,
        deadlineMs: Long = 0L,
    ): TextTransformRequest = TextTransformRequest(
        text = text,
        kind = kind,
        language = language,
        targetLanguage = targetLanguage,
        instruction = instruction,
        deadlineMs = deadlineMs,
    )

    /**
     * The signature of the screen of a route of the constructor.
     *
     * The type of the screen is the promise: the screen of a route of the constructor
     * is a function of the navigator of the settings, so that the arrow of the title
     * can go back to the menu of the constructor. The signature is read from the
     * public getter of the product, so that the test needs neither a device nor a
     * runtime of Android.
     */
    private fun screenSignature(): String =
        ConstructorScreen::class.java.getMethod("getScreen").genericReturnType.typeName

    // ------------------------------------------- the fakes of the new capabilities

    /**
     * The storage of the model packages of the test: the packages are already there and
     * nothing is ever downloaded.
     */
    private class FakeModelPackageGateway(
        private val packages: List<ModelPackage> = emptyList(),
    ) : ModelPackageGateway {

        override fun packageKey(manifest: ModelPackageManifest): String =
            manifest.name + "@" + manifest.version

        override suspend fun install(
            manifest: ModelPackageManifest,
            url: String,
            progress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
        ): ModelInstallResult = ModelInstallResult(installed = false)

        override fun installed(): List<ModelPackage> = packages

        override fun delete(key: String): Boolean = false
    }

    /**
     * The setting of the model options: it keeps the values that were written, so that a
     * test can prove that nothing was written at all.
     */
    private class RecordingModelOptionStore(
        private var values: Set<String> = setOf(),
    ) : ModelOptionStore {

        /** The values that were written into the setting, null when nothing was written. */
        var written: Set<String>? = null

        override suspend fun options(): Set<String> = values

        override suspend fun setOptions(options: Set<String>) {
            values = options
            written = options
        }
    }

    /**
     * The datastore of the preferences of the test: it keeps the set of the preferences in
     * memory and writes nothing on the disk.
     */
    private class FakePreferencesDataStore(
        initial: Preferences = mutablePreferencesOf(),
    ) : DataStore<Preferences> {

        private val state: MutableStateFlow<Preferences> = MutableStateFlow(initial)

        override val data: Flow<Preferences> = state

        override suspend fun updateData(
            transform: suspend (t: Preferences) -> Preferences,
        ): Preferences {
            val updated = transform(state.value)
            state.value = updated
            return updated
        }

        /** The set of the preferences that the datastore holds. */
        val current: Preferences get() = state.value
    }

    /**
     * The engine of the system of the device: it speaks on the device and it counts
     * its calls.
     */
    private class RecordingSystemTtsEngine : TtsEngine {

        override val id: String = "system"

        override val kind: TtsEngineKind = TtsEngineKind.SYSTEM

        override val requiresNetwork: Boolean = false

        var callCount: Int = 0
            private set

        override suspend fun synthesize(request: TtsRequest): TtsResult {
            callCount++
            return TtsResult(
                audio = byteArrayOf(0x49, 0x44, 0x33),
                format = TtsAudioFormat.MP3,
                engineId = id,
            )
        }
    }

    /**
     * The transport of the speech: it counts the calls, it never touches the network.
     */
    private class RecordingTtsTransport(
        val audio: ByteArray = byteArrayOf(0x49, 0x44, 0x33, 0x04),
        private val statusCode: Int = 200,
        private val failure: Throwable? = null,
        private val delayMs: Long = 0L,
    ) : TtsHttpTransport {

        var callCount: Int = 0
            private set

        var lastRequest: TtsHttpRequest? = null
            private set

        override fun execute(request: TtsHttpRequest): TtsHttpResponse {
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
            return TtsHttpResponse(
                statusCode = statusCode,
                body = audio,
                headers = mapOf("Content-Type" to "audio/mpeg"),
            )
        }
    }

    /**
     * The provider of the engine of the speech: it is the selector of the layer of the
     * synthesis, and it counts the external engines that were built.
     */
    private class RecordingTtsEngineProvider(
        systemEngine: TtsEngine,
        transport: TtsHttpTransport,
    ) : TtsEngineProvider {

        /** The external engines that were built: none when the user did not ask. */
        var remoteEnginesBuilt: Int = 0
            private set

        private val selector = TtsEngineSelector(systemEngine) { config ->
            remoteEnginesBuilt++
            RemoteTtsEngine(config, transport)
        }

        override fun select(config: TtsConfig): TtsEngine = selector.select(config)
    }

    /**
     * The settings of the test: a map, so that the reading and the writing of the
     * settings of the screens are proved on a plain JVM, without Android.
     */
    private class FakeSettingsBackend(
        private val values: MutableMap<String, Any?> = mutableMapOf(),
    ) : AsrSettingsBackend, TtsSettingsBackend {

        override fun <T> get(key: SettingsKey<T>): T {
            val name = key.key.name
            @Suppress("UNCHECKED_CAST")
            return (values[name] as? T) ?: key.default
        }

        override suspend fun <T> set(key: SettingsKey<T>, value: T) {
            values[key.key.name] = value
        }
    }

    /**
     * The packages of the voice input that are installed: none.
     */
    private class EmptyAsrPackages : AsrPackageSource {
        override fun installed(): List<AsrPackageItem> = emptyList()
    }

    /**
     * The check of the server of the user of the tests: it answers what the test says
     * and it keeps the configurations it was asked with.
     */
    private class FakeAsrServerProbe(
        private val answer: Boolean,
    ) : AsrServerProbe {

        /** The configurations the check was asked with, in the order of the calls. */
        val asked: MutableList<AsrServerConfig> = mutableListOf()

        override suspend fun answered(config: AsrServerConfig): Boolean {
            asked.add(config)
            return answer
        }
    }

    /**
     * The voices of the system of the device: none.
     */
    private class NoSystemVoices : TtsSystemVoiceProvider {
        override suspend fun voices(): List<TtsVoice> = emptyList()
    }

    /**
     * The player of the tests: it keeps every audio it received, so that a test
     * can prove that the audio of the answer of the engine was PLAYED and not
     * only downloaded.
     */
    private class RecordingSpeechPlayer(
        private val answer: Boolean = true,
    ) : SpeechPlayer {

        /** Every audio the player received, in the order it received it. */
        val played: MutableList<ByteArray> = mutableListOf()

        override suspend fun play(bytes: ByteArray): Boolean {
            played.add(bytes)
            return answer
        }
    }

    private companion object {

        /** The host of the local server of the test: a loopback address, never the network. */
        const val LOOPBACK = "127.0.0.1"

        /** The key of the user of the tests: it must never leave the device. */
        const val USER_KEY: String = "sk-the-key-of-the-user-of-the-tests"

        /** The class of the navigator of the settings, by name: no device is needed. */
        const val NAVIGATOR_CLASS_NAME: String = "androidx.navigation.NavHostController"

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
            "java/src/org/futo/inputmethod/latin/tts",
            "java/src/org/futo/inputmethod/latin/uix/settings/pages/constructor",
            "java/src/org/futo/inputmethod/latin/uix/settings/pages/provider",
            "java/src/org/futo/inputmethod/latin/uix/settings/pages/quality",
            "java/src/org/futo/inputmethod/latin/uix/settings/pages/transform",
            "java/src/org/futo/inputmethod/latin/uix/settings/pages/tts",
            "java/src/org/futo/inputmethod/latin/uix/settings/pages/voiceinput",
            "src/test/java/org/futo/inputmethod",
        )

        /**
         * The files of the constructor that live in a directory that also holds files of the
         * upstream keyboard.
         */
        val CONSTRUCTOR_SOURCE_FILES = listOf(
            // The icon of the row of the constructor is a resource of the fork: it lives in a
            // directory that also holds the resources of the upstream.
            "java/res/drawable/ic_constructor.xml",
            "java/res/xml/network_security_config.xml",
            "java/src/org/futo/inputmethod/latin/network/HttpTransportRules.kt",
            "java/src/org/futo/inputmethod/latin/network/NetworkPolicy.kt",
            "java/src/org/futo/inputmethod/latin/network/OfflineGuard.kt",
            "java/src/org/futo/inputmethod/latin/uix/actions/TransformAction.kt",
            "java/src/org/futo/inputmethod/latin/uix/settings/pages/modelmanager/CatalogList.kt",
            "java/src/org/futo/inputmethod/latin/uix/settings/pages/modelmanager/CatalogUiState.kt",
            "java/src/org/futo/inputmethod/latin/uix/settings/pages/modelmanager/CatalogViewModel.kt",
            "java/src/org/futo/inputmethod/latin/xlm/InstalledModelResolver.kt",
            // The files of the constructor that live in the directory of the shared
            // voice input: the other files of that directory belong to the upstream
            // keyboard and carry no header of the project.
            "voiceinput-shared/src/main/java/org/futo/voiceinput/shared/types/RemoteTranscriber.kt",
            "voiceinput-shared/src/main/java/org/futo/voiceinput/shared/types/TranscriptionPolicy.kt",
            "voiceinput-shared/src/main/java/org/futo/voiceinput/shared/types/VoiceDeliveryPolicy.kt",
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
