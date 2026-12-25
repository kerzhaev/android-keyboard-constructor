package org.futo.inputmethod.latin.uix.actions

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import org.futo.inputmethod.latin.ATLCompat
import org.futo.inputmethod.latin.R
import org.futo.inputmethod.latin.engine.voicepostprocess.VoicePostProcessPlan
import org.futo.inputmethod.latin.engine.voicepostprocess.VoicePostProcessPolicy
import org.futo.inputmethod.latin.engine.voicepostprocess.VoicePostProcessProduct
import org.futo.inputmethod.latin.engine.voicepostprocess.VoicePostProcessRequest
import org.futo.inputmethod.latin.uix.ANIMATE_BUBBLE
import org.futo.inputmethod.latin.uix.AUDIO_FOCUS
import org.futo.inputmethod.latin.uix.Action
import org.futo.inputmethod.latin.uix.ActionWindow
import org.futo.inputmethod.latin.uix.CAN_EXPAND_SPACE
import org.futo.inputmethod.latin.uix.CloseResult
import org.futo.inputmethod.latin.uix.DISALLOW_SYMBOLS
import org.futo.inputmethod.latin.uix.ENABLE_SOUND
import org.futo.inputmethod.latin.uix.KeyboardManagerForAction
import org.futo.inputmethod.latin.uix.PREFER_BLUETOOTH
import org.futo.inputmethod.latin.uix.PersistentActionState
import org.futo.inputmethod.latin.uix.ResourceHelper
import org.futo.inputmethod.latin.uix.USE_PERSONAL_DICT
import org.futo.inputmethod.latin.uix.USE_VAD_AUTOSTOP
import org.futo.inputmethod.latin.uix.VERBOSE_PROGRESS
import org.futo.inputmethod.latin.uix.getSetting
import org.futo.inputmethod.latin.uix.setSetting
import org.futo.inputmethod.latin.uix.settings.SettingsActivity
import org.futo.inputmethod.latin.uix.settings.pages.voiceinput.AsrModelProvider
import org.futo.inputmethod.latin.uix.settings.pages.voiceinput.AsrNoLocalModel
import org.futo.inputmethod.latin.uix.utils.ModelOutputSanitizer
import org.futo.inputmethod.latin.xlm.UserDictionaryObserver
import org.futo.inputmethod.updates.openURI
import org.futo.voiceinput.shared.ModelDoesNotExistException
import org.futo.voiceinput.shared.RecognizerView
import org.futo.voiceinput.shared.RecognizerViewListener
import org.futo.voiceinput.shared.RecognizerViewSettings
import org.futo.voiceinput.shared.RecordingSettings
import org.futo.voiceinput.shared.SoundPlayer
import org.futo.voiceinput.shared.types.Language
import org.futo.voiceinput.shared.types.ModelLoader
import org.futo.voiceinput.shared.types.RemoteTranscriber
import org.futo.voiceinput.shared.types.getLanguageFromWhisperString
import org.futo.voiceinput.shared.ui.MicrophoneDeviceState
import org.futo.voiceinput.shared.whisper.DecodingConfiguration
import org.futo.voiceinput.shared.whisper.ModelManager
import org.futo.voiceinput.shared.whisper.MultiModelRunConfiguration
import java.util.Locale

val SystemVoiceInputAction = Action(
    icon = R.drawable.mic_fill,
    name = R.string.action_system_voice_input_title,
    simplePressImpl = { it, _ ->
        it.triggerSystemVoiceInput()
    },
    persistentState = null,
    windowImpl = null,
    shownInEditor = false
)


@Composable
fun NoModelInstalled(locale: Locale) {
    val context = LocalContext.current
    Box(modifier = Modifier
        .fillMaxSize()
        .clickable(
            enabled = true,
            onClickLabel = null,
            onClick = {
                context.openURI("https://github.com/kerzhaev/android-keyboard-constructor/releases", true)
            },
            role = null,
            indication = null,
            interactionSource = remember { MutableInteractionSource() })) {
        Text(
            stringResource(
                R.string.action_voice_input_no_model_for_language_x_installed,
                locale.getDisplayName(locale)
            ), modifier = Modifier
                .align(Alignment.Center)
                .padding(8.dp), textAlign = TextAlign.Center)
    }
}

