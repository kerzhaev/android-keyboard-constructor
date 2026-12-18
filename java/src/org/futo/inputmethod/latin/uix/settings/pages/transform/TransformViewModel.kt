/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.transform

import android.content.Context
import androidx.datastore.preferences.core.stringPreferencesKey
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.futo.inputmethod.latin.engine.ProviderType
import org.futo.inputmethod.latin.engine.provider.ProviderConfig
import org.futo.inputmethod.latin.engine.provider.ProviderSettingsSource
import org.futo.inputmethod.latin.engine.transform.TextTransformEngine
import org.futo.inputmethod.latin.engine.transform.TextTransformRequest
import org.futo.inputmethod.latin.engine.transform.TransformKind
import org.futo.inputmethod.latin.uix.SettingsKey
import org.futo.inputmethod.latin.uix.getSetting
import org.futo.inputmethod.latin.uix.setSetting

/**
 * The keys of the settings of the transformation.
 *
 * They belong to this feature only: the frozen keys of the provider hold the
 * configuration of the server and not the operation of the user.
 *
 * The language of the transformation is NOT a key: it is the locale of the
 * application, it is never stored.
 */
object TransformSettings {

    /** The kind of the operation, as the id of [TransformKind]. */
    val Kind = SettingsKey(stringPreferencesKey("transform_kind"), "fix")

    /** The language of the answer of a translation. */
    val TargetLanguage = SettingsKey(stringPreferencesKey("transform_target_language"), "")

    /** The instruction of a custom rewriting. */
    val Instruction = SettingsKey(stringPreferencesKey("transform_instruction"), "")
}

/**
 * The values of the settings of the transformation, read in one go.
 */
data class TransformSettingsSnapshot(
    /** The kind of the operation, as the id of [TransformKind]. */
    val kind: String = TransformSettings.Kind.default,
    /** The language of the answer of a translation. */
    val targetLanguage: String = TransformSettings.TargetLanguage.default,
    /** The instruction of a custom rewriting. */
    val instruction: String = TransformSettings.Instruction.default,
)

/**
 * Reads the values of the settings of the transformation.
 */
interface TransformSettingsReader {
    fun read(): TransformSettingsSnapshot
}

/**
 * Writes the values of the settings of the transformation.
 */
interface TransformSettingsWriter {
    suspend fun write(snapshot: TransformSettingsSnapshot)
}

/**
 * The place where the values of the settings really live.
 *
 * The seam keeps the view model free of the Android framework, so that its
 * logic can be tested on a plain JVM: the production implementation writes to
 * the datastore of the application and the tests use a map.
 */
interface TransformSettingsBackend {

    /** The value of [key], or its default when it was never written. */
    fun <T> get(key: SettingsKey<T>): T

    /** Writes [value] into [key]. */
    suspend fun <T> set(key: SettingsKey<T>, value: T)
}

/**
 * The backend of the datastore of the application.
 *
 * It reads and writes the three keys of the transformation with `getSetting`
 * and `setSetting`, nothing else.
 */
class ContextTransformSettingsBackend(
    private val context: Context,
) : TransformSettingsBackend {

    override fun <T> get(key: SettingsKey<T>): T = context.getSetting(key)

    override suspend fun <T> set(key: SettingsKey<T>, value: T) = context.setSetting(key, value)
}

/**
 * The store of the values of the settings of the transformation.
 *
 * Only the values that changed are written, so that the datastore is not
 * written for nothing.
 */
