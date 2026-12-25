/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.voicepostprocess

/**
 * The sanity guard that judges the answer of a language model BEFORE the answer
 * replaces the text the user dictated.
 *
 * The post-processing promises one thing above everything else: the dictated text
 * is never lost. A model that answers instead of editing, that cuts the message,
 * that wraps the text into a commentary or that returns nothing must never have
 * its answer typed into the editor. The guard compares the answer with the raw
 * text and refuses the answer when the answer cannot be the same text, corrected:
 *
 *  - an empty or blank answer is refused;
 *  - an answer that grew to more than `1.6 x raw + 30` characters is refused: the
 *    model started to talk about the text instead of editing it;
 *  - an answer that fell below `25 %` of the raw text is refused when the raw text
 *    is longer than `40` characters: the model cut the message;
 *  - an answer that lost a paragraph break of the raw text is refused (the remote
 *    engine splits an answer into variants on a blank line);
 *  - the accidental wrapping of a model is removed before the checks: a fence of
 *    code, a pair of quotes around the whole answer, a prefix like
 *    "Исправленный текст:" or "Here is the corrected text:".
 *
 * The thresholds are integers on purpose: `5 * answer > 8 * raw + 150` is the same
 * comparison as `answer > 1.6 * raw + 30`, without a rounding at the boundary.
 *
 * The guard is a pure function of two strings: it has no Android dependency and it
 * runs on a plain JVM.
 */
object VoicePostProcessSanitizer {

    /** What the guard decided about an answer. */
    sealed class Verdict {

        /** The answer may replace the dictated text; [text] is the answer without its wrapping. */
        data class Accepted(val text: String) : Verdict()

        /** The answer must not replace the dictated text; [reason] says why. */
        data class Rejected(val reason: String) : Verdict()
    }

    /** The answer is empty, or it held nothing but a prefix or a pair of quotes. */
    const val REASON_EMPTY: String = "empty_answer"

    /** The answer is longer than `1.6 x raw + 30` characters. */
    const val REASON_GROWN: String = "answer_grown"

    /** The answer is shorter than `25 %` of a raw text that is longer than `40` characters. */
    const val REASON_TRUNCATED: String = "answer_truncated"

    /** The answer lost a paragraph break that the raw text had. */
    const val REASON_PARAGRAPHS_LOST: String = "paragraphs_lost"

    /** The characters an answer may grow beyond the factor. */
    const val GROWTH_SLACK_CHARS: Int = 30

    /** The raw texts shorter than this may shrink freely: a short phrase has no length to lose. */
    const val SHRINK_MIN_RAW_LENGTH: Int = 40

    /** The numerator of the growth factor `1.6 = 8 / 5`. */
    const val GROWTH_NUMERATOR: Int = 8

    /** The denominator of the growth factor `1.6 = 8 / 5`. */
    const val GROWTH_DENOMINATOR: Int = 5

    /** The least fraction of the raw text an answer keeps: `1 / SHRINK_DENOMINATOR`. */
    const val SHRINK_DENOMINATOR: Int = 4

    /** A blank line: the separator of two paragraphs. */
    private val PARAGRAPH_BREAK = Regex("\r?\n[ \t]*\r?\n")

    /**
     * The prefix of a commentary, in Russian or in English, with an optional
     * interjection and an optional "вот" / "here is" in front of it.
     */
    private val COMMENTARY_PREFIX = Regex(
        "^(?:(?:конечно|хорошо|пожалуйста|sure|okay|ok|certainly|of\\s+course)[!,.]?\\s*)?" +
            "(?:(?:вот|here(?:'s|\\s+is)|this\\s+is)\\s+)?" +
            "(?:(?:исправленн|отредактированн|очищенн|готов)ый\\s+(?:(?:вариант|версия)\\s+)?текст(?:а)?" +
            "|текст\\s+(?:после\\s+)?(?:исправления|редактирования|очистки)" +
            "|(?:the\\s+)?(?:corrected|edited|fixed|cleaned(?:\\s+up)?|improved|revised)\\s+(?:text|version)?)" +
            "\\s*:\\s*",
        RegexOption.IGNORE_CASE,
    )

    /** The language tags a fence of code may carry on its opening line. */
    private val FENCE_TAGS = setOf("text", "txt", "plain", "markdown", "md", "ru", "en", "none")

