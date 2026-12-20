/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.tts

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.launch
import org.futo.inputmethod.latin.R
import org.futo.inputmethod.latin.tts.AndroidTtsEngine
import org.futo.inputmethod.latin.tts.RemoteTtsEngine
import org.futo.inputmethod.latin.uix.settings.ScreenTitle
import org.futo.inputmethod.latin.uix.settings.ScrollableList
import org.futo.inputmethod.latin.uix.settings.SettingItem
import org.futo.inputmethod.latin.uix.settings.Tip
import org.futo.inputmethod.latin.uix.settings.WarningTip
import org.futo.inputmethod.latin.uix.theme.Typography

/**
 * The screen of the choice of the engine of the synthesis and of the voice.
 *
 * It holds the five values of the user: the engine of the synthesis, the
 * address, the key and the model of the external service and the voice. The
 * screen only renders the state of the view model and forwards the actions of
 * the user to it: every rule lives in the view model.
 *
 * It is not registered in the navigation: the navigation task owns that.
 */
@Composable
fun TtsSettingsScreen(navController: NavHostController = rememberNavController()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val backend = remember { ContextTtsSettingsBackend(context) }
    val store = remember(backend) { TtsSettingsStore(backend) }
    // The engine of the system has to be built on the thread of the user
    // interface: the engine of the speech of Android needs it.
    val systemEngine = remember { AndroidTtsEngine(context) }
    val engineProvider = remember(systemEngine) {
        SelectorTtsEngineProvider(systemEngine) { config -> RemoteTtsEngine(config) }
    }
    val voiceProvider = remember { AndroidSystemVoiceProvider(context) }
    // The player speaks the audio of the answer of the engine: the user HEARS
    // that the engine works.
    val player = remember { MediaPlayerSpeechPlayer(context) }
    val viewModel = remember(store, engineProvider, voiceProvider, player) {
        TtsViewModel(
            reader = store,
            writer = store,
            engineProvider = engineProvider,
            systemVoices = voiceProvider,
            player = player,
        )
    }
    val state by viewModel.state.collectAsState()

    // The engine of the system is shut down when the screen leaves: it holds a
    // connection to the engine of the speech of the device.
    DisposableEffect(systemEngine) {
        onDispose { systemEngine.close() }
    }

    // The values of the settings are read when the screen opens.
    LaunchedEffect(Unit) {
        viewModel.load()
    }

    ScrollableList {
        ScreenTitle(stringResource(R.string.tts_settings_title), showBack = true, navController)

        Tip(stringResource(R.string.tts_settings_tip))

        ScreenTitle(stringResource(R.string.tts_engine_title))
        TtsEngineChoice.entries.forEach { choice ->
            SettingItem(
                title = stringResource(choice.resource()),
                subtitle = stringResource(choice.subtitleResource()),
                onClick = { TtsSettingsWrites.launch { viewModel.onEngineChanged(choice) } },
                icon = {
                    RadioButton(selected = state.engine == choice, onClick = null)
                },
            ) {}
        }

        if (state.engine == TtsEngineChoice.REMOTE) {
            ScreenTitle(stringResource(R.string.tts_server_title))

            TtsField(
                label = stringResource(R.string.tts_server_base_url_label),
                value = state.baseUrl,
                onValueChange = { TtsSettingsWrites.launch { viewModel.onBaseUrlChanged(it) } },
            )
            TtsField(
                label = stringResource(R.string.tts_server_api_key_label),
                value = state.apiKey,
                onValueChange = { TtsSettingsWrites.launch { viewModel.onApiKeyChanged(it) } },
                masked = state.apiKeyMasked,
            )
            TtsField(
                label = stringResource(R.string.tts_server_model_label),
                value = state.model,
                onValueChange = { TtsSettingsWrites.launch { viewModel.onModelChanged(it) } },
            )

            // The keyboard works offline: the external engine cannot work, and the
            // warning stands next to the fields of the service.
            if (state.offlineOnly) {
                WarningTip(stringResource(R.string.tts_warning_offline))
            }
        }

        ScreenTitle(stringResource(R.string.tts_voice_title))
        if (state.engine == TtsEngineChoice.SYSTEM) {
            if (state.systemVoices.isEmpty()) {
                Text(
                    stringResource(R.string.tts_voice_system_empty),
                    style = Typography.Body.RegularMl,
                    modifier = Modifier.padding(16.dp, 0.dp),
                )
            } else {
                state.systemVoices.forEach { voice ->
                    SettingItem(
                        title = voice.name,
                        subtitle = voice.language,
                        onClick = { TtsSettingsWrites.launch { viewModel.onVoiceIdChanged(voice.id) } },
                        icon = {
                            RadioButton(selected = state.voiceId == voice.id, onClick = null)
                        },
                    ) {}
                }
            }
        } else {
            // The voice of the external engine is the name that the service knows.
            TtsField(
                label = stringResource(R.string.tts_voice_server_label),
                value = state.voiceId,
                onValueChange = { TtsSettingsWrites.launch { viewModel.onVoiceIdChanged(it) } },
            )
        }

        state.warnings.filter { it != TtsWarning.OFFLINE_MODE }.forEach { warning ->
            WarningTip(stringResource(warning.resource()))
        }

        ScreenTitle(stringResource(R.string.tts_check_title))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp, 4.dp)
        ) {
            TextButton(
                onClick = { scope.launch { viewModel.check() } },
                enabled = !state.busy,
            ) {
                Text(stringResource(R.string.tts_check_button))
            }
        }

        state.message?.let { message ->
            when (message) {
                TtsMessage.OK -> Tip(stringResource(R.string.tts_check_ok))
                TtsMessage.FAILED -> WarningTip(stringResource(R.string.tts_check_failed))
                TtsMessage.ERROR -> WarningTip(stringResource(R.string.tts_check_error))
            }
            state.detail?.let { detail ->
                Text(
                    textOfTheDetail(detail),
                    style = Typography.SmallMl,
                    modifier = Modifier.padding(16.dp, 0.dp),
                )
            }
        }
    }
}

