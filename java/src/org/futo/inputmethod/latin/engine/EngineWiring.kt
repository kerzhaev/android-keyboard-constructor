/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine

import android.os.Looper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.futo.inputmethod.latin.Dictionary
import org.futo.inputmethod.latin.NgramContext
import org.futo.inputmethod.latin.SuggestedWords
import org.futo.inputmethod.latin.SuggestedWords.SuggestedWordInfo
import org.futo.inputmethod.latin.common.ComposedData
import org.futo.inputmethod.latin.engine.fusion.FusionPolicy
import org.futo.inputmethod.latin.engine.fusion.SuggestionFusion
import org.futo.inputmethod.latin.engine.impl.LocalDictionaryEngine
import org.futo.inputmethod.latin.engine.impl.LocalLmEngine
import org.futo.inputmethod.latin.engine.impl.LmSuggestionSource
import org.futo.inputmethod.latin.engine.impl.UserDictionarySource
import org.futo.inputmethod.latin.engine.provider.ProviderConfig
import org.futo.inputmethod.latin.engine.provider.ProviderSettingsSource
import org.futo.inputmethod.latin.engine.provider.RemoteProviderEngine
import org.futo.inputmethod.latin.engine.quality.SuggestionQualityStore
import org.futo.inputmethod.latin.network.NetworkPolicy
import org.futo.inputmethod.latin.network.NetworkSwitch
import org.futo.inputmethod.latin.network.OfflineGuard
import org.futo.inputmethod.latin.network.OfflineOnlyNetworkPolicy
import org.futo.inputmethod.latin.settings.SettingsValuesForSuggestion
import org.futo.inputmethod.latin.uix.DataStoreHelper
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * The wiring of the suggestion engines into the suggestion output.
 *
 * The engines of the engine layer exist ([LocalDictionaryEngine], [LocalLmEngine] and
 * [RemoteProviderEngine]), but nothing connected them to the suggestion strip. This object is
 * that connection: it publishes the engines in [EngineRegistry] and it merges their candidates
 * into the suggestions of the caller.
 *
 * ## The local candidates are computed once
 *
 * The local path of the keyboard already produces the local candidates:
 *  * the native dictionary is queried by [org.futo.inputmethod.latin.DictionaryFacilitatorImpl],
 *  * the native language model is queried by
 *    [org.futo.inputmethod.latin.xlm.LanguageModelFacilitator], which merges its own results
 *    into the result of the dictionary.
 *
 * Asking the local engines a second time would put every local word into the strip twice. The
 * merge therefore NEVER queries the local engines: the local suggestions are an INPUT of the
 * merge, and only the network engine is asked for candidates. The local engines are published in
 * [EngineRegistry] so that the other parts of the application can find them, but they are not a
 * second source of the words that are already on the strip.
 *
 * ## The network engine
 *
 * The network engine is consulted only when it is allowed: the provider type must not be "off",
 * the provider must be enabled and the offline mode must be off. The check happens BEFORE the
 * engine is called, so no connection is opened when the provider is off or when the keyboard
 * works offline. The guard of the application is [OfflineGuard]; the policy is the
 * [NetworkPolicy] of the application, never a second one.
 *
 * The engine runs on a background scope and the caller waits for it with a bounded wait: the
 * result either arrives inside the bound or it is dropped. The bound is the deadline of the
 * request, and the timeout of the provider when the request carries no deadline. The wait
 * happens on the thread of the suggestion path, which is a background thread
 * ([org.futo.inputmethod.engine.general.GeneralIME.dictionaryScope]), and the wiring refuses to
 * wait at all when it is called on the user interface thread.
 *
 * A failure of the network engine degrades to "no remote candidate": the local suggestions are
 * never lost and no exception reaches the caller.
 *
 * ## The master switch of the process
 *
 * The code that opens a connection usually has no Context: the transports are built without
 * one and the upstream network stack is plain Java. Such a code cannot read the settings
 * itself, so the state of the master switch is published for the whole process by the parts
 * of the application that read it. The wiring is one of them: it publishes the state of the
 * switch when it is configured and it refreshes it with every request, so that the promise of
 * the contract ("no network I/O at all" in the offline mode) holds before the first provider
 * request.
 *
 * ## The merge
 *
 * The merge itself ([merge] and [mergeRemote]) is a pure function without any Android
 * dependency, so that it can be verified on a plain JVM.
 *
 * ## The geometry of the gesture
 *
 * The request of the engines carries the real geometry of the gesture: the samples of the
 * pointers of the composed data. It is null when the request has no gesture, a word that was
 * typed. The geometry stays inside the device: the request body of the provider carries the
 * words of the context and nothing else.
 */
