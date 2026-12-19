/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.provider

/**
 * One entry of the journal of the requests to the provider.
 *
 * The entry describes the request and its outcome. The content of the request and the content
 * of the answer are only there when the option "write the content" is on, they are cut when
 * they are too long, and the entry says which one of them was cut. They never carry the API
 * key: the key only travels in the `Authorization` header of the request and the journal
 * never sees that header.
 *
 * The class is a plain Kotlin data class: it has no Android dependency, so the journal can be
 * exercised by a unit test on a plain JVM.
 */
data class ProviderRequestLogEntry(
    /**
     * The wall clock time of the request, in milliseconds since the epoch.
     *
     * It is the moment the request started, not the moment it ended.
     */
    val timestampMs: Long,
    /** The id of the provider type, for example `openai_compatible` or `ollama`. */
    val provider: String,
    /** The model that was asked for. */
    val model: String,
    /** The number of words that were sent; zero when nothing was sent. */
    val requestWords: Int,
    /** The number of characters that were sent; zero when nothing was sent. */
    val requestChars: Int,
    /** The HTTP status code of the answer, or null when no answer came. */
    val httpStatus: Int?,
    /**
     * The reason of the outcome.
     *
     * It is `ok` when the request succeeded, otherwise the reason of the refusal or of the
     * failure: `off`, `disabled`, `offline`, `config`, `insecure`, `no-context`,
     * `timeout`, `http`, `error` or `cancelled`.
     */
    val reason: String,
    /** The content of the request; only there when the option "write the content" is on. */
    val requestContent: String? = null,
    /** The content of the answer; only there when the option "write the content" is on. */
    val responseContent: String? = null,
    /**
     * Whether the content of the request was cut by the journal.
     *
     * It is true when the journal kept only a part of the content: the whole content cut
     * to [ProviderRequestLog.MAX_CONTENT_CHARS], or only the beginning of it, cut to
     * [ProviderRequestLog.CONTENT_PREFIX_CHARS]. The screen shows the mark, so that a
     * cut text is never shown as a whole text.
     */
    val requestContentTruncated: Boolean = false,
    /**
     * Whether the content of the answer was cut by the journal.
     *
     * It is the mark of the content of the answer, exactly like [requestContentTruncated]
     * is the mark of the content of the request.
     */
    val responseContentTruncated: Boolean = false,
)

/**
 * The journal of the requests to the provider.
 *
 * The journal lives in the memory of the process: nothing is written to a file, so the journal
 * is empty again when the application is restarted. It is a bounded ring buffer: when the limit
 * is reached the oldest entries fall out.
 *
 * The rules of the journal:
 *  - the content of the request and the content of the answer are NOT written by default: the
 *    caller tells the journal whether they may be written (the value of the option of the
 *    settings, read with the request), and the journal drops the content of an entry when
 *    they may not;
 *  - when the content is written, it is kept as it is, cut to [MAX_CONTENT_CHARS] (4000
 *    characters), or, when the caller asks for the beginning only, cut to
 *    [CONTENT_PREFIX_CHARS] (200 characters). The cut is marked in the entry, so that the
 *    screen never shows a cut text as a whole text;
 *  - the options of the settings decide in exactly ONE place: the arguments `writeContent`
 *    and `prefixOnly` of [record]. The engine reads the options with the snapshot of the
 *    request and hands them over there. The journal holds no copy of them, so there is no
 *    second value that could decide otherwise;
 *  - the API key never reaches the journal: the object has no field for it, the engine never
 *    gives it, and the helper [redact] removes the key from a content before it is stored.
 *    The redaction happens in the engine, BEFORE the content reaches the journal, therefore
 *    the cut of the beginning can never keep a secret;
 *  - the journal never breaks the suggestion: every failure of the journal is swallowed.
 *
 * The object has no Android dependency, so a unit test on a plain JVM can exercise it.
 */
object ProviderRequestLog {

    /** The number of entries the journal keeps by default. */
    const val DEFAULT_CAPACITY: Int = 100

    /** The number of characters of a content that are kept in one entry. */
    const val MAX_CONTENT_CHARS: Int = 4000

    /**
     * The number of characters of the BEGINNING of a content that are kept in one entry
     * when the option "keep only the beginning" is on.
     */
    const val CONTENT_PREFIX_CHARS: Int = 200

    /** The text that replaces a secret in a content. */
    const val REDACTED: String = "[redacted]"

    /** The request succeeded. */
    const val REASON_OK: String = "ok"

    /** The provider type is `off` or unknown: no request was sent. */
    const val REASON_OFF: String = "off"