class TransformSettingsStore(
    private val backend: TransformSettingsBackend,
) : TransformSettingsReader, TransformSettingsWriter {

    /** The last known values, used to write only what changed. */
    private var lastSnapshot: TransformSettingsSnapshot? = null

    override fun read(): TransformSettingsSnapshot {
        val snapshot = TransformSettingsSnapshot(
            kind = backend.get(TransformSettings.Kind),
            targetLanguage = backend.get(TransformSettings.TargetLanguage),
            instruction = backend.get(TransformSettings.Instruction),
        )
        lastSnapshot = snapshot
        return snapshot
    }

    override suspend fun write(snapshot: TransformSettingsSnapshot) {
        // The first write compares with the values that are stored, so that only
        // the values that really changed are written.
        val previous = lastSnapshot ?: read()
        if (previous.kind != snapshot.kind) {
            backend.set(TransformSettings.Kind, snapshot.kind)
        }
        if (previous.targetLanguage != snapshot.targetLanguage) {
            backend.set(TransformSettings.TargetLanguage, snapshot.targetLanguage)
        }
        if (previous.instruction != snapshot.instruction) {
            backend.set(TransformSettings.Instruction, snapshot.instruction)
        }
        // The values are only forgotten once they are written: a failed write is
        // written again with the next change.
        lastSnapshot = snapshot
    }
}

/**
 * The language of the transformation.
 *
 * The language is not a setting of the user: it is the locale of the
 * application.
 */
fun interface TransformLanguageProvider {
    fun language(): String
}

/**
 * The locale of the application.
 */
class ApplicationLanguageProvider(
    private val context: Context,
) : TransformLanguageProvider {

    override fun language(): String {
        val locales = context.resources.configuration.locales
        val language = if (locales.isEmpty) "" else locales[0].language
        return language.ifEmpty { Locale.getDefault().language }
    }
}

/**
 * Starts the write of a value of the screen.
 *
 * The coroutine starts UNDISPATCHED: its body runs right away, in the handler
 * of the user, until the first real suspension - that is, until the write has
 * reached the datastore. The scope of the composition is cancelled when the
 * screen leaves it, and a write that was only queued would be lost.
 */
fun CoroutineScope.launchTransformWrite(block: suspend () -> Unit): Job =
    launch(start = CoroutineStart.UNDISPATCHED) { block() }

/**
 * The view model of the screen of the transformation.
 *
 * It holds the state of the screen, it reads and writes the three keys of the
 * settings and it runs the engine of the rewriting.
 *
 * The class does not depend on the Android framework: the settings, the engine,
 * the settings of the provider and the language are injected, so that the whole
 * model can be tested on a plain JVM.
 *
 * The engine is never called on the thread of the user interface: the call
 * runs in a coroutine on the IO dispatcher.
 */
