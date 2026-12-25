/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.voicepostprocess

import org.futo.inputmethod.latin.engine.ProviderSettings
import org.futo.inputmethod.latin.engine.ProviderType
import org.futo.inputmethod.latin.engine.VoicePostProcessMode
import org.futo.inputmethod.latin.engine.provider.ProviderConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rules of the post-processing that need neither a model nor the network.
 */
class VoicePostProcessPolicyTest {

    // ------------------------------------------------------------------ the modes

    @Test
    fun theModesAreTheFiveFrozenIds() {
        assertEquals(
            listOf("off", "rules", "local_llm", "remote", "auto"),
            VoicePostProcessMode.entries.map { it.id },
        )
    }

    @Test
    fun anUnknownModeIsTheModeOff() {
        assertEquals(VoicePostProcessMode.OFF, VoicePostProcessMode.from("nonsense"))
        assertEquals(VoicePostProcessMode.OFF, VoicePostProcessMode.from(""))
        assertEquals(VoicePostProcessMode.LOCAL_LLM, VoicePostProcessMode.from("local_llm"))
    }

    @Test
    fun theDefaultOfTheKeyIsTheModeOff() {
        assertEquals(VoicePostProcessMode.OFF.id, ProviderSettings.VoicePostProcessMode.default)
    }

    // ------------------------------------------------------------------ the cascade

    @Test
    fun theModeOffHasNoStage() {
        assertEquals(
            emptyList<VoicePostProcessStage>(),
            VoicePostProcessPolicy.stagesFor(VoicePostProcessMode.OFF, remoteAllowed = true, localModelAvailable = true),
        )
    }

    @Test
    fun theChosenModeHasItsOneStage() {
        assertEquals(
            listOf(VoicePostProcessStage.RULES),
            VoicePostProcessPolicy.stagesFor(VoicePostProcessMode.RULES, remoteAllowed = true, localModelAvailable = true),
        )
        assertEquals(
            listOf(VoicePostProcessStage.LOCAL_LLM),
            VoicePostProcessPolicy.stagesFor(VoicePostProcessMode.LOCAL_LLM, remoteAllowed = false, localModelAvailable = false),
        )
        assertEquals(
            listOf(VoicePostProcessStage.REMOTE),
            VoicePostProcessPolicy.stagesFor(VoicePostProcessMode.REMOTE, remoteAllowed = false, localModelAvailable = true),
        )
    }

    @Test
    fun theAutoModeRunsTheProviderThenTheModelThenTheFilter() {
        assertEquals(
            listOf(VoicePostProcessStage.REMOTE, VoicePostProcessStage.LOCAL_LLM, VoicePostProcessStage.RULES),
            VoicePostProcessPolicy.stagesFor(VoicePostProcessMode.AUTO, remoteAllowed = true, localModelAvailable = true),
        )
    }

    @Test
    fun theAutoModeSkipsWhatIsNotAvailable() {
        assertEquals(
            listOf(VoicePostProcessStage.LOCAL_LLM, VoicePostProcessStage.RULES),
            VoicePostProcessPolicy.stagesFor(VoicePostProcessMode.AUTO, remoteAllowed = false, localModelAvailable = true),
        )
        assertEquals(
            listOf(VoicePostProcessStage.REMOTE, VoicePostProcessStage.RULES),
            VoicePostProcessPolicy.stagesFor(VoicePostProcessMode.AUTO, remoteAllowed = true, localModelAvailable = false),
        )
        assertEquals(
            listOf(VoicePostProcessStage.RULES),
            VoicePostProcessPolicy.stagesFor(VoicePostProcessMode.AUTO, remoteAllowed = false, localModelAvailable = false),
        )
    }

    @Test
    fun theEngineOfAStageIsTheIdOfItsMode() {
        assertEquals("remote", VoicePostProcessStage.REMOTE.engine)
        assertEquals("local_llm", VoicePostProcessStage.LOCAL_LLM.engine)
        assertEquals("rules", VoicePostProcessStage.RULES.engine)
    }

    // ------------------------------------------------------------------ the deadline

    @Test
    fun theDeadlineIsHeldBetweenTheBounds() {
        assertEquals(8000, VoicePostProcessPolicy.effectiveTimeoutMs(8000))
        assertEquals(1000, VoicePostProcessPolicy.effectiveTimeoutMs(1))
        assertEquals(1000, VoicePostProcessPolicy.effectiveTimeoutMs(-5))
        assertEquals(30000, VoicePostProcessPolicy.effectiveTimeoutMs(30000))
        assertEquals(30000, VoicePostProcessPolicy.effectiveTimeoutMs(Int.MAX_VALUE))
    }

