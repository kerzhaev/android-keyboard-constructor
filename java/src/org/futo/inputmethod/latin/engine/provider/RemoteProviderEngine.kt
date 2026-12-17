/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.provider

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.futo.inputmethod.latin.NgramContext
import org.futo.inputmethod.latin.engine.CandidateSource
import org.futo.inputmethod.latin.engine.ProviderType
import org.futo.inputmethod.latin.engine.SuggestEngine
import org.futo.inputmethod.latin.engine.SuggestRequest
import org.futo.inputmethod.latin.engine.SuggestionCandidate
import org.futo.inputmethod.latin.network.NetworkPolicy
import org.futo.inputmethod.latin.network.NetworkSwitch
import org.futo.inputmethod.latin.network.OfflineGuard
import org.futo.inputmethod.latin.network.OfflineOnlyNetworkPolicy

/**
 * Network suggestion engine.
 *
 * It talks to an OpenAI-compatible chat-completions endpoint (Ollama, vLLM, llama.cpp server or
 * any other compatible server) and turns the answer into remote candidates.
 *
 * Rules implemented here:
 *  - the provider type must be a supported one: the default type `off` disables the provider
 *    whatever the `enabled` flag says, so that no context leaves the device by accident;
 *  - only the last `ai_provider_max_context_tokens` words of the n-gram context are sent;
 *  - the API key only travels in the `Authorization` header of the user provided URL;
 *  - plain HTTP is only allowed towards a loopback server, the key never travels unencrypted;
 *  - the effective deadline is `min(deadline of the caller, configured timeout)` and it is
 *    held in time: the blocking transport call is interruptible;
 *  - a disabled provider, offline-only mode, a timeout or any failure degrade to an empty list,
 *    but the cancellation of the caller is kept and propagated.
 */
