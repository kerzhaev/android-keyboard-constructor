/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.quality

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * The counters of one input language.
 *
 * The three counters are the three decisions that the user can take about a
 * suggestion that the keyboard offered:
 *
 * - [accepted]: the user TOOK the suggestion. The suggestion became the word that
 *   was typed. The user is happy with what the keyboard proposed.
 * - [rejected]: the user REFUSED the suggestion. The suggestion was offered and the
 *   user dismissed it without typing anything else, so the keyboard did not do what
 *   it proposed.
 * - [correctedByHand]: the user CORRECTED BY HAND. The suggestion was offered and
 *   the user typed another text instead of it, so the text of the user replaced the
 *   suggestion.
 *
 * @property language the code of the language, as it was given to the store.
 * @property accepted the number of the suggestions that the user took.
 * @property rejected the number of the suggestions that the user refused.
 * @property correctedByHand the number of the suggestions that the user replaced by
 *   a text that he typed himself.
 */
data class LanguageQualityCounters(
    val language: String,
    val accepted: Long = 0L,
    val rejected: Long = 0L,
    val correctedByHand: Long = 0L,
) {

    /** The number of the decisions of the user that the counters hold. */
    val total: Long get() = accepted + rejected + correctedByHand
}

/**
 * The totals of all the languages.
 *
 * The totals count EVERY decision of the user, including the decisions that are not
 * attributed to a language (see [QualityTotals.unattributed]).
 *
 * @property accepted the number of the suggestions that the user took.
 * @property rejected the number of the suggestions that the user refused.
 * @property correctedByHand the number of the suggestions that the user replaced by
 *   a text that he typed himself.
 * @property languages the number of the languages that the store keeps.
 * @property unattributed the number of the decisions that are not attributed to a
 *   language: an empty language code, or a language that arrives after the bound of
 *   the store is reached.
 */
data class QualityTotals(
    val accepted: Long = 0L,
    val rejected: Long = 0L,
    val correctedByHand: Long = 0L,
    val languages: Int = 0,
    val unattributed: Long = 0L,
) {

    /** The number of all the decisions of the user. */
    val total: Long get() = accepted + rejected + correctedByHand
}

/**
 * The whole picture of the quality of the suggestions: the counters of every language
 * and the totals.
 *
 * The report is a snapshot that is taken on the moment of the call: a counter is
 * always read completely, but the counters of two languages are not read at the very
 * same instant.
 *
 * @property languages the counters of every language, sorted by the code of the
 *   language.
 * @property totals the totals of all the languages.
 */
data class QualityReport(
    val languages: List<LanguageQualityCounters> = emptyList(),
    val totals: QualityTotals = QualityTotals(),
)

/**
 * The LOCAL counter of the quality of the suggestions.
 *
 * The store counts, for every input language, how many suggestions the user took,
 * how many he refused and how many he replaced by a text that he typed himself. The
 * counters live in the memory of the process: they are never written to a file and
 * they are never sent anywhere. There is no telemetry of any kind here.
 *
 * THE API. The suggestion path calls [recordAccepted], [recordRejected] or
 * [recordCorrected] with the code of the language of the suggestion. The screen of
 * the statistics reads the counters with [report], [totals] and [countersOf]. The
 * export is [exportJson], and it is called ONLY when the user asks for it.
 *
 * THREAD SAFETY. The suggestion path runs on a background dispatcher and the screen
 * reads the counters on the main thread, so the store is thread safe:
 *
 * - the map of the languages is a [ConcurrentHashMap];
 * - every counter is an [AtomicLong], so a reader always sees a complete counter and
 *   never a half written one;
 * - the admission of a NEW language (the only operation that changes the shape of
 *   the map) is serialized by a [ReentrantLock], so the bound of the store holds
 *   even when two threads record at the same moment.
 *
 * THE BOUND. The store keeps at most [maxLanguages] languages (64 by default). The
 * keyboard never has that many input languages at the same time, so the bound is
 * never reached in practice. When it IS reached, the decision is not stored as a new
 * language: it is counted as [QualityTotals.unattributed], so that no decision is
 * lost and the totals always agree with the sum of the counters of the languages.
 *
 * The store depends on nothing but the standard library of the JVM: it has no
 * Android class, no network class and no file class.
 */
