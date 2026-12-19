/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.voiceinput

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import org.futo.inputmethod.latin.R
import org.futo.inputmethod.latin.engine.asr.AsrMode
import org.futo.inputmethod.latin.engine.models.ModelPackageDownloader
import org.futo.inputmethod.latin.engine.models.ModelPackageLogger
import org.futo.inputmethod.latin.uix.settings.ScreenTitle
import org.futo.inputmethod.latin.uix.settings.ScrollableList
import org.futo.inputmethod.latin.uix.settings.SettingItem
import org.futo.inputmethod.latin.uix.settings.Tip
import org.futo.inputmethod.latin.uix.settings.WarningTip
import org.futo.inputmethod.latin.xlm.MODEL_PACKAGE_DIRECTORY
import java.io.File

/**
 * The screen of the choice of the ASR model of the voice input.
 *
 * The screen only renders the state of the view model and forwards the actions of
 * the user to it: every rule (the warnings, the packages that are installed) lives
 * in the view model.
 *
 * It is not registered in the navigation: the navigation task owns that.
 */
@Composable
fun AsrProviderSettingsScreen() {
    val context = LocalContext.current
    val store = remember {
        AsrSettingsStore(ContextAsrSettingsBackend(context.applicationContext))
    }
    // The list of the installed ASR packages comes from the machinery of the
    // packages of the constructor: the same downloader that the catalog of the
    // models uses, therefore there is no second reader of the storage.
    val packages = remember {
        DownloaderAsrPackageSource(
            ModelPackageDownloader(
                storageRoot = File(context.filesDir, MODEL_PACKAGE_DIRECTORY),
                logger = ModelPackageLogger.NONE,
            )
        )
    }
    // The check of the server of the user is the one of the engine of the
    // product: the screen asks it and never decides on its own that the server
    // of the user answers.
    val viewModel = remember(store, packages) {
        AsrProviderViewModel(store, store, packages, probe = ClientAsrServerProbe())
    }
    val state by viewModel.state.collectAsState()

    // The values of the settings are read when the screen opens.
    LaunchedEffect(Unit) {
        viewModel.load()
    }

    ScrollableList {
        ScreenTitle(stringResource(R.string.asr_settings_title), showBack = true)

        Tip(stringResource(R.string.asr_settings_tip))

        ScreenTitle(stringResource(R.string.asr_mode_title))
        AsrMode.entries.forEach { mode ->
            SettingItem(
                title = asrModeLabel(mode),
                onClick = { AsrProviderWrites.launch { viewModel.onModeSelected(mode) } },
                icon = {
                    RadioButton(selected = state.mode == mode, onClick = null)
                },
            ) {}
        }

        ScreenTitle(stringResource(R.string.asr_local_title))
        SettingItem(
            title = stringResource(R.string.asr_local_builtin),
            onClick = { AsrProviderWrites.launch { viewModel.onLocalPackageSelected(null) } },
            icon = {
                RadioButton(selected = state.localPackageKey == null, onClick = null)
            },
        ) {}
        state.installedPackages.forEach { pkg ->
            SettingItem(
                title = asrPackageLabel(pkg),
                onClick = { AsrProviderWrites.launch { viewModel.onLocalPackageSelected(pkg.key) } },
                icon = {
                    RadioButton(selected = state.localPackageKey == pkg.key, onClick = null)
                },
            ) {}
        }
        // The package that is chosen but that is not installed any more is shown
        // anyway: the state of the choice stays visible.
        val missing = state.localPackageKey
            ?.takeIf { key -> state.installedPackages.none { it.key == key } }
        if (missing != null) {
            SettingItem(
                title = stringResource(R.string.asr_local_package_missing, missing),
                onClick = null,
                icon = {
                    RadioButton(selected = true, onClick = null)
                },
            ) {}
        }
        if (state.installedPackages.isEmpty()) {
            Tip(stringResource(R.string.asr_local_none))
        }

        ScreenTitle(stringResource(R.string.asr_server_title))
        // The tip comes from the state of the screen: the condition that tells whether
        // the server of the user answered lives in the view model, the screen only
        // draws what the state says.
        val serverTipRes = state.serverNotConnectedTipRes ?: state.serverConnectedTipRes
        if (serverTipRes != null) {
            // The server of the user did not answer, or it answered: the state of
            // the screen says which one of the two it is.
            Tip(stringResource(serverTipRes))
        }
        if (state.offlineOnly) {
            // The keyboard works offline: the server of the user cannot be used
            // and the layer of the voice input falls back to the local model.
            WarningTip(stringResource(R.string.asr_warning_offline_server))
        }
        AsrTextField(
            title = stringResource(R.string.asr_server_base_url),
            value = state.serverBaseUrl,
            onValueChange = { AsrProviderWrites.launch { viewModel.onServerBaseUrlChanged(it) } },
        )
        AsrTextField(
            title = stringResource(R.string.asr_server_api_key),
            value = state.serverApiKey,
            onValueChange = { AsrProviderWrites.launch { viewModel.onServerApiKeyChanged(it) } },
            masked = state.apiKeyMasked,
        )
        AsrTextField(
            title = stringResource(R.string.asr_server_model),
            value = state.serverModel,
            onValueChange = { AsrProviderWrites.launch { viewModel.onServerModelChanged(it) } },
        )

        state.warnings.forEach { warning ->
            WarningTip(asrWarningLabel(warning))
        }
    }
}

/**
 * A field of the screen.
 *
 * The key of the user is masked: the field never shows it in clear and there is
 * no button that would unmask it. The value is never written to a log either.
 */
@Composable
private fun AsrTextField(
    title: String,
    value: String,
    onValueChange: (String) -> Unit,
    masked: Boolean = false,
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(title) },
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

/** The name of a mode of the recognition, as the screen shows it. */
@Composable
private fun asrModeLabel(mode: AsrMode): String = when (mode) {
    AsrMode.LOCAL -> stringResource(R.string.asr_mode_local)
    AsrMode.SERVER -> stringResource(R.string.asr_mode_server)
}

/** The name of an installed model package, as the screen shows it. */
@Composable
private fun asrPackageLabel(pkg: AsrPackageItem): String =
    stringResource(R.string.asr_local_package_label, pkg.name, pkg.version)

/** The text of a warning, as the screen shows it. */
@Composable
private fun asrWarningLabel(warning: AsrWarning): String = when (warning) {
    AsrWarning.OFFLINE_SERVER -> stringResource(R.string.asr_warning_offline_server)
    AsrWarning.SERVER_INCOMPLETE -> stringResource(R.string.asr_warning_server_incomplete)
    AsrWarning.SERVER_ENDPOINT_REFUSED -> stringResource(R.string.asr_warning_server_endpoint_refused)
    AsrWarning.LOCAL_PACKAGE_MISSING -> stringResource(R.string.asr_warning_local_package_missing)
}