class RemoteProviderEngine(
    private val settingsSource: ProviderSettingsSource,
    private val transport: ProviderHttpTransport = ProviderHttpClient.defaultTransport,
    private val logger: ProviderLogger = AndroidProviderLogger,
    /**
     * The policy that decides whether a request may leave the device.
     *
     * It is null by default: the policy then follows the `offline_only` switch of the
     * settings source, which is the master switch of the application. The engine itself
     * never decides that a request is forbidden, it asks the policy.
     */
    private val networkPolicy: NetworkPolicy? = null,
) : SuggestEngine {

    override val id: String = ID

    override val requiresNetwork: Boolean = true

    override suspend fun suggest(request: SuggestRequest): List<SuggestionCandidate> {
        // The state of this request: it is turned into exactly one entry of the journal of the
        // provider requests when the request ends, whatever its outcome.
        val state = ProviderRequestState()
        state.timestampMs = System.currentTimeMillis()
        return try {
            withContext(Dispatchers.IO) {
                requestSuggestions(request, state)
            }
        } catch (e: ProviderTimeoutException) {
            logger.log("remote provider: the request timed out (${e.timeoutMs}ms)")
            state.reasonIfUnknown(ProviderRequestLog.REASON_TIMEOUT)
            emptyList()
        } catch (e: TimeoutCancellationException) {
            logger.log("remote provider: the request timed out")
            state.reasonIfUnknown(ProviderRequestLog.REASON_TIMEOUT)
            emptyList()
        } catch (e: CancellationException) {
            // The caller went away: this is not a provider failure, keep the cancellation.
            state.reasonIfUnknown(ProviderRequestLog.REASON_CANCELLED)
            throw e
        } catch (e: ProviderResponseTooLargeException) {
            logger.log("remote provider: the answer was too large")
            state.reasonIfUnknown(ProviderRequestLog.REASON_ERROR)
            emptyList()
        } catch (e: Exception) {
            // Errors (OutOfMemory, StackOverflow) are not swallowed on purpose.
            logger.log("remote provider: the request failed (${e.javaClass.simpleName})")
            state.reasonIfUnknown(ProviderRequestLog.REASON_ERROR)
            emptyList()
        } finally {
            // One entry per request: the refusals, the failures and the answers alike.
            ProviderRequestLog.record(state.toEntry())
        }
    }

    private suspend fun requestSuggestions(
        request: SuggestRequest,
        state: ProviderRequestState,
    ): List<SuggestionCandidate> {
        val config = settingsSource.read()
        state.provider = config.type
        state.model = config.model
        // The state of the master switch is published for the whole process: the other
        // network paths of the application (the model package download, the upstream
        // network stack) have no settings source and refuse their requests on this state.
        NetworkSwitch.setOfflineOnly(config.offlineOnly)
        // The type is checked first: "off" (the default) and any unknown type disable the
        // provider whatever the "enabled" flag says, so that no context leaves the device.
        if (ProviderType.from(config.type) !in SUPPORTED_PROVIDER_TYPES) {
            logger.log("remote provider: the provider type is off or unknown, no request is sent")
            state.reason = ProviderRequestLog.REASON_OFF
            return emptyList()
        }
        if (!config.enabled) {
            // Disabled provider: no network access at all.
            state.reason = ProviderRequestLog.REASON_DISABLED
            return emptyList()
        }
        if (!OfflineGuard.isAllowed(policyFor(config))) {
            // The master switch is on: the request is refused before the transport is
            // called, so nothing leaves the device.
            logger.log("remote provider: the keyboard works offline, no request is sent")
            state.reason = ProviderRequestLog.REASON_OFFLINE
            return emptyList()
        }
        if (config.baseUrl.isBlank() || config.model.isBlank()) {
            logger.log("remote provider: the configuration is incomplete")
            state.reason = ProviderRequestLog.REASON_CONFIG
            return emptyList()
        }
        val url = buildUrl(config.baseUrl)
        if (!isTransportAllowed(url)) {
            // Plain HTTP is only allowed towards a local server: the API key would travel in
            // clear text. The message carries neither the key nor the URL.
            logger.log("remote provider: plain HTTP is only allowed for a local server, no request is sent")
            state.reason = ProviderRequestLog.REASON_INSECURE
            return emptyList()
        }
        val timeoutMs = effectiveTimeoutMs(request.deadlineMs, config.timeoutMs)
        val words = contextWords(request.ngramContext, config.maxContextTokens)
        if (words.isEmpty()) {
            logger.log("remote provider: no context to send")
            state.reason = ProviderRequestLog.REASON_NO_CONTEXT
            return emptyList()
        }
        val requestText = words.joinToString(" ")
        state.requestWords = words.size
        state.requestChars = requestText.length
        // The content is only prepared when the option of the journal is on, and the API key is
        // removed from it: the key never reaches the journal.
        state.requestContent = if (ProviderRequestLog.writeContent) {
            ProviderRequestLog.redact(requestText, config.apiKey)
        } else {
            null
        }
        val httpRequest = ProviderHttpRequest(
            url = url,
            method = "POST",
            headers = buildHeaders(config.apiKey),
            body = ProviderJson.buildChatCompletionBody(config.model, requestText),
            timeoutMs = timeoutMs,
        )
        val startedAt = System.nanoTime()
        val response = try {
            withTimeout(timeoutMs.toLong()) {
                // The transport is blocking: runInterruptible lets the cancellation of the
                // caller interrupt the network read instead of waiting for it.
                runInterruptible { transport.execute(httpRequest) }
            }
        } catch (e: TimeoutCancellationException) {
            throw ProviderTimeoutException(timeoutMs)
        } catch (e: CancellationException) {
            // The caller went away: this is not a provider failure, keep the cancellation.
            throw e
        } catch (e: ProviderException) {
            throw e
        } catch (e: IOException) {
            throw ProviderTransportException(e)
        } catch (e: Exception) {
            if (elapsedMs(startedAt) >= timeoutMs) {
                throw ProviderTimeoutException(timeoutMs)
            }
            throw ProviderTransportException(e)
        }
        if (elapsedMs(startedAt) >= timeoutMs) {
            // Second line of defence: the transport ignored the deadline.
            throw ProviderTimeoutException(timeoutMs)
        }
        state.httpStatus = response.statusCode
        state.responseContent = if (ProviderRequestLog.writeContent) {
            ProviderRequestLog.redact(response.body, config.apiKey)
        } else {
            null
        }
        if (!response.isSuccessful) {
            state.reason = ProviderRequestLog.REASON_HTTP
            throw ProviderHttpException(response.statusCode)
        }
        val content = ProviderJson.parseChatCompletionContent(response.body)
            ?: throw ProviderResponseException()
        // The answer of the model is kept instead of the raw body when it could be read.
        state.responseContent = if (ProviderRequestLog.writeContent) {
            ProviderRequestLog.redact(content, config.apiKey)
        } else {
            null
        }
        state.reason = ProviderRequestLog.REASON_OK
        return toCandidates(content, request.limit)
    }

    /**
     * The policy that decides whether the request may leave the device.
     *
     * The injected policy wins. Without one the policy follows the `offline_only` switch
     * of the settings, read with the snapshot of this request.
     */
    private fun policyFor(config: ProviderConfig): NetworkPolicy =
        networkPolicy ?: OfflineOnlyNetworkPolicy { config.offlineOnly }

    /**
     * The effective deadline of the request, in milliseconds.
     *
     * The deadline of the caller wins over the configured timeout, and a deadline of zero
     * means that the caller did not impose one.
     */
    private fun effectiveTimeoutMs(deadlineMs: Long, timeoutMs: Int): Int {
        val configured = timeoutMs.coerceAtLeast(MIN_TIMEOUT_MS)
        if (deadlineMs <= 0L) return configured
        val bounded = minOf(deadlineMs, configured.toLong())
        return bounded.coerceAtLeast(MIN_TIMEOUT_MS.toLong()).toInt()
    }

    /**
     * The time elapsed since [startedAt], in milliseconds.
     */
    private fun elapsedMs(startedAt: Long): Long = (System.nanoTime() - startedAt) / 1_000_000L

    /**
     * The last words of the n-gram context, oldest first.
     *
     * The beginning of sentence marker is not a word and is dropped.
     */
    private fun contextWords(ngramContext: NgramContext, maxContextTokens: Int): List<String> {
        if (maxContextTokens <= 0) return emptyList()
        val words = ngramContext.extractPrevWordsContextArray()
            .map { word -> word.trim() }
            .filter { word -> word.isNotEmpty() && word != NgramContext.BEGINNING_OF_SENTENCE_TAG }
        if (words.size <= maxContextTokens) return words
        return words.subList(words.size - maxContextTokens, words.size)
    }

    /**
     * Builds the chat completions URL.
     *
     * The base URL may already contain the `/v1` segment (`https://api.openai.com/v1`) or
     * not (`https://api.openai.com`): the segment is never duplicated.
     */
    private fun buildUrl(baseUrl: String): String {
        val trimmed = baseUrl.trim().trimEnd('/')
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            throw ProviderConfigurationException(
                "The provider base URL must start with http:// or https://"
            )
        }
        val base = if (pathOf(trimmed).trimEnd('/').endsWith(V1_SEGMENT)) {
            trimmed
        } else {
            trimmed + V1_SEGMENT
        }
        return base + CHAT_COMPLETIONS_PATH
    }

    /**
     * The path of [url], without the query string and without the fragment.
     */
    private fun pathOf(url: String): String {
        val schemeEnd = url.indexOf(SCHEME_SEPARATOR)
        if (schemeEnd < 0) return ""
        val afterScheme = url.substring(schemeEnd + SCHEME_SEPARATOR.length)
        val pathStart = afterScheme.indexOf('/')
        if (pathStart < 0) return ""
        val path = afterScheme.substring(pathStart)
        val cut = path.indexOfFirst { character -> character == '?' || character == '#' }
        return if (cut >= 0) path.substring(0, cut) else path
    }

    /**
     * The host of [url], in lower case and without the brackets of an IPv6 literal.
     */
    private fun hostOf(url: String): String {
        val schemeEnd = url.indexOf(SCHEME_SEPARATOR)
        if (schemeEnd < 0) return ""
        val afterScheme = url.substring(schemeEnd + SCHEME_SEPARATOR.length)
        val authorityEnd = afterScheme.indexOfFirst { character ->
            character == '/' || character == '?' || character == '#'
        }
        val authority = if (authorityEnd < 0) afterScheme else afterScheme.substring(0, authorityEnd)
        val hostAndPort = authority.substringAfterLast('@')
        val host = if (hostAndPort.startsWith("[")) {
            val closing = hostAndPort.indexOf(']')
            if (closing < 0) hostAndPort else hostAndPort.substring(0, closing + 1)
        } else {
            hostAndPort.substringBefore(':')
        }
        return host.trim('[', ']').lowercase()
    }

    /**
     * True when the request may be sent.
     *
     * Plain HTTP is only allowed towards a loopback server (a local Ollama or llama.cpp
     * server): any other host would receive the API key in clear text.
     */
    private fun isTransportAllowed(url: String): Boolean {
        val schemeEnd = url.indexOf(SCHEME_SEPARATOR)
        if (schemeEnd < 0) return false
        val scheme = url.substring(0, schemeEnd).lowercase()
        if (scheme == HTTPS_SCHEME) return true
        if (scheme != HTTP_SCHEME) return false
        return hostOf(url) in LOOPBACK_HOSTS
    }

    /**
     * The API key only travels in the `Authorization` header, never in the body.
     */
    private fun buildHeaders(apiKey: String): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        headers["Content-Type"] = "application/json; charset=utf-8"
        headers["Accept"] = "application/json"
        if (apiKey.isNotBlank()) {
            headers["Authorization"] = "Bearer $apiKey"
        }
        return headers
    }

    /**
     * Turns the answer of the model into candidates, dropping the words that are not usable.
     */
    private fun toCandidates(content: String, limit: Int): List<SuggestionCandidate> {
        if (limit <= 0) return emptyList()
        val words = splitTokens(content)
            .map { token -> token.trim(*TRIM_CHARS.toCharArray()) }
            .filter { word -> word.isNotEmpty() }
            .distinct()
            .take(limit)
        val count = words.size
        return words.mapIndexed { index, word ->
            SuggestionCandidate(
                word = word,
                score = (count - index).toFloat(),
                source = CandidateSource.REMOTE,
                confidence = (1f - index * CONFIDENCE_STEP).coerceAtLeast(0f),
            )
        }
    }

    private fun splitTokens(text: String): List<String> {
        val tokens = mutableListOf<String>()
        val current = StringBuilder()
        for (character in text) {
            if (character.isWhitespace() || character == ',' || character == ';') {
                if (current.isNotEmpty()) {
                    tokens.add(current.toString())
                    current.setLength(0)
                }
            } else {
                current.append(character)
            }
        }
        if (current.isNotEmpty()) {
            tokens.add(current.toString())
        }
        return tokens
    }

    companion object {
        /** Stable identifier of the engine. */
        const val ID: String = "remote"

        /**
         * The provider types the engine can talk to.
         *
         * Every one of them speaks the same OpenAI-compatible chat completions protocol; the
         * type only tells the user interface which server is configured.
         */
        private val SUPPORTED_PROVIDER_TYPES: Set<ProviderType> = setOf(
            ProviderType.OPENAI_COMPATIBLE,
            ProviderType.OLLAMA,
            ProviderType.LLAMACPP_SERVER,
            ProviderType.CUSTOM,
        )

        /** Hosts for which plain HTTP is allowed, because they are local. */
        private val LOOPBACK_HOSTS: Set<String> = setOf("localhost", "127.0.0.1", "::1")

        private const val MIN_TIMEOUT_MS = 1
        private const val V1_SEGMENT = "/v1"
        private const val CHAT_COMPLETIONS_PATH = "/chat/completions"
        private const val HTTP_SCHEME = "http"
        private const val HTTPS_SCHEME = "https"
        private const val SCHEME_SEPARATOR = "://"
        private const val CONFIDENCE_STEP = 0.05f
        private const val TRIM_CHARS = ".,;:!?\"'()[]{}*`…"
    }
}