class SuggestionQualityStore(
    private val maxLanguages: Int = DEFAULT_MAX_LANGUAGES,
) {

    /**
     * The counters of one language. The class is private: the store gives the data
     * as immutable [LanguageQualityCounters].
     */
    private class Counters {
        val accepted = AtomicLong(0L)
        val rejected = AtomicLong(0L)
        val correctedByHand = AtomicLong(0L)

        fun total(): Long = accepted.get() + rejected.get() + correctedByHand.get()
    }

    /** The lock of the admission of a new language. */
    private val admissionLock = ReentrantLock()

    /** The counters of the languages that the store keeps. */
    private val counters = ConcurrentHashMap<String, Counters>()

    /** The decisions that are not attributed to a language. */
    private val unattributed = Counters()

    /**
     * The user TOOK the suggestion of the language: the suggestion became the word
     * that was typed.
     */
    fun recordAccepted(language: String) {
        countersFor(language).accepted.incrementAndGet()
    }

    /**
     * The user REFUSED the suggestion of the language: the suggestion was offered and
     * the user dismissed it without typing anything else.
     */
    fun recordRejected(language: String) {
        countersFor(language).rejected.incrementAndGet()
    }

    /**
     * The user CORRECTED BY HAND the suggestion of the language: the suggestion was
     * offered and the user typed another text instead of it.
     */
    fun recordCorrected(language: String) {
        countersFor(language).correctedByHand.incrementAndGet()
    }

    /**
     * The counters of one language. A language that the store does not know yet has
     * the counters of zero.
     *
     * The call does not create the language: it only reads.
     */
    fun countersOf(language: String): LanguageQualityCounters {
        val key = language.trim()
        val counter = counters[key] ?: return LanguageQualityCounters(language = key)
        return LanguageQualityCounters(
            language = key,
            accepted = counter.accepted.get(),
            rejected = counter.rejected.get(),
            correctedByHand = counter.correctedByHand.get(),
        )
    }

    /**
     * The whole picture of the quality of the suggestions: the counters of every
     * language and the totals.
     */
    fun report(): QualityReport {
        val rows = counters.entries
            .map { entry ->
                LanguageQualityCounters(
                    language = entry.key,
                    accepted = entry.value.accepted.get(),
                    rejected = entry.value.rejected.get(),
                    correctedByHand = entry.value.correctedByHand.get(),
                )
            }
            .sortedBy { row -> row.language }

        val totals = QualityTotals(
            accepted = rows.sumOf { row -> row.accepted } + unattributed.accepted.get(),
            rejected = rows.sumOf { row -> row.rejected } + unattributed.rejected.get(),
            correctedByHand = rows.sumOf { row -> row.correctedByHand } + unattributed.correctedByHand.get(),
            languages = rows.size,
            unattributed = unattributed.total(),
        )
        return QualityReport(languages = rows, totals = totals)
    }

    /**
     * The totals of all the languages.
     */
    fun totals(): QualityTotals = report().totals

    /**
     * The export of the counters: a JSON string with the counters and the codes of
     * the languages, and NOTHING else.
     *
     * The export holds no text of the user, no word that he typed, no key and no
     * address: the store never receives any text at all, it only receives the code of
     * a language.
     *
     * The method does not send anything and it does not write any file: it only
     * returns a string. It is called ONLY when the user asks for the export.
     */
    fun exportJson(): String {
        val report = report()
        val out = StringBuilder()
        out.append("{\n")
        out.append("  \"version\": 1,\n")
        out.append("  \"totals\": {")
        out.append("\"accepted\": ").append(report.totals.accepted)
        out.append(", \"rejected\": ").append(report.totals.rejected)
        out.append(", \"correctedByHand\": ").append(report.totals.correctedByHand)
        out.append(", \"total\": ").append(report.totals.total)
        out.append(", \"languages\": ").append(report.totals.languages)
        out.append(", \"unattributed\": ").append(report.totals.unattributed)
        out.append("},\n")
        if (report.languages.isEmpty()) {
            out.append("  \"languages\": []\n")
        } else {
            out.append("  \"languages\": [\n")
            report.languages.forEachIndexed { index, row ->
                out.append("    {\"language\": ").append(jsonString(row.language))
                out.append(", \"accepted\": ").append(row.accepted)
                out.append(", \"rejected\": ").append(row.rejected)
                out.append(", \"correctedByHand\": ").append(row.correctedByHand)
                out.append(", \"total\": ").append(row.total)
                out.append("}")
                if (index < report.languages.size - 1) {
                    out.append(",")
                }
                out.append("\n")
            }
            out.append("  ]\n")
        }
        out.append("}")
        return out.toString()
    }

    /**
     * Forgets every counter. The tests use it, and the screen may offer it.
     */
    fun reset() {
        admissionLock.withLock {
            counters.clear()
            unattributed.accepted.set(0L)
            unattributed.rejected.set(0L)
            unattributed.correctedByHand.set(0L)
        }
    }

    /**
     * The counters of the language, or the bucket of the decisions that are not
     * attributed to a language.
     *
     * An empty language code is not a language: the decision goes to the bucket of
     * the unattributed decisions. A language that arrives after the bound of the store
     * is reached goes to the same bucket.
     */
    private fun countersFor(language: String): Counters {
        val key = language.trim()
        if (key.isEmpty()) {
            return unattributed
        }
        counters[key]?.let { return it }
        admissionLock.withLock {
            counters[key]?.let { return it }
            if (counters.size >= maxLanguages) {
                return unattributed
            }
            val created = Counters()
            counters[key] = created
            return created
        }
    }

    companion object {

        /**
         * The default number of the languages that the store keeps.
         */
        const val DEFAULT_MAX_LANGUAGES: Int = 64

        /**
         * The store of the process: the integration layer records into it and the
         * screen of the statistics reads it.
         */
        val instance: SuggestionQualityStore = SuggestionQualityStore()
    }
}

