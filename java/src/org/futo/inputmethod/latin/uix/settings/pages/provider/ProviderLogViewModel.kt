/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.provider

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.futo.inputmethod.latin.engine.ProviderSettings

/**
 * The scope that carries the writes of the option is the one of the PROCESS.
 *
 * The scope of the composition dies with the screen, and a scope that is created for every
 * screen would leak a job and a dispatcher every time the screen is opened. One scope for the
 * whole process is enough: a write that was started is never lost because the user closed the
 * screen, and nothing has to be cancelled.
 */
private val providerLogWriteScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
/**
 * The state of the screen of the journal of the requests to the provider.
 *
 * @property writeContent the value of the option "write the content of the requests and of
 *   the answers", as it is stored in the settings. It is the value of the frozen key
 *   `ai_provider_log_write_content`: the screen shows the setting and never a variable of
 *   the process.
 * @property contentPrefixOnly the value of the option "keep only the beginning of the
 *   content", as it is stored in the settings. It is the value of the frozen key
 *   `ai_provider_log_content_prefix_only`: the screen shows the setting and never a
 *   variable of the process.
 */
data class ProviderLogUiState(
    val writeContent: Boolean = ProviderSettings.LogWriteContent.default,
    val contentPrefixOnly: Boolean = ProviderSettings.LogContentPrefixOnly.default,
)

/**
 * The model of the screen of the journal of the requests to the provider.
 *
 * The model reads and writes the frozen settings `ai_provider_log_write_content` and
 * `ai_provider_log_content_prefix_only` through the backend of the settings: the switches of
 * the screen are real switches. The options survive a restart of the application and the
 * engine, which reads the settings of the request, sees the values that the user chose.
 *
 * The model does not depend on the Android framework: the backend of the settings is
 * injected, so that the whole chain can be tested on a plain JVM.
 */
class ProviderLogViewModel(
    private val backend: ProviderSettingsBackend,
    /**
     * The scope of the composition: the reads of the screen run in it.
     *
     * A read that is lost when the screen leaves the composition is harmless: the value of
     * the setting is read again the next time the screen is opened.
     */
    private val scope: CoroutineScope,
    /**
     * The scope that carries the write of the option.
     *
     * The write must not be lost when the screen leaves the composition: the scope of the
     * composition is cancelled at that moment and the body of a coroutine that is started
     * in it may never run at all. This scope outlives the composition, therefore the write
     * always reaches the setting. It is the pattern of the activation of a package in the
     * catalog.
     */
    private val writeScope: CoroutineScope = providerLogWriteScope,
) {

    private val _state = MutableStateFlow(ProviderLogUiState())

    /** The state of the screen. */
    val state: StateFlow<ProviderLogUiState> = _state.asStateFlow()

    /**
     * Reads the option from the settings and publishes it.
     *
     * It is called when the screen opens, so that the user sees the value that is in the
     * settings and not the state of a variable of the process.
     */
    fun load() {
        scope.launch {
            _state.update {
                it.copy(
                    writeContent = backend.get(ProviderSettings.LogWriteContent),
                    contentPrefixOnly = backend.get(ProviderSettings.LogContentPrefixOnly),
                )
            }
        }
    }

    /**
     * The user switched the option.
     *
     * The value is written into the frozen setting through the backend of the settings, in
     * the scope that outlives the composition: the write is never lost when the screen is
     * closed right after the tap.
     */
    fun onWriteContentChanged(value: Boolean) {
        _state.update { it.copy(writeContent = value) }
        writeScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                // The value goes into the frozen setting and nowhere else: the engine reads
                // it with the snapshot of the request and hands it over to the journal.
                // The screen keeps no copy of its own either.
                backend.set(ProviderSettings.LogWriteContent, value)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The write failed: the option keeps the value that is stored and the
                // screen shows it again.
                runCatching { backend.get(ProviderSettings.LogWriteContent) }
                    .onSuccess { stored -> _state.update { it.copy(writeContent = stored) } }
            }
        }
    }

    /**
     * The user switched the option "keep only the beginning of the content".
     *
     * The value is written into the frozen setting through the backend of the settings, in
     * the scope that outlives the composition: the write is never lost when the screen is
     * closed right after the tap.
     *
     * The engine reads the setting with the snapshot of the request and hands it over to
     * the journal, which keeps only the beginning of the content. The screen keeps no
     * copy of its own either.
     */
    fun onContentPrefixOnlyChanged(value: Boolean) {
        _state.update { it.copy(contentPrefixOnly = value) }
        writeScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                // The value goes into the frozen setting and nowhere else: the engine reads
                // it with the snapshot of the request and hands it over to the journal.
                backend.set(ProviderSettings.LogContentPrefixOnly, value)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The write failed: the option keeps the value that is stored and the
                // screen shows it again.
                runCatching { backend.get(ProviderSettings.LogContentPrefixOnly) }
                    .onSuccess { stored -> _state.update { it.copy(contentPrefixOnly = stored) } }
            }
        }
    }
}