object EngineWiring {

    // ------------------------------------------------------------------ the registry

    /**
     * Publishes an engine in [EngineRegistry].
     *
     * An engine that is published again with the same id replaces the previous one.
     */
    @JvmStatic
    fun registerEngine(engine: SuggestEngine) {
        EngineRegistry.register(engine)
    }

    /**
     * Removes the engine with the given id from [EngineRegistry].
     */
    @JvmStatic
    fun unregisterEngine(id: String) {
        EngineRegistry.unregister(id)
    }

    /**
     * The engines that are published in [EngineRegistry].
     */
    @JvmStatic
    fun registeredEngines(): List<SuggestEngine> = EngineRegistry.all()

    // ------------------------------------------------ the quality of the suggestions

    /**
     * The store of the quality of the suggestions, published for the whole process.
     *
     * The store is published here, like the engines, so that the input logic of the
     * keyboard can reach it without knowing where it lives. It is the store of the
     * process: its counters live in the memory of the process, they are never written
     * to a file and they are never sent anywhere. The screen of the statistics reads
     * the very same store.
     */
    @JvmStatic
    fun qualityStore(): SuggestionQualityStore = SuggestionQualityStore.instance

    // -------------------------------------------------------------- the configuration

    @Volatile
    private var settingsSource: ProviderSettingsSource? = null

    @Volatile
    private var networkPolicy: NetworkPolicy? = null

    @Volatile
    private var remoteEngine: SuggestEngine? = null

    @Volatile
    private var scope: CoroutineScope = newScope()

    /**
     * The seams of the local engines, filled with the real values of the caller.
     *
     * The caller (the facilitator of the dictionary) owns the composed data, the settings of the
     * suggestion, the session and the weight of the dictionary of the locale. The holder is
     * volatile, because the registration and the request do not have to happen on the same
     * thread.
     */
    class LocalSeams {

        /** The composed data of the request, with its input pointers. */
        @Volatile
        var composedData: ComposedData? = null

        /** The settings of the suggestion of the request. */
        @Volatile
        var settingsValuesForSuggestion: SettingsValuesForSuggestion =
            SettingsValuesForSuggestion(
                false /* blockPotentiallyOffensive */,
                false /* useTransformerLM */,
            )

        /** The session of the request. */
        @Volatile
        var sessionId: Int = 0

        /** The weight of the dictionary of the locale of the request. */
        @Volatile
        var weightForLocale: Float = LocalDictionaryEngine.WEIGHT_FOR_MOST_PROBABLE_LANGUAGE

        /** The language of the locale of the request. */
        @Volatile
        var primaryLanguage: String = ""

        /**
         * The provider of the composed data of the local engines.
         *
         * The provider reads the composed data of the request that is being served, so that the
         * engine never works with an approximation of it.
         */
        fun composedDataProvider(): (SuggestRequest) -> ComposedData? = { composedData }

        /**
         * The provider of the weight of the dictionary.
         *
         * The dictionary of the locale of the request gets the weight of the request, the
         * dictionaries of the other locales get the weight of a locale that is not the most
         * probable one, the way the facilitator does it.
         */
        fun weightForLocaleProvider(): (String) -> Float = { language ->
            if (language.isNotEmpty() && language == primaryLanguage) {
                weightForLocale
            } else {
                WEIGHT_FOR_TYPING_IN_NOT_MOST_PROBABLE_LANGUAGE
            }
        }
    }

    private val seams = LocalSeams()

    /**
     * The seams of the local engines. The caller fills them before it asks for the suggestions.
     */
    @JvmStatic
    fun localSeams(): LocalSeams = seams