/**
 * A field of the screen.
 *
 * The API key is masked: the field never shows it in clear and the value is
 * never written to a log, a file or a message.
 */
@Composable
private fun TtsField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    masked: Boolean = false,
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (masked) {
            PasswordVisualTransformation()
        } else {
            VisualTransformation.None
        },
        keyboardOptions = KeyboardOptions(
            keyboardType = if (masked) KeyboardType.Password else KeyboardType.Text
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(8.dp, 4.dp),
    )
}

/** The name of an engine of the synthesis, as the screen shows it. */
private fun TtsEngineChoice.resource(): Int = when (this) {
    TtsEngineChoice.SYSTEM -> R.string.tts_engine_system
    TtsEngineChoice.REMOTE -> R.string.tts_engine_remote
}

/** The description of an engine of the synthesis, as the screen shows it. */
private fun TtsEngineChoice.subtitleResource(): Int = when (this) {
    TtsEngineChoice.SYSTEM -> R.string.tts_engine_system_subtitle
    TtsEngineChoice.REMOTE -> R.string.tts_engine_remote_subtitle
}

/**
 * The text of the detail of the last check, as the screen shows it.
 *
 * The detail is either the token of a reason of the check — the reason is a
 * resource of the application, and the screen shows it in the language of the
 * device — or a diagnostic of the transport, which is shown as it is.
 */
@Composable
private fun textOfTheDetail(detail: String): String {
    val reason = TtsCheckReason.entries.firstOrNull { it.token == detail }
    if (reason == null) {
        return detail
    }
    return stringResource(reason.resource())
}

/** The text of a reason of the check, as the screen shows it. */
private fun TtsCheckReason.resource(): Int = when (this) {
    TtsCheckReason.NOT_PLAYED -> R.string.tts_check_not_played
}

/** The text of a warning of the screen. */
private fun TtsWarning.resource(): Int = when (this) {
    TtsWarning.OFFLINE_MODE -> R.string.tts_warning_offline
    TtsWarning.MISSING_ADDRESS -> R.string.tts_warning_missing_address
    TtsWarning.MISSING_KEY -> R.string.tts_warning_missing_key
    TtsWarning.REMOTE_UNUSABLE -> R.string.tts_warning_remote_unusable
}