    /** The provider is disabled: no request was sent. */
    const val REASON_DISABLED: String = "disabled"

    /** The keyboard works offline: no request was sent. */
    const val REASON_OFFLINE: String = "offline"

    /** The configuration is incomplete: no request was sent. */
    const val REASON_CONFIG: String = "config"

    /** The request would have travelled in clear text: no request was sent. */
    const val REASON_INSECURE: String = "insecure"

    /** There was no context to send: no request was sent. */
    const val REASON_NO_CONTEXT: String = "no-context"

    /** The provider did not answer in time. */
    const val REASON_TIMEOUT: String = "timeout"

    /** The provider answered with a status code outside of the 2xx range. */
    const val REASON_HTTP: String = "http"

    /** The request failed or the answer could not be understood. */
    const val REASON_ERROR: String = "error"

    /** The caller went away before the answer came. */
    const val REASON_CANCELLED: String = "cancelled"

    /**
     * The number of entries the journal keeps.
     *
     * When the limit is reached the oldest entry falls out. The entries that are already there
     * are kept, the oldest ones first.
     */
    var capacity: Int = DEFAULT_CAPACITY
        set(value) {
            val bounded = value.coerceAtLeast(1)
            synchronized(lock) {
                if (bounded == field) return@synchronized
                val kept = snapshotLocked()
                field = bounded
                buffer = arrayOfNulls(bounded)
                oldest = 0
                count = 0
                for (entry in kept) {
                    appendLocked(entry)
                }
            }
        }

    /** The lock of the buffer: the engine writes, the screen reads. */
    private val lock = Any()

    /** The ring buffer of the entries; the slot of an entry is released when it falls out. */
    private var buffer: Array<ProviderRequestLogEntry?> = arrayOfNulls(DEFAULT_CAPACITY)

    /** The index of the oldest entry in the buffer. */
    private var oldest: Int = 0

    /** The number of entries in the buffer; it never exceeds the capacity. */
    private var count: Int = 0

    /**
     * Records one entry.
     *
     * The parameter `writeContent` is the value of the option "write the content" of the
     * request that is recorded: it comes from the setting `ai_provider_log_write_content`,
     * read with the snapshot of the request, so it survives a restart of the application.
     * The content of the entry is dropped when it is off: the journal never keeps the
     * content of a request by accident. The oldest entry falls out when the journal is full.
     *
     * The parameter `prefixOnly` is the value of the option "keep only the beginning" of the
     * request that is recorded: it comes from the setting
     * `ai_provider_log_content_prefix_only`, read with the same snapshot of the request.
     * When it is on, the journal keeps only the first [CONTENT_PREFIX_CHARS] characters of
     * the content of the request and of the content of the answer; when it is off, the
     * journal keeps the whole content, cut to [MAX_CONTENT_CHARS].
     *
     * The content that arrives here is ALREADY redacted: the engine removes the key before
     * it hands the content over, therefore the cut of the beginning can never keep a secret.
     *
     * This is the only place where the options decide: the journal keeps no copy of them.
     *
     * The function never throws: a failure of the journal must not break the suggestion.
     */
    fun record(
        entry: ProviderRequestLogEntry,
        writeContent: Boolean = false,
        prefixOnly: Boolean = false,
    ) {
        try {
            val stored = if (writeContent) entry.cut(prefixOnly) else entry.withoutContent()
            synchronized(lock) {
                appendLocked(stored)
            }
        } catch (_: Throwable) {
            // The journal is a diagnostic: it never breaks the suggestion.
        }
    }

    /**
     * The entries of the journal, the oldest one first.
     */
    fun entries(): List<ProviderRequestLogEntry> = synchronized(lock) { snapshotLocked() }

    /** The number of entries in the journal. */
    fun size(): Int = synchronized(lock) { count }

    /** Erases the journal: it is empty again. */
    fun erase() {
        synchronized(lock) {
            buffer = arrayOfNulls(buffer.size)
            oldest = 0
            count = 0
        }
    }

    /**
     * Removes [secret] and any bearer token from [text].
     *
     * The function is pure: the journal never keeps a secret, not even for a moment. The engine
     * calls it on the content of a request and on the content of an answer before it hands them
     * over, so that the key of the provider cannot reach the journal.
     *
     * The bearer token is removed in both spellings, `Bearer <token>` and `bearer: <token>`:
     * a server may echo the header it received in either way. An ordinary text that only
     * mentions a bearer ("bearer of bad news") is kept as it is.
     */
    fun redact(text: String?, secret: String): String? {
        if (text == null) return null
        var result = text
        if (secret.isNotBlank()) {
            result = result.replace(secret, REDACTED)
        }
        return BEARER_TOKEN.replace(result) { match ->
            // The token is only a token when it looks like a credential: an ordinary word
            // that follows the word "bearer" is not a secret and is kept.
            if (isCredential(match.groupValues[1])) REDACTED else match.value
        }
    }