    /**
     * Publishes the engine of the local dictionary with the real values of the caller.
     *
     * The engine is published again with every request, because the composed data, the settings
     * and the session of the request change.
     */
    @JvmStatic
    fun registerLocalEngines(dictionary: Dictionary?) {
        if (dictionary == null) return
        registerEngine(
            LocalDictionaryEngine(
                dictionary = dictionary,
                composedDataProvider = seams.composedDataProvider(),
                settingsValuesForSuggestion = seams.settingsValuesForSuggestion,
                sessionId = seams.sessionId,
                weightForLocaleProvider = seams.weightForLocaleProvider(),
            )
        )
    }

    /**
     * Publishes the engine of the local language model.
     *
     * The model and the observer of the user dictionary belong to the language model
     * facilitator, so the engine is published by its owner.
     */
    @JvmStatic
    @JvmOverloads
    fun registerLocalLmEngine(
        source: LmSuggestionSource,
        userDictionarySource: UserDictionarySource,
        autocorrectThresholdProvider: () -> Float,
        bannedWordsProvider: () -> Array<String> = { arrayOf() },
    ) {
        registerEngine(
            LocalLmEngine(
                source = source,
                userDictionarySource = userDictionarySource,
                autocorrectThresholdProvider = autocorrectThresholdProvider,
                bannedWordsProvider = bannedWordsProvider,
                composedDataProvider = seams.composedDataProvider(),
            )
        )
    }

    /**
     * Publishes the engine of the network and uses it for the requests of the wiring.
     */
    @JvmStatic
    fun registerRemoteEngine(engine: SuggestEngine) {
        remoteEngine = engine
        registerEngine(engine)
    }

    /**
     * The configuration of the wiring.
     *
     * @param settingsSource the source of the settings of the provider.
     * @param networkPolicy the policy of the application, the offline guard uses it.
     * @param remoteEngine the engine of the network, the default transport when it is null.
     */
    @JvmStatic
    @JvmOverloads
    fun configure(
        settingsSource: ProviderSettingsSource,
        networkPolicy: NetworkPolicy,
        remoteEngine: SuggestEngine? = null,
    ) {
        this.settingsSource = settingsSource
        this.networkPolicy = networkPolicy
        this.remoteEngine = remoteEngine
        if (remoteEngine != null) {
            registerEngine(remoteEngine)
        }
        // The state of the master switch is published for the whole process as soon as the
        // wiring is configured, without waiting for a provider request: the code that opens a
        // connection has no Context and cannot read the settings itself.
        publishOfflineOnly(settingsSource)
    }

    /**
     * Publishes the state of the master switch for the whole process.
     *
     * The publication is best effort: a settings source that cannot be read leaves the switch
     * at its default and never breaks the keyboard.
     */
    private fun publishOfflineOnly(source: ProviderSettingsSource) {
        try {
            NetworkSwitch.setOfflineOnly(source.read().offlineOnly)
        } catch (t: Throwable) {
            // The wiring stays inert: no engine, no network, no change of the local path.
        }
    }

    /**
     * The configuration of the production: the settings of the application and the default
     * transport of the provider.
     *
     * The wiring is inert until it is configured, and the configuration never fails: a broken
     * configuration leaves the local suggestions untouched.
     */
    @JvmStatic
    fun ensureConfigured() {
        if (settingsSource != null) return
        try {
            val source = DataStoreProviderSettingsSource
            configure(
                settingsSource = source,
                networkPolicy = OfflineOnlyNetworkPolicy { source.read().offlineOnly },
                remoteEngine = RemoteProviderEngine(source),
            )
        } catch (t: Throwable) {
            // The wiring stays inert: no engine, no network, no change of the local path.
        }
    }

    /**
     * Forgets the configuration and the published engines.
     */
    @JvmStatic
    fun reset() {
        settingsSource = null
        networkPolicy = null
        remoteEngine = null
        try {
            scope.cancel()
        } catch (t: Throwable) {
            // The scope is replaced anyway.
        }
        scope = newScope()
        EngineRegistry.unregister(LocalDictionaryEngine.ID)
        EngineRegistry.unregister(LocalLmEngine.ID)
        EngineRegistry.unregister(RemoteProviderEngine.ID)
        // The master switch goes back to its default, so that a test that switched the
        // network off does not block the network of the other suites.
        NetworkSwitch.setOfflineOnly(false)
    }