    @Test
    fun theDefaultDeadlineIsTheOneOfTheFrozenKey() {
        assertEquals(8000, ProviderSettings.VoicePostProcessTimeoutMs.default)
        assertEquals(ProviderSettings.VoicePostProcessTimeoutMs.default, VoicePostProcessPolicy.defaultTimeoutMs())
        assertTrue(VoicePostProcessPolicy.defaultTimeoutMs() in 1000..30000)
    }

    // ------------------------------------------------------------------ the instruction

    @Test
    fun aBlankInstructionBecomesTheBuiltInOne() {
        assertEquals(VoicePostProcessPolicy.DEFAULT_INSTRUCTION, VoicePostProcessPolicy.effectiveInstruction(""))
        assertEquals(VoicePostProcessPolicy.DEFAULT_INSTRUCTION, VoicePostProcessPolicy.effectiveInstruction("  \n"))
    }

    @Test
    fun theInstructionOfTheUserIsTrimmedAndKept() {
        assertEquals("Сделай текст короче", VoicePostProcessPolicy.effectiveInstruction("  Сделай текст короче \n"))
    }

    @Test
    fun theBuiltInInstructionAsksForTheCorrectionAndNothingElse() {
        val instruction = VoicePostProcessPolicy.DEFAULT_INSTRUCTION
        assertTrue(instruction.contains("Верни только исправленный текст"))
        assertFalse(instruction.contains('\n'))
    }

    // ------------------------------------------------------------------ the provider

    private fun config(
        type: String = ProviderType.OPENAI_COMPATIBLE.id,
        enabled: Boolean = true,
        offlineOnly: Boolean = false,
        baseUrl: String = "https://example.invalid/v1",
        model: String = "test-model",
    ) = ProviderConfig(
        enabled = enabled,
        offlineOnly = offlineOnly,
        baseUrl = baseUrl,
        apiKey = "",
        model = model,
        maxContextTokens = 32,
        timeoutMs = 1500,
        type = type,
    )

    @Test
    fun theProviderMayBeAskedWhenEverythingIsThere() {
        assertNull(VoicePostProcessPolicy.remoteRefusalReason(config(), networkAllowed = true))
        assertTrue(VoicePostProcessPolicy.remoteAllowed(config(), networkAllowed = true))
    }

    @Test
    fun theProviderThatIsOffOrUnknownIsRefused() {
        assertEquals(
            VoicePostProcessPolicy.REASON_PROVIDER_OFF,
            VoicePostProcessPolicy.remoteRefusalReason(config(type = ProviderType.OFF.id), networkAllowed = true),
        )
        assertEquals(
            VoicePostProcessPolicy.REASON_PROVIDER_OFF,
            VoicePostProcessPolicy.remoteRefusalReason(config(type = "something_else"), networkAllowed = true),
        )
    }

    @Test
    fun theProviderThatIsNotEnabledIsRefused() {
        assertEquals(
            VoicePostProcessPolicy.REASON_PROVIDER_DISABLED,
            VoicePostProcessPolicy.remoteRefusalReason(config(enabled = false), networkAllowed = true),
        )
    }

    @Test
    fun theOfflineModeRefusesTheProviderBeforeAnythingLeavesTheDevice() {
        assertEquals(
            VoicePostProcessPolicy.REASON_OFFLINE_ONLY,
            VoicePostProcessPolicy.remoteRefusalReason(config(offlineOnly = true), networkAllowed = true),
        )
        assertEquals(
            VoicePostProcessPolicy.REASON_OFFLINE_ONLY,
            VoicePostProcessPolicy.remoteRefusalReason(config(), networkAllowed = false),
        )
        assertFalse(VoicePostProcessPolicy.remoteAllowed(config(), networkAllowed = false))
    }

    @Test
    fun theIncompleteProviderIsRefused() {
        assertEquals(
            VoicePostProcessPolicy.REASON_CONFIGURATION_INCOMPLETE,
            VoicePostProcessPolicy.remoteRefusalReason(config(baseUrl = " "), networkAllowed = true),
        )
        assertEquals(
            VoicePostProcessPolicy.REASON_CONFIGURATION_INCOMPLETE,
            VoicePostProcessPolicy.remoteRefusalReason(config(model = ""), networkAllowed = true),
        )
    }

    @Test
    fun theEndpointTheRuleRefusesIsRefused() {
        assertEquals(
            VoicePostProcessPolicy.REASON_ENDPOINT_REFUSED,
            VoicePostProcessPolicy.remoteRefusalReason(config(baseUrl = "http://example.invalid/v1"), networkAllowed = true),
        )
        assertEquals(
            VoicePostProcessPolicy.REASON_ENDPOINT_REFUSED,
            VoicePostProcessPolicy.remoteRefusalReason(config(baseUrl = "example.invalid"), networkAllowed = true),
        )
        // A plain http towards a local server is allowed by the rule.
        assertNull(
            VoicePostProcessPolicy.remoteRefusalReason(config(baseUrl = "http://127.0.0.1:8080/v1"), networkAllowed = true),
        )
    }
}
