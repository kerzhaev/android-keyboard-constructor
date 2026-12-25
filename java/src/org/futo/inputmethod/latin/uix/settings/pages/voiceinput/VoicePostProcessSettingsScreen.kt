/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.voiceinput

import android.content.Context
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.util.Locale
import org.futo.inputmethod.latin.R
import org.futo.inputmethod.latin.engine.VoicePostProcessMode
import org.futo.inputmethod.latin.engine.provider.ContextProviderSettingsSource
import org.futo.inputmethod.latin.engine.voicepostprocess.VoicePostProcessPolicy
import org.futo.inputmethod.latin.engine.voicepostprocess.VoicePostProcessProduct
import org.futo.inputmethod.latin.network.OfflineGuard
import org.futo.inputmethod.latin.uix.LocalNavController
import org.futo.inputmethod.latin.uix.settings.NavigationItem
import org.futo.inputmethod.latin.uix.settings.NavigationItemStyle
import org.futo.inputmethod.latin.uix.settings.ScreenTitle
import org.futo.inputmethod.latin.uix.settings.ScrollableList
import org.futo.inputmethod.latin.uix.settings.SettingItem
import org.futo.inputmethod.latin.uix.settings.Tip
import org.futo.inputmethod.latin.uix.settings.WarningTip
import org.futo.inputmethod.latin.uix.settings.pages.constructor.ConstructorRoutes

/**
 * The screen of the post-processing of the voice.
 *
 * The screen only renders the state of the view model and forwards the actions of
 * the user to it: every rule (the models that can be chosen, the state of the
 * provider, the import of a file) lives in the view model.
 *
 * It is registered in the navigation under [VoicePostProcessScreenRoute], apart
 * from the screens of the constructor; the menu of the voice input opens it.
 */
