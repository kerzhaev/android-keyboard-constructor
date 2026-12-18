/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.provider

import org.futo.inputmethod.latin.engine.ProviderSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests of the snapshot of the settings of the provider.
 *
 * The tests run on a plain JVM: no Robolectric and no Android.
 */
class ProviderModelsTest {

    @Test
    fun theOptionOfTheContentIsTheFrozenKey() {
        // The option of the journal has ONE key, the frozen one: it is read with it and
        // with nothing else, so that the option survives a restart of the application.
        assertEquals(
            "ai_provider_log_write_content",
            ProviderSettings.LogWriteContent.key.name,
        )
    }

    @Test
    fun theOptionOfTheContentIsOffByDefault() {
        // The user who never touched the setting keeps the content of the requests out
        // of the journal.
        assertFalse(ProviderSettings.LogWriteContent.default)
    }

    @Test
    fun theSnapshotDoesNotWriteTheContentByDefault() {
        val config = config()

        assertFalse(config.logWriteContent)
    }

    @Test
    fun theSnapshotCarriesTheValueOfTheOption() {
        val config = config(logWriteContent = true)

        assertTrue(config.logWriteContent)
    }

    private fun config(logWriteContent: Boolean = false): ProviderConfig = ProviderConfig(
        enabled = true,
        offlineOnly = false,
        baseUrl = "http://127.0.0.1:11434",
        apiKey = "",
        model = "test-model",
        maxContextTokens = 32,
        timeoutMs = 1500,
        type = "openai_compatible",
        logWriteContent = logWriteContent,
    )
}
