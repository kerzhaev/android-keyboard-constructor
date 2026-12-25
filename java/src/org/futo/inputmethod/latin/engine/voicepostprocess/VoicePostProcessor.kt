/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.voicepostprocess

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import org.futo.inputmethod.latin.engine.ProviderSettings
import org.futo.inputmethod.latin.engine.VoicePostProcessMode

/**
 * One engine of the post-processing of a dictated text.
 *
 * The contract is the same for every engine, so that the processor can put any
 * of them at any stage of the cascade and the unit tests can substitute a fake:
 *
 *  - [rawText] is the text exactly as the recognition gave it;
 *  - [instruction] is the instruction to follow (never blank);
 *  - [timeoutMs] is the deadline of this very call, in milliseconds.
 *
 * The engine returns the text it produced, NOT judged: the sanity guard of the
 * processor ([VoicePostProcessSanitizer]) decides whether the text may replace
 * the dictated text. An engine that cannot do its work returns
 * [VoiceCleanOutcome.Fallback] instead of throwing.
 *
 * The cancellation of the caller is the one thing that is propagated: an engine
 * never swallows it.
 */
interface VoiceTextCleaner {

    /**
     * Cleans [rawText] following [instruction], inside [timeoutMs].
     *
     * @throws kotlinx.coroutines.CancellationException when the caller is cancelled.
     */
    suspend fun clean(rawText: String, instruction: String, timeoutMs: Int): VoiceCleanOutcome
}

/**
 * What an engine of the post-processing came up with.
 */
sealed class VoiceCleanOutcome {

    /**
     * The engine produced a text.
     *
     * @param text the text of the engine, not judged yet
     * @param engine the id of the engine that produced it
     */
    data class Success(val text: String, val engine: String) : VoiceCleanOutcome()

    /**
     * The engine could not do its work: the caller must not use any text of it.
     *
     * @param reason why there is no text: a short stable identifier, never the
     *        content of the dictation and never a key
     */
    data class Fallback(val reason: String) : VoiceCleanOutcome()
}

/**
 * What the post-processing has to do for one dictation.
 *
 * The request is a snapshot: it is built once, before the processing starts, so
 * that one dictation never sees a half of the settings of the user and a half of
 * the settings of a moment later.
 *
 * @param rawText the text exactly as the recognition gave it
 * @param mode the mode the user chose; "off" by default
 * @param instruction the instruction of the user; empty means the built-in one
 * @param timeoutMs the deadline of the whole post-processing, in milliseconds
 * @param remoteAllowed whether the network provider may be asked (configured,
 *        enabled, and the keyboard does not work offline)
 * @param localModelAvailable whether an instruct model is installed on the device
 */
data class VoicePostProcessRequest(
    val rawText: String,
    val mode: VoicePostProcessMode = VoicePostProcessMode.OFF,
    val instruction: String = "",
    val timeoutMs: Int = ProviderSettings.VoicePostProcessTimeoutMs.default,
    val remoteAllowed: Boolean = false,
    val localModelAvailable: Boolean = false,
)

/**
 * The result of the post-processing of one dictation.
 *
 * @param text the text to type into the editor: it is never empty when the
 *        dictated text was not
 * @param engine the engine that produced [text]: "off" when the text was not
 *        touched, "rules", "remote" or "local_llm" when a stage produced it, and
 *        "raw" when every stage refused and the text of the recognition is returned
 * @param fallbackReason why no stage produced the text, or null when one did
 */
data class VoicePostProcessResult(
    val text: String,
    val engine: String,
    val fallbackReason: String? = null,
) {
    /** True when the text is exactly the text of the recognition. */
    val isRawText: Boolean get() = engine == VoicePostProcessPolicy.ENGINE_RAW || engine == VoicePostProcessPolicy.ENGINE_UNTOUCHED
}

/**
 * The post-processing of a dictated text: the cascade of the engines.
 *
 * THE PROMISE. The post-processing never loses the dictated text and never
 * throws at its caller. A timeout, a failure of the network, the offline mode, a
 * model that is not installed, a model that cannot be loaded, a model that
 * answers nothing or nonsense: every one of them ends with the raw text of the
 * recognition in [VoicePostProcessResult.text]. The one exception is the
 * cancellation of the caller, which is propagated like every coroutine does.
 *
 * THE CASCADE. The stages of a mode are given by [VoicePostProcessPolicy.stagesFor]:
 *
 *  - `off` returns the raw text at once, without calling any engine and without
 *    a delay;
 *  - `rules`, `local_llm` and `remote` run the one stage the user chose; when it
 *    refuses, the raw text is returned (the user chose ONE engine);
 *  - `auto` runs the provider when it may be asked, then the model of the device
 *    when one is installed, then the filter of the filler words.
 *
 * THE DEADLINE. The deadline of the request is the budget of the WHOLE cascade.
 * Every stage gets what is left of the budget; a stage that does not answer
 * inside its share is cancelled and the next stage is tried. A stage that would
 * start with no time left is not started. The filter needs no time, so it is
 * always given a moment, whatever happened before.
 *
 * THE GUARD. The text of every stage is judged by [VoicePostProcessSanitizer]
 * against the raw text before it is accepted: the guard lives in ONE place, the
 * processor, whatever the engine.
 *
 * @param rules the filter of the filler words; the built-in one by default
 * @param remote the engine of the network provider, or null when there is none
 * @param local the engine of the instruct model of the device, or null when there is none
 * @param clock the clock the deadline is measured with; `System::nanoTime` by default
 */
