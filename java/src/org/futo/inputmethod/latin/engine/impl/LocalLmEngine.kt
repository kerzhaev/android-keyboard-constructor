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
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import org.futo.inputmethod.latin.NgramContext
import org.futo.inputmethod.latin.SuggestedWords.SuggestedWordInfo
import org.futo.inputmethod.latin.common.ComposedData
import org.futo.inputmethod.latin.common.InputPointers
import org.futo.inputmethod.latin.engine.CandidateSource
import org.futo.inputmethod.latin.engine.PointerCoordinates
import org.futo.inputmethod.latin.engine.SuggestEngine
import org.futo.inputmethod.latin.engine.SuggestRequest
import org.futo.inputmethod.latin.engine.SuggestionCandidate
import org.futo.inputmethod.latin.engine.policy.PolicySettingsReader
import org.futo.inputmethod.latin.engine.policy.PolicySettingsSource
import org.futo.inputmethod.latin.engine.policy.SettingsKeyPolicySettingsSource
import org.futo.inputmethod.latin.uix.SettingsKey
import org.futo.inputmethod.latin.uix.getSetting
import org.futo.inputmethod.latin.xlm.LanguageModel
import org.futo.inputmethod.latin.xlm.UserDictionaryObserver
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * The threshold of the autocorrection of the local language model of the constructor.
 *
 * It comes from the frozen settings: the common value `policy_autocorrect_threshold` and the
 * per language overrides `policy_autocorrect_overrides`. The language of the model of the
 * engine is the language the overrides apply to, exactly like in the path of the language
 * model of the product.
 */
internal fun lmEngineAutocorrectThreshold(
    source: PolicySettingsSource,
    language: String,
): Float = source.autocorrectThreshold(language)

/**
 * The seam over the on-device language model.
 *
 * [LanguageModel] is a final class backed by native code, so it cannot be substituted in a unit
 * test. This interface mirrors the signature of [LanguageModel.getSuggestions] exactly and lets
 * [LocalLmEngine] be exercised without the native model. It is an implementation detail of this
 * file: it does not extend the frozen [SuggestEngine] contract.
 *
 * The source also carries the locale of the model it wraps, so that the engine knows the language
 * it is able to answer in.
 */
interface LmSuggestionSource {

    /**
     * The locale of the model behind this source.
     *
     * [LanguageModel] knows its own locale; the engine compares the language of the request with
     * the language of this locale.
     */
    val modelLocale: Locale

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
fun languageModelSource(model: LanguageModel): LmSuggestionSource = object : LmSuggestionSource {

    override val modelLocale: Locale = model.locale

    override suspend fun getSuggestions(
        composedData: ComposedData,
        ngramContext: NgramContext,
        proximityInfoHandle: Long,
        autocorrectThreshold: Float,
        personalDictionary: List<String>,
        bannedWords: Array<String>
    ): ArrayList<SuggestedWordInfo>? = model.getSuggestions(
        composedData,
        ngramContext,
        proximityInfoHandle,
        autocorrectThreshold,
        personalDictionary,
        bannedWords
    )
}

/**
 * The seam over the user dictionary.
 *
 * The engine does not observe the user dictionary on its own: the source is injected, so that the
 * observer of the application can be shared and released by its owner instead of a second observer
 * being created here and never released. The interface mirrors [UserDictionaryObserver.getWords]
 * and adds the release of the observation.
 */
interface UserDictionarySource {

    /**
     * The words of the user dictionary that belong to one of [locales].
     */
    fun getWords(locales: List<Locale>): List<String>

    /**
     * Stops the observation of the user dictionary, if the source observes one. The default
     * implementation does nothing.
     */
    fun close() {}
}

/**
 * Adapts the observer of the application to [UserDictionarySource]. Releasing the source
 * unregisters the observer, the way `LanguageModelFacilitator.close()` does.
 */
fun userDictionarySourceOf(observer: UserDictionaryObserver): UserDictionarySource =
    object : UserDictionarySource {
        override fun getWords(locales: List<Locale>): List<String> =
            observer.getWords(locales).map { it.word }

