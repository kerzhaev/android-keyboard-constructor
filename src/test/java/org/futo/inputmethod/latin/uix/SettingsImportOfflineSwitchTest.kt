/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.futo.inputmethod.latin.engine.ModelPackageManifest
import org.futo.inputmethod.latin.engine.OfflineSwitchPublisher
import org.futo.inputmethod.latin.engine.ProviderSettings
import org.futo.inputmethod.latin.engine.models.ModelPackageDownloader
import org.futo.inputmethod.latin.engine.models.ModelPackageDownloadResult
import org.futo.inputmethod.latin.engine.models.ModelPackageTransport
import org.futo.inputmethod.latin.engine.provider.ProviderHttpClient
import org.futo.inputmethod.latin.engine.provider.ProviderHttpRequest
import org.futo.inputmethod.latin.engine.provider.UrlConnectionProviderTransport
import org.futo.inputmethod.latin.network.NetworkSwitch
import org.futo.inputmethod.latin.network.OfflineGuard
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException

/**
 * The import of a configuration publishes the state of the master switch of the network.
 *
 * The import replaces the WHOLE set of the preferences: the state of the process must
 * follow the imported setting at once, without a restart of the process, otherwise the
 * promise of the offline mode is broken for the paths that follow the state of the
 * process.
 *
 * The tests run on a plain JVM: no Robolectric, no device and no Android context. The
 * datastore of the preferences is a fake and the state of the process is observed through
 * [NetworkSwitch], the single holder of that state.
 */
class SettingsImportOfflineSwitchTest {

    private lateinit var storageRoot: File

    @Before
    fun setUp() {
        // The state of the master switch is process wide: the publisher puts it back to
        // its default before and after every test, so that the other suites are not
        // influenced by this one.
        OfflineSwitchPublisher.publishValue(false)
        storageRoot = File(
            System.getProperty("java.io.tmpdir"),
            "kb-import-offline-switch-" + System.nanoTime(),
        )
        storageRoot.mkdirs()
    }

    @After
    fun tearDown() {
        OfflineSwitchPublisher.publishValue(false)
        storageRoot.deleteRecursively()
    }

    @Test
    fun theImportOfAConfigurationThatTurnsTheOfflineModeOnRefusesTheNetworkWithoutARestart() = runBlocking {
        // The state of the process before the import: the network is allowed.
        assertTrue(NetworkSwitch.isNetworkAllowed())

        val imported = mutablePreferencesOf(ProviderSettings.OfflineOnly.key to true)
        val datastore = FakeDataStore()

        // The import replaces the whole set of the preferences.
        SettingsExporter.applyImportedPreferences(imported, datastore)

        // The datastore of the preferences got the imported set.
        assertEquals(
            "the import must write the imported set into the datastore",
            true,
            datastore.current[ProviderSettings.OfflineOnly.key],
        )

        // The state of the process follows the imported setting, without a restart of the
        // process: the paths that follow that state are refused.
        assertFalse(
            "the network must be refused after the import turned the offline mode on",
            NetworkSwitch.isNetworkAllowed(),
        )
        assertFalse(NetworkSwitch.policy().isNetworkAllowed())
        assertFalse(OfflineGuard.isAllowed(NetworkSwitch.policy()))
    }

    @Test
    fun thePathsThatFollowTheStateOfTheProcessRefuseAfterTheImport() = runBlocking {
        // The state of the process before the import: the network is allowed.
        assertTrue(NetworkSwitch.isNetworkAllowed())

        // The objects of the paths that follow the state of the process are built BEFORE
        // the import: they must change their mind when the import publishes the state.
        var openedConnections = 0
        val providerTransport = UrlConnectionProviderTransport(
            connectionFactory = {
                openedConnections++
                throw IOException("the network must not be reached")
            },
        )
        var openedPackages = 0
        val packageTransport = ModelPackageTransport { request ->
            openedPackages++
            throw IOException("the network must not be reached")
        }
        val downloader = ModelPackageDownloader(storageRoot, packageTransport)

        // The import turns the offline mode on.
        SettingsExporter.applyImportedPreferences(
            mutablePreferencesOf(ProviderSettings.OfflineOnly.key to true),
            FakeDataStore(),
        )

        // The upstream network stack: the request is refused and no connection is opened.
        val response = providerTransport.execute(providerRequest())
        assertEquals(
            "the request of the provider must be refused",
            ProviderHttpClient.REFUSED_STATUS_CODE,
            response.statusCode,
        )
        assertEquals("no connection may be opened", 0, openedConnections)

        // The download of the model packages: the download is refused and the transport is
        // never called.
        val result = downloader.download(manifest())
        assertFalse("the download must be refused", result.isSuccess)
        assertEquals(
            ModelPackageDownloadResult.Reason.TRANSPORT,
            (result as ModelPackageDownloadResult.Failed).reason,
        )
        assertEquals("the transport of the packages must not be called", 0, openedPackages)
    }

    @Test
    fun theImportOfAConfigurationThatTurnsTheOfflineModeOffPublishesItToo() = runBlocking {
        // The state of the process before the import: the keyboard works offline.
        OfflineSwitchPublisher.publishValue(true)
        assertFalse(NetworkSwitch.isNetworkAllowed())

        SettingsExporter.applyImportedPreferences(
            mutablePreferencesOf(ProviderSettings.OfflineOnly.key to false),
            FakeDataStore(),
        )

        // The state of the process follows the imported setting.
        assertTrue(
            "the network must be allowed after the import turned the offline mode off",
            NetworkSwitch.isNetworkAllowed(),
        )
    }

    @Test
    fun anImportedConfigurationWithoutTheKeyPublishesTheDefault() = runBlocking {
        // The state of the process before the import: the keyboard works offline.
        OfflineSwitchPublisher.publishValue(true)

        // The imported set does not carry the master switch.
        SettingsExporter.applyImportedPreferences(mutablePreferencesOf(), FakeDataStore())

        // The default of the key is published: the imported set replaced the whole set of
        // the preferences, the key is not in it any more.
        assertTrue(NetworkSwitch.isNetworkAllowed())
    }

    // --------------------------------------------------------------- the helpers

    /** The request of the provider of the suggestions. */
    private fun providerRequest(): ProviderHttpRequest = ProviderHttpRequest(
        url = "https://example.org/v1/chat/completions",
        method = "POST",
        headers = mapOf("Authorization" to "Bearer sk-secret-of-the-user"),
        body = "{}",
        timeoutMs = 1000,
    )

    /** The manifest of a model package: the download is refused before it is read. */
    private fun manifest(): ModelPackageManifest = ModelPackageManifest(
        name = "ml4_q6_k-en",
        version = 3,
        url = "https://example.org/models/ml4_q6_k-en.gguf",
        sha256 = "0".repeat(64),
        size = 1L,
        license = "MIT",
        author = "someone",
        languages = listOf("en"),
        features = listOf("base_v1"),
        tokenizer = "SentencePiece",
        baseModel = "ml4_q6_k",
        adapter = null,
        minAppVersion = 1,
    )

    /**
     * The datastore of the preferences of the test: it keeps the set of the preferences in
     * memory and writes nothing on the disk.
     */
    private class FakeDataStore : DataStore<Preferences> {

        private val state: MutableStateFlow<Preferences> = MutableStateFlow(mutablePreferencesOf())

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
}
