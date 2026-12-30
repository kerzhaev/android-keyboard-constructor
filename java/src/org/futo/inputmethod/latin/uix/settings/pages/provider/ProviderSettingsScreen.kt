/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.provider

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import org.futo.inputmethod.latin.R
import org.futo.inputmethod.latin.engine.ProviderType
import org.futo.inputmethod.latin.uix.settings.ScreenTitle
import org.futo.inputmethod.latin.uix.settings.ScrollableList
import org.futo.inputmethod.latin.uix.settings.SettingItem
import org.futo.inputmethod.latin.uix.settings.SettingToggleRaw
import org.futo.inputmethod.latin.uix.settings.Tip
import org.futo.inputmethod.latin.uix.settings.WarningTip
import org.futo.inputmethod.latin.uix.theme.Typography

/**
 * The settings of the network provider.
 *
 * The screen only renders the state of the view model and forwards the actions of
 * the user to it: every rule (the warnings, the refused endpoints, the usability of
 * the provider) lives in the view model.
 *
 * It is not registered in the navigation: the navigation task owns that.
 */
@Composable
fun ProviderSettingsScreen(navController: NavHostController = rememberNavController()) {
    val context = LocalContext.current
    val store = remember { ContextProviderSettingsStore(ContextProviderSettingsBackend(context)) }
    val viewModel = remember(store) { ProviderViewModel(store, store) }
    val state by viewModel.state.collectAsState()

    // The values of the settings are read when the screen opens.
    LaunchedEffect(Unit) {
        viewModel.load()
    }

    ScrollableList {
        ScreenTitle(stringResource(R.string.constructor_provider_title), showBack = true, navController)

        Tip(stringResource(R.string.provider_settings_tip))

        ScreenTitle(stringResource(R.string.provider_settings_type_title))
        ProviderType.entries.forEach { type ->
            SettingItem(
                title = providerTypeLabel(type),
                onClick = { ProviderSettingsWrites.launch { viewModel.onTypeSelected(type) } },
                icon = {
                    RadioButton(selected = state.type == type, onClick = null)
                },
            ) {}
        }

        ScreenTitle(stringResource(R.string.provider_settings_endpoint_title))
        ProviderTextField(
            title = stringResource(R.string.provider_settings_endpoint_label),
            value = state.baseUrl,
            onValueChange = { ProviderSettingsWrites.launch { viewModel.onBaseUrlChanged(it) } },
        )
        ProviderTextField(
            title = stringResource(R.string.provider_settings_api_key_label),
            value = state.apiKey,
            onValueChange = { ProviderSettingsWrites.launch { viewModel.onApiKeyChanged(it) } },
            masked = state.apiKeyMasked,
        )
        ProviderTextField(
            title = stringResource(R.string.provider_settings_model_label),
            value = state.model,
            onValueChange = { ProviderSettingsWrites.launch { viewModel.onModelChanged(it) } },
        )
        ProviderNumberField(
            title = stringResource(R.string.provider_settings_max_context_label),
            value = state.maxContextTokens,
            onValueChange = { ProviderSettingsWrites.launch { viewModel.onMaxContextTokensChanged(it) } },
        )
        ProviderNumberField(
            title = stringResource(R.string.provider_settings_timeout_label),
            value = state.timeoutMs,
            onValueChange = { ProviderSettingsWrites.launch { viewModel.onTimeoutMsChanged(it) } },
        )

        ScreenTitle(stringResource(R.string.provider_settings_switches_title))
        SettingToggleRaw(
            title = stringResource(R.string.provider_settings_enabled_title),
            enabled = state.enabled,
            setValue = { ProviderSettingsWrites.launch { viewModel.onEnabledChanged(it) } },
            subtitle = stringResource(R.string.provider_settings_enabled_subtitle),
        )
        SettingToggleRaw(
            title = stringResource(R.string.provider_settings_offline_only_title),
            enabled = state.offlineOnly,
            setValue = { ProviderSettingsWrites.launch { viewModel.onOfflineOnlyChanged(it) } },
            subtitle = stringResource(R.string.provider_settings_offline_only_subtitle),
        )

        state.warnings.forEach { warning ->
            WarningTip(stringResource(warning.resource()))
        }

        Button(
            onClick = { ProviderSettingsWrites.launch { viewModel.testConnection() } },
            enabled = state.connectionTestResult !is ProviderConnectionTestResult.Testing,
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp, 8.dp),
        ) {
            Text(stringResource(R.string.provider_settings_test_connection_button))
        }
        when (val result = state.connectionTestResult) {
            is ProviderConnectionTestResult.Testing -> Text(
                stringResource(R.string.provider_settings_test_connection_testing),
                style = Typography.Body.RegularMl,
                modifier = Modifier.padding(16.dp, 4.dp),
            )
            is ProviderConnectionTestResult.Ok -> Text(
                stringResource(R.string.provider_settings_test_connection_ok),
                style = Typography.Body.RegularMl,
                modifier = Modifier.padding(16.dp, 4.dp),
            )
            is ProviderConnectionTestResult.Failed -> {
                val message = when (result.kind) {
                    ProviderConnectionFailureKind.HTTP_ERROR -> stringResource(
                        result.kind.resource(),
                        result.httpStatus ?: 0,
                    )
                    else -> stringResource(result.kind.resource())
                }
                WarningTip(message)
            }
            null -> Unit
        }

        ScreenTitle(stringResource(R.string.provider_settings_leaves_device_title))
        Text(
            stringResource(
                R.string.provider_settings_leaves_device_context,
                state.maxContextTokens,
            ),
            style = Typography.Body.RegularMl,
            modifier = Modifier.padding(16.dp, 0.dp),
        )
        Text(
            stringResource(R.string.provider_settings_leaves_device_key),
            style = Typography.Body.RegularMl,
            modifier = Modifier.padding(16.dp, 0.dp),
        )
    }
}

/**
 * A field of the screen.
 *
 * The API key is masked: the field never shows it in clear and the value is never
 * written to a log, a file or a message.
 */
@Composable
private fun ProviderTextField(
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

/**
 * A numeric field of the screen.
 *
 * The text the user types is kept here, so that a value that is not a number yet
 * does not throw the value of the settings away.
 */
@Composable
private fun ProviderNumberField(
    title: String,
    value: Int,
    onValueChange: (Int) -> Unit,
) {
    var text by remember(value) { mutableStateOf(value.toString()) }

    TextField(
        value = text,
        onValueChange = { newText ->
            val digits = newText.filter { character -> character.isDigit() }
            text = digits
            digits.toIntOrNull()?.let { onValueChange(it) }
        },
        label = { Text(title) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier
            .fillMaxWidth()
            .padding(8.dp, 4.dp),
    )
}

/** The name of a type of provider, as the screen shows it. */
@Composable
private fun providerTypeLabel(type: ProviderType): String = when (type) {
    ProviderType.OFF -> stringResource(R.string.provider_type_off)
    ProviderType.OPENAI_COMPATIBLE -> stringResource(R.string.provider_type_openai_compatible)
    ProviderType.OLLAMA -> stringResource(R.string.provider_type_ollama)
    ProviderType.LLAMACPP_SERVER -> stringResource(R.string.provider_type_llamacpp_server)
    ProviderType.CUSTOM -> stringResource(R.string.provider_type_custom)
}
