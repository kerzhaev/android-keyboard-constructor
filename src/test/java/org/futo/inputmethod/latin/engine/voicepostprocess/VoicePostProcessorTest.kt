/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.voicepostprocess

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.futo.inputmethod.latin.engine.VoicePostProcessMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The cascade of the engines of the post-processing, on a plain JVM.
 *
 * Every engine is a fake that records its calls and answers what the test tells
 * it to: no test needs a network, a model or a native library, and no test reads
 * the source of the implementation.
 */
class VoicePostProcessorTest {

    /** An engine that answers what it was told to, and remembers what it was asked. */
    private class FakeCleaner(
        private val engine: String,
        private var answer: suspend () -> VoiceCleanOutcome,
    ) : VoiceTextCleaner {
        val calls = ArrayList<Pair<String, String>>()
        val timeouts = ArrayList<Int>()

        override suspend fun clean(rawText: String, instruction: String, timeoutMs: Int): VoiceCleanOutcome {
            calls.add(rawText to instruction)
            timeouts.add(timeoutMs)
            return answer()
        }
    }

    /** An engine that never answers until the test lets it go. */
    private class SilentCleaner(private val engine: String) : VoiceTextCleaner {
        val calls = AtomicInteger()
        private val gate = CompletableDeferred<Unit>()

        override suspend fun clean(rawText: String, instruction: String, timeoutMs: Int): VoiceCleanOutcome {
            calls.incrementAndGet()
            gate.await()
            return VoiceCleanOutcome.Success("late", engine)
        }
    }

    private val raw = "ну э-э я короче пошёл домой"

    private fun rules(
        answer: suspend () -> VoiceCleanOutcome = { VoiceCleanOutcome.Success("Я пошёл домой", "rules") },
    ) = FakeCleaner("rules", answer)

    private fun remote(
        answer: suspend () -> VoiceCleanOutcome = { VoiceCleanOutcome.Success("Я, короче, пошёл домой.", "remote") },
    ) = FakeCleaner("remote", answer)

    private fun local(
        answer: suspend () -> VoiceCleanOutcome = { VoiceCleanOutcome.Success("Я пошёл домой.", "local_llm") },
    ) = FakeCleaner("local_llm", answer)

    private fun request(
        mode: VoicePostProcessMode,
        text: String = raw,
        instruction: String = "",
        timeoutMs: Int = 8000,
        remoteAllowed: Boolean = true,
        localModelAvailable: Boolean = true,
    ) = VoicePostProcessRequest(
        rawText = text,
        mode = mode,
        instruction = instruction,
        timeoutMs = timeoutMs,
        remoteAllowed = remoteAllowed,
        localModelAvailable = localModelAvailable,
    )

    // ------------------------------------------------------------------ the mode off

    @Test
    fun theModeOffCallsNoEngineAndReturnsTheTextAtOnce() = runBlocking {
        val rules = rules()
        val remote = remote()
        val local = local()
        val processor = VoicePostProcessor(rules = rules, remote = remote, local = local)

        val result = processor.process(request(VoicePostProcessMode.OFF))

        assertEquals(raw, result.text)
        assertEquals("off", result.engine)
        assertNull(result.fallbackReason)
        assertTrue(result.isRawText)
        assertEquals(0, rules.calls.size)
        assertEquals(0, remote.calls.size)
        assertEquals(0, local.calls.size)
    }

    @Test
    fun aBlankTextIsReturnedAtOnceWhateverTheMode() = runBlocking {
        val rules = rules()
        val processor = VoicePostProcessor(rules = rules)
        for (mode in VoicePostProcessMode.entries) {
            val result = processor.process(request(mode, text = "   "))
            assertEquals("   ", result.text)
        }
        assertEquals(0, rules.calls.size)
    }

    // ------------------------------------------------------------------ the quick filter

    @Test
    fun theModeRulesRunsTheFilterAloneWithTheBuiltInInstruction() = runBlocking {
        val rules = rules()
        val remote = remote()
        val local = local()
        val processor = VoicePostProcessor(rules = rules, remote = remote, local = local)

        val result = processor.process(request(VoicePostProcessMode.RULES))

        assertEquals(VoicePostProcessResult("Я пошёл домой", "rules"), result)
        assertEquals(listOf(raw to VoicePostProcessPolicy.DEFAULT_INSTRUCTION), rules.calls)
        assertEquals(0, remote.calls.size)
        assertEquals(0, local.calls.size)
    }