/**
 * The state of one request, collected while the request runs.
 *
 * The private request method of the engine fills it and the entry of the journal is built from
 * it when the request ends, so that exactly one entry is written per request, whatever its
 * outcome: a refusal, a failure or an answer.
 */
private class ProviderRequestState {

    /** The wall clock time of the request, in milliseconds since the epoch. */
    var timestampMs: Long = 0L

    /** The id of the provider type. */
    var provider: String = ""

    /** The model that was asked for. */
    var model: String = ""

    /** The number of words that were sent. */
    var requestWords: Int = 0

    /** The number of characters that were sent. */
    var requestChars: Int = 0

    /** The HTTP status code of the answer, or null when no answer came. */
    var httpStatus: Int? = null

    /** The reason of the outcome; empty while the outcome is unknown. */
    var reason: String = ""

    /** The content of the request; only there when the option of the journal is on. */
    var requestContent: String? = null

    /** The content of the answer; only there when the option of the journal is on. */
    var responseContent: String? = null

    /**
     * Sets the reason of the outcome, unless a more precise one is already known.
     *
     * The failure of a request that already has a reason keeps it: a refusal of the server is
     * not reported as a plain error.
     */
    fun reasonIfUnknown(reason: String) {
        if (this.reason.isEmpty()) {
            this.reason = reason
        }
    }

    /** The entry of the journal that describes this request. */
    fun toEntry(): ProviderRequestLogEntry = ProviderRequestLogEntry(
        timestampMs = timestampMs,
        provider = provider,
        model = model,
        requestWords = requestWords,
        requestChars = requestChars,
        httpStatus = httpStatus,
        reason = reason.ifEmpty { ProviderRequestLog.REASON_ERROR },
        requestContent = requestContent,
        responseContent = responseContent,
    )
}