/**
 * The moment of grace after the deadline of the post-processing, in milliseconds.
 *
 * The cascade of the engines holds the deadline of the setting on its own; the voice
 * input waits the same deadline and this moment more, so that a stuck engine never
 * holds a dictated text.
 */
private const val POST_PROCESS_GRACE_MS = 500L

class VoiceInputPersistentState(val manager: KeyboardManagerForAction) : PersistentActionState {
    val modelManager = ModelManager(manager.getContext())
    val soundPlayer: SoundPlayer? = if(ATLCompat.IsATL) null else SoundPlayer(manager.getContext())
    val userDictionaryObserver = UserDictionaryObserver(manager.getContext())

    override suspend fun cleanUp() {
        modelManager.cleanUp()
    }

    override fun close() {
        runBlocking { modelManager.cleanUp() }
        userDictionaryObserver.unregister()
    }
}

private class VoiceInputActionWindow(
    val manager: KeyboardManagerForAction, val state: VoiceInputPersistentState,
    val model: ModelLoader, val locales: List<Locale>,
    // The transcriber of the server of the user: it is there in the mode "server",
    // and it is null in the mode "local".
    val remoteTranscriber: RemoteTranscriber?,
) : ActionWindow(), RecognizerViewListener {
    val context = manager.getContext()

    private var shouldPlaySounds: Boolean = false
    private fun loadSettings(): RecognizerViewSettings {
        val enableSound = context.getSetting(ENABLE_SOUND)
        val verboseFeedback = false//context.getSetting(VERBOSE_PROGRESS)
        val disallowSymbols = context.getSetting(DISALLOW_SYMBOLS)
        val useBluetoothAudio = context.getSetting(PREFER_BLUETOOTH)
        val requestAudioFocus = context.getSetting(AUDIO_FOCUS)
        val canExpandSpace = context.getSetting(CAN_EXPAND_SPACE)
        val useVAD = context.getSetting(USE_VAD_AUTOSTOP)
        val usePersonalDict = context.getSetting(USE_PERSONAL_DICT)
        val animateBubble = context.getSetting(ANIMATE_BUBBLE)

        val primaryModel = model
        val languageSpecificModels = mutableMapOf<Language, ModelLoader>()
        val allowedLanguages = locales.mapNotNull { getLanguageFromWhisperString(it.language) }.toSet()
        val glossary = if(usePersonalDict) {
            state.userDictionaryObserver.getWords(locales).filter { it.shortcut.isNullOrEmpty() }.map { it.word }
        } else {
            emptyList()
        }

        shouldPlaySounds = enableSound

        return RecognizerViewSettings(
            shouldShowInlinePartialResult = false,
            shouldShowVerboseFeedback = verboseFeedback,
            shouldAnimateBubble = animateBubble,
            modelRunConfiguration = MultiModelRunConfiguration(
                primaryModel = primaryModel,
                languageSpecificModels = languageSpecificModels
            ),
            decodingConfiguration = DecodingConfiguration(
                glossary = glossary,
                languages = allowedLanguages,
                suppressSymbols = disallowSymbols
            ),
            recordingConfiguration = RecordingSettings(
                preferBluetoothMic = useBluetoothAudio,
                requestAudioFocus = requestAudioFocus,
                canExpandSpace = canExpandSpace,
                useVADAutoStop = useVAD
            ),
            // The server of the user: in the mode "server" the speech is recognized
            // there, in the mode "local" there is no transcriber at all.
            remoteTranscriber = remoteTranscriber
        )
    }

    private var recognizerView: MutableState<RecognizerView?> = mutableStateOf(null)
    private var modelException: MutableState<ModelDoesNotExistException?> = mutableStateOf(null)

    // The plan of the post-processing of the dictated text (the mode, the instruction, the
    // deadline and the engines), read in the background while the window opens. It is
    // null until it is read; a plan that is not there yet is the plan that does nothing.
    @Volatile
    private var postProcessPlan: VoicePostProcessPlan? = null

    // True while a dictated text is being cleaned: the window shows it, so that the
    // seconds a model takes do not look like a freeze.
    private var postProcessing: MutableState<Boolean> = mutableStateOf(false)

    private val initJob = manager.getLifecycleScope().launch(Dispatchers.Default) {
        yield()
        val settings = loadSettings()

        // The plan of the post-processing is read while the window opens and not at the
        // end of a dictation: the mode "off" keeps its zero delay, and the other modes
        // start working on the text the moment the speech is over.
        postProcessPlan = try {
            VoicePostProcessProduct.plan(context)
        } catch (t: Throwable) {
            VoicePostProcessPlan.OFF
        }

        yield()
        val recognizerView = try {
            RecognizerView(
                context = manager.getContext(),
                listener = this@VoiceInputActionWindow,
                settings = settings,
                lifecycleScope = manager.getLifecycleScope(),
                modelManager = state.modelManager
            )
        } catch(e: ModelDoesNotExistException) {
            modelException.value = e
            return@launch
        }

        this@VoiceInputActionWindow.recognizerView.value = recognizerView

        //yield()
        recognizerView.reset()

        //yield()
        recognizerView.start()
    }

    private var inputTransaction = manager.createInputTransaction()

    @Composable
    private fun ModelDownloader(modelException: ModelDoesNotExistException) {
        NoModelInstalled(locales.firstOrNull() ?: Locale.ROOT)
    }

    @Composable
    override fun windowName(): String {
        return stringResource(R.string.action_voice_input_title)
    }

    @Composable
    override fun WindowContents(keyboardShown: Boolean) {
        Box(modifier = Modifier
            .fillMaxSize()
            .clickable(
                enabled = true,
                onClickLabel = null,
                onClick = { recognizerView.value?.finish() },
                role = null,
                indication = null,
                interactionSource = remember { MutableInteractionSource() })
            .semantics(mergeDescendants = true) {
                traversalIndex = -1.0f
            }) {
            Box(modifier = Modifier.align(Alignment.Center)) {
                when {
                    modelException.value != null -> ModelDownloader(modelException.value!!)
                    recognizerView.value != null -> recognizerView.value!!.Content()
                }
            }
            if (postProcessing.value) {
                // The dictation is over and its text is being cleaned by the engines the
                // user chose: the status says so instead of a silent wait.
                Text(
                    stringResource(R.string.voice_postprocess_status),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(16.dp),
                    textAlign = TextAlign.Center,
                )
            }
        }
    }

    override fun close(): CloseResult {
        inputTransaction.cancel()
        runBlocking { initJob.cancelAndJoin() }
        recognizerView.value?.cancel()
        state.modelManager.cancelAll()
        return CloseResult.Default
    }

    private var wasFinished = false
    private var cancelPlayed = false
    override fun cancelled() {
        if (!wasFinished) {
            if (shouldPlaySounds && !cancelPlayed) {
                state.soundPlayer?.playCancelSound()
                cancelPlayed = true
            }
            inputTransaction.cancel()
        }
    }

    override fun recordingStarted(device: MicrophoneDeviceState) {
        if (shouldPlaySounds) {
            state.soundPlayer?.playStartSound()
        }

        // Only set the setting if bluetooth is available, else it would reset the setting
        // every time it's used without a bluetooth device connected.
        if(device.bluetoothAvailable) {
            manager.getLifecycleScope().launch {
                context.setSetting(PREFER_BLUETOOTH, device.bluetoothActive)
            }
        }
    }

    override fun finished(result: String) {
        wasFinished = true

        manager.getLifecycleScope().launch(Dispatchers.Main) {
            val text = try {
                postProcess(result)
            } catch (e: CancellationException) {
                // The scope is being torn down while the text was dictated: the text of
                // the recognition is committed at once, and nothing of it is lost.
                withContext(NonCancellable) { commit(result) }
                throw e
            }
            commit(text)
        }
    }

    /**
     * The text to type for a dictation: the recognized text, cleaned by the post-processing
     * when the user switched it on.
     *
     * With the mode "off" (the default) and with a blank text the recognized text is
     * returned at once: nothing is called and nothing is delayed. With another mode the
     * cascade of the engines runs in the background inside the deadline of the setting;
     * the cascade never loses the text, and whatever it could not do ends with the
     * recognized text. The cancellation of the scope is the one thing that propagates.
     */
    private suspend fun postProcess(result: String): String {
        val plan = postProcessPlan ?: VoicePostProcessPlan.OFF
        val processor = plan.processor
        if (plan.isOff || processor == null || result.isBlank()) return result

        postProcessing.value = true
        try {
            // The cascade holds its own deadline; the bound here is the same deadline
            // with a moment of grace, so that a stuck engine never holds the text.
            val boundMs = VoicePostProcessPolicy.effectiveTimeoutMs(plan.timeoutMs).toLong() +
                POST_PROCESS_GRACE_MS
            val outcome = withTimeoutOrNull(boundMs) {
                withContext(Dispatchers.Default) {
                    processor.process(
                        VoicePostProcessRequest(
                            rawText = result,
                            mode = plan.mode,
                            instruction = plan.instruction,
                            timeoutMs = plan.timeoutMs,
                            remoteAllowed = plan.remoteAllowed,
                            localModelAvailable = plan.localModelAvailable,
                        ),
                    )
                }
            }
            return outcome?.text ?: result
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            return result
        } finally {
            postProcessing.value = false
        }
    }

    /** Types the text into the editor, the way the voice input always did, and closes the window. */
    private fun commit(text: String) {
        val sanitized = ModelOutputSanitizer.sanitize(text, inputTransaction.textContext)
        inputTransaction.commit(sanitized)
        manager.announce(text)
        manager.closeActionWindow()
    }

    override fun partialResult(result: String) {
        manager.getLifecycleScope().launch(Dispatchers.Main) {
            val sanitized = ModelOutputSanitizer.sanitize(result, inputTransaction.textContext)
            inputTransaction.updatePartial(sanitized)
        }
    }

    override fun requestPermission(onGranted: () -> Unit, onRejected: () -> Unit): Boolean {
        return false
    }

    override fun openSettings() {
        SettingsActivity.openToNavDest(context, "languages")
    }
}