@Composable
fun VoicePostProcessSettingsScreen() {
    val context = LocalContext.current
    val appContext = context.applicationContext ?: context
    val store = remember {
        VoicePostProcessSettingsStore(ContextVoicePostProcessSettingsBackend(appContext))
    }
    val models = remember { ProductVoicePostProcessModels(appContext) }
    // The state of the provider is the one of the rule of the policy: the screen
    // asks it and never decides on its own whether the provider may be asked.
    val providerStatus = remember(appContext) {
        {
            try {
                val config = ContextProviderSettingsSource(appContext).read()
                remoteStatusOf(config, OfflineGuard.isAllowed(OfflineGuard.policyOf(appContext)))
            } catch (t: Throwable) {
                VoicePostProcessRemoteStatus.PROVIDER_OFF
            }
        }
    }
    val viewModel = remember(store, models) {
        VoicePostProcessViewModel(
            reader = store,
            writer = store,
            modelSource = models,
            providerStatus = providerStatus,
            importedDirectory = VoicePostProcessProduct.importedDirectory(appContext),
        )
    }
    val state by viewModel.state.collectAsState()

    // The field of the deadline keeps what the user types, even a text that is not
    // a whole number; while it is empty, the stored value is shown.
    var timeoutText by rememberSaveable { mutableStateOf("") }

    // The file the user picks is copied into the storage of the application and
    // becomes a model when the guard of the GGUF metadata accepts its header.
    val pickLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val name = displayNameOf(context, uri)
            AsrProviderWrites.launch {
                viewModel.import(
                    VoicePostProcessImportRequest(
                        name = name,
                        open = { context.contentResolver.openInputStream(uri) },
                    ),
                )
            }
        }
    }

    // The values of the settings are read when the screen opens.
    LaunchedEffect(Unit) {
        viewModel.load()
    }

    ScrollableList {
        ScreenTitle(stringResource(R.string.voice_postprocess_settings_title), showBack = true)

        Tip(stringResource(R.string.voice_postprocess_menu_tip))
        Tip(stringResource(R.string.voice_postprocess_safety_tip))

        ScreenTitle(stringResource(R.string.voice_postprocess_mode_title))
        VoicePostProcessMode.entries.forEach { mode ->
            SettingItem(
                title = stringResource(mode.titleRes()),
                subtitle = stringResource(mode.detailRes()),
                onClick = { AsrProviderWrites.launch { viewModel.onModeSelected(mode) } },
                icon = {
                    RadioButton(selected = state.mode == mode, onClick = null)
                },
            ) {}
        }

        if (state.usesLocalModel) {
            ScreenTitle(stringResource(R.string.voice_postprocess_local_title))
            // The warning is explicit: the size of the model and the wait after a
            // dictation are the user's decision to make.
            WarningTip(stringResource(R.string.voice_postprocess_local_warning))
            Tip(
                when {
                    state.localPackageKey.isBlank() -> stringResource(R.string.voice_postprocess_local_status_none)
                    state.chosenModelAvailable ->
                        stringResource(R.string.voice_postprocess_local_status_installed, modelLabel(state.chosenModel))
                    else -> stringResource(R.string.voice_postprocess_local_status_missing, modelLabel(state.chosenModel))
                },
            )
            SettingItem(
                title = stringResource(R.string.voice_postprocess_local_none_choice),
                onClick = { AsrProviderWrites.launch { viewModel.onModelSelected(null) } },
                icon = {
                    RadioButton(selected = state.localPackageKey.isBlank(), onClick = null)
                },
            ) {}
            state.models.forEach { item ->
                // Only a file the user imported can be removed here: a package of
                // the catalog is removed by the catalog.
                val removeButton: (@Composable () -> Unit)? = if (item.imported) {
                    {
                        TextButton(onClick = { AsrProviderWrites.launch { viewModel.onImportedDeleted(item) } }) {
                            Text(stringResource(R.string.voice_postprocess_local_delete))
                        }
                    }
                } else {
                    null
                }
                SettingItem(
                    title = modelLabel(item),
                    subtitle = stringResource(R.string.voice_postprocess_model_size, sizeInMegabytes(item.sizeBytes)),
                    onClick = { AsrProviderWrites.launch { viewModel.onModelSelected(item.selection) } },
                    icon = {
                        RadioButton(selected = state.localPackageKey == item.selection, onClick = null)
                    },
                    subcontent = removeButton,
                ) {}
            }
            if (state.importing) {
                Tip(stringResource(R.string.voice_postprocess_local_import_busy))
            } else {
                SettingItem(
                    title = stringResource(R.string.voice_postprocess_local_import),
                    onClick = { pickLauncher.launch(ANY_FILE) },
                ) {}
            }
            val problem = state.importProblem
            if (problem != null) {
                WarningTip(
                    stringResource(
                        R.string.voice_postprocess_local_import_failed,
                        if (problem == VoicePostProcessImportProblem.REFUSED) {
                            stringResource(R.string.voice_postprocess_import_refused, state.importRefusal.orEmpty())
                        } else {
                            stringResource(problem.textRes())
                        },
                    ),
                )
            }
            Tip(stringResource(R.string.voice_postprocess_local_catalog_tip))
        }

        if (state.usesRemote) {
            ScreenTitle(stringResource(R.string.voice_postprocess_remote_title))
            Tip(stringResource(state.remoteStatus.textRes()))
            val navController = LocalNavController.current
            NavigationItem(
                title = stringResource(R.string.voice_postprocess_remote_open),
                style = NavigationItemStyle.Misc,
                navigate = { navController?.navigate(ConstructorRoutes.PROVIDER) },
            )
        }

        if (state.usesInstruction) {
            ScreenTitle(stringResource(R.string.voice_postprocess_instruction_title))
            Tip(stringResource(R.string.voice_postprocess_instruction_tip))
            TextField(
                value = state.prompt,
                onValueChange = { AsrProviderWrites.launch { viewModel.onPromptChanged(it) } },
                label = { Text(stringResource(R.string.voice_postprocess_instruction_label)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(8.dp, 4.dp),
            )
            if (state.prompt.isBlank()) {
                Tip(stringResource(R.string.voice_postprocess_instruction_default, VoicePostProcessPolicy.DEFAULT_INSTRUCTION))
            } else {
                TextButton(onClick = { AsrProviderWrites.launch { viewModel.onPromptReset() } }) {
                    Text(stringResource(R.string.voice_postprocess_instruction_reset))
                }
            }
        }

        ScreenTitle(stringResource(R.string.voice_postprocess_timeout_title))
        TextField(
            value = timeoutText.ifEmpty { state.timeoutMs.toString() },
            onValueChange = {
                timeoutText = it
                AsrProviderWrites.launch { viewModel.onTimeoutChanged(it) }
            },
            label = { Text(stringResource(R.string.voice_postprocess_timeout_label, state.minTimeoutMs, state.maxTimeoutMs)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp, 4.dp),
        )
        if (!state.timeoutHeld) {
            WarningTip(stringResource(R.string.voice_postprocess_timeout_warning, state.minTimeoutMs, state.maxTimeoutMs))
        }
    }
}

/** The name of a model as the screen shows it. */
@Composable
private fun modelLabel(item: VoicePostProcessModelItem?): String = when {
    item == null -> stringResource(R.string.voice_postprocess_model_unknown)
    item.imported -> stringResource(R.string.voice_postprocess_local_imported_label, item.name)
    else -> stringResource(R.string.voice_postprocess_local_package_label, item.name, item.version ?: 0)
}

/** The title of a mode of the post-processing, as the screen shows it. */
private fun VoicePostProcessMode.titleRes(): Int = when (this) {
    VoicePostProcessMode.OFF -> R.string.voice_postprocess_mode_off
    VoicePostProcessMode.RULES -> R.string.voice_postprocess_mode_rules
    VoicePostProcessMode.LOCAL_LLM -> R.string.voice_postprocess_mode_local_llm
    VoicePostProcessMode.REMOTE -> R.string.voice_postprocess_mode_remote
    VoicePostProcessMode.AUTO -> R.string.voice_postprocess_mode_auto
}

/** The explanation of a mode of the post-processing, as the screen shows it. */
private fun VoicePostProcessMode.detailRes(): Int = when (this) {
    VoicePostProcessMode.OFF -> R.string.voice_postprocess_mode_off_detail
    VoicePostProcessMode.RULES -> R.string.voice_postprocess_mode_rules_detail
    VoicePostProcessMode.LOCAL_LLM -> R.string.voice_postprocess_mode_local_llm_detail
    VoicePostProcessMode.REMOTE -> R.string.voice_postprocess_mode_remote_detail
    VoicePostProcessMode.AUTO -> R.string.voice_postprocess_mode_auto_detail
}

/** The text of the state of the provider, as the screen shows it. */
private fun VoicePostProcessRemoteStatus.textRes(): Int = when (this) {
    VoicePostProcessRemoteStatus.ALLOWED -> R.string.voice_postprocess_remote_allowed
    VoicePostProcessRemoteStatus.PROVIDER_OFF -> R.string.voice_postprocess_remote_off
    VoicePostProcessRemoteStatus.PROVIDER_DISABLED -> R.string.voice_postprocess_remote_disabled
    VoicePostProcessRemoteStatus.OFFLINE_ONLY -> R.string.voice_postprocess_remote_offline
    VoicePostProcessRemoteStatus.CONFIGURATION_INCOMPLETE -> R.string.voice_postprocess_remote_incomplete
    VoicePostProcessRemoteStatus.ENDPOINT_REFUSED -> R.string.voice_postprocess_remote_endpoint
}

/** The text of a problem of an import, as the screen shows it. */
private fun VoicePostProcessImportProblem.textRes(): Int = when (this) {
    VoicePostProcessImportProblem.NOT_GGUF -> R.string.voice_postprocess_import_not_gguf
    VoicePostProcessImportProblem.REFUSED -> R.string.voice_postprocess_import_refused
    VoicePostProcessImportProblem.READ_FAILED -> R.string.voice_postprocess_import_read_failed
    VoicePostProcessImportProblem.WRITE_FAILED -> R.string.voice_postprocess_import_write_failed
    VoicePostProcessImportProblem.EXISTS -> R.string.voice_postprocess_import_exists
    VoicePostProcessImportProblem.NAME_INVALID -> R.string.voice_postprocess_import_name_invalid
}

/** The size of a file in megabytes, for the screen. */
internal fun sizeInMegabytes(bytes: Long): String =
    String.format(Locale.US, "%d", (bytes + BYTES_PER_MEGABYTE - 1) / BYTES_PER_MEGABYTE)

/** The name of the file a content uri points to, or null when it has none. */
private fun displayNameOf(context: Context, uri: android.net.Uri): String? = try {
    context.contentResolver.query(uri, null, null, null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
            val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (column >= 0) cursor.getString(column) else null
        } else {
            null
        }
    } ?: uri.lastPathSegment
} catch (t: Throwable) {
    uri.lastPathSegment
}

private const val ANY_FILE: String = "*/*"
private const val BYTES_PER_MEGABYTE: Long = 1024L * 1024L
