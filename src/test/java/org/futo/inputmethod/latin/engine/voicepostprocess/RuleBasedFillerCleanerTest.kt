/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.voicepostprocess

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The filter of the filler words, on a plain JVM.
 *
 * Every test goes through `clean` only; no test reads the source of the
 * implementation.
 */
class RuleBasedFillerCleanerTest {

    // ------------------------------------------------------------------ the Russian fillers

    @Test
    fun theFillerAtTheStartOfASentenceIsRemoved() {
        assertEquals("Я пошёл", RuleBasedFillerCleaner.clean("Ну я пошёл"))
        assertEquals("Я не знаю", RuleBasedFillerCleaner.clean("Э-э, я не знаю"))
        assertEquals("Мы решили", RuleBasedFillerCleaner.clean("Значит, мы решили"))
        assertEquals("Всё хорошо", RuleBasedFillerCleaner.clean("В общем, всё хорошо"))
        assertEquals("Всё хорошо", RuleBasedFillerCleaner.clean("Короче говоря, всё хорошо"))
    }

    @Test
    fun theHesitationSoundsAreRemovedWhereverTheyStand() {
        assertEquals("Я пошёл", RuleBasedFillerCleaner.clean("Я э-э пошёл"))
        assertEquals("Я не знаю", RuleBasedFillerCleaner.clean("я эм не знаю"))
        assertEquals("Я пошёл", RuleBasedFillerCleaner.clean("я ээ пошёл"))
        assertEquals("Я пошёл", RuleBasedFillerCleaner.clean("я м-м пошёл"))
    }

    @Test
    fun aFillerSetOffByCommasTakesItsCommasWithIt() {
        assertEquals("Я пошёл", RuleBasedFillerCleaner.clean("Я, короче, пошёл"))
        assertEquals("Я пошёл", RuleBasedFillerCleaner.clean("Я — короче — пошёл"))
        assertEquals("Я пошёл", RuleBasedFillerCleaner.clean("Ну, я, типа, пошёл"))
        assertEquals("Сложно", RuleBasedFillerCleaner.clean("Вот это самое, ну, сложно"))
    }

    @Test
    fun aFillerAfterTheEndOfASentenceIsRemoved() {
        assertEquals("Первый. Второй. Третий", RuleBasedFillerCleaner.clean("Первый. Ну второй. вот третий"))
        assertEquals("Первый.\nВторой", RuleBasedFillerCleaner.clean("Первый.\nНу второй"))
    }

    // ------------------------------------------------------------------ the roots of the words

    @Test
    fun theWordsThatContainAFillerStay() {
        assertEquals("Мне нужно идти", RuleBasedFillerCleaner.clean("Мне нужно идти"))
        assertEquals("Его типаж мне знаком", RuleBasedFillerCleaner.clean("Его типаж мне знаком"))
        assertEquals("Ну-ну, рассказывай", RuleBasedFillerCleaner.clean("Ну-ну, рассказывай"))
        assertEquals("Это ну очень странно", RuleBasedFillerCleaner.clean("Это ну очень странно"))
    }

    @Test
    fun aWordThatMeansSomethingInItsPlaceStays() {
        assertEquals("Он короче меня", RuleBasedFillerCleaner.clean("Он короче меня"))
        assertEquals("Это значит, что мы опоздали", RuleBasedFillerCleaner.clean("Это значит, что мы опоздали"))
        assertEquals("Как бы то ни было, мы идём", RuleBasedFillerCleaner.clean("Как бы то ни было, мы идём"))
        assertEquals("В общем и целом всё хорошо", RuleBasedFillerCleaner.clean("В общем и целом всё хорошо"))
        assertEquals("Собственно говоря, он прав", RuleBasedFillerCleaner.clean("Собственно говоря, он прав"))
        assertEquals("Типа того", RuleBasedFillerCleaner.clean("Типа того"))
        assertEquals("10 мм провода", RuleBasedFillerCleaner.clean("10 мм провода"))
        assertEquals("Это вот книга", RuleBasedFillerCleaner.clean("Это вот книга"))
    }

    @Test
    fun theSameWordIsAFillerAtTheStartAndAWordInTheMiddle() {
        assertEquals("Я пошёл", RuleBasedFillerCleaner.clean("Короче, я пошёл"))
        assertEquals("Он короче меня", RuleBasedFillerCleaner.clean("Он короче меня"))
        assertEquals("Всё готово", RuleBasedFillerCleaner.clean("Ну короче всё готово"))
        assertEquals("Я пришёл", RuleBasedFillerCleaner.clean("Вот я пришёл"))
    }

    // ------------------------------------------------------------------ the English fillers

    @Test
    fun theEnglishFillersAreRemovedInAnEnglishText() {
        assertEquals("I think we should go", RuleBasedFillerCleaner.clean("Um, I think we should go"))
        assertEquals("I was so tired", RuleBasedFillerCleaner.clean("I was, like, so tired"))
        assertEquals("I think it's fine", RuleBasedFillerCleaner.clean("Well, I think it's fine"))
        assertEquals("It works", RuleBasedFillerCleaner.clean("You know, I mean, it works"))
        assertEquals("I don't know", RuleBasedFillerCleaner.clean("I uh don't know"))
    }

