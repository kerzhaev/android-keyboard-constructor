/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.tts

import android.content.Context
import android.speech.tts.TextToSpeech
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.futo.inputmethod.latin.engine.ProviderSettings
import org.futo.inputmethod.latin.tts.RemoteTtsEngine
import org.futo.inputmethod.latin.tts.TtsConfig
import org.futo.inputmethod.latin.tts.TtsEngine
import org.futo.inputmethod.latin.tts.TtsEngineKind
import org.futo.inputmethod.latin.tts.TtsEngineSelector
import org.futo.inputmethod.latin.tts.TtsRequest
import org.futo.inputmethod.latin.tts.TtsResult
import org.futo.inputmethod.latin.tts.TtsVoice
import org.futo.inputmethod.latin.uix.SettingsKey
import org.futo.inputmethod.latin.uix.getSetting
import org.futo.inputmethod.latin.uix.setSetting

/**
 * The reason of a check of the engine that the screen shows.
 *
 * The text of the reason is a RESOURCE of the application: the class of the
 * screen holds no sentence, and the screen shows the resource with
 * stringResource().
 *
 * The detail of the state is a text, and the state holds the TOKEN of the
 * reason: the screen reads the token and shows the resource of it.
 */
enum class TtsCheckReason(val token: String) {

    /** The engine answered, but the audio of the answer could not be played. */
    NOT_PLAYED("tts_check_not_played"),
    ;
}

/**
 * The keys of the settings of the synthesis.
 *
 * The keys are NOT declared here: they live in the frozen object
 * [ProviderSettings], the only place of the tree where a key of the
 * constructor is declared. The names below are only the names of the screen.
 */
object TtsSettings {

    /** The engine of the synthesis, as the id of [TtsEngineChoice]. */
    val Engine = ProviderSettings.TtsEngine

    /** The address of the external service of the speech. */
    val BaseUrl = ProviderSettings.TtsServerBaseUrl

    /** The key of the user for the external service of the speech. */
    val ApiKey = ProviderSettings.TtsServerApiKey

    /** The model of the user for the external service of the speech. */
    val Model = ProviderSettings.TtsServerModel

    /**
     * The voice the user chose.
     *
     * It is the id of a voice of the system when the engine is the one of the
     * system, and the name that the external service knows when it is the
     * external one.
     */
    val VoiceId = ProviderSettings.TtsVoiceId
}

/**
 * The values of the settings of the synthesis, read in one go.
 *
 * The API key never appears in the printed snapshot, see [toString].
 */
data class TtsSettingsSnapshot(
    /** The engine of the synthesis, as the id of [TtsEngineChoice]. */
    val engine: String = TtsSettings.Engine.default,
    /** The address of the external service. */
    val baseUrl: String = TtsSettings.BaseUrl.default,
    /** The key of the user; it is never printed. */
    val apiKey: String = TtsSettings.ApiKey.default,
    /** The model of the user. */
    val model: String = TtsSettings.Model.default,
    /** The voice the user chose. */
    val voiceId: String = TtsSettings.VoiceId.default,
    /**
     * The master switch of the network.
     *
     * It is READ and never written by this screen: it is the frozen key
     * `offline_only`, the switch of the whole application.
     */
    val offlineOnly: Boolean = false,
) {

    /**
     * The API key never appears in the printed snapshot.
     *
     * The generated `toString()` of a data class prints every field: the key
     * would end up in a crash report or in a log line.
     */
    override fun toString(): String = "TtsSettingsSnapshot(" +
        "engine=$engine, " +
        "baseUrl=$baseUrl, " +
        "apiKey=***, " +
        "model=$model, " +
        "voiceId=$voiceId, " +
        "offlineOnly=$offlineOnly" +
        ")"
}

/**
 * Reads the values of the settings of the synthesis.
 */
interface TtsSettingsReader {
    fun read(): TtsSettingsSnapshot
}

/**
 * Writes the values of the settings of the synthesis.
 */
interface TtsSettingsWriter {
    suspend fun write(snapshot: TtsSettingsSnapshot)
}

/**
 * The place where the values of the settings really live.
 *
 * The seam keeps the view model free of the Android framework, so that its
 * logic can be tested on a plain JVM: the production implementation writes to
 * the datastore of the application and the tests use a map.
 */
