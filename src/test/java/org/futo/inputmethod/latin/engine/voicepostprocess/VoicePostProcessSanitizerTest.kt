/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.voicepostprocess

import org.futo.inputmethod.latin.engine.voicepostprocess.VoicePostProcessSanitizer.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The sanity guard of the post-processing, on a plain JVM.
 *
 * The guard is exercised through its public methods only; no test reads the
 * source of the implementation.
 */
class VoicePostProcessSanitizerTest {

    // ------------------------------------------------------------------ the empty answer

    @Test
    fun anEmptyAnswerIsRefused() {
        val verdict = VoicePostProcessSanitizer.judge("Привет мир", "")
        assertEquals(Verdict.Rejected(VoicePostProcessSanitizer.REASON_EMPTY), verdict)
    }

    @Test
    fun aBlankAnswerIsRefused() {
        val verdict = VoicePostProcessSanitizer.judge("Привет мир", " \n\t ")
        assertEquals(Verdict.Rejected(VoicePostProcessSanitizer.REASON_EMPTY), verdict)
    }

    @Test
    fun anAnswerThatHoldsNothingButAPrefixIsRefused() {
        val verdict = VoicePostProcessSanitizer.judge("Привет мир", "Исправленный текст:")
        assertEquals(Verdict.Rejected(VoicePostProcessSanitizer.REASON_EMPTY), verdict)
    }

    // ------------------------------------------------------------------ the wrappers

    @Test
    fun thePrefixOfACommentaryIsStripped() {
        val verdict = VoicePostProcessSanitizer.judge("Привет мир", "Исправленный текст: Привет, мир.")
        assertEquals(Verdict.Accepted("Привет, мир."), verdict)
    }

    @Test
    fun thePrefixWithAnInterjectionIsStripped() {
        val verdict = VoicePostProcessSanitizer.judge(
            "привет мир",
            "Конечно! Вот исправленный текст: Привет, мир.",
        )
        assertEquals(Verdict.Accepted("Привет, мир."), verdict)
    }

    @Test
    fun theEnglishPrefixOfACommentaryIsStripped() {
        val verdict = VoicePostProcessSanitizer.judge("helo world", "Here is the corrected text: Hello, world.")
        assertEquals(Verdict.Accepted("Hello, world."), verdict)
    }

    @Test
    fun aPairOfQuotesAroundTheAnswerIsStripped() {
        val verdict = VoicePostProcessSanitizer.judge("привет мир", "«Привет, мир»")
        assertEquals(Verdict.Accepted("Привет, мир"), verdict)
    }

    @Test
    fun theQuotesOfTheTextItselfStay() {
        val raw = "\"Привет\", сказал он \"мир\""
        val verdict = VoicePostProcessSanitizer.judge(raw, raw)
        assertEquals(Verdict.Accepted(raw), verdict)
    }

    @Test
    fun aFenceOfCodeIsStripped() {
        val verdict = VoicePostProcessSanitizer.judge("привет мир", "```text\nПривет, мир.\n```")
        assertEquals(Verdict.Accepted("Привет, мир."), verdict)
    }

    @Test
    fun aNestedWrappingIsStripped() {
        val verdict = VoicePostProcessSanitizer.judge(
            "привет мир",
            "Вот исправленный текст: \"Привет, мир.\"",
        )
        assertEquals(Verdict.Accepted("Привет, мир."), verdict)
    }

    // ------------------------------------------------------------------ the growth

    @Test
    fun anAnswerThatGrewTooMuchIsRefused() {
        // 10 characters of raw text allow 46; a dialogue of 200 is refused.
        val raw = "1234567890"
        val answer = "а".repeat(200)
        assertEquals(Verdict.Rejected(VoicePostProcessSanitizer.REASON_GROWN), VoicePostProcessSanitizer.judge(raw, answer))
    }

    @Test
    fun theGrowthIsJudgedAtTheBoundary() {
        val raw = "x".repeat(50)
        val allowed = 50 * 8 / 5 + 30 // 110
        val atTheLimit = "y".repeat(allowed)
        val overTheLimit = "y".repeat(allowed + 1)
        assertEquals(Verdict.Accepted(atTheLimit), VoicePostProcessSanitizer.judge(raw, atTheLimit))
        assertEquals(Verdict.Rejected(VoicePostProcessSanitizer.REASON_GROWN), VoicePostProcessSanitizer.judge(raw, overTheLimit))
    }

    @Test
    fun anAnswerThatFellBelowAQuarterOfALongTextIsRefused() {
        val raw = "Слово ".repeat(25).trim() // 149 characters
        assertEquals(Verdict.Rejected(VoicePostProcessSanitizer.REASON_TRUNCATED), VoicePostProcessSanitizer.judge(raw, "Слово"))
    }

    @Test
    fun theShrinkIsJudgedAtTheBoundary() {
        val raw = "x".repeat(100)
        assertEquals(Verdict.Accepted("y".repeat(25)), VoicePostProcessSanitizer.judge(raw, "y".repeat(25)))
        assertEquals(Verdict.Rejected(VoicePostProcessSanitizer.REASON_TRUNCATED), VoicePostProcessSanitizer.judge(raw, "y".repeat(24)))
    }

    @Test
    fun aShortTextMayShrinkFreely() {
        val raw = "Ну, э-э, привет!"
        assertEquals(Verdict.Accepted("Привет"), VoicePostProcessSanitizer.judge(raw, "Привет"))
    }

    // ------------------------------------------------------------------ the paragraphs

    @Test
    fun anAnswerThatLostAParagraphIsRefused() {
        val raw = "Первый абзац.\n\nВторой абзац."
        assertEquals(
            Verdict.Rejected(VoicePostProcessSanitizer.REASON_PARAGRAPHS_LOST),
            VoicePostProcessSanitizer.judge(raw, "Первый абзац."),
        )
    }

    @Test
    fun anAnswerThatKeepsTheParagraphsIsAccepted() {
        val raw = "Первый абзац.\n\nВторой абзац."
        assertEquals(Verdict.Accepted(raw), VoicePostProcessSanitizer.judge(raw, raw))
    }

    // ------------------------------------------------------------------ the identity

    @Test
    fun theRawTextItselfIsAccepted() {
        val raw = "Привет, как дела?"
        assertEquals(Verdict.Accepted(raw), VoicePostProcessSanitizer.judge(raw, raw))
    }

    @Test
    fun aCorrectedTextIsAccepted() {
        val raw = "ну э-э привет как дела"
        assertEquals(Verdict.Accepted("Привет, как дела?"), VoicePostProcessSanitizer.judge(raw, "Привет, как дела?"))
    }

    @Test
    fun theParagraphBreaksAreCountedOncePerBlankLine() {
        assertEquals(0, VoicePostProcessSanitizer.paragraphBreaks("Один абзац"))
        assertEquals(1, VoicePostProcessSanitizer.paragraphBreaks("А\n\nБ"))
        assertEquals(2, VoicePostProcessSanitizer.paragraphBreaks("А\n\nБ\r\n\r\nВ"))
    }

    @Test
    fun theVerdictNeverComesAsAnException() {
        // The guard is a function of two strings: no pair of them is special.
        val answers = listOf("", " ", "\"", "``", "```", ":", "\u0000", "«", "„текст", "Here is : x")
        for (answer in answers) {
            val verdict = VoicePostProcessSanitizer.judge("текст", answer)
            assertTrue(verdict is Verdict.Accepted || verdict is Verdict.Rejected)
        }
    }
}
