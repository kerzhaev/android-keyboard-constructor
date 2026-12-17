/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.impl

import android.util.Log
import kotlinx.coroutines.CancellationException
import org.futo.inputmethod.latin.Dictionary
import org.futo.inputmethod.latin.SuggestedWords.SuggestedWordInfo
import org.futo.inputmethod.latin.common.ComposedData
import org.futo.inputmethod.latin.common.InputPointers
import org.futo.inputmethod.latin.engine.CandidateSource
import org.futo.inputmethod.latin.engine.SuggestEngine
import org.futo.inputmethod.latin.engine.SuggestRequest
import org.futo.inputmethod.latin.engine.SuggestionCandidate
import org.futo.inputmethod.latin.settings.SettingsValuesForSuggestion

/**
 * Adapts an existing FUTO [Dictionary] to the [SuggestEngine] contract.
 *
 * The dictionary itself is not modified: this class only owns the argument glue that
 * [org.futo.inputmethod.latin.DictionaryFacilitatorImpl] normally performs when it calls
 * [Dictionary.getSuggestions], plus the mapping of [SuggestedWordInfo] to [SuggestionCandidate].
 *
 * Registration is intentionally not done here; wiring this engine into the keyboard is done by
 * the integration task that owns [org.futo.inputmethod.latin.engine.EngineRegistry].
 *
 * Ordering: the returned candidates are sorted by descending score. The sort is stable, so
 * candidates with an equal score keep the order in which the dictionary returned them. Duplicates
 * are deliberately NOT removed here: de-duplication belongs to the merge stage (T14), not to a
 * single suggestion source.
 *
 * @param dictionary the dictionary to query.
 * @param composedDataProvider supplies the [ComposedData] of a request. The real composed word,
 * its [InputPointers] and the gesture information are owned by the caller and are handed over
 * through this provider; the default helper is a typing-only approximation, see
 * [composedDataFromText]. The integration task (T22) wires this provider to
 * `wordComposer.getComposedDataSnapshot()`.
 * @param settingsValuesForSuggestion the settings forwarded to [Dictionary.getSuggestions]. The
 * default `SettingsValuesForSuggestion(false, false)` is a placeholder: the integration task
 * (T22) has to inject the runtime values of the user profile.
 * @param sessionId the session id forwarded to [Dictionary.getSuggestions].
 * @param weightForLocaleProvider maps the language of the request to the weight of the
 * dictionary, the way the upstream facilitator does (1.0 for the dictionary of the most probable
 * locale, 0.8 for the other locales). The default returns [WEIGHT_FOR_MOST_PROBABLE_LANGUAGE]
 * for every language, so the behaviour does not change until a locale-aware provider is
 * injected.
 */
class LocalDictionaryEngine(
    private val dictionary: Dictionary,
    private val composedDataProvider: (SuggestRequest) -> ComposedData? = ::composedDataFromText,
    private val settingsValuesForSuggestion: SettingsValuesForSuggestion =
        SettingsValuesForSuggestion(
            false /* blockPotentiallyOffensive */,
            false /* useTransformerLM */,
        ),
    private val sessionId: Int = 0,
    private val weightForLocaleProvider: (language: String) -> Float =
        { WEIGHT_FOR_MOST_PROBABLE_LANGUAGE },
) : SuggestEngine {

    override val id: String = ID

    override val requiresNetwork: Boolean = false

    override suspend fun suggest(request: SuggestRequest): List<SuggestionCandidate> {
        return try {
            val limit = request.limit
            if (limit <= 0) return emptyList()

            // A zero handle means "no proximity information". The native dictionary dereferences
            // the handle without a null check (proximity_info_state.cpp), so the call must not be made.
            if (request.proximityInfoHandle == 0L) return emptyList()

            val composedData = composedDataProvider(request) ?: return emptyList()

            // The weight depends on the language of the request: the facilitator gives 1.0 to the
            // dictionary of the most probable locale and 0.8 to the dictionaries of the others.
            val weightForLocale = weightForLocaleProvider(request.language)

            // Same initial value as DictionaryFacilitatorImpl.getSuggestionResults() uses.
            val weightOfLangModelVsSpatialModel =
                floatArrayOf(Dictionary.NOT_A_WEIGHT_OF_LANG_MODEL_VS_SPATIAL_MODEL)

            val suggestions = dictionary.getSuggestions(
                composedData,
                request.ngramContext,
                request.proximityInfoHandle,
                settingsValuesForSuggestion,
                sessionId,
                weightForLocale,
                weightOfLangModelVsSpatialModel,
            )

            if (suggestions == null) {
                emptyList()
            } else {
                suggestions.asSequence()
                    .filter { it.mWord != null }
                    // Stable sort by descending score: candidates with an equal score keep the
                    // order of the dictionary result.
                    .sortedByDescending { it.mScore }
                    .take(limit)
                    .map { info ->
                        SuggestionCandidate(
                            word = info.mWord,
                            score = info.mScore.toFloat(),
                            source = CandidateSource.LOCAL_DICTIONARY,
                            confidence = 0f,
                        )
                    }
                    .toList()
            }
        } catch (e: CancellationException) {
            // Structured concurrency: a cancelled caller must observe the cancellation.
            throw e
        } catch (e: Exception) {
            // The contract forbids throwing out of suggest(): a failing dictionary yields no
            // candidates. The failure is logged so that it can be told apart from "no candidates".
            logFailure("suggest", e)
            emptyList()
        }
    }

    /**
     * Logs a failure of [suggest] so that a broken dictionary is not indistinguishable from a
     * dictionary without candidates.
     *
     * Only the name of the failing method and the type of the exception are logged: no user text,
     * no typed word, no key codes, nothing that could carry a secret. Nothing is written to a
     * file.
     */
    private fun logFailure(method: String, error: Throwable) {
        try {
            Log.d(TAG, "$TAG.$method failed: ${error.javaClass.name}")
        } catch (t: Throwable) {
            // Logging must never break the "never throw" contract of SuggestEngine.suggest().
            // android.util.Log is not mocked in JVM unit tests and throws there.
        }
    }

    companion object {
        const val ID = "local_dictionary"

        /**
         * Mirrors the weight that DictionaryFacilitatorImpl applies to the dictionary of the most
         * probable locale (its DictionaryGroup.WEIGHT_FOR_MOST_PROBABLE_LANGUAGE is private).
         *
         * This is a copy of an upstream value: it can diverge from upstream as soon as the
         * upstream constant changes, and has to be re-checked whenever the fork is synchronised
         * with upstream.
         */
        const val WEIGHT_FOR_MOST_PROBABLE_LANGUAGE = 1.0f

        private const val TAG = "LocalDictionaryEngine"
    }
}

/**
 * Default composed data derivation: the composed word is the text between the last whitespace
 * before the cursor and the cursor itself. The text after the cursor is ignored.
 *
 * This is a typing-only approximation. The real composed word, its [InputPointers] and the
 * gesture information come from the `composedDataProvider` of [LocalDictionaryEngine], which the
 * integration task (T22) wires to `wordComposer.getComposedDataSnapshot()`.
 */
private fun composedDataFromText(request: SuggestRequest): ComposedData {
    val text = request.text
    val cursor = request.cursorPosition.coerceIn(0, text.length)
    val beforeCursor = text.substring(0, cursor)
    val lastWhitespace = beforeCursor.indexOfLast { it.isWhitespace() }
    val typedWord = if (lastWhitespace >= 0) beforeCursor.substring(lastWhitespace + 1) else beforeCursor
    return ComposedData(
        InputPointers(0),
        false /* isBatchMode */,
        typedWord,
    )
}