interface TtsSettingsBackend {

    /** The value of [key], or its default when it was never written. */
    fun <T> get(key: SettingsKey<T>): T

    /** Writes [value] into [key]. */
    suspend fun <T> set(key: SettingsKey<T>, value: T)
}

/**
 * The backend of the datastore of the application.
 *
 * It reads and writes the five keys of the synthesis with `getSetting` and
 * `setSetting`, nothing else. The master switch of the network is read only:
 * it belongs to the whole application and not to this screen.
 */
class ContextTtsSettingsBackend(
    private val context: Context,
) : TtsSettingsBackend {

    override fun <T> get(key: SettingsKey<T>): T = context.getSetting(key)

    override suspend fun <T> set(key: SettingsKey<T>, value: T) = context.setSetting(key, value)
}

/**
 * The store of the values of the settings of the synthesis.
 *
 * Only the values that changed are written, so that the datastore is not
 * written for nothing.
 */
class TtsSettingsStore(
    private val backend: TtsSettingsBackend,
) : TtsSettingsReader, TtsSettingsWriter {

    /** The last known values, used to write only what changed. */
    private var lastSnapshot: TtsSettingsSnapshot? = null

    override fun read(): TtsSettingsSnapshot {
        val snapshot = TtsSettingsSnapshot(
            engine = backend.get(TtsSettings.Engine),
            baseUrl = backend.get(TtsSettings.BaseUrl),
            apiKey = backend.get(TtsSettings.ApiKey),
            model = backend.get(TtsSettings.Model),
            voiceId = backend.get(TtsSettings.VoiceId),
            offlineOnly = backend.get(ProviderSettings.OfflineOnly),
        )
        lastSnapshot = snapshot
        return snapshot
    }

    override suspend fun write(snapshot: TtsSettingsSnapshot) {
        // The first write compares with the values that are stored, so that only
        // the values that really changed are written.
        val previous = lastSnapshot ?: read()
        if (previous.engine != snapshot.engine) {
            backend.set(TtsSettings.Engine, snapshot.engine)
        }
        if (previous.baseUrl != snapshot.baseUrl) {
            backend.set(TtsSettings.BaseUrl, snapshot.baseUrl)
        }
        if (previous.apiKey != snapshot.apiKey) {
            backend.set(TtsSettings.ApiKey, snapshot.apiKey)
        }
        if (previous.model != snapshot.model) {
            backend.set(TtsSettings.Model, snapshot.model)
        }
        if (previous.voiceId != snapshot.voiceId) {
            backend.set(TtsSettings.VoiceId, snapshot.voiceId)
        }
        // The values are only forgotten once they are written: a failed write is
        // written again with the next change.
        lastSnapshot = snapshot
    }
}

/**
 * The engine that serves the current values.
 *
 * The seam keeps the view model free of the Android framework: the production
 * implementation is the selector of the layer of the synthesis, exactly as it
 * is used by the keyboard, and the tests use a fake.
 */
fun interface TtsEngineProvider {

    /**
     * The engine that has to serve [config].
     *
     * The rules of the choice are the rules of the selector: the engine of the
     * system is the default, and the external one is used only when the user
     * turned it on AND gave an address AND gave a key.
     */
    fun select(config: TtsConfig): TtsEngine
}

/**
 * The production provider of the engine: the selector of the layer of the
 * synthesis.
 *
 * The screen does not decide on its own which engine serves the user: it asks
 * the selector, so that the screen and the keyboard can never disagree.
 */
class SelectorTtsEngineProvider(
    systemEngine: TtsEngine,
    remoteEngineFactory: (TtsConfig) -> TtsEngine,
) : TtsEngineProvider {

    /** The selector of the layer of the synthesis. */
    private val selector = TtsEngineSelector(systemEngine, remoteEngineFactory)

    override fun select(config: TtsConfig): TtsEngine = selector.select(config)
}

/**
 * The voices of the system of Android.
 *
 * The seam keeps the view model free of the Android framework: the production
 * implementation asks the engine of the speech of the system and the tests use
 * a list.
 */
fun interface TtsSystemVoiceProvider {

    /** The voices of the system, empty when the system has none. */
    suspend fun voices(): List<TtsVoice>
}