    /** The pairs of quotes a model wraps an answer into. */
    private val QUOTE_PAIRS = listOf(
        '"' to '"',
        '\u201C' to '\u201D', // “ ”
        '\u00AB' to '\u00BB', // « »
        '\u201E' to '\u201C', // „ “
    )

    /**
     * Judges the answer of a model against the raw text it was given.
     *
     * @param rawText the text the user dictated, exactly as the recognition gave it
     * @param answer the text the model returned
     * @return [Verdict.Accepted] with the answer without its wrapping, or
     *         [Verdict.Rejected] with the reason. The call throws nothing.
     */
    fun judge(rawText: String, answer: String): Verdict {
        val rawLength = rawText.length
        val text = try {
            stripWrappers(answer)
        } catch (t: Throwable) {
            answer.trim()
        }
        if (text.isBlank()) return Verdict.Rejected(REASON_EMPTY)

        val length = text.length
        // The same comparison as "length > rawLength * 1.6 + 30".
        if (length * GROWTH_DENOMINATOR > rawLength * GROWTH_NUMERATOR + GROWTH_SLACK_CHARS * GROWTH_DENOMINATOR) {
            return Verdict.Rejected(REASON_GROWN)
        }
        // The same comparison as "rawLength > 40 && length < rawLength * 0.25".
        if (rawLength > SHRINK_MIN_RAW_LENGTH && length * SHRINK_DENOMINATOR < rawLength) {
            return Verdict.Rejected(REASON_TRUNCATED)
        }
        if (paragraphBreaks(text) < paragraphBreaks(rawText)) {
            return Verdict.Rejected(REASON_PARAGRAPHS_LOST)
        }
        return Verdict.Accepted(text)
    }

    /**
     * Removes the accidental wrapping of an answer: a fence of code, a pair of
     * quotes around the whole text, a prefix of a commentary.
     *
     * The removal is repeated, because a model may nest them ("Вот исправленный
     * текст: "...""). An answer that carries no wrapping comes back trimmed only.
     */
    fun stripWrappers(answer: String): String {
        var text = answer.trim()
        repeat(MAX_UNWRAPS) {
            val unwrapped = stripCodeFence(text) ?: stripQuotes(text) ?: stripCommentaryPrefix(text)
            if (unwrapped == null) return text
            text = unwrapped.trim()
        }
        return text
    }

    /**
     * The number of paragraph breaks of a text.
     *
     * A break is a blank line. Two breaks in a row count once: the sequence of
     * the regular expression does not overlap.
     */
    fun paragraphBreaks(text: String): Int = PARAGRAPH_BREAK.findAll(text).count()

    /**
     * Removes a fence of code: three back ticks, an optional tag of a language,
     * the text, three back ticks.
     */
    private fun stripCodeFence(text: String): String? {
        if (!text.startsWith(FENCE) || !text.endsWith(FENCE) || text.length < 2 * FENCE.length) {
            return null
        }
        var body = text.substring(FENCE.length, text.length - FENCE.length)
        if (body.startsWith("\n") || body.startsWith("\r\n")) {
            // The content starts on the next line: nothing precedes it.
            return body.trim()
        }
        val lineEnd = body.indexOf('\n')
        if (lineEnd < 0) return body.trim()
        val firstLine = body.substring(0, lineEnd).trim()
        if (firstLine.lowercase() in FENCE_TAGS) {
            body = body.substring(lineEnd + 1)
        }
        return body.trim()
    }

    /**
     * Removes a pair of quotes that wraps the WHOLE answer.
     *
     * The closing quote must not occur inside the text: `"Привет", сказал он
     * "мир"` starts and ends with a quote, but the quotes belong to the text.
     */
    private fun stripQuotes(text: String): String? {
        if (text.length < 2) return null
        for ((opening, closing) in QUOTE_PAIRS) {
            if (text[0] == opening && text[text.length - 1] == closing) {
                val inner = text.substring(1, text.length - 1)
                if (closing !in inner) return inner
            }
        }
        return null
    }

    /** Removes a prefix of a commentary that stands at the very start of the answer. */
    private fun stripCommentaryPrefix(text: String): String? {
        val match = COMMENTARY_PREFIX.find(text) ?: return null
        return text.substring(match.range.last + 1)
    }

    private const val FENCE: String = "```"

    /** The most wrappers that are removed: a model that nests more is not understood. */
    private const val MAX_UNWRAPS: Int = 4
}