    @Test
    fun theQuickFilterStillRunsWhenTheProviderAndTheModelAreOff() = runBlocking {
        val rules = rules()
        val processor = VoicePostProcessor(rules = rules)

        val result = processor.process(request(VoicePostProcessMode.RULES, remoteAllowed = false, localModelAvailable = false))

        assertEquals("rules", result.engine)
        assertEquals(1, rules.calls.size)
    }

    // ------------------------------------------------------------------ the provider

    @Test
    fun theModeRemoteAsksTheProviderAndTheFilterStaysAside() = runBlocking {
        val rules = rules()
        val remote = remote()
        val processor = VoicePostProcessor(rules = rules, remote = remote)

        val result = processor.process(request(VoicePostProcessMode.REMOTE, instruction = "Сделай короче"))

        assertEquals(VoicePostProcessResult("Я, короче, пошёл домой.", "remote"), result)
        assertEquals(listOf(raw to "Сделай короче"), remote.calls)
        assertEquals(0, rules.calls.size)
    }

    @Test
    fun theProviderIsNotAskedWhenItIsNotAllowed() = runBlocking {
        val rules = rules()
        val remote = remote()
        val processor = VoicePostProcessor(rules = rules, remote = remote)

        val result = processor.process(request(VoicePostProcessMode.REMOTE, remoteAllowed = false))

        assertEquals(VoicePostProcessResult(raw, "raw", "remote_not_allowed"), result)
        assertEquals(0, remote.calls.size)
        assertEquals(0, rules.calls.size)
    }

    @Test
    fun aRefusalOfTheProviderReturnsTheRawTextAndTheFilterIsNotRunInstead() = runBlocking {
        val rules = rules()
        val remote = remote { VoiceCleanOutcome.Fallback("offline_only") }
        val processor = VoicePostProcessor(rules = rules, remote = remote)

        val result = processor.process(request(VoicePostProcessMode.REMOTE))

        assertEquals(VoicePostProcessResult(raw, "raw", "offline_only"), result)
        assertEquals(1, remote.calls.size)
        assertEquals(0, rules.calls.size)
    }

    @Test
    fun aTimeoutOfTheProviderReturnsTheRawTextAtOnce() = runBlocking {
        val remote = remote { delay(30_000); VoiceCleanOutcome.Success("late", "remote") }
        val processor = VoicePostProcessor(remote = remote)
        val started = System.nanoTime()

        val result = processor.process(request(VoicePostProcessMode.REMOTE, timeoutMs = 1000))

        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        assertEquals(VoicePostProcessResult(raw, "raw", "timeout"), result)
        assertTrue("the cascade returned after $elapsedMs ms", elapsedMs < 5_000)
    }

    @Test
    fun anAnswerThatCannotBeTheCorrectedTextIsRefused() = runBlocking {
        val remote = remote { VoiceCleanOutcome.Success("Конечно! Вот исправленный текст: а".repeat(300), "remote") }
        val processor = VoicePostProcessor(remote = remote)

        val result = processor.process(request(VoicePostProcessMode.REMOTE))

        assertEquals(VoicePostProcessResult(raw, "raw", "answer_grown"), result)
    }

    @Test
    fun anEmptyAnswerOfAnEngineIsRefused() = runBlocking {
        val remote = remote { VoiceCleanOutcome.Success("  ", "remote") }
        val processor = VoicePostProcessor(remote = remote)

        val result = processor.process(request(VoicePostProcessMode.REMOTE))

        assertEquals(VoicePostProcessResult(raw, "raw", "empty_answer"), result)
    }

    @Test
    fun anEngineThatThrowsIsARefusalNotACrash() = runBlocking {
        val remote = remote { throw IllegalStateException("boom") }
        val processor = VoicePostProcessor(remote = remote)

        val result = processor.process(request(VoicePostProcessMode.REMOTE))

        assertEquals(VoicePostProcessResult(raw, "raw", "error:IllegalStateException"), result)
    }

    // ------------------------------------------------------------------ the model of the device

    @Test
    fun theModeLocalLlmAsksTheModelOfTheDevice() = runBlocking {
        val rules = rules()
        val remote = remote()
        val local = local()
        val processor = VoicePostProcessor(rules = rules, remote = remote, local = local)

        val result = processor.process(request(VoicePostProcessMode.LOCAL_LLM, timeoutMs = 4000))

        assertEquals(VoicePostProcessResult("Я пошёл домой.", "local_llm"), result)
        assertEquals(listOf(raw to VoicePostProcessPolicy.DEFAULT_INSTRUCTION), local.calls)
        assertEquals(listOf(4000), local.timeouts)
        assertEquals(0, remote.calls.size)
        assertEquals(0, rules.calls.size)
    }