class TransformViewModel(
    private val reader: TransformSettingsReader,
    private val writer: TransformSettingsWriter,
    private val engine: TextTransformEngine,
    /** The settings of the provider: the bound of the request and the reason of a refusal. */
    private val providerSettings: ProviderSettingsSource,
    /** The locale of the application: the language of the text. */
    private val languageProvider: TransformLanguageProvider,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    private val _state = MutableStateFlow(TransformUiState())

    /** The state of the screen. */
    val state: StateFlow<TransformUiState> = _state.asStateFlow()

    /**
     * Reads the current values and publishes them.
     *
     * It is called when the screen opens, so that the user sees the values that
     * are in the settings.
     */
    fun load() {
        _state.value = stateOf(reader.read())
    }

    /** The user picked another kind of operation. */
    suspend fun onKindChanged(kind: TransformKind) = update { it.copy(kind = kind) }

    /** The user typed another target language. */
    suspend fun onTargetLanguageChanged(targetLanguage: String) =
        update { it.copy(targetLanguage = targetLanguage) }

    /** The user typed another instruction. */
    suspend fun onInstructionChanged(instruction: String) =
        update { it.copy(instruction = instruction) }

    /**
     * Transforms the text the user handed over.
     *
     * The refusals happen BEFORE the call: a custom rewriting without an
     * instruction and a translation without a target language never reach the
     * engine, which would refuse them anyway.
     *
     * A failure of the engine never reaches the user as a crash: it becomes a
     * message of the state.
     */
    suspend fun transform(text: String) {
        val state = _state.value
        val kind = state.kind
        val targetLanguage = state.targetLanguage.trim()
        val instruction = state.instruction.trim()

        if (text.isBlank()) {
            refuse(TransformMessage.EMPTY_TEXT)
            return
        }
        if (kind == TransformKind.CUSTOM && instruction.isEmpty()) {
            refuse(TransformMessage.MISSING_INSTRUCTION)
            return
        }
        if (kind == TransformKind.TRANSLATE && targetLanguage.isEmpty()) {
            refuse(TransformMessage.MISSING_TARGET_LANGUAGE)
            return
        }

        _state.update {
            it.copy(busy = true, message = null, detail = null, result = null, applied = null)
        }

        val outcome = try {
            withContext(ioDispatcher) {
                // The settings of the provider are read here, on the dispatcher of
                // the work: the read of the datastore must not block the thread of
                // the user interface.
                val config = providerSettings.read()
                val request = TextTransformRequest(
                    text = text,
                    kind = kind,
                    language = languageProvider.language(),
                    targetLanguage = if (kind == TransformKind.TRANSLATE) targetLanguage else null,
                    instruction = if (kind == TransformKind.CUSTOM) instruction else null,
                    // The timeout of the provider (the setting
                    // `ProviderSettings.TimeoutMs`) is the bound of the request.
                    deadlineMs = config.timeoutMs.toLong(),
                )
                config to engine.transform(request)
            }
        } catch (e: CancellationException) {
            // The caller went away: this is not a failure of the engine.
            throw e
        } catch (e: Exception) {
            // Only the type of the failure is told: the message of a failure may
            // carry the text of the user.
            _state.update {
                it.copy(busy = false, message = TransformMessage.ERROR, detail = e.javaClass.simpleName)
            }
            return
        }

        val (config, result) = outcome
        if (!result.changed) {
            // Nothing happened: the screen does not show a result as if the
            // rewriting had worked.
            _state.update {
                it.copy(busy = false, message = nothingHappened(config), result = null)
            }
            return
        }
        _state.update {
            it.copy(busy = false, message = null, detail = null, result = TransformResultUi.of(result))
        }
    }

    /**
     * The user chose a variant of the result: the screen applies it where it
     * belongs.
     */
    fun apply(text: String) {
        _state.update { it.copy(applied = text, message = null) }
    }

    /** The screen has applied the text. */
    fun onApplied() {
        _state.update { it.copy(applied = null) }
    }

    /** The text could not be applied: the screen says it. */
    fun reportNotApplied() {
        _state.update { it.copy(applied = null, message = TransformMessage.NOT_APPLIED) }
    }

    /** The user gave up: the result is forgotten. */
    fun cancel() {
        _state.update { it.copy(result = null, message = null, detail = null, applied = null) }
    }

    private suspend fun update(transform: (TransformUiState) -> TransformUiState) {
        val next = transform(_state.value)
        _state.value = next
        writer.write(snapshotOf(next))
    }

    /** Puts the message of a refusal into the state. */
    private fun refuse(message: TransformMessage) {
        _state.update {
            it.copy(busy = false, message = message, result = null, applied = null)
        }
    }

    /**
     * The reason why nothing happened, when it can be told.
     *
     * The engine refuses to work when the provider is off, when it is disabled
     * and when the keyboard works offline. The reason is read from the settings
     * of the provider, so that the user is told why the text did not change.
     */
    private fun nothingHappened(config: ProviderConfig): TransformMessage = when {
        config.offlineOnly -> TransformMessage.OFFLINE_ONLY
        !config.enabled -> TransformMessage.PROVIDER_DISABLED
        ProviderType.from(config.type) == ProviderType.OFF -> TransformMessage.PROVIDER_OFF
        else -> TransformMessage.NOTHING_HAPPENED
    }

    companion object {

        /** The state of the screen, as it is built from the stored values. */
        fun stateOf(snapshot: TransformSettingsSnapshot): TransformUiState = TransformUiState(
            kind = transformKindOf(snapshot.kind),
            targetLanguage = snapshot.targetLanguage,
            instruction = snapshot.instruction,
        )

        /** The values of the screen, as they are stored in the settings. */
        fun snapshotOf(state: TransformUiState): TransformSettingsSnapshot =
            TransformSettingsSnapshot(
                kind = transformKindId(state.kind),
                targetLanguage = state.targetLanguage,
                instruction = state.instruction,
            )
    }
}
