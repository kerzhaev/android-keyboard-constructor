/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.voicepostprocess

import java.util.Locale

/**
 * The fast filter of the filler words: a deterministic pass over the dictated
 * text, without a model, without the network and without a delay.
 *
 * The filter is careful on purpose: it removes a word only when the word is a
 * filler AND it stands where a filler stands. A word that means something stays.
 *
 *  - HESITATION SOUNDS are removed wherever they stand: "э-э", "ээ", "эм",
 *    "м-м" and, in an English text, "um", "uh", "er", "erm", "hmm". They are no
 *    words of any sentence.
 *  - START FILLERS are removed at the start of a sentence, or when a comma (a
 *    semicolon, a dash) sets them off on both sides: "ну", "вот", "значит",
 *    "короче", "мм". In the middle of a sentence they mean something
 *    ("он короче меня", "это значит, что") and they stay.
 *  - SET-OFF FILLERS are removed only when a punctuation sets them off: at the
 *    start of a sentence with a comma, or between two commas. "Как бы то ни
 *    было", "в общем и целом", "типа того", "собственно говоря" stay whole.
 *  - A filler that is set off by commas takes its commas with it: "Я, короче,
 *    пошёл" becomes "Я пошёл", not "Я, , пошёл".
 *  - A WORD THAT STUTTERS is said once: "я я пошёл" becomes "я пошёл".
 *  - What is left is tidied: no space before a punctuation, no comma that lost
 *    its clause, no double space, and a capital letter at the start of a
 *    sentence.
 *
 * WHAT IS NEVER DONE. The filter never returns an empty text for a text that
 * was not empty: when everything would go, the original comes back unchanged.
 * It never changes a text it has no reason to change, and it never throws: any
 * failure gives the original back.
 *
 * THE LANGUAGE. The Russian fillers apply to Cyrillic words. The English
 * fillers apply only to a text that reads as English: "um" is "one" in
 * Portuguese, "er" is "he" in German, and neither is removed in those texts. A
 * text of another language keeps every word but the few hesitation sounds that
 * are no word of any Latin language.
 *
 * The filter is a pure function of the text: it has no Android dependency and it
 * runs on a plain JVM.
 */
object RuleBasedFillerCleaner : VoiceTextCleaner {

    /** The language of a text that could not be told. */
    const val LANGUAGE_UNKNOWN: String = ""

    override suspend fun clean(rawText: String, instruction: String, timeoutMs: Int): VoiceCleanOutcome =
        VoiceCleanOutcome.Success(clean(rawText), VoicePostProcessStage.RULES.engine)

    /** Cleans [rawText]; the language of the text is told from its words. */
    @JvmStatic
    fun clean(rawText: String): String = clean(rawText, LANGUAGE_UNKNOWN)

    /**
     * Cleans [rawText].
     *
     * @param language the language of the text (the code of the keyboard, "en",
     *        "de", "ru"...), or [LANGUAGE_UNKNOWN] when the caller does not know
     *        it: the language is then told from the words of the text.
     */
    @JvmStatic
    fun clean(rawText: String, language: String): String {
        if (rawText.isEmpty()) return rawText
        val cleaned = try {
            apply(rawText, language)
        } catch (t: Throwable) {
            // The filter is a convenience: nothing it could fail on may reach the
            // dictated text.
            rawText
        }
        return cleaned
    }

    private fun apply(rawText: String, language: String): String {
        val tokens = tokenize(rawText) ?: return rawText
        val told = if (language.isBlank()) LANGUAGE_UNKNOWN else language.lowercase(Locale.ROOT)
        removeFillers(tokens, told)
        removeStutters(tokens)
        // The tidying comes last, whether or not a word went: a double space, a comma
        // that lost its clause and a small first letter are repaired on their own.
        var cleaned = tidy(rebuild(tokens))
        // A word that went at an edge of the text leaves its whitespace behind: the
        // edges of the text are what they were.
        if (rawText.isNotEmpty() && !rawText[0].isWhitespace()) cleaned = cleaned.trimStart()
        if (rawText.isNotEmpty() && !rawText[rawText.length - 1].isWhitespace()) cleaned = cleaned.trimEnd()
        // A text that lost every word, or every character, is the original text.
        if (cleaned.isBlank() || cleaned.none { it.isLetterOrDigit() }) return rawText
        return cleaned
    }

    // ------------------------------------------------------------------------------------------
    // The tokens
    // ------------------------------------------------------------------------------------------

    private enum class Kind { WORD, PUNCTUATION, SPACE }