    // ------------------------------------------------------------------ the request

    /**
     * The values of the request that the caller owns.
     *
     * The composed data is the real one of the request, with its input pointers, and the
     * settings are the real ones of the user profile.
     */
    data class RequestContext(
        val composedData: ComposedData,
        val ngramContext: NgramContext,
        val proximityInfoHandle: Long,
        val settingsValuesForSuggestion: SettingsValuesForSuggestion,
        val sessionId: Int,
        val locale: Locale,
        val weightForLocale: Float,
    )

    /**
     * The request of the suggestion engines, built from the real values of the caller.
     *
     * The deadline of the request is the timeout of the provider: the caller of the wiring
     * gives no deadline of its own, so the timeout of the provider is the bound of the network
     * engine.
     *
     * The geometry of the gesture is the real geometry of the request: the samples of the
     * pointers of the composed data. It is null when the request has no gesture, a word that
     * was typed. The geometry stays inside the device: it is never part of a request to the
     * provider.
     */
    @JvmStatic
    fun requestOf(context: RequestContext): SuggestRequest {
        val typedWord = context.composedData.mTypedWord ?: ""
        return SuggestRequest(
            text = typedWord,
            cursorPosition = typedWord.length,
            language = context.locale.language,
            ngramContext = context.ngramContext,
            proximityInfoHandle = context.proximityInfoHandle,
            limit = SuggestedWords.MAX_SUGGESTIONS,
            deadlineMs = providerTimeoutMs(),
            pointerCoordinates = geometryOf(context),
        )
    }

    /**
     * The geometry of the gesture of the request, null when it has no gesture.
     */
    private fun geometryOf(context: RequestContext): PointerCoordinates? {
        val pointers = context.composedData.mInputPointers ?: return null
        if (pointers.getPointerSize() <= 0) return null
        return PointerCoordinates.of(
            pointers.getXCoordinates(),
            pointers.getYCoordinates(),
            pointers.getTimes(),
            pointers.getPointerIds(),
        )
    }

    // ------------------------------------------------------------------ the merge

    /**
     * The result of a merge: the whole list and the words that the merge added.
     */
    private class MergeOutcome(
        val merged: List<SuggestedWordInfo>,
        val added: List<SuggestedWordInfo>,
    )

    /**
     * The merge of the local suggestions and the candidates of the network engine.
     *
     * The local suggestions are the input of the merge and they come out of it unchanged: the
     * same objects, the same score, the same kind and flags, in the same order. The words of
     * the network that the local suggestions do not have are added, a word that both sources
     * have appears once, with the local suggestion of it.
     *
     * The fused score is the ranking signal of the merge: it decides where a word of the network
     * is placed and it gives the score of the new suggestion. It never replaces the score of a
     * local suggestion.
     *
     * @param localSuggestions the local suggestions, in the order of the strip.
     * @param remoteCandidates the candidates of the network engine.
     * @param limit the maximum number of words that the network may add.
     */
    @JvmStatic
    @JvmOverloads
    fun merge(
        localSuggestions: List<SuggestedWordInfo>,
        remoteCandidates: List<SuggestionCandidate>,
        limit: Int = SuggestedWords.MAX_SUGGESTIONS,
    ): List<SuggestedWordInfo> = mergeOutcome(localSuggestions, remoteCandidates, limit).merged

    /**
     * The words that the merge adds to the local suggestions.
     *
     * The result is the part of the merge that the local suggestions do not have: the caller
     * adds it to the suggestions it already has, so that the local path is not touched.
     */
    @JvmStatic
    @JvmOverloads
    fun mergeRemote(
        localSuggestions: List<SuggestedWordInfo>,
        remoteCandidates: List<SuggestionCandidate>,
        limit: Int = SuggestedWords.MAX_SUGGESTIONS,
    ): List<SuggestedWordInfo> = mergeOutcome(localSuggestions, remoteCandidates, limit).added