    @Test
    fun theEnglishWordsThatMeanSomethingStay() {
        assertEquals("I like it", RuleBasedFillerCleaner.clean("I like it"))
        assertEquals("You know what I mean", RuleBasedFillerCleaner.clean("You know what I mean"))
        assertEquals("Well done", RuleBasedFillerCleaner.clean("Well done"))
        assertEquals("Like I said", RuleBasedFillerCleaner.clean("Like I said"))
    }

    @Test
    fun theFillersOfEnglishStayWordsInOtherLanguages() {
        // "um" is "around" in German and "one" in Portuguese; "er" is "he" in German.
        assertEquals("Um acht Uhr geht er nach Hause", RuleBasedFillerCleaner.clean("Um acht Uhr geht er nach Hause"))
        assertEquals("Eu quero um café", RuleBasedFillerCleaner.clean("Eu quero um café"))
        assertEquals("Er sagte, um drei Uhr", RuleBasedFillerCleaner.clean("Er sagte, um drei Uhr"))
    }

    @Test
    fun aLatinTextOfAnUnknownLanguageKeepsItsWords() {
        assertEquals("Um xqz blorb", RuleBasedFillerCleaner.clean("Um xqz blorb"))
        // The few hesitation sounds are no word of any Latin language.
        assertEquals("I think", RuleBasedFillerCleaner.clean("uhh I think"))
    }

    // ------------------------------------------------------------------ the stutters

    @Test
    fun aWordThatStuttersIsSaidOnce() {
        assertEquals("Я пошёл", RuleBasedFillerCleaner.clean("я я пошёл"))
        assertEquals("Это важно", RuleBasedFillerCleaner.clean("это это важно"))
        assertEquals("Мы пошли", RuleBasedFillerCleaner.clean("Мы ну мы пошли"))
        assertEquals("Очень хорошо", RuleBasedFillerCleaner.clean("Очень очень хорошо"))
    }

    @Test
    fun aRepetitionWithAPunctuationStays() {
        assertEquals("Привет, привет!", RuleBasedFillerCleaner.clean("Привет, привет!"))
        assertEquals("Нет. Нет!", RuleBasedFillerCleaner.clean("Нет. Нет!"))
        assertEquals("5 5", RuleBasedFillerCleaner.clean("5 5"))
    }

    // ------------------------------------------------------------------ the tidying

    @Test
    fun theDoubleSpacesAreRepaired() {
        assertEquals("Я пошёл домой", RuleBasedFillerCleaner.clean("я  пошёл  домой"))
        assertEquals("Я пошёл домой", RuleBasedFillerCleaner.clean("Я   пошёл домой"))
    }

    @Test
    fun theOrphanCommasAreRepaired() {
        assertEquals("Я, пошёл", RuleBasedFillerCleaner.clean("я , пошёл"))
        assertEquals("Я, пошёл", RuleBasedFillerCleaner.clean("я ,, пошёл"))
        assertEquals("Я пошёл", RuleBasedFillerCleaner.clean(", я пошёл"))
        assertEquals("Я пошёл", RuleBasedFillerCleaner.clean("Я, короче, пошёл,"))
        assertEquals("Привет. Как дела?", RuleBasedFillerCleaner.clean("Привет. , как дела?"))
        assertEquals("Я пошёл домой", RuleBasedFillerCleaner.clean("Я пошёл, значит, домой"))
    }

    @Test
    fun theFirstLetterOfASentenceIsCapital() {
        assertEquals("Привет мир", RuleBasedFillerCleaner.clean("привет мир"))
        assertEquals("Привет. Как дела? Хорошо", RuleBasedFillerCleaner.clean("привет. как дела? хорошо"))
        assertEquals("Привет… Как дела", RuleBasedFillerCleaner.clean("привет… как дела"))
        assertEquals("iPhone вышел", RuleBasedFillerCleaner.clean("iPhone вышел"))
    }

    // ------------------------------------------------------------------ the promise of the text

    @Test
    fun aTextMadeOfFillersOnlyComesBackUnchanged() {
        assertEquals("ну", RuleBasedFillerCleaner.clean("ну"))
        assertEquals("э-э", RuleBasedFillerCleaner.clean("э-э"))
        assertEquals("ну э-э, эм", RuleBasedFillerCleaner.clean("ну э-э, эм"))
    }

    @Test
    fun aCleanTextComesBackAsItWas() {
        val text = "Мне нужно идти, потому что поздно."
        assertEquals(text, RuleBasedFillerCleaner.clean(text))
    }

    @Test
    fun anEmptyTextStaysEmpty() {
        assertEquals("", RuleBasedFillerCleaner.clean(""))
        assertEquals("   ", RuleBasedFillerCleaner.clean("   "))
    }

    @Test
    fun theFilterIsAnEngineOfThePostProcessing() = runBlocking {
        val outcome = RuleBasedFillerCleaner.clean("Ну я пошёл", "инструкция", 5000)
        assertEquals(VoiceCleanOutcome.Success("Я пошёл", "rules"), outcome)
    }

    @Test
    fun aVeryLongTextIsCleanedWithoutHarm() {
        val sentence = "Ну короче мы решили, что пойдём домой. "
        val long = sentence.repeat(400).trim()
        val cleaned = RuleBasedFillerCleaner.clean(long)
        // Every sentence loses its two fillers and keeps everything else.
        val expected = "Мы решили, что пойдём домой."
        assertEquals(List(400) { expected }.joinToString(" "), cleaned)
        assertEquals(0, Regex("Ну|короче").findAll(cleaned).count())
    }
}