    @Test
    fun theModelOfTheDeviceIsNotAskedWhenNoneIsInstalled() = runBlocking {
        val local = local()
        val processor = VoicePostProcessor(local = local)

        val result = processor.process(request(VoicePostProcessMode.LOCAL_LLM, localModelAvailable = false))

        assertEquals(VoicePostProcessResult(raw, "raw", "local_model_not_installed"), result)
        assertEquals(0, local.calls.size)
    }

    @Test
    fun aFailureOfTheModelOfTheDeviceReturnsTheRawText() = runBlocking {
        val local = local { VoiceCleanOutcome.Fallback("deadline") }
        val processor = VoicePostProcessor(local = local)

        val result = processor.process(request(VoicePostProcessMode.LOCAL_LLM))

        assertEquals(VoicePostProcessResult(raw, "raw", "deadline"), result)
    }

    @Test
    fun aTimeoutOfTheModelOfTheDeviceReturnsTheRawText() = runBlocking {
        val local = local { delay(30_000); VoiceCleanOutcome.Success("late", "local_llm") }
        val processor = VoicePostProcessor(local = local)

        val result = processor.process(request(VoicePostProcessMode.LOCAL_LLM, timeoutMs = 1000))

        assertEquals(VoicePostProcessResult(raw, "raw", "timeout"), result)
    }

    // ------------------------------------------------------------------ the automatic mode

    @Test
    fun theAutoModeStopsAtTheProviderWhenTheProviderAnswers() = runBlocking {
        val rules = rules()
        val remote = remote()
        val local = local()
        val processor = VoicePostProcessor(rules = rules, remote = remote, local = local)

        val result = processor.process(request(VoicePostProcessMode.AUTO))

        assertEquals("remote", result.engine)
        assertEquals(1, remote.calls.size)
        assertEquals(0, local.calls.size)
        assertEquals(0, rules.calls.size)
    }

    @Test
    fun theAutoModeGoesToTheModelOfTheDeviceWhenTheProviderRefuses() = runBlocking {
        val rules = rules()
        val remote = remote { VoiceCleanOutcome.Fallback("remote_failed") }
        val local = local()
        val processor = VoicePostProcessor(rules = rules, remote = remote, local = local)

        val result = processor.process(request(VoicePostProcessMode.AUTO))

        assertEquals(VoicePostProcessResult("Я пошёл домой.", "local_llm"), result)
        assertEquals(1, remote.calls.size)
        assertEquals(1, local.calls.size)
        assertEquals(0, rules.calls.size)
    }

    @Test
    fun theAutoModeEndsInTheFilterWhenTheProviderAndTheModelRefuse() = runBlocking {
        val rules = rules()
        val remote = remote { VoiceCleanOutcome.Fallback("remote_failed") }
        val local = local { VoiceCleanOutcome.Fallback("model_load_failed") }
        val processor = VoicePostProcessor(rules = rules, remote = remote, local = local)

        val result = processor.process(request(VoicePostProcessMode.AUTO))

        assertEquals(VoicePostProcessResult("Я пошёл домой", "rules"), result)
        assertEquals(1, remote.calls.size)
        assertEquals(1, local.calls.size)
        assertEquals(1, rules.calls.size)
    }

    @Test
    fun theAutoModeReturnsTheRawTextWhenEveryEngineRefuses() = runBlocking {
        val rules = rules { throw IllegalStateException("filter broke") }
        val remote = remote { VoiceCleanOutcome.Fallback("remote_failed") }
        val local = local { VoiceCleanOutcome.Fallback("model_load_failed") }
        val processor = VoicePostProcessor(rules = rules, remote = remote, local = local)

        val result = processor.process(request(VoicePostProcessMode.AUTO))

        assertEquals(VoicePostProcessResult(raw, "raw", "error:IllegalStateException"), result)
    }

    @Test
    fun theAutoModeSkipsTheProviderWhenItMayNotBeAskedAndTheModelWhenNoneIsInstalled() = runBlocking {
        val rules = rules()
        val remote = remote()
        val local = local()
        val processor = VoicePostProcessor(rules = rules, remote = remote, local = local)

        val result = processor.process(
            request(VoicePostProcessMode.AUTO, remoteAllowed = false, localModelAvailable = false),
        )

        assertEquals("rules", result.engine)
        assertEquals(0, remote.calls.size)
        assertEquals(0, local.calls.size)
        assertEquals(1, rules.calls.size)
    }