/**
 * The recorder of the quality of the suggestions: the bridge between the input
 * logic of the keyboard and the [SuggestionQualityStore].
 *
 * The recorder holds the DECISIONS of the user and feeds the counter of the
 * language of the request. It is the only writer of the store in the product:
 * the input logic of the keyboard tells it what the user did, and nothing else.
 *
 * ## THE THREE DECISIONS
 *
 * - [recordAccepted]: the user TOOK a suggestion of the keyboard from the strip:
 *   the suggestion became the word that was typed.
 * - [recordRejectedIfNotOffered]: the user typed a word of his own and the
 *   keyboard offered other words: the suggestions of the keyboard were refused.
 * - [recordCorrected]: the user CHANGED a word that the keyboard had corrected
 *   by itself.
 *
 * ## THE SAFETY
 *
 * The recorder NEVER throws: a failure of the counting must never reach the
 * input path of the keyboard. It does no I/O, it takes no lock that can block
 * and it never waits. The words of the user are only read to take the decision:
 * the store receives the code of a language and nothing else.
 */
class SuggestionQualityRecorder(
    private val store: SuggestionQualityStore?,
) {

    /**
     * The user TOOK a suggestion of the keyboard from the strip.
     *
     * @param language the code of the language of the request.
     */
    fun recordAccepted(language: String) {
        record { it.recordAccepted(language) }
    }

    /**
     * The user REFUSED the suggestions of the keyboard: he typed a word that the
     * keyboard did not offer.
     *
     * The decision is taken here, so that the input logic of the keyboard does
     * not have to repeat it: the word of the user is compared with the words
     * that the keyboard offered on the strip.
     *
     * @param language the code of the language of the request.
     * @param typedWord the word that the user typed.
     * @param offeredWords the words that the keyboard offered on the strip.
     */
    fun recordRejectedIfNotOffered(language: String, typedWord: String, offeredWords: List<String>) {
        // The keyboard offered nothing: there is no suggestion to refuse.
        if (offeredWords.isEmpty()) return
        // The word of the user was one of the words that the keyboard offered:
        // he typed the word that the keyboard proposed, he refused nothing. The case
        // is ignored, because the keyboard capitalizes the words that it offers.
        if (offeredWords.any { it.equals(typedWord, ignoreCase = true) }) return
        recordRejected(language)
    }

    /**
     * The user REFUSED the suggestions of the keyboard.
     *
     * @param language the code of the language of the request.
     */
    fun recordRejected(language: String) {
        record { it.recordRejected(language) }
    }

    /**
     * The user CORRECTED BY HAND a word that the keyboard had corrected by itself.
     *
     * @param language the code of the language of the request.
     */
    fun recordCorrected(language: String) {
        record { it.recordCorrected(language) }
    }

    /**
     * The counting of the quality: it never throws and it never blocks.
     */
    private inline fun record(action: (SuggestionQualityStore) -> Unit) {
        val target = store ?: return
        try {
            action(target)
        } catch (t: Throwable) {
            // A failure of the counting never reaches the input path of the keyboard.
        }
    }

    companion object {

        /**
         * The recorder that counts nothing: the counting of the quality is off.
         */
        @JvmStatic
        fun disabled(): SuggestionQualityRecorder = DISABLED

        private val DISABLED = SuggestionQualityRecorder(null)
    }
}

/**
 * The JSON of a string: the quotes, the backslash and the control characters are
 * escaped, so that the export of the store is always a valid JSON.
 */
private fun jsonString(value: String): String {
    val out = StringBuilder(value.length + 2)
    out.append('"')
    for (character in value) {
        when (character) {
            '"' -> out.append("\\\"")
            '\\' -> out.append("\\\\")
            '\n' -> out.append("\\n")
            '\r' -> out.append("\\r")
            '\t' -> out.append("\\t")
            else -> {
                if (character < ' ') {
                    out.append("\\u")
                    val hex = Integer.toHexString(character.code)
                    repeat(4 - hex.length) { out.append('0') }
                    out.append(hex)
                } else {
                    out.append(character)
                }
            }
        }
    }
    out.append('"')
    return out.toString()
}
