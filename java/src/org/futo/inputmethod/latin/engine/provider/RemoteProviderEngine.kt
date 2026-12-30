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
 *    the rule of the endpoint has one implementation, in [ProviderEndpoint];
 *  - the content of the request and of the answer only reaches the journal when the
 *    option `ai_provider_log_write_content` is on, and the API key is redacted from it;
 *    the option `ai_provider_log_content_prefix_only` says whether the journal keeps only
 *    the beginning of the content, and the redaction happens BEFORE the cut;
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
    private val circuitFailureThreshold: Int = DEFAULT_CIRCUIT_FAILURE_THRESHOLD,
    private val circuitCooldownMs: Long = DEFAULT_CIRCUIT_COOLDOWN_MS,
    private val clockMs: () -> Long = System::currentTimeMillis,
) : SuggestEngine {

    private val circuitLock = Any()
    private var circuitEndpointKey: String = ""
    private var consecutiveFailures: Int = 0
    private var circuitOpenUntilMs: Long = 0L

    private fun isCircuitOpen(endpointKey: String): Boolean = synchronized(circuitLock) {
        if (circuitFailureThreshold <= 0 || circuitCooldownMs <= 0L) return false
        if (endpointKey != circuitEndpointKey) {
            circuitEndpointKey = endpointKey
            consecutiveFailures = 0
            circuitOpenUntilMs = 0L
            return false
        }
        clockMs() < circuitOpenUntilMs
    }

    private fun recordCircuitSuccess(endpointKey: String) = synchronized(circuitLock) {
        circuitEndpointKey = endpointKey
        consecutiveFailures = 0
        circuitOpenUntilMs = 0L
    }

    private fun recordCircuitFailure(endpointKey: String) = synchronized(circuitLock) {
        if (circuitFailureThreshold <= 0 || circuitCooldownMs <= 0L) return
        if (endpointKey != circuitEndpointKey) {
            circuitEndpointKey = endpointKey
            consecutiveFailures = 0
            circuitOpenUntilMs = 0L
        }
        consecutiveFailures++
        if (consecutiveFailures >= circuitFailureThreshold) {
            circuitOpenUntilMs = clockMs() + circuitCooldownMs
        }
    }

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
            // The options of the journal are the ones of the settings of the request:
            // they say whether the content of the request and of the answer may be
            // written, and whether the journal keeps only the beginning of it.
            // The content that arrives here is already redacted: the redaction happened
            // above, BEFORE this call, therefore the cut of the journal can never keep
            // a secret.
            ProviderRequestLog.record(state.toEntry(), state.writeContent, state.prefixOnly)
        }
    }

    private suspend fun requestSuggestions(
        request: SuggestRequest,
        state: ProviderRequestState,
    ): List<SuggestionCandidate> {
        val config = settingsSource.read()
        state.provider = config.type
        state.model = config.model
        // The options of the journal come from the settings: they survive a restart of
        // the application and they are off unless the user allowed it.
        state.writeContent = config.logWriteContent
        state.prefixOnly = config.logContentPrefixOnly
        // The engine writes nothing: the state of the master switch belongs to the publisher
        // of the application. The engine asks the policy of its own snapshot below.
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
        // The rule of the endpoint has ONE implementation, in [ProviderEndpoint]: the engine asks
        // it and does not decide on its own whether a request may be sent.
        when (ProviderEndpoint.check(config.baseUrl)) {
            ProviderEndpoint.Verdict.ALLOWED -> Unit
            ProviderEndpoint.Verdict.INSECURE -> {
                // Plain HTTP is only allowed towards a local server: the API key would travel in
                // clear text. The message carries neither the key nor the URL.
                logger.log("remote provider: plain HTTP is only allowed for a local server, no request is sent")
                state.reason = ProviderRequestLog.REASON_INSECURE
                return emptyList()
            }
            else -> {
                // The endpoint is not usable: it has no scheme, no host, or a scheme that is
                // neither http nor https. The configuration of the provider is refused.
                logger.log("remote provider: the endpoint of the provider is not usable, no request is sent")
                state.reason = ProviderRequestLog.REASON_CONFIG
                return emptyList()
            }
        }
        val url = ProviderEndpoint.v1Url(config.baseUrl) + CHAT_COMPLETIONS_PATH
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
        // removed from it: the key never reaches the journal. With the option off the
        // content is not even prepared.
        // The redaction happens HERE, before the content is handed over to the journal:
        // the journal cuts the content afterwards, therefore it can never keep a secret,
        // not even in the first characters.
        state.requestContent = if (config.logWriteContent) {
            ProviderRequestLog.redact(requestText, config.apiKey)
        } else {
            null
        }
        val endpointKey = "${config.baseUrl.trim()}|${config.model.trim()}"
        if (isCircuitOpen(endpointKey)) {
            logger.log("remote provider: circuit breaker open, skipping request")
            state.reason = ProviderRequestLog.REASON_ERROR
            return emptyList()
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
            recordCircuitFailure(endpointKey)
            throw ProviderTimeoutException(timeoutMs)
        } catch (e: CancellationException) {
            // The caller went away: this is not a provider failure, keep the cancellation.
            throw e
        } catch (e: ProviderException) {
            recordCircuitFailure(endpointKey)
            throw e
        } catch (e: IOException) {
            recordCircuitFailure(endpointKey)
            throw ProviderTransportException(e)
        } catch (e: Exception) {
            recordCircuitFailure(endpointKey)
            if (elapsedMs(startedAt) >= timeoutMs) {
                throw ProviderTimeoutException(timeoutMs)
            }
            throw ProviderTransportException(e)
        }
        if (elapsedMs(startedAt) >= timeoutMs) {
            recordCircuitFailure(endpointKey)
            // Second line of defence: the transport ignored the deadline.
            throw ProviderTimeoutException(timeoutMs)
        }
        state.httpStatus = response.statusCode
        // The answer is redacted HERE, before the journal cuts it: the cut of the
        // beginning can never keep a secret.
        state.responseContent = if (config.logWriteContent) {
            ProviderRequestLog.redact(response.body, config.apiKey)
        } else {
            null
        }
        if (!response.isSuccessful) {
            recordCircuitFailure(endpointKey)
            state.reason = ProviderRequestLog.REASON_HTTP
            throw ProviderHttpException(response.statusCode)
        }
        val content = ProviderJson.parseChatCompletionContent(response.body)
            ?: run {
                recordCircuitFailure(endpointKey)
                throw ProviderResponseException()
            }
        recordCircuitSuccess(endpointKey)
        // The answer of the model is kept instead of the raw body when it could be read.
        state.responseContent = if (config.logWriteContent) {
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

        private const val MIN_TIMEOUT_MS = 1
        private const val CHAT_COMPLETIONS_PATH = "/chat/completions"
        private const val CONFIDENCE_STEP = 0.05f
        private const val TRIM_CHARS = ".,;:!?\"'()[]{}*`…"
        private const val DEFAULT_CIRCUIT_FAILURE_THRESHOLD = 3
        private const val DEFAULT_CIRCUIT_COOLDOWN_MS = 30_000L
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

    /**
     * Whether the journal may write the content of the request and of the answer.
     *
     * It is the value of the option of the settings, read with the snapshot of the
     * request: it survives a restart of the application and it is off unless the user
     * allowed it.
     */
    var writeContent: Boolean = false

    /**
     * Whether the journal keeps only the BEGINNING of the content.
     *
     * It is the value of the option of the settings, read with the same snapshot of the
     * request: it survives a restart of the application and it is off unless the user
     * asked for it.
     */
    var prefixOnly: Boolean = false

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