    private class Token(val text: String, val kind: Kind) {
        var removed = false
    }

    /** A word (hyphens included), a run of punctuation, or a run of whitespace: nothing else. */
    private val TOKEN = Regex("(?U)(\\w+(?:-\\w+)*)|([^\\w\\s]+)|(\\s+)")

    /**
     * The tokens of the text, or null when the text is not covered completely by
     * them (it cannot happen with the expression above; the null is the way out
     * that keeps the original text).
     */
    private fun tokenize(text: String): MutableList<Token>? {
        val tokens = ArrayList<Token>()
        var covered = 0
        for (match in TOKEN.findAll(text)) {
            val kind = when {
                match.groups[1] != null -> Kind.WORD
                match.groups[2] != null -> Kind.PUNCTUATION
                else -> Kind.SPACE
            }
            tokens.add(Token(match.value, kind))
            covered += match.value.length
        }
        return if (covered == text.length) tokens else null
    }

    private fun rebuild(tokens: List<Token>): String =
        tokens.filterNot { it.removed }.joinToString(separator = "") { it.text }

    // ------------------------------------------------------------------------------------------
    // The filler words
    // ------------------------------------------------------------------------------------------

    /** The filler words of one family of texts. */
    private class Fillers(
        /** Removed wherever they stand. */
        val hesitation: Set<String>,
        /** Removed at the start of a sentence, or set off by commas on both sides. */
        val start: Set<String>,
        /** Removed at the start of a sentence with a comma, or set off by commas on both sides. */
        val setOff: Set<String>,
        /** A filler and the words that may follow it and make it mean something. */
        val guarded: Map<String, Set<String>>,
    )

    private val RUSSIAN = Fillers(
        hesitation = setOf("э-э", "э-э-э", "ээ", "эм", "м-м", "м-м-м"),
        start = setOf("ну", "вот", "значит", "короче", "мм"),
        setOff = setOf(
            "типа", "собственно", "как бы", "в общем", "это самое", "так сказать",
            "короче говоря", "в общем-то", "ну вот", "так вот",
        ),
        guarded = mapOf(
            "собственно" to setOf("говоря"),
            "в общем" to setOf("и", "объёме", "объеме", "итоге", "числе", "рамках", "виде", "контексте", "сложении"),
            "как бы" to setOf("то"),
            "типа" to setOf("того", "так", "такого"),
            "короче" to setOf("говоря"),
        ),
    )

    private val ENGLISH = Fillers(
        hesitation = setOf("um", "umm", "uh", "uhh", "er", "erm", "hmm", "mm-hmm", "mm"),
        start = emptySet(),
        setOff = setOf("like", "well", "you know", "i mean"),
        guarded = emptyMap(),
    )

    /** The hesitation sounds that are no word of any Latin language. */
    private val LATIN_ANY = Fillers(
        hesitation = setOf("uh", "uhh", "umm", "mm-hmm"),
        start = emptySet(),
        setOff = emptySet(),
        guarded = emptyMap(),
    )

    private const val LANGUAGE_ENGLISH = "en"

    /**
     * The fillers that may be removed from a word.
     *
     * A Cyrillic word is judged by the Russian fillers whatever the language of
     * the text is. A Latin word is judged by the English fillers when the text
     * reads as English, and by the few hesitation sounds when the language is
     * not known. A text of another known language keeps its words.
     */
    private fun fillersFor(language: String, word: String): Fillers? = when {
        word.any { it in '\u0400'..'\u04FF' } -> RUSSIAN
        language == LANGUAGE_ENGLISH -> ENGLISH
        language == LANGUAGE_UNKNOWN && word.all { it.code < 0x0250 } -> LATIN_ANY
        else -> null
    }

