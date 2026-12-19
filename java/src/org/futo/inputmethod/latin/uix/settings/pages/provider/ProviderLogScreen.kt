/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.provider

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.delay
import org.futo.inputmethod.latin.R
import org.futo.inputmethod.latin.engine.provider.ProviderRequestLog
import org.futo.inputmethod.latin.engine.provider.ProviderRequestLogEntry
import org.futo.inputmethod.latin.uix.settings.BottomSpacer
import org.futo.inputmethod.latin.uix.settings.NavigationItem
import org.futo.inputmethod.latin.uix.settings.NavigationItemStyle
import org.futo.inputmethod.latin.uix.settings.ScreenTitle
import org.futo.inputmethod.latin.uix.settings.ScrollableList
import org.futo.inputmethod.latin.uix.settings.SettingToggleRaw
import org.futo.inputmethod.latin.uix.settings.Tip
import org.futo.inputmethod.latin.uix.theme.Typography
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The screen of the journal of the requests to the provider.
 *
 * It shows the entries of the journal, the newest one first: the time of the request, the
 * provider, the model, the size of the request and its outcome. The content of the request and
 * the content of the answer are only shown when the option "write the content" is on.
 *
 * The journal lives in the memory of the application: nothing is written to a file and the
 * journal is empty again when the application is restarted. It is erased by the button of the
 * screen.
 *
 * The switch of the content reads and writes the setting `ai_provider_log_write_content`
 * through the backend of the settings: the state that the screen shows is the one of the
 * setting and the value that the user chose is the one that the engine reads.
 *
 * The switch of the beginning does the same with the setting
 * `ai_provider_log_content_prefix_only`: it says that the journal keeps only the first
 * characters of the content, and it only makes sense when the content is written at all.
 * The screen shows the mark of a content that was cut, so that a cut text is never shown
 * as a whole text.
 *
 * The screen is exported but it is not registered in the navigation yet: the navigation of the
 * provider settings is the work of another task.
 */
@Composable
fun ProviderLogScreen(navController: NavHostController = rememberNavController()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val backend = remember { ContextProviderSettingsBackend(context) }
    val viewModel = remember(backend, scope) { ProviderLogViewModel(backend, scope) }
    val state by viewModel.state.collectAsState()
    var entries by remember { mutableStateOf(ProviderRequestLog.entries().reversed()) }
    val timeFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    // The state of the switch is the one of the setting: it is read when the screen
    // opens, it is never a variable of the process.
    LaunchedEffect(Unit) {
        viewModel.load()
    }

    // The journal is filled by the engine, in another thread: the screen refreshes it.
    LaunchedEffect(Unit) {
        while (true) {
            entries = ProviderRequestLog.entries().reversed()
            delay(REFRESH_INTERVAL_MS)
        }
    }

    ScrollableList {
        ScreenTitle(stringResource(R.string.constructor_provider_log_title), showBack = true, navController)

        Tip(stringResource(R.string.provider_log_tip))

        SettingToggleRaw(
            title = stringResource(R.string.provider_log_write_content_title),
            subtitle = stringResource(R.string.provider_log_write_content_subtitle),
            enabled = state.writeContent,
            // The switch writes the setting of the application: the engine reads it with
            // the settings of the request and it decides what the journal writes.
            setValue = { value -> viewModel.onWriteContentChanged(value) },
        )

        SettingToggleRaw(
            title = stringResource(R.string.provider_log_prefix_only_title),
            subtitle = stringResource(
                R.string.provider_log_prefix_only_subtitle,
                ProviderRequestLog.CONTENT_PREFIX_CHARS,
            ),
            enabled = state.contentPrefixOnly,
            // The switch writes the setting of the application: the engine reads it with
            // the settings of the request and hands it over to the journal, which keeps
            // only the beginning of the content.
            setValue = { value -> viewModel.onContentPrefixOnlyChanged(value) },
        )

        ScreenTitle(stringResource(R.string.provider_log_entries_title))
        Text(
            text = stringResource(R.string.provider_log_entries_count, entries.size),
            style = Typography.SmallMl,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )

        if (entries.isEmpty()) {
            Tip(stringResource(R.string.provider_log_empty))
        }

        entries.forEach { entry ->
            ProviderLogEntryView(entry, timeFormat)
        }

        NavigationItem(
            title = stringResource(R.string.provider_log_erase),
            style = NavigationItemStyle.Misc,
            navigate = {
                ProviderRequestLog.erase()
                entries = ProviderRequestLog.entries().reversed()
            },
        )

        BottomSpacer()
    }
}

/**
 * One entry of the journal, as it is shown in the screen.
 */
@Composable
private fun ProviderLogEntryView(entry: ProviderRequestLogEntry, timeFormat: SimpleDateFormat) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(Dp.Hairline, MaterialTheme.colorScheme.outline)
            .padding(8.dp)
    ) {
        Text(
            text = stringResource(
                R.string.provider_log_entry_head,
                timeFormat.format(Date(entry.timestampMs)),
                entry.provider,
            ),
            style = Typography.Body.MediumMl,
        )
        Text(
            text = entry.model,
            style = Typography.SmallMl,
        )
        Text(
            text = sizeAndStatus(entry),
            style = Typography.SmallMl,
        )
        entry.requestContent?.let { content ->
            Text(
                text = stringResource(R.string.provider_log_request, content) + cutMark(entry.requestContentTruncated),
                style = Typography.SmallMl,
            )
        }
        entry.responseContent?.let { content ->
            Text(
                text = stringResource(R.string.provider_log_answer, content) + cutMark(entry.responseContentTruncated),
                style = Typography.SmallMl,
            )
        }
    }
}

/**
 * The mark of a content that was cut.
 *
 * The journal says which one of the two contents was cut, and the screen shows it: a cut
 * text is never shown as a whole text.
 */
@Composable
private fun cutMark(truncated: Boolean): String =
    if (truncated) {
        stringResource(
            R.string.provider_log_content_cut_mark,
            stringResource(R.string.provider_log_content_cut),
        )
    } else {
        ""
    }

/**
 * The size of the request and its outcome, on one line.
 */
@Composable
private fun sizeAndStatus(entry: ProviderRequestLogEntry): String {
    val size = stringResource(
        R.string.provider_log_size,
        entry.requestWords,
        entry.requestChars,
    )
    val status = when {
        entry.httpStatus != null && entry.reason != ProviderRequestLog.REASON_OK ->
            stringResource(
                R.string.provider_log_http_status_reason,
                entry.httpStatus,
                entry.reason,
            )
        entry.httpStatus != null ->
            stringResource(R.string.provider_log_http_status, entry.httpStatus)
        else -> entry.reason
    }
    return stringResource(R.string.provider_log_size_and_status, size, status)
}

/** The interval between two refreshes of the screen, in milliseconds. */
private const val REFRESH_INTERVAL_MS = 1000L