        override fun close() = observer.unregister()
    }

/**
 * [SuggestEngine] backed by the existing on-device language model.
 *
 * The engine only adapts [LanguageModel] to the frozen engine contract. The model itself, its
 * native code and its candidate selection rules are left untouched.
 *
 * The values handed to the model are the ones the existing local language model path uses:
 *  * the autocorrect threshold is read from the frozen settings, the common value
 *    `policy_autocorrect_threshold` and the per language overrides
 *    `policy_autocorrect_overrides`, the very keys the existing path reads for its model call;
 *  * the personal dictionary is the user dictionary of the requested language, as the existing
 *    path passes it;
 *  * the banned words are empty, as the existing path passes them.
 *
 * The engine refuses a request whose language differs from the language of its model: the
 * production path reopens the model in that case, the engine cannot reopen it and answers with no
 * candidates instead of answering in the wrong language.
 *
 * [SuggestRequest.deadlineMs] is honoured: the model call is bounded by the deadline and a result
 * that arrives too late is dropped, because the model call is a blocking native call that the
 * cancellation of a coroutine cannot stop.
 *
 * [SuggestRequest.pointerCoordinates] is used when the composed data of the seam carries no
 * pointer sample at all: the geometry of the request is then handed to the model, so that the
 * native spatial mixing of the model gets the gesture of the request. The composed data of the
 * seam wins whenever it carries a gesture of its own.
 *
 * @param source the model seam. It carries the locale of the model, so that the engine knows the
 * language it can answer in.
 * @param userDictionarySource the user dictionary seam. It is injected and not created by the
 * engine, so that the observer of the application can be shared and released by its owner.
 * @param autocorrectThresholdProvider reads the autocorrect threshold of the model call, for
 * the language of the model of the engine.
 * @param bannedWordsProvider reads the banned words of the model call.
 * @param composedDataProvider supplies the [ComposedData] of a request. The real composed word,
 * its [InputPointers] and the gesture information are owned by the integration layer and are
 * handed over through this provider; the default helper is a typing-only approximation, see
 * [composedDataFromText]. The integration task wires this provider to
 * `wordComposer.getComposedDataSnapshot()`.
 */
class LocalLmEngine(
    private val source: LmSuggestionSource,
    private val userDictionarySource: UserDictionarySource,
    private val autocorrectThresholdProvider: () -> Float,
    private val bannedWordsProvider: () -> Array<String>,
    private val composedDataProvider: (SuggestRequest) -> ComposedData? = ::composedDataFromText,
) : SuggestEngine {

    override val id: String = ID

    override val requiresNetwork: Boolean = false

    override suspend fun suggest(request: SuggestRequest): List<SuggestionCandidate> {
        val startedAt = System.nanoTime()
        if (request.limit <= 0) return emptyList()
        // A zero handle means "no proximity information". The native model dereferences the
        // handle without a null check, so the model must not be called with it.
        if (request.proximityInfoHandle == 0L) return emptyList()
        // The model answers in the language it was built for. A request in another language gets
        // no candidates: the production path reopens the model in that case.
        if (!matchesModelLanguage(request.language)) return emptyList()
        return try {
            val locale = localeOf(request.language)
            val composedData = composedDataProvider(request) ?: return emptyList()
            val personalDictionary = userDictionarySource.getWords(listOf(locale))
            val suggestions = withinDeadline(request.deadlineMs, startedAt) {
                source.getSuggestions(
                    composedDataWithGeometry(request, composedData),
                    request.ngramContext,
                    request.proximityInfoHandle,
                    autocorrectThresholdProvider(),
                    personalDictionary,
                    bannedWordsProvider(),
                )
            } ?: return emptyList()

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
            // Structured concurrency: a cancelled caller must observe the cancellation.
            throw e
        } catch (e: Exception) {
            // The contract forbids throwing out of suggest(): a failing model yields no
            // candidates. The failure is logged, so that it can be told apart from a model that
            // simply has no candidates.
            logFailure("suggest", e)
            emptyList()
        }
    }

    /**
     * Releases the resources of the engine.
     *
     * The user dictionary source stops observing the user dictionary. The engine never observes
     * the dictionary on its own, so nothing else has to be released.
     */
    fun close() {
        try {
            userDictionarySource.close()
        } catch (e: Exception) {
            logFailure("close", e)
        }
    }

    /**
     * The composed data the model is called with.
     *
     * The composed data of the seam wins: it carries the real composed word and the gesture of
     * the integration layer. It is replaced only when it carries no pointer sample at all and the
     * request carries a geometry of its own: the native spatial mixing of the model needs a
     * non-empty geometry and answers with no candidate at all when it gets an empty one.
     *
     * The typed word and the batch flag of the composed data of the seam are kept: the geometry
     * of the request says where the pointer was, not what was typed.
     */
    private fun composedDataWithGeometry(
        request: SuggestRequest,
        composedData: ComposedData,
    ): ComposedData {
        val coordinates = request.pointerCoordinates ?: return composedData
        if (coordinates.isEmpty) return composedData
        // The composed data of the seam already carries a gesture: it wins, unchanged.
        if (composedData.mInputPointers.getPointerSize() != 0) return composedData
        return ComposedData(
            pointersOf(coordinates),
            composedData.mIsBatchMode,
            composedData.mTypedWord,
        )
    }

    /**
     * The pointers of the geometry of a request, in the order of the samples.
     *
     * The n-th sample of the geometry becomes the n-th pointer: the x, the y, the pointer id and
     * the time of the sample.
     */
    private fun pointersOf(coordinates: PointerCoordinates): InputPointers {
        val pointers = InputPointers(0)
        for (i in 0 until coordinates.size) {
            pointers.addPointer(
                coordinates.xCoordinates[i],
                coordinates.yCoordinates[i],
                coordinates.pointerIds[i],
                coordinates.times[i],
            )
        }
        return pointers
    }

    /**
     * Whether the language of the request is the language of the model.
     *
     * The locales are compared by their language code, so that "en" and "en-US" are the same
     * language, while "de" is another one.
     */
    private fun matchesModelLanguage(language: String): Boolean =
        localeOf(language).language == source.modelLocale.language

    /**
     * Runs the model call within the deadline of the request.
     *
     * The model call is a blocking native call: the cancellation of the coroutine cannot stop it,
     * so the elapsed time is measured as well and a result that arrives too late is dropped.
     */
    private suspend fun <T> withinDeadline(
        deadlineMs: Long,
        startedAt: Long,
        block: suspend () -> T,
    ): T? {
        if (deadlineMs <= 0L) return null
        val result = withTimeoutOrNull(deadlineMs) { block() }
        val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
        if (elapsedMs >= deadlineMs) return null
        return result
    }

    private fun localeOf(language: String): Locale =
        Locale.forLanguageTag(language.replace('_', '-'))

    /**
     * Logs a failure of the engine so that a broken model is not indistinguishable from a model
     * without candidates.
     *
     * Only the name of the failing method and the type of the exception are logged: no user text,
     * no typed word, no key codes, nothing that could carry a secret.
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

        const val ID = "local_lm"

        private const val TAG = "LocalLmEngine"

        /**
         * Production wiring: the threshold and the personal dictionary are read the same way the
         * existing local language model path reads them.
         *
         * The threshold comes from the frozen settings: the common value
         * `policy_autocorrect_threshold` and the per language overrides
         * `policy_autocorrect_overrides`. The language of the model is the language the
         * overrides apply to.
         *
         * The user dictionary source is injected: the engine does not create an observer of its
         * own, so that the observer of the application can be shared and released by its owner.
         */
        fun create(
            context: Context,
            modelSource: LmSuggestionSource,
            userDictionarySource: UserDictionarySource,
            composedDataProvider: (SuggestRequest) -> ComposedData? = ::composedDataFromText,
        ): LocalLmEngine {
            val policySettingsSource = SettingsKeyPolicySettingsSource(
                ContextPolicySettingsReader(context)
            )
            return create(
                modelSource = modelSource,
                userDictionarySource = userDictionarySource,
                autocorrectThresholdProvider = thresholdProvider(policySettingsSource, modelSource),
                composedDataProvider = composedDataProvider,
            )
        }

        /**
         * The threshold provider of the production wiring.
         *
         * The frozen settings are read through the policy source, for the language of the model
         * of the engine: the per language overrides apply to the language the model answers in.
         * The provider is built here, so that a unit test can substitute the policy source and
         * check the language the overrides are applied to.
         */
        internal fun thresholdProvider(
            policySettingsSource: PolicySettingsSource,
            modelSource: LmSuggestionSource,
        ): () -> Float = {
            lmEngineAutocorrectThreshold(
                policySettingsSource,
                modelSource.modelLocale.toLanguageTag(),
            )
        }

        /**
         * The wiring without the Android context: the autocorrect threshold and the user
         * dictionary are injected, so that the wiring can be verified in a JVM unit test.
         */
        fun create(
            modelSource: LmSuggestionSource,
            userDictionarySource: UserDictionarySource,
            autocorrectThresholdProvider: () -> Float,
            bannedWordsProvider: () -> Array<String> = { arrayOf() },
            composedDataProvider: (SuggestRequest) -> ComposedData? = ::composedDataFromText,
        ): LocalLmEngine = LocalLmEngine(
            source = modelSource,
            userDictionarySource = userDictionarySource,
            autocorrectThresholdProvider = autocorrectThresholdProvider,
            bannedWordsProvider = bannedWordsProvider,
            composedDataProvider = composedDataProvider,
        )
    }
}

