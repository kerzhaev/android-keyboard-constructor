/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.transform

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import org.futo.inputmethod.latin.LatinIME
import org.futo.inputmethod.latin.R
import org.futo.inputmethod.latin.engine.provider.ContextProviderSettingsSource
import org.futo.inputmethod.latin.engine.transform.RemoteTransformEngine
import org.futo.inputmethod.latin.engine.transform.TransformKind
import org.futo.inputmethod.latin.uix.settings.ScreenTitle
import org.futo.inputmethod.latin.uix.settings.ScrollableList
import org.futo.inputmethod.latin.uix.settings.SettingItem
import org.futo.inputmethod.latin.uix.settings.Tip
import org.futo.inputmethod.latin.uix.settings.WarningTip
import org.futo.inputmethod.latin.uix.theme.Typography

/**
 * The screen of the settings of the transformation.
 *
 * It holds the three values of the user: the kind of the operation, the target
 * language of a translation and the instruction of a custom rewriting. The
 * screen only renders the state of the view model and forwards the actions of
 * the user to it.
 *
 * It is not registered in the navigation: the navigation task owns that.
 */
@Composable
fun TransformSettingsScreen(navController: NavHostController = rememberNavController()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val backend = remember { ContextTransformSettingsBackend(context) }
    val store = remember(backend) { TransformSettingsStore(backend) }
    val providerSettings = remember { ContextProviderSettingsSource(context) }
    val engine = remember { RemoteTransformEngine(providerSettings) }
    val viewModel = remember(store, engine, providerSettings) {
        TransformViewModel(
            reader = store,
            writer = store,
            engine = engine,
            providerSettings = providerSettings,
            languageProvider = ApplicationLanguageProvider(context),
        )
    }
    val state by viewModel.state.collectAsState()

    // The values of the settings are read when the screen opens.
    LaunchedEffect(Unit) {
        viewModel.load()
    }

    ScrollableList {
        ScreenTitle(stringResource(R.string.transform_settings_title), showBack = true, navController)

        Tip(stringResource(R.string.transform_settings_tip))

        ScreenTitle(stringResource(R.string.transform_kind_title))
        TransformKind.entries.forEach { kind ->
            SettingItem(
                title = stringResource(kind.resource()),
                onClick = { scope.launchTransformWrite { viewModel.onKindChanged(kind) } },
                icon = {
                    RadioButton(selected = state.kind == kind, onClick = null)
                },
            ) {}
        }

        if (state.kind == TransformKind.TRANSLATE) {
            TransformField(
                label = stringResource(R.string.transform_target_language_label),
                value = state.targetLanguage,
                onValueChange = {
                    scope.launchTransformWrite { viewModel.onTargetLanguageChanged(it) }
                },
            )
        }

        if (state.kind == TransformKind.CUSTOM) {
            TransformField(
                label = stringResource(R.string.transform_instruction_label),
                value = state.instruction,
                onValueChange = {
                    scope.launchTransformWrite { viewModel.onInstructionChanged(it) }
                },
                singleLine = false,
            )
        }

        // The refusals of the operation are shown before the user uses it.
        if (state.needsInstruction) {
            WarningTip(stringResource(R.string.transform_error_missing_instruction))
        }
        if (state.needsTargetLanguage) {
            WarningTip(stringResource(R.string.transform_error_missing_target_language))
        }
    }
}

/**
 * The action that transforms the text the user handed over.
 *
 * It runs the engine of the rewriting, shows the result with its alternatives
 * and lets the user apply the variant he chose. It registers itself nowhere:
 * the integration of the action is the work of another task.
 *
 * The action never crashes and never blocks the thread of the user interface:
 * the engine is called in a coroutine and a failure of it becomes a message.
 */