    private fun mergeOutcome(
        localSuggestions: List<SuggestedWordInfo>,
        remoteCandidates: List<SuggestionCandidate>,
        limit: Int,
    ): MergeOutcome {
        // Without a candidate of the network the local suggestions are the result, unchanged.
        if (remoteCandidates.isEmpty() || limit <= 0) {
            return MergeOutcome(localSuggestions, emptyList())
        }

        val localWords = HashSet<String>()
        for (info in localSuggestions) {
            localWords.add(info.mWord)
        }

        // The local suggestions become the candidates of the fusion. Their source tells where
        // they come from: the transformer marks the suggestions it produced.
        val groups = LinkedHashMap<CandidateSource, MutableList<SuggestionCandidate>>()
        for (info in localSuggestions) {
            val source = if (info.mOriginatesFromTransformerLM) {
                CandidateSource.LOCAL_LM
            } else {
                CandidateSource.LOCAL_DICTIONARY
            }
            groups.getOrPut(source) { ArrayList() }.add(
                SuggestionCandidate(
                    word = info.mWord,
                    score = info.mScore.toFloat(),
                    source = source,
                    confidence = 0f,
                )
            )
        }
        for (candidate in remoteCandidates) {
            groups.getOrPut(candidate.source) { ArrayList() }.add(candidate)
        }

        // The fusion needs every word of the request, not only the best ones: the limit of the
        // strip is applied by the caller, the ranking is not truncated before it is used.
        val fusionLimit = maxOf(limit, localSuggestions.size + remoteCandidates.size)
        val fused = SuggestionFusion.fuse(groups, FusionPolicy.DEFAULT, fusionLimit)

        val fusedByWord = HashMap<String, SuggestionCandidate>()
        for (entry in fused) {
            fusedByWord.putIfAbsent(entry.word, entry)
        }

        // The strip of the keyboard has a fixed capacity and the local suggestions may
        // already fill it. The tree of the suggestions drops its last word when it is full,
        // so a word of the network that is better than the worst local word would push
        // that local word out of the strip. The local suggestions are never lost: when
        // there is no room for them, the words of the network are the ones that go away.
        val room = (limit - localSuggestions.size).coerceAtLeast(0)

        // The words that only the network knows, in the order of the ranking.
        val newEntries = ArrayList<SuggestionCandidate>()
        val seen = HashSet<String>()
        for (entry in fused) {
            if (entry.word.isBlank()) continue
            if (localWords.contains(entry.word)) continue
            if (!seen.add(entry.word)) continue
            if (newEntries.size >= room) break
            newEntries.add(entry)
        }

        // The score of a new suggestion is the fused score, relative to the greatest score of
        // the local suggestions, so that it can be compared with them.
        val maxLocalScore = localSuggestions.maxOfOrNull { it.mScore } ?: 0
        val scale = if (maxLocalScore > 0) maxLocalScore.toFloat() else REMOTE_ONLY_SCORE_SCALE

        val insertions = HashMap<Int, MutableList<SuggestedWordInfo>>()
        val added = ArrayList<SuggestedWordInfo>()
        for (entry in newEntries) {
            val info = toSuggestedWordInfo(entry.word, scoreOf(entry.score, scale))
            var insertAt = localSuggestions.size
            for (index in localSuggestions.indices) {
                val localEntry = fusedByWord[localSuggestions[index].mWord] ?: continue
                if (isBetter(entry, localEntry)) {
                    insertAt = index
                    break
                }
            }
            insertions.getOrPut(insertAt) { ArrayList() }.add(info)
            added.add(info)
        }

        // The local suggestions keep their order, the words of the network are placed where the
        // ranking puts them.
        val merged = ArrayList<SuggestedWordInfo>(localSuggestions.size + added.size)
        for (index in 0..localSuggestions.size) {
            insertions[index]?.let { list -> merged.addAll(list) }
            if (index < localSuggestions.size) {
                merged.add(localSuggestions[index])
            }
        }
        return MergeOutcome(merged, added)
    }