    /**
     * Removes the filler words.
     *
     * @param language the code of the language, or [LANGUAGE_UNKNOWN] when the
     *        words of the text have to tell it
     */
    private fun removeFillers(tokens: MutableList<Token>, language: String) {
        val told = if (language == LANGUAGE_UNKNOWN) detectLanguage(tokens) else language
        var atSentenceStart = true
        var index = 0
        while (index < tokens.size) {
            val token = tokens[index]
            when (token.kind) {
                Kind.WORD -> {
                    val word = token.text.lowercase(Locale.ROOT)
                    val fillers = fillersFor(told, word)
                    val nextWord = secondWordOfPhrase(tokens, index)
                    val phrase = if (nextWord == null) null else word + " " + nextWord
                    var consumed = 1
                    var removed = false
                    if (fillers != null) {
                        if (phrase != null && phrase in fillers.setOff) {
                            consumed = 3
                            removed = mayRemove(tokens, index, consumed, atSentenceStart, needsPunctuation = true)
                        } else if (word in fillers.hesitation) {
                            removed = true
                        } else if (word in fillers.start && !isGuarded(fillers, word, nextWord)) {
                            removed = mayRemove(tokens, index, 1, atSentenceStart, needsPunctuation = false)
                        } else if (word in fillers.setOff && !isGuarded(fillers, word, nextWord)) {
                            removed = mayRemove(tokens, index, 1, atSentenceStart, needsPunctuation = true)
                        }
                    }
                    if (removed) {
                        removeFiller(tokens, index, consumed)
                        // The start of the sentence now belongs to the next word.
                    } else {
                        atSentenceStart = false
                    }
                    index += consumed
                }
                Kind.SPACE -> {
                    if ('\n' in token.text) atSentenceStart = true
                    index++
                }
                Kind.PUNCTUATION -> {
                    if (token.text.any { it in SENTENCE_ENDERS }) atSentenceStart = true
                    index++
                }
            }
        }
    }

    /** The characters that end a sentence. */
    private const val SENTENCE_ENDERS = ".!?…"

    /** The characters that set a word off: a clause starts or ends here. */
    private const val SEPARATORS = ",;:—–-"

    /** The separators that leave with a filler set off on both sides. */
    private const val DROPPING_SEPARATORS = ",;—–-"

    private fun isSeparator(token: Token?): Boolean =
        token != null && token.kind == Kind.PUNCTUATION && token.text[0] in SEPARATORS

    private fun isDroppingSeparator(token: Token?): Boolean =
        token != null && token.kind == Kind.PUNCTUATION && token.text[0] in DROPPING_SEPARATORS

    /** The nearest word or punctuation before [index] that is still there: the spaces are passed over. */
    private fun previousKept(tokens: List<Token>, index: Int): Token? =
        ((index - 1) downTo 0).firstOrNull { isKeptSign(tokens[it]) }?.let { tokens[it] }

    /** The nearest word or punctuation after [from] that is still there: the spaces are passed over. */
    private fun nextKept(tokens: List<Token>, from: Int): Token? =
        ((from + 1) until tokens.size).firstOrNull { isKeptSign(tokens[it]) }?.let { tokens[it] }

    private fun isKeptSign(token: Token): Boolean = !token.removed && token.kind != Kind.SPACE

    /**
     * The second word of a phrase that starts at [index], or null when the next
     * kept token is not a word separated by a plain space.
     */
    private fun secondWordOfPhrase(tokens: List<Token>, index: Int): String? {
        if (index + 2 >= tokens.size) return null
        val space = tokens[index + 1]
        val second = tokens[index + 2]
        if (space.kind != Kind.SPACE || '\n' in space.text || space.removed) return null
        if (second.kind != Kind.WORD || second.removed) return null
        return second.text.lowercase(Locale.ROOT)
    }

    /** Whether the word that follows the filler gives the filler its meaning back. */
    private fun isGuarded(fillers: Fillers, word: String, nextWord: String?): Boolean {
        val guards = fillers.guarded[word] ?: return false
        return nextWord != null && nextWord in guards
    }

    /**
     * Whether the filler that starts at [index] and covers [count] tokens stands
     * where a filler stands.
     *
     * The filler stands between two separators ("я, короче, пошёл"), or at the
     * start of a sentence. A filler that needs a punctuation must also be
     * followed by one at the start of a sentence ("типа, я пошёл", but not
     * "типа того").
     */
    private fun mayRemove(
        tokens: List<Token>,
        index: Int,
        count: Int,
        atSentenceStart: Boolean,
        needsPunctuation: Boolean,
    ): Boolean {
        val previous = previousKept(tokens, index)
        val next = nextKept(tokens, index + count - 1)
        if (isSeparator(previous) && isSeparator(next)) return true
        if (isInsideAStutter(previous, next)) return true
        if (!atSentenceStart) return false
        if (needsPunctuation && !isSeparator(next)) return false
        return true
    }

    /**
     * Whether the filler stands between two identical words: "мы ну мы" is a
     * word that stutters around a filler, not a sentence.
     */
    private fun isInsideAStutter(previous: Token?, next: Token?): Boolean {
        if (previous == null || next == null) return false
        if (previous.kind != Kind.WORD || next.kind != Kind.WORD) return false
        if (previous.text.all { it.isDigit() }) return false
        return previous.text.equals(next.text, ignoreCase = true)
    }