    @Test
    fun theCascadeIsTheProviderThenTheModelThenTheFilterInTheOrderOfTheCalls() = runBlocking {
        val order = ArrayList<String>()
        val rules = FakeCleaner("rules") { order.add("rules"); VoiceCleanOutcome.Success("а", "rules") }
        val remote = FakeCleaner("remote") { order.add("remote"); VoiceCleanOutcome.Fallback("remote_failed") }
        val local = FakeCleaner("local_llm") { order.add("local_llm"); VoiceCleanOutcome.Fallback("deadline") }
        val processor = VoicePostProcessor(rules = rules, remote = remote, local = local)

        processor.process(request(VoicePostProcessMode.AUTO))

        assertEquals(listOf("remote", "local_llm", "rules"), order)
    }

    @Test
    fun anEngineThatTakesTheWholeDeadlineLeavesNoTimeToTheNextOneButTheFilterStillRuns() = runBlocking {
        val remote = remote { delay(30_000); VoiceCleanOutcome.Success("late", "remote") }
        val local = local()
        val rules = rules()
        val processor = VoicePostProcessor(rules = rules, remote = remote, local = local)

        val result = processor.process(request(VoicePostProcessMode.AUTO, timeoutMs = 1000))

        // The provider ran out of time; the model of the device would have no time
        // left and is not started; the filter needs no time.
        assertEquals(VoicePostProcessResult("Я пошёл домой", "rules"), result)
        assertEquals(1, remote.calls.size)
        assertEquals(0, local.calls.size)
        assertEquals(1, rules.calls.size)
    }

    // ------------------------------------------------------------------ the deadline of the engines

    @Test
    fun everyEngineGetsWhatIsLeftOfTheDeadline() = runBlocking {
        val remote = remote { delay(600); VoiceCleanOutcome.Fallback("remote_failed") }
        val local = local()
        val processor = VoicePostProcessor(remote = remote, local = local)

        processor.process(request(VoicePostProcessMode.AUTO, timeoutMs = 3000))

        assertEquals(listOf(3000), remote.timeouts)
        // The model of the device gets the deadline minus the time the provider took.
        val left = local.timeouts.single()
        assertTrue("the model got $left ms", left in 2200..2400)
    }

    @Test
    fun theDeadlineIsHeldInsideTheBounds() = runBlocking {
        val remote = remote()
        val processor = VoicePostProcessor(remote = remote)

        processor.process(request(VoicePostProcessMode.REMOTE, timeoutMs = 10))
        processor.process(request(VoicePostProcessMode.REMOTE, timeoutMs = 100_000))

        assertEquals(listOf(1000, 30000), remote.timeouts)
    }

    // ------------------------------------------------------------------ the cancellation

    @Test
    fun theCancellationOfTheCallerIsPropagated() = runBlocking {
        val remote = SilentCleaner("remote")
        val processor = VoicePostProcessor(remote = remote)
        var cancelled = false
        val job = launch {
            try {
                processor.process(request(VoicePostProcessMode.REMOTE, timeoutMs = 30_000))
            } catch (e: CancellationException) {
                // The cascade kept the cancellation of its caller: it is not a refusal.
                cancelled = true
                throw e
            }
        }
        withTimeout(5_000) {
            while (remote.calls.get() == 0) delay(10)
        }
        job.cancelAndJoin()
        assertTrue(cancelled)
    }

    @Test
    fun anEngineWithNoInstanceIsARefusal() = runBlocking {
        val processor = VoicePostProcessor(rules = null, remote = null, local = null)

        val result = processor.process(request(VoicePostProcessMode.AUTO))

        assertEquals(VoicePostProcessResult(raw, "raw", "rules_unavailable"), result)
    }

    @Test
    fun theProcessorWithTheRealFilterCleansADictatedText() = runBlocking {
        val processor = VoicePostProcessor()

        val result = processor.process(request(VoicePostProcessMode.RULES, text = "Ну я э-э пошёл домой"))

        assertEquals(VoicePostProcessResult("Я пошёл домой", "rules"), result)
    }

    @Test
    fun theResultSaysWhetherTheTextWasTouched() = runBlocking {
        val processor = VoicePostProcessor()

        val untouched = processor.process(request(VoicePostProcessMode.OFF, text = raw))
        val cleaned = processor.process(request(VoicePostProcessMode.RULES, text = raw))
        val refused = processor.process(request(VoicePostProcessMode.REMOTE, remoteAllowed = false, text = raw))

        assertTrue(untouched.isRawText)
        assertTrue(!cleaned.isRawText)
        assertEquals(raw, refused.text)
        assertTrue(refused.isRawText)
        assertEquals("remote_not_allowed", refused.fallbackReason)
    }
}