@Composable
fun TransformTextAction(text: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val backend = remember { ContextTransformSettingsBackend(context) }
    val store = remember(backend) { TransformSettingsStore(backend) }
    val providerSettings = remember { ContextProviderSettingsSource(context) }
    val engine = remember { RemoteTransformEngine(providerSettings) }
    val viewModel = remember(store, engine, providerSettings) {
        TransformViewModel(
            reader = store,
            writer = store,
            engine = engine,
            providerSettings = providerSettings,
            languageProvider = ApplicationLanguageProvider(context),
        )
    }
    val state by viewModel.state.collectAsState()
    var chosen by remember(text) { mutableStateOf<String?>(null) }

    // The label of the text in the clipboard is a resource of the application:
    // the action reads it before it hands the text over to the clipboard.
    val clipLabel = stringResource(R.string.transform_clip_label)

    // The text is transformed once, when the action opens. The values of the
    // settings are read first: the kind of the operation is one of them.
    LaunchedEffect(text) {
        viewModel.load()
        viewModel.transform(text)
    }

    // The variant the user chose is applied where it belongs.
    val applied = state.applied
    LaunchedEffect(applied) {
        if (applied != null) {
            if (applyText(context, applied, clipLabel)) {
                viewModel.onApplied()
            } else {
                viewModel.reportNotApplied()
            }
        }
    }

    // A new result replaces the variant that was chosen.
    LaunchedEffect(state.result) {
        chosen = null
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(8.dp)
    ) {
        state.message?.let { message ->
            WarningTip(stringResource(message.resource()))
        }

        val result = state.result
        if (result != null) {
            Text(
                text = stringResource(R.string.transform_action_original),
                style = Typography.SmallMl,
            )
            Text(
                text = result.original,
                style = Typography.Body.RegularMl,
            )

            Text(
                text = stringResource(R.string.transform_action_result),
                style = Typography.SmallMl,
                modifier = Modifier.padding(top = 8.dp),
            )
            val selected = chosen ?: result.transformed
            SettingItem(
                title = result.transformed,
                onClick = { chosen = result.transformed },
                icon = {
                    RadioButton(selected = chosen == null, onClick = null)
                },
            ) {}

            if (result.alternatives.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.transform_action_alternatives),
                    style = Typography.SmallMl,
                    modifier = Modifier.padding(top = 8.dp),
                )
                result.alternatives.forEach { alternative ->
                    SettingItem(
                        title = alternative,
                        onClick = { chosen = alternative },
                        icon = {
                            RadioButton(selected = chosen == alternative, onClick = null)
                        },
                    ) {}
                }
            }

            Row(
                modifier = Modifier.padding(top = 8.dp)
            ) {
                TextButton(onClick = { viewModel.apply(selected) }) {
                    Text(stringResource(R.string.transform_action_apply))
                }
                TextButton(onClick = { viewModel.cancel() }) {
                    Text(stringResource(R.string.transform_action_cancel))
                }
            }
        }
    }
}

/**
 * A field of the screen.
 */
@Composable
private fun TransformField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    singleLine: Boolean = true,
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = singleLine,
        modifier = Modifier
            .fillMaxWidth()
            .padding(8.dp, 4.dp),
    )
}

/**
 * Applies the text the user chose.
 *
 * The keyboard is an input method: the text is committed into the editor that
 * is focused, through the input connection of the service. When there is no
 * connection - the action was opened outside of the keyboard - the text is
 * copied into the clipboard, so that the user does not lose it.
 */
private fun applyText(context: Context, text: String, clipLabel: String): Boolean {
    val connection = (context as? LatinIME)?.currentInputConnection
    if (connection != null) {
        return connection.commitText(text, 1)
    }
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        ?: return false
    clipboard.setPrimaryClip(ClipData.newPlainText(clipLabel, text))
    return true
}

/**
 * The name of a kind of the operation, as the screen shows it.
 */
private fun TransformKind.resource(): Int = when (this) {
    TransformKind.FIX -> R.string.transform_kind_fix
    TransformKind.REPHRASE -> R.string.transform_kind_rephrase
    TransformKind.TRANSLATE -> R.string.transform_kind_translate
    TransformKind.SHORTEN -> R.string.transform_kind_shorten
    TransformKind.EXPAND -> R.string.transform_kind_expand
    TransformKind.CUSTOM -> R.string.transform_kind_custom
}

/**
 * The text of a message of the screen.
 */
private fun TransformMessage.resource(): Int = when (this) {
    TransformMessage.MISSING_INSTRUCTION -> R.string.transform_error_missing_instruction
    TransformMessage.MISSING_TARGET_LANGUAGE -> R.string.transform_error_missing_target_language
    TransformMessage.EMPTY_TEXT -> R.string.transform_error_empty_text
    TransformMessage.NOTHING_HAPPENED -> R.string.transform_error_nothing_happened
    TransformMessage.PROVIDER_OFF -> R.string.transform_error_provider_off
    TransformMessage.PROVIDER_DISABLED -> R.string.transform_error_provider_disabled
    TransformMessage.OFFLINE_ONLY -> R.string.transform_error_offline_only
    TransformMessage.ERROR -> R.string.transform_error_failed
    TransformMessage.NOT_APPLIED -> R.string.transform_error_not_applied
}