private class VoiceInputNoModelWindow(val locale: Locale) : ActionWindow() {
    @Composable
    override fun windowName(): String {
        return stringResource(R.string.action_voice_input_title)
    }

    @Composable
    override fun WindowContents(keyboardShown: Boolean) {
        NoModelInstalled(locale)
    }
}

val VoiceInputAction = Action(icon = R.drawable.mic_fill,
    name = R.string.action_voice_input_title,
    simplePressImpl = null,
    keepScreenAwake = true,
    persistentState = { VoiceInputPersistentState(it) },
    windowImpl = { manager, persistentState ->
        val locales = manager.getActiveLocales()
        val context = manager.getContext()

        // The plan of the voice input: the model on the device and, in the mode
        // "server", the transcriber that recognizes the speech on the server of the
        // user. The configuration of the server is the one of the user.
        val plan = AsrModelProvider.planFor(
            snapshot = AsrModelProvider.readSnapshot(context),
            registry = AsrModelProvider.registry(context),
            deviceModel = ResourceHelper.tryFindingVoiceInputModelForLocale(
                context, locales.firstOrNull() ?: Locale.ROOT
            ),
            serverTimeoutMs = AsrModelProvider.readServerTimeoutMs(context),
        )

        if(plan.model == null && plan.remoteTranscriber == null) {
            // The mode "local" and no model at all: the user must install one.
            VoiceInputNoModelWindow(locales.firstOrNull() ?: Locale.ROOT)
        } else {
            VoiceInputActionWindow(
                manager = manager, state = persistentState as VoiceInputPersistentState,
                locales = locales,
                // In the mode "server" the model on the device may be absent: the
                // server of the user does the work.
                model = plan.model ?: AsrNoLocalModel,
                remoteTranscriber = plan.remoteTranscriber
            )
        }
    }
)