    /**
     * Removes the filler and, when it was set off by two separators, the
     * separators with it: the clause they opened is gone.
     */
    private fun removeFiller(tokens: MutableList<Token>, index: Int, count: Int) {
        val previous = previousKept(tokens, index)
        val next = nextKept(tokens, index + count - 1)
        for (i in index until index + count) {
            tokens[i].removed = true
        }
        if (isDroppingSeparator(previous) && isDroppingSeparator(next)) {
            previous!!.removed = true
            next!!.removed = true
        }
    }

    // ------------------------------------------------------------------------------------------
    // The stutters
    // ------------------------------------------------------------------------------------------

    /**
     * Says a word once when it stutters: two identical words in a row are one.
     *
     * A punctuation between the words keeps them both ("Привет, привет!"), and so
     * does a line break. Numbers are left alone.
     */
    private fun removeStutters(tokens: List<Token>) {
        var lastWord: String? = null
        for (token in tokens) {
            if (token.removed) continue
            when (token.kind) {
                Kind.WORD -> {
                    val word = token.text.lowercase(Locale.ROOT)
                    if (lastWord != null && word == lastWord && !word.all { it.isDigit() }) {
                        token.removed = true
                    } else {
                        lastWord = word
                    }
                }
                Kind.SPACE -> if ('\n' in token.text) lastWord = null
                Kind.PUNCTUATION -> lastWord = null
            }
        }
    }

    // ------------------------------------------------------------------------------------------
    // The tidying
    // ------------------------------------------------------------------------------------------

    /** A separator that lost its clause at the start of the text or of a line goes. */
    private val LEADING_SEPARATORS = Regex("(^|\\n)([ \\t]*[\"“«(]?)[ \\t]*[,;:—–-]+[ \\t]*")

    /** A separator that lost its clause right after the end of a sentence goes. */
    private val SEPARATOR_AFTER_ENDER = Regex("([.!?…][)\"”»']?)[ \\t]*[,;:]+[ \\t]*")

    /** Two separators in a row are one. */
    private val SEPARATOR_RUN = Regex("([,;:])[ \\t]*[,;:]+")

    /** No space before a closing punctuation. */
    private val SPACE_BEFORE_PUNCTUATION = Regex("[ \\t]+([,.;:!?…])")

    /** A comma or a semicolon that ends the text lost its clause. */
    private val DANGLING_SEPARATORS = Regex("[,;]+[ \\t]*$")

    /** One space where there were several. */
    private val SEVERAL_SPACES = Regex("[ \t]{2,}")

    /** No space at the start of a line: a word that went after a line break leaves one. */
    private val SPACE_AFTER_LINE_BREAK = Regex("\n[ \t]+")

    /**
     * The first lowercase letters of the text, when no capital follows them at
     * once: “привет” is a small first letter, “iPhone” is a name.
     */
    private val FIRST_LETTERS = Regex("^(\\s*)(\\p{Ll}+)(?!\\p{Lu})")

    /** The first lowercase letters of a sentence, when no capital follows them at once. */
    private val LETTERS_AFTER_ENDER = Regex("([.!?…][)\"”»']*\\s+)(\\p{Ll}+)(?!\\p{Lu})")

    private fun tidy(text: String): String {
        var result = text
        result = LEADING_SEPARATORS.replace(result, "$1$2")
        result = SEPARATOR_AFTER_ENDER.replace(result, "$1 ")
        result = SEPARATOR_RUN.replace(result, "$1 ")
        result = SPACE_BEFORE_PUNCTUATION.replace(result, "$1")
        result = DANGLING_SEPARATORS.replace(result, "")
        result = SPACE_AFTER_LINE_BREAK.replace(result, "\n")
        result = SEVERAL_SPACES.replace(result, " ")
        result = FIRST_LETTERS.replace(result) { match ->
            match.groupValues[1] + match.groupValues[2].replaceFirstChar { it.uppercase(Locale.ROOT) }
        }
        result = LETTERS_AFTER_ENDER.replace(result) { match ->
            match.groupValues[1] + match.groupValues[2].replaceFirstChar { it.uppercase(Locale.ROOT) }
        }
        return result
    }

    // ------------------------------------------------------------------------------------------
    // The language
    // ------------------------------------------------------------------------------------------

