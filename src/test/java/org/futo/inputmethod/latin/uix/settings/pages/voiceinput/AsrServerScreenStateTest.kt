/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.voiceinput

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.futo.inputmethod.latin.R
import org.futo.inputmethod.latin.engine.ProviderSettings
import org.futo.inputmethod.latin.engine.asr.AsrMode
import org.futo.inputmethod.latin.engine.asr.AsrServerConfig
import org.futo.inputmethod.latin.uix.SettingsKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The promise of the screen of the choice of the ASR model: the screen tells the
 * truth about the server of the user.
 *
 * The screen never guesses: the check of the server of the user is asked when the
 * mode is the server of the user and the server is configured, and the answer of the
 * check is in the state of the screen.
 *
 * - the tip of the server that is not connected appears only when the server did not
 *   answer;
 * - when the server answered, the screen says that the speech is recognized on the
 *   server of the user.
 *
 * The tests run on a plain JVM: the check of the server of the user is a fake,
 * therefore no network call happens and nothing leaves the device.
 */
class AsrServerScreenStateTest {

    // --------------------------------------- the tip of the server that is down

    @Test
    fun theTipOfTheServerThatDidNotAnswerIsShown() = runBlocking {
        val state = stateOf(serverAnswers = false)

        // The server of the user did not answer: the screen says that the server is
        // not connected, and it says nothing else.
        assertFalse(state.serverRecognitionConnected)
        assertEquals(R.string.asr_server_not_connected, state.serverNotConnectedTipRes)
        assertNull(state.serverConnectedTipRes)
    }

    @Test
    fun theScreenSaysThatTheSpeechIsRecognizedOnTheServerOfTheUserWhenItAnswered() = runBlocking {
        val state = stateOf(serverAnswers = true)

        // The server of the user answered: the tip of the missing connection is gone
        // and the screen says where the speech is recognized.
        assertTrue(state.serverRecognitionConnected)
        assertNull(state.serverNotConnectedTipRes)
        assertEquals(R.string.asr_server_connected, state.serverConnectedTipRes)
    }

    @Test
    fun theTipOfTheServerAndTheMessageOfTheServerAreTwoDifferentStrings() {
        // The message of the server that answered is not the tip of the server that
        // did not answer.
        assertNotEquals(R.string.asr_server_not_connected, R.string.asr_server_connected)
    }

    // ------------------------------------------------- the server is never asked

    @Test
    fun theServerOfTheUserIsAskedWhenTheScreenOpensInTheModeOfTheServer() = runBlocking {
        val probe = FakeServerProbe(answers = true)

        stateOf(serverAnswers = true, probe = probe)

        // The screen opens in the mode of the server: the check is asked once.
        assertEquals(1, probe.asked)
    }

    @Test
    fun theServerOfTheUserIsNotAskedInTheLocalMode() = runBlocking {
        val probe = FakeServerProbe(answers = true)

        val state = stateOf(mode = AsrMode.LOCAL, probe = probe)

        // The server of the user is never asked in the local mode: nothing leaves
        // the device.
        assertEquals(0, probe.asked)
        assertNull(state.serverNotConnectedTipRes)
        assertNull(state.serverConnectedTipRes)
    }

    @Test
    fun theServerOfTheUserIsNotAskedWhenItIsNotConfigured() = runBlocking {
        val probe = FakeServerProbe(answers = true)

        val state = stateOf(configured = false, probe = probe)

        // The server of the user is not configured completely: there is nothing to
        // ask, therefore the tip of the server that did not answer is shown.
        assertEquals(0, probe.asked)
        assertFalse(state.serverRecognitionConnected)
        assertEquals(R.string.asr_server_not_connected, state.serverNotConnectedTipRes)
    }

    @Test
    fun theServerOfTheUserIsNotAskedWhenTheKeyboardWorksOffline() = runBlocking {
        val probe = FakeServerProbe(answers = true)

        val state = stateOf(offlineOnly = true, probe = probe)

        // The master switch of the network forbids every request: the server of the
        // user is never asked.
        assertEquals(0, probe.asked)
        assertFalse(state.serverRecognitionConnected)
    }

    // ----------------------------------------------------------------- helpers

    /**
     * The state of the screen of the choice of the ASR model.
     *
     * The settings of the user are the ones of the test, the check of the server of
     * the user is the one of the test: the state is the one that the screen draws.
     */
    private suspend fun stateOf(
        mode: AsrMode = AsrMode.SERVER,
        serverAnswers: Boolean = false,
        configured: Boolean = true,
        offlineOnly: Boolean = false,
        probe: AsrServerProbe = FakeServerProbe(serverAnswers),
    ): AsrUiState {
        val backend = FakeSettingsBackend()
        backend.set(
            AsrSettings.Mode,
            if (mode == AsrMode.SERVER) {
                AsrProviderViewModel.MODE_SERVER
            } else {
                AsrProviderViewModel.MODE_LOCAL
            },
        )
        if (configured) {
            backend.set(AsrSettings.ServerBaseUrl, SERVER_URL)
            backend.set(AsrSettings.ServerModel, SERVER_MODEL)
        }
        backend.set(ProviderSettings.OfflineOnly, offlineOnly)
        val store = AsrSettingsStore(backend)
        val viewModel = AsrProviderViewModel(
            store,
            store,
            NoPackages(),
            Dispatchers.Unconfined,
            probe,
        )
        viewModel.load()
        return viewModel.state.value
    }

    /**
     * The datastore of the tests: it holds the values of the settings of the user.
     */
    private class FakeSettingsBackend : AsrSettingsBackend {

        private val values: MutableMap<SettingsKey<*>, Any?> = mutableMapOf()

        @Suppress("UNCHECKED_CAST")
        override fun <T> get(key: SettingsKey<T>): T {
            val stored = values[key] ?: return key.default
            return stored as T
        }

        override suspend fun <T> set(key: SettingsKey<T>, value: T) {
            values[key] = value
        }
    }

    /** The source of the packages of the tests: no package is installed. */
    private class NoPackages : AsrPackageSource {
        override fun installed(): List<AsrPackageItem> = emptyList()
    }

    /**
     * The check of the server of the user, of the tests: it answers what the test
     * says and it counts how many times it was asked.
     */
    private class FakeServerProbe(
        private val answers: Boolean,
    ) : AsrServerProbe {

        /** How many times the server of the user was asked. */
        var asked: Int = 0
            private set

        override suspend fun answered(config: AsrServerConfig): Boolean {
            asked++
            return answers
        }
    }

    private companion object {

        /** The endpoint of the server of the user, of the tests. */
        const val SERVER_URL: String = "https://asr.example.org"

        /** The model of the server of the user, of the tests. */
        const val SERVER_MODEL: String = "whisper-1"
    }
}