    /**
     * Appends an entry to the buffer; the oldest entry falls out when the buffer is full.
     *
     * The lock must be held by the caller.
     */
    private fun appendLocked(entry: ProviderRequestLogEntry) {
        val index = (oldest + count) % buffer.size
        buffer[index] = entry
        if (count < buffer.size) {
            count++
        } else {
            // The buffer is full: the oldest entry falls out.
            oldest = (oldest + 1) % buffer.size
        }
    }

    /**
     * The entries of the buffer, the oldest one first.
     *
     * The lock must be held by the caller.
     */
    private fun snapshotLocked(): List<ProviderRequestLogEntry> {
        val result = ArrayList<ProviderRequestLogEntry>(count)
        for (offset in 0 until count) {
            buffer[(oldest + offset) % buffer.size]?.let { entry -> result.add(entry) }
        }
        return result
    }

    /** The entry without its content: the journal never stores a content by default. */
    private fun ProviderRequestLogEntry.withoutContent(): ProviderRequestLogEntry = copy(
        requestContent = null,
        responseContent = null,
        requestContentTruncated = false,
        responseContentTruncated = false,
    )

    /**
     * The entry with its content cut, and with the mark of the cut.
     *
     * The content of the request and the content of the answer are cut one by one, and
     * each one of them is marked when it was really cut: the screen shows the mark, so
     * that a cut text is never shown as a whole text.
     *
     * The limit is [CONTENT_PREFIX_CHARS] when the caller asks for the beginning only, and
     * [MAX_CONTENT_CHARS] otherwise.
     */
    private fun ProviderRequestLogEntry.cut(prefixOnly: Boolean): ProviderRequestLogEntry {
        val limit = if (prefixOnly) CONTENT_PREFIX_CHARS else MAX_CONTENT_CHARS
        val request = requestContent
        val response = responseContent
        return copy(
            requestContent = request?.take(limit),
            responseContent = response?.take(limit),
            requestContentTruncated = request != null && request.length > limit,
            responseContentTruncated = response != null && response.length > limit,
        )
    }

    /**
     * A bearer token, in both spellings: `Bearer <token>` and `bearer: <token>`.
     *
     * The colon is optional: a server may echo the header it received in either way.
     */
    private val BEARER_TOKEN = Regex("(?i)bearer\\s*:?\\s*([^\\s\"',;}]+)")

    /**
     * True when [token] looks like a credential and not like an ordinary word.
     *
     * A bearer token is an opaque string: it holds a digit, a dash or an underscore, or it
     * is long. A short token of letters only cannot be told from an ordinary word by those
     * signs, so the list of the ordinary words of a sentence decides: everything that
     * follows the word "bearer" and is not an ordinary word is a token and it is hidden.
     * The cost of hiding one word of the journal is much lower than the cost of keeping
     * a secret in it.
     */
    private fun isCredential(token: String): Boolean {
        val clean = token.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}', '"', '\'')
        if (clean.isEmpty()) return false
        if (clean.any { character -> character.isDigit() }) return true
        if (clean.contains('-') || clean.contains('_')) return true
        if (clean.length >= LONG_TOKEN_CHARS) return true
        return clean.lowercase() !in ORDINARY_WORDS
    }

    /** The length from which a token is long enough to be a credential. */
    private const val LONG_TOKEN_CHARS: Int = 24

    /**
     * The ordinary words of a sentence.
     *
     * A word of this list that follows the word "bearer" is not a credential: it is the
     * English of a sentence ("bearer of bad news"). Every other word that follows it is
     * a token, and it is hidden.
     */
    private val ORDINARY_WORDS: Set<String> = setOf(
        "a", "an", "and", "any", "are", "as", "at", "be", "been", "but", "by",
        "can", "did", "do", "does", "for", "from", "had", "has", "have", "he",
        "her", "his", "i", "if", "in", "into", "is", "it", "its", "may", "might",
        "must", "my", "no", "not", "of", "on", "or", "our", "she", "should", "so",
        "some", "such", "than", "that", "the", "their", "them", "then", "there",
        "these", "they", "this", "those", "to", "was", "we", "were", "what", "when",
        "which", "who", "will", "with", "would", "you", "your",
    )
}
