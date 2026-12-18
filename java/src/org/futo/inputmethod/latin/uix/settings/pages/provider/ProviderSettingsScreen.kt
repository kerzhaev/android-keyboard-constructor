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
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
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
    val scope = rememberCoroutineScope()
    val store = remember { ContextProviderSettingsStore(ContextProviderSettingsBackend(context)) }
    val viewModel = remember(store) { ProviderViewModel(store, store) }
    val state by viewModel.state.collectAsState()

    // The values of the settings are read when the screen opens.
    LaunchedEffect(Unit) {
        viewModel.load()
    }

    ScrollableList {
        ScreenTitle("Network provider", showBack = true, navController)

        Tip(
            "The network provider can ask a server of your own for better suggestions: " +
                "it sends the last words of your context to it."
        )

        ScreenTitle("Type")
        ProviderType.entries.forEach { type ->
            SettingItem(
                title = providerTypeLabel(type),
                onClick = { scope.launchProviderWrite { viewModel.onTypeSelected(type) } },
                icon = {
                    RadioButton(selected = state.type == type, onClick = null)
                },
            ) {}
        }

        ScreenTitle("Endpoint")
        ProviderTextField(
            title = "Endpoint (URL)",
            value = state.baseUrl,
            onValueChange = { scope.launchProviderWrite { viewModel.onBaseUrlChanged(it) } },
        )
        ProviderTextField(
            title = "API key",
            value = state.apiKey,
            onValueChange = { scope.launchProviderWrite { viewModel.onApiKeyChanged(it) } },
            masked = state.apiKeyMasked,
        )
        ProviderTextField(
            title = "Model",
            value = state.model,
            onValueChange = { scope.launchProviderWrite { viewModel.onModelChanged(it) } },
        )
        ProviderNumberField(
            title = "Limit of the context (words)",
            value = state.maxContextTokens,
            onValueChange = { scope.launchProviderWrite { viewModel.onMaxContextTokensChanged(it) } },
        )
        ProviderNumberField(
            title = "Timeout (ms)",
            value = state.timeoutMs,
            onValueChange = { scope.launchProviderWrite { viewModel.onTimeoutMsChanged(it) } },
        )

        ScreenTitle("Switches")
        SettingToggleRaw(
            title = "Enabled",
            enabled = state.enabled,
            setValue = { scope.launchProviderWrite { viewModel.onEnabledChanged(it) } },
            subtitle = "The provider is used to suggest the words.",
        )
        SettingToggleRaw(
            title = "Offline only",
            enabled = state.offlineOnly,
            setValue = { scope.launchProviderWrite { viewModel.onOfflineOnlyChanged(it) } },
            subtitle = "The keyboard sends nothing to the network.",
        )

        state.warnings.forEach { warning ->
            WarningTip(warning.message())
        }

        ScreenTitle("What leaves the device")
        Text(
            "The last ${state.maxContextTokens} words of the context and the name of the " +
                "model are sent to the endpoint you configured.",
            style = Typography.Body.RegularMl,
            modifier = Modifier.padding(16.dp, 0.dp),
        )
        Text(
            "The API key is never sent as a part of the text: it only travels in the " +
                "Authorization header of the request. Nothing else leaves the device.",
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
private fun providerTypeLabel(type: ProviderType): String = when (type) {
    ProviderType.OFF -> "Off"
    ProviderType.OPENAI_COMPATIBLE -> "OpenAI compatible"
    ProviderType.OLLAMA -> "Ollama"
    ProviderType.LLAMACPP_SERVER -> "llama.cpp server"
    ProviderType.CUSTOM -> "Custom"
}