    /**
     * Tells the language of a text by its short words.
     *
     * Every language is described by its words of function. A word that is in
     * the description of several languages ("a") counts for each of them, so
     * only a language that is alone at the top, with at least two of its words
     * in the text, is believed. Everything else is [LANGUAGE_UNKNOWN].
     */
    private fun detectLanguage(tokens: List<Token>): String {
        val scores = HashMap<String, Int>()
        for (token in tokens) {
            if (token.kind != Kind.WORD) continue
            val languages = MARKERS[token.text.lowercase(Locale.ROOT)] ?: continue
            for (language in languages) {
                scores[language] = (scores[language] ?: 0) + 1
            }
        }
        if (scores.isEmpty()) return LANGUAGE_UNKNOWN
        val best = scores.maxByOrNull { it.value } ?: return LANGUAGE_UNKNOWN
        val alone = scores.count { it.value == best.value } == 1
        return if (alone && best.value >= LANGUAGE_MIN_WORDS) best.key else LANGUAGE_UNKNOWN
    }

    private const val LANGUAGE_MIN_WORDS = 2

    /** The words of function of the languages the filter tells apart. */
    private val LANGUAGE_WORDS: Map<String, Set<String>> = mapOf(
        LANGUAGE_ENGLISH to setOf(
            "the", "a", "an", "i", "you", "it", "is", "that", "to", "and", "of", "in", "my", "we",
            "he", "she", "they", "this", "so", "but", "what", "just", "know", "like", "mean", "well",
            "was", "are", "be", "have", "has", "do", "don", "with", "for", "on", "not", "me", "your",
            "there", "here", "then", "if", "will", "can", "get", "got", "going", "about",
        ),
        "de" to setOf(
            "der", "die", "das", "und", "ich", "nicht", "ein", "eine", "mit", "für", "auf", "ist",
            "sind", "im", "um", "des", "dem", "den", "von", "zu", "bei", "wir", "sie", "er", "es",
            "auch", "sich", "wie", "als", "aus", "nach", "wird", "werden", "schon", "noch", "oder",
            "aber", "dann", "man", "wenn", "haben", "sehr", "immer", "über", "unter", "durch",
            "gegen", "ohne", "muss", "können", "machen",
        ),
        "nl" to setOf(
            "de", "het", "een", "en", "van", "ik", "niet", "dat", "die", "in", "is", "op", "te",
            "zijn", "met", "voor", "was", "je", "wij", "ze", "maar", "ook", "als", "dan", "nog",
            "wel", "hebben", "bij", "om", "uit", "naar", "tot", "over", "meer", "hoe", "wat",
        ),
        "pt" to setOf(
            "o", "a", "os", "as", "um", "uma", "não", "de", "que", "do", "da", "dos", "das", "em",
            "para", "com", "por", "é", "eu", "você", "ele", "ela", "isso", "este", "esta", "mas",
            "mais", "muito", "já", "foi", "ser", "ter", "seu", "sua", "no", "na", "ou", "como",
            "quando", "está", "não",
        ),
        "es" to setOf(
            "el", "la", "los", "las", "un", "una", "no", "de", "que", "y", "en", "por", "con",
            "para", "es", "yo", "tu", "él", "ella", "esto", "este", "esta", "pero", "más", "muy",
            "ya", "fue", "ser", "tener", "su", "sus", "al", "del", "o", "como", "cuando", "se",
            "lo", "ha", "han", "hay", "qué", "está", "conmigo",
        ),
        "fr" to setOf(
            "le", "la", "les", "un", "une", "de", "des", "et", "en", "est", "que", "qui", "ne",
            "pas", "je", "tu", "il", "elle", "nous", "vous", "ils", "ce", "cette", "pour", "dans",
            "sur", "avec", "mais", "plus", "très", "au", "aux", "du", "ou", "comme", "quand", "se",
            "son", "sa", "ses", "ont", "être", "fait", "avais",
        ),
        "it" to setOf(
            "il", "la", "lo", "gli", "le", "un", "uno", "una", "di", "e", "è", "che", "non", "io",
            "tu", "lui", "lei", "noi", "voi", "per", "con", "su", "nel", "nella", "ma", "più",
            "molto", "già", "essere", "fare", "questo", "questa", "come", "quando", "si", "ho",
            "hai", "ha", "del", "della", "dei", "delle", "o",
        ),
    )

    /** For every word of function, the languages it belongs to. */
    private val MARKERS: Map<String, Set<String>> = run {
        val markers = HashMap<String, MutableSet<String>>()
        for ((language, words) in LANGUAGE_WORDS) {
            for (word in words) {
                markers.getOrPut(word) { HashSet() }.add(language)
            }
        }
        markers
    }
}