/**
 * Reads the settings of the policy from the settings store of the keyboard.
 *
 * The reader is injected into the policy source, so that the wiring of the engine needs no
 * Android class of its own and stays testable on a plain JVM.
 */
private class ContextPolicySettingsReader(
    private val context: Context,
) : PolicySettingsReader {

    override fun <T> get(key: SettingsKey<T>): T = context.getSetting(key)
}

/**
 * Default composed data derivation: the composed word is the text between the last whitespace
 * before the cursor and the cursor itself. The text after the cursor is ignored.
 *
 * This is a typing-only approximation. The real composed word, its [InputPointers] and the
 * gesture information come from the `composedDataProvider` of [LocalLmEngine], which the
 * integration task wires to `wordComposer.getComposedDataSnapshot()`.
 */
private fun composedDataFromText(request: SuggestRequest): ComposedData {
    val text = request.text
    val cursor = request.cursorPosition.coerceIn(0, text.length)
    val beforeCursor = text.substring(0, cursor)
    val lastWhitespace = beforeCursor.indexOfLast { it.isWhitespace() }
    val typedWord =
        if (lastWhitespace >= 0) beforeCursor.substring(lastWhitespace + 1) else beforeCursor
    return ComposedData(
        InputPointers(0),
        false /* isBatchMode */,
        typedWord,
    )
}