class VoicePostProcessor(
    private val rules: VoiceTextCleaner? = RuleBasedFillerCleaner,
    private val remote: VoiceTextCleaner? = null,
    private val local: VoiceTextCleaner? = null,
    private val clock: () -> Long = System::nanoTime,
) {

    /**
     * Post-processes one dictation.
     *
     * @throws kotlinx.coroutines.CancellationException when the caller is cancelled
     */
    suspend fun process(request: VoicePostProcessRequest): VoicePostProcessResult {
        val rawText = request.rawText
        // "off" and a blank text: nothing is called, nothing is delayed.
        if (request.mode == VoicePostProcessMode.OFF || rawText.isBlank()) {
            return VoicePostProcessResult(rawText, VoicePostProcessPolicy.ENGINE_UNTOUCHED)
        }
        return try {
            runStages(request)
        } catch (e: CancellationException) {
            // The caller went away: this is not a failure of an engine.
            throw e
        } catch (t: Throwable) {
            // An engine of the cascade, or the processor itself, misbehaved: the
            // dictated text is still the text of the recognition.
            rawText(rawText, "error:" + t.javaClass.simpleName)
        }
    }

    private suspend fun runStages(request: VoicePostProcessRequest): VoicePostProcessResult {
        val rawText = request.rawText
        val timeoutMs = VoicePostProcessPolicy.effectiveTimeoutMs(request.timeoutMs)
        val instruction = VoicePostProcessPolicy.effectiveInstruction(request.instruction)
        val stages = VoicePostProcessPolicy.stagesFor(
            request.mode, request.remoteAllowed, request.localModelAvailable,
        )
        val startedAt = clock()
        var lastReason = VoicePostProcessPolicy.REASON_NO_STAGE

        for (stage in stages) {
            val budgetMs = timeoutMs - elapsedMsSince(startedAt)
            val outcome = runStage(stage, request, instruction, budgetMs)
            when (outcome) {
                is VoiceCleanOutcome.Success -> when (val verdict = VoicePostProcessSanitizer.judge(rawText, outcome.text)) {
                    is VoicePostProcessSanitizer.Verdict.Accepted ->
                        return VoicePostProcessResult(verdict.text, stage.engine)
                    is VoicePostProcessSanitizer.Verdict.Rejected -> lastReason = verdict.reason
                }
                is VoiceCleanOutcome.Fallback -> lastReason = outcome.reason
            }
        }
        return rawText(rawText, lastReason)
    }

    /**
     * Runs one stage, or says why it cannot run.
     *
     * The availability of an engine is checked here again, whatever the policy
     * said: a stage whose engine is not available is never called.
     */
    private suspend fun runStage(
        stage: VoicePostProcessStage,
        request: VoicePostProcessRequest,
        instruction: String,
        budgetMs: Long,
    ): VoiceCleanOutcome = when (stage) {
        VoicePostProcessStage.REMOTE -> {
            val cleaner = remote
            when {
                !request.remoteAllowed ->
                    VoiceCleanOutcome.Fallback(VoicePostProcessPolicy.REASON_REMOTE_NOT_ALLOWED)
                cleaner == null ->
                    VoiceCleanOutcome.Fallback(REASON_REMOTE_UNAVAILABLE)
                else -> call(cleaner, request.rawText, instruction, budgetMs)
            }
        }
        VoicePostProcessStage.LOCAL_LLM -> {
            val cleaner = local
            when {
                !request.localModelAvailable ->
                    VoiceCleanOutcome.Fallback(VoicePostProcessPolicy.REASON_LOCAL_MODEL_NOT_INSTALLED)
                cleaner == null ->
                    VoiceCleanOutcome.Fallback(REASON_LOCAL_UNAVAILABLE)
                else -> call(cleaner, request.rawText, instruction, budgetMs)
            }
        }
        VoicePostProcessStage.RULES -> {
            val cleaner = rules
            when {
                cleaner == null -> VoiceCleanOutcome.Fallback(REASON_RULES_UNAVAILABLE)
                // The filter needs no time: it is always given a moment.
                else -> call(cleaner, request.rawText, instruction, maxOf(budgetMs, FILTER_BUDGET_MS))
            }
        }
    }

    /**
     * Calls one engine inside [budgetMs].
     *
     * A budget that is over means the stage is not started at all. An engine that
     * does not answer inside its budget is cancelled and reported as a timeout.
     * An engine that throws is reported as a failure, never propagated.
     */
    private suspend fun call(
        cleaner: VoiceTextCleaner,
        rawText: String,
        instruction: String,
        budgetMs: Long,
    ): VoiceCleanOutcome {
        if (budgetMs <= 0L) {
            return VoiceCleanOutcome.Fallback(VoicePostProcessPolicy.REASON_NO_TIME_LEFT)
        }
        val stageTimeoutMs = minOf(budgetMs, Int.MAX_VALUE.toLong()).toInt()
        val outcome = try {
            withTimeoutOrNull(budgetMs) { cleaner.clean(rawText, instruction, stageTimeoutMs) }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            return VoiceCleanOutcome.Fallback("error:" + t.javaClass.simpleName)
        }
        return outcome ?: VoiceCleanOutcome.Fallback(VoicePostProcessPolicy.REASON_TIMEOUT)
    }

    private fun elapsedMsSince(startedAt: Long): Long = (clock() - startedAt) / 1_000_000L

    private fun rawText(text: String, reason: String) =
        VoicePostProcessResult(text, VoicePostProcessPolicy.ENGINE_RAW, reason)

    private companion object {
        /** The filter of the filler words always gets at least this much time. */
        const val FILTER_BUDGET_MS: Long = 2_000L

        const val REASON_REMOTE_UNAVAILABLE: String = "remote_unavailable"
        const val REASON_LOCAL_UNAVAILABLE: String = "local_llm_unavailable"
        const val REASON_RULES_UNAVAILABLE: String = "rules_unavailable"
    }
}