/**
 * The voices of the system of Android.
 *
 * The engine of the system is asked on the thread of the user interface: the
 * engine of the speech of Android needs a thread with a loop of messages. The
 * instance is shut down as soon as the list is read: the screen only needs the
 * names of the voices.
 */
class AndroidSystemVoiceProvider(
    private val context: Context,
) : TtsSystemVoiceProvider {

    override suspend fun voices(): List<TtsVoice> {
        val ready = CompletableDeferred<Boolean>()
        val engine = withContext(Dispatchers.Main.immediate) {
            try {
                TextToSpeech(context.applicationContext) { status ->
                    ready.complete(status == TextToSpeech.SUCCESS)
                }
            } catch (e: Exception) {
                // The engine of the system refused to start: the screen shows no
                // voice instead of breaking.
                ready.complete(false)
                null
            }
        }
        if (engine == null) {
            return emptyList()
        }
        try {
            val started = try {
                withTimeout(READY_TIMEOUT_MS) { ready.await() }
            } catch (e: TimeoutCancellationException) {
                false
            }
            if (!started) {
                return emptyList()
            }
            return withContext(Dispatchers.Main.immediate) {
                engine.voices?.map { voice ->
                    TtsVoice(
                        // The voice of the system is known by its name: the name
                        // is the identifier of the voice in the settings, and it
                        // is the name that the engine of the system looks for.
                        id = voice.name,
                        name = voice.name,
                        language = voice.locale?.toLanguageTag() ?: "",
                    )
                }?.sortedWith(compareBy({ it.language }, { it.name })) ?: emptyList()
            }
        } finally {
            withContext(NonCancellable + Dispatchers.Main.immediate) {
                try {
                    engine.shutdown()
                } catch (e: Exception) {
                    // The engine is going away anyway.
                }
            }
        }
    }

    companion object {
        /** The deadline of the start of the engine of the system. */
        private const val READY_TIMEOUT_MS = 5000L
    }
}

/**
 * The scope that carries the writes of the settings of the synthesis.
 *
 * The scope of the composition of a screen is cancelled when the screen leaves
 * the composition. The datastore of the application applies a write IN THE
 * CONTEXT OF THE CALLER, so a write that runs in a scope that is cancelled is
 * lost when the caller is cancelled before the transformation runs. The user
 * would believe that the address or the key was saved, and it was not.
 *
 * The writes of the synthesis therefore run in the scope of the PROCESS: it is
 * never cancelled, so a write that was started always reaches the datastore.
 */
object TtsSettingsWrites {

    /**
     * The scope of the writes of the settings of the synthesis.
     *
     * It lives as long as the process and it is never cancelled.
     */
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Starts a write of the settings of the synthesis in the scope of the PROCESS.
     */
    fun launch(block: suspend () -> Unit): Job = scope.launchTtsWrite(block)
}

/**
 * Starts the write of a value of the screen.
 *
 * The coroutine starts UNDISPATCHED: its body runs right away, in the handler of
 * the user, until the first real suspension - that is, until the write has
 * reached the datastore.
 */
fun CoroutineScope.launchTtsWrite(block: suspend () -> Unit): Job =
    launch(start = CoroutineStart.UNDISPATCHED) { block() }

/**
 * The view model of the screen of the synthesis.
 *
 * It holds the state of the screen, it reads and writes the five keys of the
 * settings and it runs the engine of the speech.
 *
 * The class does not depend on the Android framework: the settings, the engine
 * and the voices of the system are injected, so that the whole model can be
 * tested on a plain JVM.
 */