    /**
     * The new suggestion of a word of the network.
     *
     * The suggestion has no source dictionary and the kind of a correction, like the suggestion
     * of a local word.
     */
    private fun toSuggestedWordInfo(word: String, score: Int): SuggestedWordInfo =
        SuggestedWordInfo(
            word,
            "" /* prevWordsContext */,
            score,
            SuggestedWordInfo.KIND_CORRECTION,
            null /* sourceDict */,
            SuggestedWordInfo.NOT_AN_INDEX,
            SuggestedWordInfo.NOT_A_CONFIDENCE,
        )

    /**
     * The score of a new suggestion, relative to the greatest score of the local suggestions.
     */
    private fun scoreOf(fusedScore: Float, scale: Float): Int {
        val score = (fusedScore * scale).roundToInt()
        if (score > 0) return score
        return if (fusedScore > 0f) 1 else 0
    }

    /**
     * Whether the first candidate is better than the second one.
     *
     * The score decides, and the priority of the source decides at an equal score:
     * REMOTE before LOCAL_LM before LOCAL_DICTIONARY.
     */
    private fun isBetter(first: SuggestionCandidate, second: SuggestionCandidate): Boolean {
        if (first.score != second.score) return first.score > second.score
        return SuggestionFusion.priorityOf(first.source) < SuggestionFusion.priorityOf(second.source)
    }

    // ------------------------------------------------------------------ the network

    /**
     * The suggestions of the network engine, ready to be added to the local suggestions.
     *
     * The result is empty when the provider is off, when the keyboard works offline, when the
     * network engine fails and when it answers too late.
     *
     * @param localSuggestions the local suggestions, they are the frame of the ranking.
     * @param context the real values of the request.
     */
    @JvmStatic
    fun remoteSuggestions(
        localSuggestions: List<SuggestedWordInfo>,
        context: RequestContext,
    ): List<SuggestedWordInfo> {
        val candidates = remoteCandidates(requestOf(context))
        if (candidates.isEmpty()) return emptyList()
        return mergeRemote(localSuggestions, candidates, SuggestedWords.MAX_SUGGESTIONS)
    }

    /**
     * The candidates of the network engine.
     *
     * The engine is called only when it is allowed, and the call is bounded: the result either
     * arrives inside the bound or it is dropped.
     */
    @JvmStatic
    fun remoteCandidates(request: SuggestRequest): List<SuggestionCandidate> {
        ensureConfigured()
        val source = settingsSource ?: return emptyList()
        val policy = networkPolicy ?: return emptyList()

        val config = try {
            source.read()
        } catch (t: Throwable) {
            return emptyList()
        }
        // The state of the master switch is refreshed for the whole process with the value of
        // the settings that was read for this request. The refresh happens with every request,
        // so that the switch follows the setting even when no provider is configured.
        NetworkSwitch.setOfflineOnly(config.offlineOnly)

        val engine = remoteEngine ?: return emptyList()
        // The provider is checked before the engine is called: no connection is opened when the
        // provider is off, when it is disabled or when the keyboard works offline.
        if (!isRemoteAllowed(config)) return emptyList()
        if (!OfflineGuard.isAllowed(policy)) return emptyList()

        val boundMs = effectiveBoundMs(request.deadlineMs, config.timeoutMs)
        if (boundMs <= 0L) return emptyList()
        // The user interface thread is never blocked by the network.
        if (isMainThread()) return emptyList()

        return awaitRemote(engine, request, boundMs)
    }

    /**
     * Whether the network engine may be consulted.
     */
    private fun isRemoteAllowed(config: ProviderConfig): Boolean {
        // The type is checked first: "off" and any unknown type switch the provider off,
        // whatever the enabled flag says.
        if (ProviderType.from(config.type) == ProviderType.OFF) return false
        if (!config.enabled) return false
        if (config.offlineOnly) return false
        return true
    }

    /**
     * The bound of the call of the network engine.
     *
     * The deadline of the request wins over the timeout of the provider, and a deadline that is
     * not given means that the timeout of the provider is the bound.
     */
    private fun effectiveBoundMs(deadlineMs: Long, timeoutMs: Int): Long {
        val configured = timeoutMs.toLong().coerceAtLeast(1L)
        if (deadlineMs <= 0L) return configured
        return minOf(deadlineMs, configured).coerceAtLeast(1L)
    }

