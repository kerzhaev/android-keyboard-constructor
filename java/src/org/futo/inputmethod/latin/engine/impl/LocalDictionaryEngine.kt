/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.impl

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
    private val weightForLocale: Float = WEIGHT_FOR_MOST_PROBABLE_LANGUAGE,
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
            // The contract forbids throwing out of suggest(): a failing dictionary yields no candidates.
            emptyList()
        }
    }

    companion object {
        const val ID = "local_dictionary"

        /**
         * Mirrors the weight that DictionaryFacilitatorImpl applies to the dictionary of the most
         * probable locale (its DictionaryGroup.WEIGHT_FOR_MOST_PROBABLE_LANGUAGE is private).
         */
        const val WEIGHT_FOR_MOST_PROBABLE_LANGUAGE = 1.0f
    }
}

/**
 * Default composed data derivation: the composed word is the text between the last whitespace
 * before the cursor and the cursor itself.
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