class TtsViewModel(
    private val reader: TtsSettingsReader,
    private val writer: TtsSettingsWriter,
    /** The engine that serves the user: the selector of the layer of the synthesis. */
    private val engineProvider: TtsEngineProvider,
    /** The voices of the system of Android. */
    private val systemVoices: TtsSystemVoiceProvider,
    /** The player that speaks the audio of the answer of the engine. */
    private val player: SpeechPlayer,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    private val _state = MutableStateFlow(TtsUiState())

    /** The state of the screen. */
    val state: StateFlow<TtsUiState> = _state.asStateFlow()

    /**
     * Reads the current values and publishes them.
     *
     * It is called when the screen opens, so that the user sees the values that
     * are in the settings.
     */
    suspend fun load() {
        val snapshot = reader.read()
        val voices = try {
            systemVoices.voices()
        } catch (e: CancellationException) {
            // The caller went away: this is not a failure of the system.
            throw e
        } catch (e: Exception) {
            // The system refused to give its voices: the screen shows no voice
            // instead of breaking.
            emptyList()
        }
        publish(stateOf(snapshot, voices))
    }

    /** The user chose another engine. */
    suspend fun onEngineChanged(engine: TtsEngineChoice) = update { it.copy(engine = engine) }

    /** The user typed another address. */
    suspend fun onBaseUrlChanged(baseUrl: String) = update { it.copy(baseUrl = baseUrl) }

    /** The user typed another key. */
    suspend fun onApiKeyChanged(apiKey: String) = update { it.copy(apiKey = apiKey) }

    /** The user typed another model. */
    suspend fun onModelChanged(model: String) = update { it.copy(model = model) }

    /** The user chose another voice. */
    suspend fun onVoiceIdChanged(voiceId: String) = update { it.copy(voiceId = voiceId) }

    /**
     * The button of the check: the chosen engine speaks a short test text.
     *
     * The engine is the one that the selector of the layer of the synthesis
     * chooses, and it is called exactly as the keyboard calls it. A failure is
     * a message of the state and never an exception that reaches the screen.
     */
    suspend fun check() {
        val state = _state.value
        _state.update { it.copy(busy = true, message = null, detail = null) }

        val outcome = try {
            withContext(ioDispatcher) {
                val engine = engineProvider.select(configOf(state))
                val result = engine.synthesize(requestOf(state))
                Triple(engine, result, playTheAnswer(result))
            }
        } catch (e: CancellationException) {
            // The caller went away: this is not a failure of the engine.
            throw e
        } catch (e: Exception) {
            // Only the type of the failure is told: the message of a failure may
            // carry the details of the request.
            _state.update {
                it.copy(
                    busy = false,
                    message = TtsMessage.ERROR,
                    detail = safeDetail(e.javaClass.simpleName, state.apiKey),
                )
            }
            return
        }

        val (engine, result, played) = outcome
        if (result.isSuccess) {
            _state.update {
                it.copy(
                    busy = false,
                    // The audio of the answer was played: the user HEARD that the
                    // engine works. When the playback could not start, the check
                    // is not a success: the user heard nothing.
                    message = if (played) TtsMessage.OK else TtsMessage.ERROR,
                    detail = if (played) engine.id else TtsCheckReason.NOT_PLAYED.token,
                    effectiveEngineId = engine.id,
                )
            }
        } else {
            _state.update {
                it.copy(
                    busy = false,
                    message = TtsMessage.FAILED,
                    detail = safeDetail(result.error, state.apiKey),
                )
            }
        }
    }

    /**
     * Plays the bytes of the answer of the engine.
     *
     * The bytes are played only when the answer is a success: a failure has no
     * audio and nothing is played, so that the user HEARS the difference
     * between a working engine and a broken one.
     *
     * The engine of the system and the external one are told apart by their
     * kind, but the audio of both goes through the same seam: the engine hands
     * the bytes over and the screen plays them.
     */
    private suspend fun playTheAnswer(result: TtsResult): Boolean {
        if (!result.isSuccess) {
            return false
        }
        val audio = result.audio ?: return false
        if (audio.isEmpty()) {
            return false
        }
        return player.play(audio)
    }

    private suspend fun update(transform: (TtsUiState) -> TtsUiState) {
        val next = transform(_state.value)
        publish(next)
        writer.write(snapshotOf(next))
    }

    /**
     * Publishes a state with the warnings and the engine that really serves the
     * user.
     *
     * The engine is asked to the selector: the screen never decides on its own
     * which engine speaks, so that it cannot disagree with the keyboard.
     */
    private fun publish(state: TtsUiState) {
        val engine = engineProvider.select(configOf(state))
        val remoteUsable = engine.kind == TtsEngineKind.REMOTE
        _state.value = state.copy(
            warnings = warningsFor(state, remoteUsable),
            remoteUsable = remoteUsable,
            effectiveEngineId = engine.id,
            apiKeyMasked = API_KEY_IS_MASKED,
        )
    }

    companion object {

        /**
         * The API key is never shown in clear: the field of the screen is always
         * masked and there is no button that would unmask it.
         */
        const val API_KEY_IS_MASKED: Boolean = true

        /**
         * The text that the button of the check speaks.
         *
         * It is short on purpose: the check is a test of the engine and not a
         * reading of a long text.
         */
        const val TEST_TEXT: String = "The keyboard of the speech works."

        /**
         * The configuration of the synthesis, as the layer of the speech wants it.
         */
        fun configOf(state: TtsUiState): TtsConfig = TtsConfig(
            // The external engine is used only when the user chose it.
            enabled = state.engine == TtsEngineChoice.REMOTE,
            offlineOnly = state.offlineOnly,
            baseUrl = state.baseUrl.trim(),
            apiKey = state.apiKey.trim(),
            model = state.model.trim(),
            voice = voiceOf(state),
            language = languageOf(state),
            timeoutMs = TtsConfig.DEFAULT_TIMEOUT_MS,
        )

        /**
         * The request of the synthesis.
         */
        fun requestOf(state: TtsUiState): TtsRequest = TtsRequest(
            text = TEST_TEXT,
            voice = voiceOf(state),
            language = languageOf(state),
            speed = 1.0f,
        )

        /**
         * The voice of the request.
         *
         * The voice of the system is one of the voices of the system: the engine
         * of the system knows it by its name. The voice of the external engine is
         * the name that the service knows, and it is what the user typed.
         */
        fun voiceOf(state: TtsUiState): TtsVoice? {
            val id = state.voiceId.trim()
            if (id.isEmpty()) {
                return null
            }
            if (state.engine == TtsEngineChoice.SYSTEM) {
                val known = state.systemVoices.firstOrNull { it.id == id }
                if (known != null) {
                    return known
                }
            }
            return TtsVoice(id = id, name = id, language = "")
        }

        /**
         * The language of the request: the language of the voice of the system.
         */
        fun languageOf(state: TtsUiState): String {
            val id = state.voiceId.trim()
            if (id.isEmpty()) {
                return ""
            }
            return state.systemVoices.firstOrNull { it.id == id }?.language ?: ""
        }

        /**
         * The warnings of these values.
         *
         * The warnings of the external engine are computed always, so that the
         * user sees the problem of what he typed before he uses the engine.
         */
        fun warningsFor(state: TtsUiState, remoteUsable: Boolean): List<TtsWarning> {
            val warnings = mutableListOf<TtsWarning>()
            if (state.offlineOnly) {
                warnings.add(TtsWarning.OFFLINE_MODE)
            }
            if (state.engine == TtsEngineChoice.REMOTE) {
                if (state.baseUrl.isBlank()) {
                    warnings.add(TtsWarning.MISSING_ADDRESS)
                }
                if (state.apiKey.isBlank()) {
                    warnings.add(TtsWarning.MISSING_KEY)
                }
                if (!remoteUsable) {
                    warnings.add(TtsWarning.REMOTE_UNUSABLE)
                }
            }
            return warnings
        }

        /**
         * The detail of a failure, without the key of the user.
         *
         * The engines never put the key into the text of a failure, but the
         * detail is shown to the user and it is printed in the state: the key
         * must not be a part of it, whatever the engine said.
         */
        fun safeDetail(detail: String?, apiKey: String): String? {
            if (detail == null) {
                return null
            }
            if (apiKey.isBlank()) {
                return detail
            }
            return detail.replace(apiKey.trim(), "***")
        }

        /** The state of the screen, as it is built from the stored values. */
        fun stateOf(
            snapshot: TtsSettingsSnapshot,
            systemVoices: List<TtsVoice> = emptyList(),
        ): TtsUiState = TtsUiState(
            engine = TtsEngineChoice.from(snapshot.engine),
            baseUrl = snapshot.baseUrl,
            apiKey = snapshot.apiKey,
            model = snapshot.model,
            voiceId = snapshot.voiceId,
            systemVoices = systemVoices,
            offlineOnly = snapshot.offlineOnly,
        )

        /** The values of the screen, as they are stored in the settings. */
        fun snapshotOf(state: TtsUiState): TtsSettingsSnapshot = TtsSettingsSnapshot(
            engine = state.engine.id,
            baseUrl = state.baseUrl,
            apiKey = state.apiKey,
            model = state.model,
            voiceId = state.voiceId,
            offlineOnly = state.offlineOnly,
        )
    }
}
