/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.quality

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import org.futo.inputmethod.latin.R
import org.futo.inputmethod.latin.engine.quality.LanguageQualityCounters
import org.futo.inputmethod.latin.engine.quality.QualityReport
import org.futo.inputmethod.latin.engine.quality.SuggestionQualityStore
import org.futo.inputmethod.latin.uix.settings.ScreenTitle
import org.futo.inputmethod.latin.uix.settings.ScrollableList
import org.futo.inputmethod.latin.uix.settings.SettingItem
import org.futo.inputmethod.latin.uix.settings.Tip

/**
 * Where the screen of the statistics takes the counters from.
 *
 * The source is INJECTED, so that the screen can be tested without the Android
 * framework: the test gives a fake source and checks exactly what the screen asks
 * for and when it asks for it.
 */
interface QualityStatisticsSource {

    /**
     * The counters of the moment.
     */
    fun report(): QualityReport

    /**
     * The export of the counters.
     *
     * This method is called ONLY when the user asks for the export: the screen never
     * calls it on its own, and nothing else of the product calls it. The export
     * holds the counters and the codes of the languages, and nothing else.
     */
    fun exportJson(): String
}

/**
 * The source that reads the local store of the process.
 *
 * The store keeps the counters in the memory of the process: nothing is written to a
 * file and nothing is sent anywhere.
 */
class StoreQualityStatisticsSource(
    private val store: SuggestionQualityStore = SuggestionQualityStore.instance,
) : QualityStatisticsSource {

    override fun report(): QualityReport = store.report()

    override fun exportJson(): String = store.exportJson()
}

/**
 * One line of the screen: the counters of one language.
 *
 * @property language the code of the language.
 * @property accepted the number of the suggestions that the user took.
 * @property rejected the number of the suggestions that the user refused.
 * @property correctedByHand the number of the suggestions that the user replaced by
 *   a text that he typed himself.
 */
data class QualityLanguageRow(
    val language: String,
    val accepted: Long,
    val rejected: Long,
    val correctedByHand: Long,
) {

    /** The number of the decisions of the user that the line holds. */
    val total: Long get() = accepted + rejected + correctedByHand

    /**
     * The line as it is written on the screen.
     *
     * The format is a resource of the application: the screen hands it over, so that
     * the text of the line can be translated.
     */
    fun describe(format: String): String = format.format(accepted, rejected, correctedByHand)

    companion object {

        /**
         * The line of the counters of a language.
         */
        fun of(counters: LanguageQualityCounters): QualityLanguageRow = QualityLanguageRow(
            language = counters.language,
            accepted = counters.accepted,
            rejected = counters.rejected,
            correctedByHand = counters.correctedByHand,
        )
    }
}

/**
 * The state of the screen of the statistics.
 *
 * @property rows the counters of every language that the store keeps.
 * @property accepted the total of the suggestions that the user took.
 * @property rejected the total of the suggestions that the user refused.
 * @property correctedByHand the total of the suggestions that the user replaced by a
 *   text that he typed himself.
 * @property total the total of all the decisions of the user.
 * @property unattributed the number of the decisions that are not attributed to a
 *   language.
 * @property exported the export of the counters, null until the user asks for it.
 */
data class QualityScreenState(
    val rows: List<QualityLanguageRow> = emptyList(),
    val accepted: Long = 0L,
    val rejected: Long = 0L,
    val correctedByHand: Long = 0L,
    val total: Long = 0L,
    val unattributed: Long = 0L,
    val exported: String? = null,
) {

    /**
     * The totals as they are written on the screen.
     *
     * The format is a resource of the application: the screen hands it over, so that
     * the text of the totals can be translated.
     */
    fun describeTotals(format: String): String =
        format.format(accepted, rejected, correctedByHand, total)
}

/**
 * The logic of the screen of the statistics, without Compose.
 *
 * The model is the part of the screen that a plain JVM test can drive: it reads the
 * counters through the injected source, and it asks for the export ONLY when the
 * user asks for it.
 */
class QualityScreenModel(private val source: QualityStatisticsSource) {

    /**
     * The state of the screen.
     *
     * The export is NOT produced here: the counters leave the process only when
     * [export] is called.
     */
    fun state(): QualityScreenState {
        val report = source.report()
        return QualityScreenState(
            rows = report.languages.map { counters -> QualityLanguageRow.of(counters) },
            accepted = report.totals.accepted,
            rejected = report.totals.rejected,
            correctedByHand = report.totals.correctedByHand,
            total = report.totals.total,
            unattributed = report.totals.unattributed,
            exported = null,
        )
    }

    /**
     * The export, on the explicit command of the user.
     *
     * This is the only place of the screen that asks for the export, so the counters
     * leave the process only here and only when the user pressed the button.
     */
    fun export(): QualityScreenState {
        val current = state()
        return current.copy(exported = source.exportJson())
    }
}

/**
 * The screen of the statistics of the quality of the suggestions.
 *
 * The screen shows the three counters of every language and their totals, and it
 * exports them when the user presses the button of the export.
 *
 * The screen is NOT registered in the navigation here: the navigation is the task
 * T23, which adds the screen to the navigator.
 *
 * The screen fetches nothing: it reads the local store through the injected source
 * and it copies the export into the clipboard of the device when the user asks for
 * it.
 */
@Composable
fun QualityScreen(
    navController: NavHostController = rememberNavController(),
    source: QualityStatisticsSource = StoreQualityStatisticsSource(),
) {
    val model = remember(source) { QualityScreenModel(source) }
    var state by remember(source) { mutableStateOf(model.state()) }
    val context = LocalContext.current

    ScrollableList {
        ScreenTitle(stringResource(R.string.quality_title), showBack = true, navController)

        if (state.rows.isEmpty()) {
            Tip(stringResource(R.string.quality_empty))
        }

        state.rows.forEach { row ->
            SettingItem(
                title = row.language,
                subtitle = row.describe(stringResource(R.string.quality_row_counters)),
            ) {}
        }

        SettingItem(
            title = stringResource(R.string.quality_totals_title),
            subtitle = state.describeTotals(stringResource(R.string.quality_totals_counters)),
        ) {}

        SettingItem(
            title = stringResource(R.string.quality_export_title),
            subtitle = stringResource(R.string.quality_export_subtitle),
            onClick = {
                state = model.export()
            },
        ) {}
    }

    val exported = state.exported
    if (exported != null) {
        // The title of the export is a resource: it is read once, and the button
        // of the dialog hands it over to the clipboard as the label of the text.
        val exportTitle = stringResource(R.string.quality_export_title)
        AlertDialog(
            title = {
                Text(exportTitle)
            },
            text = {
                Text(exported)
            },
            onDismissRequest = {
                state = state.copy(exported = null)
            },
            confirmButton = {
                TextButton(onClick = {
                    val clipboard =
                        context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText(exportTitle, exported))
                    state = state.copy(exported = null)
                }) {
                    Text(stringResource(R.string.quality_copy_title))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    state = state.copy(exported = null)
                }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