    /**
     * Runs the network engine and waits for its result with a bounded wait.
     *
     * The engine runs on a background scope. The wait ends when the result is there or when
     * the bound is over, so that the suggestion path is never held by the network.
     */
    private fun awaitRemote(
        engine: SuggestEngine,
        request: SuggestRequest,
        boundMs: Long,
    ): List<SuggestionCandidate> {
        val holder = ResultHolder<List<SuggestionCandidate>>()
        val job = try {
            scope.launch {
                val result = try {
                    engine.suggest(request)
                } catch (e: CancellationException) {
                    emptyList()
                } catch (e: Exception) {
                    // A failure of the provider is a missing candidate, never an error of the
                    // suggestion path.
                    emptyList()
                }
                holder.set(result)
            }
        } catch (t: Throwable) {
            return emptyList()
        }
        val result = holder.get(boundMs)
        if (result == null) {
            // The answer is late: it is dropped and the work of the engine is cancelled.
            try {
                job.cancel()
            } catch (t: Throwable) {
                // The cancellation of a late answer must never break the suggestion path.
            }
            return emptyList()
        }
        return result
    }

    /**
     * The timeout of the provider, the default of the setting when it cannot be read.
     */
    private fun providerTimeoutMs(): Long {
        val source = settingsSource ?: return DEFAULT_TIMEOUT_MS
        return try {
            source.read().timeoutMs.toLong().coerceAtLeast(1L)
        } catch (t: Throwable) {
            DEFAULT_TIMEOUT_MS
        }
    }

    /**
     * Whether the caller runs on the user interface thread.
     */
    private fun isMainThread(): Boolean = try {
        Looper.getMainLooper() == Looper.myLooper()
    } catch (t: Throwable) {
        // The user interface thread cannot be detected outside of the application: the wait is
        // then allowed, because the suggestion path is a background path.
        false
    }

    // ------------------------------------------------------------------ the internals

    /**
     * The holder of the result of an asynchronous computation.
     *
     * The holder has no Android dependency: the wait of the caller ends when the result is
     * there or when the bound is over.
     */
    private class ResultHolder<T> {

        private val latch = CountDownLatch(1)

        @Volatile
        private var value: T? = null

        fun set(result: T) {
            value = result
            latch.countDown()
        }

        fun get(timeoutMs: Long): T? = try {
            if (latch.await(timeoutMs, TimeUnit.MILLISECONDS)) value else null
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        }
    }

    private fun newScope(): CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    /**
     * The provider settings of the application.
     *
     * The values are read from the settings of the application, the frozen keys of
     * [ProviderSettings].
     */
    private object DataStoreProviderSettingsSource : ProviderSettingsSource {

        override fun read(): ProviderConfig = ProviderConfig(
            enabled = DataStoreHelper.getSetting(ProviderSettings.Enabled),
            offlineOnly = DataStoreHelper.getSetting(ProviderSettings.OfflineOnly),
            baseUrl = DataStoreHelper.getSetting(ProviderSettings.BaseUrl),
            apiKey = DataStoreHelper.getSetting(ProviderSettings.ApiKey),
            model = DataStoreHelper.getSetting(ProviderSettings.Model),
            maxContextTokens = DataStoreHelper.getSetting(ProviderSettings.MaxContextTokens),
            timeoutMs = DataStoreHelper.getSetting(ProviderSettings.TimeoutMs),
            type = DataStoreHelper.getSetting(ProviderSettings.Type),
        )
    }

    /**
     * The weight of the dictionary of a locale that is not the most probable one.
     *
     * A copy of an upstream value: it can diverge from upstream as soon as the upstream
     * constant changes, and has to be re-checked whenever the fork is synchronised with
     * upstream.
     */
    const val WEIGHT_FOR_TYPING_IN_NOT_MOST_PROBABLE_LANGUAGE = 0.8f

    /** The default of the setting of the timeout of the provider. */
    const val DEFAULT_TIMEOUT_MS = 1500L

    /**
     * The scale of the score of a word of the network when the local suggestions are empty.
     */
    private const val REMOTE_ONLY_SCORE_SCALE = 100f
}
