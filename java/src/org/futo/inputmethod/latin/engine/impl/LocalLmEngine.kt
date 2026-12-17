/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.impl

import android.content.Context
import kotlinx.coroutines.CancellationException
import org.futo.inputmethod.latin.NgramContext
import org.futo.inputmethod.latin.SuggestedWords.SuggestedWordInfo
import org.futo.inputmethod.latin.common.ComposedData
import org.futo.inputmethod.latin.common.InputPointers
import org.futo.inputmethod.latin.engine.CandidateSource
import org.futo.inputmethod.latin.engine.SuggestEngine
import org.futo.inputmethod.latin.engine.SuggestRequest
import org.futo.inputmethod.latin.engine.SuggestionCandidate
import org.futo.inputmethod.latin.uix.getSetting
import org.futo.inputmethod.latin.xlm.AutocorrectThresholdSetting
import org.futo.inputmethod.latin.xlm.LanguageModel
import org.futo.inputmethod.latin.xlm.UserDictionaryObserver
import java.util.Locale

/**
 * Thin adapter over the existing on-device language model.
 *
 * [LanguageModel] is a final class backed by native code, so it cannot be substituted in a unit
 * test. This interface mirrors the signature of [LanguageModel.getSuggestions] exactly and lets
 * [LocalLmEngine] be exercised without the native model. It is an implementation detail of this
 * file: it does not extend the frozen [SuggestEngine] contract.
 */
fun interface LmSuggestionSource {

    suspend fun getSuggestions(
        composedData: ComposedData,
        ngramContext: NgramContext,
        proximityInfoHandle: Long,
        autocorrectThreshold: Float,
        personalDictionary: List<String>,
        bannedWords: Array<String>
    ): ArrayList<SuggestedWordInfo>?
}

/**
 * Adapts a real [LanguageModel] to [LmSuggestionSource]. The call is forwarded unchanged, so the
 * wrapper keeps the semantics of the existing local language model path.
 */
fun languageModelSource(model: LanguageModel): LmSuggestionSource =
    LmSuggestionSource { composedData, ngramContext, proximityInfoHandle, autocorrectThreshold, personalDictionary, bannedWords ->
        model.getSuggestions(
            composedData,
            ngramContext,
            proximityInfoHandle,
            autocorrectThreshold,
            personalDictionary,
            bannedWords
        )
    }

/**
 * [SuggestEngine] backed by the existing on-device language model.
 *
 * The engine only adapts [LanguageModel] to the frozen engine contract. The model itself, its
 * native code and its candidate selection rules are left untouched.
 *
 * The values handed to the model are the ones the existing local language model path uses:
 *  * the autocorrect threshold is read from [AutocorrectThresholdSetting], the very key the
 *    existing path reads for its model call;
 *  * the personal dictionary is the user dictionary of the requested language, as the existing
 *    path passes it;
 *  * the banned words are empty, as the existing path passes them.
 *
 * [SuggestRequest.deadlineMs] is not applied: the model runs on its own scope and the caller of
 * the existing path owns the timeout.
 */
class LocalLmEngine(
    private val source: LmSuggestionSource,
    private val autocorrectThresholdProvider: () -> Float,
    private val personalDictionaryProvider: (Locale) -> List<String>,
    private val bannedWordsProvider: () -> Array<String>,
) : SuggestEngine {

    override val id: String = "local_lm"

    override val requiresNetwork: Boolean = false

    override suspend fun suggest(request: SuggestRequest): List<SuggestionCandidate> {
        if (request.limit <= 0) return emptyList()
        // A zero handle means "no proximity information". The native model dereferences the
        // handle without a null check, so the model must not be called with it.
        if (request.proximityInfoHandle == 0L) return emptyList()
        return try {
            val locale = localeOf(request.language)
            val suggestions = source.getSuggestions(
                composedDataOf(request),
                request.ngramContext,
                request.proximityInfoHandle,
                autocorrectThresholdProvider(),
                personalDictionaryProvider(locale),
                bannedWordsProvider()
            ) ?: return emptyList()

            suggestions.asSequence()
                .map {
                    SuggestionCandidate(
                        word = it.mWord,
                        score = it.mScore.toFloat(),
                        source = CandidateSource.LOCAL_LM,
                        // The model hands out a score scaled from its probability, but no raw
                        // probability, so no confidence can be derived from it here.
                        confidence = 0f
                    )
                }
                .sortedByDescending { it.score }
                .take(request.limit)
                .toList()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The model is not loaded, the native call failed: the engine yields no candidates.
            emptyList()
        }
    }

    /**
     * The word being composed at the cursor: the text before the cursor, cut at the last
     * whitespace.
     *
     * [SuggestRequest] carries no key coordinates, so the model receives the typed word without
     * the per-key positions of the existing path. The model then predicts from the text alone.
     */
    private fun composedDataOf(request: SuggestRequest): ComposedData =
        ComposedData(InputPointers(0), false, typedWordOf(request.text, request.cursorPosition))

    private fun typedWordOf(text: String, cursorPosition: Int): String {
        val beforeCursor = text.substring(0, cursorPosition.coerceIn(0, text.length))
        val lastSeparator = beforeCursor.lastIndexOfAny(charArrayOf(' ', '\n', '\t', '\r'))
        return beforeCursor.substring(lastSeparator + 1)
    }

    private fun localeOf(language: String): Locale =
        Locale.forLanguageTag(language.replace('_', '-'))

    companion object {

        /**
         * Production wiring: the threshold and the personal dictionary are read the same way the
         * existing local language model path reads them.
         */
        fun create(context: Context, modelSource: LmSuggestionSource): LocalLmEngine {
            val userDictionary = UserDictionaryObserver(context)
            return LocalLmEngine(
                source = modelSource,
                autocorrectThresholdProvider = { context.getSetting(AutocorrectThresholdSetting) },
                personalDictionaryProvider = { locale ->
                    userDictionary.getWords(listOf(locale)).map { it.word }
                },
                bannedWordsProvider = { arrayOf() },
            )
        }
    }
}
