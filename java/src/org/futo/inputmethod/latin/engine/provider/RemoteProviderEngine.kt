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
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.futo.inputmethod.latin.NgramContext
import org.futo.inputmethod.latin.engine.CandidateSource
import org.futo.inputmethod.latin.engine.SuggestEngine
import org.futo.inputmethod.latin.engine.SuggestRequest
import org.futo.inputmethod.latin.engine.SuggestionCandidate

/**
 * Network suggestion engine.
 *
 * It talks to an OpenAI-compatible chat-completions endpoint (Ollama, vLLM, llama.cpp server or
 * any other compatible server) and turns the answer into remote candidates.
 *
 * Rules implemented here:
 *  - only the last `ai_provider_max_context_tokens` words of the n-gram context are sent;
 *  - the API key only travels in the `Authorization` header of the user provided URL;
 *  - a disabled provider, offline-only mode, a timeout or any failure degrade to an empty list.
 */
class RemoteProviderEngine(
    private val settingsSource: ProviderSettingsSource,
    private val transport: ProviderHttpTransport = ProviderHttpClient.defaultTransport,
    private val logger: ProviderLogger = AndroidProviderLogger,
) : SuggestEngine {

    override val id: String = ID

    override val requiresNetwork: Boolean = true

    override suspend fun suggest(request: SuggestRequest): List<SuggestionCandidate> {
        return try {
            withContext(Dispatchers.IO) {
                requestSuggestions(request)
            }
        } catch (e: TimeoutCancellationException) {
            logger.log("remote provider: the request timed out")
            emptyList()
        } catch (e: CancellationException) {
            // The caller went away: this is not a provider failure, keep the cancellation.
            throw e
        } catch (e: Throwable) {
            logger.log("remote provider: the request failed (${e.javaClass.simpleName})")
            emptyList()
        }
    }

    private suspend fun requestSuggestions(request: SuggestRequest): List<SuggestionCandidate> {
        val config = settingsSource.read()
        if (!config.enabled || config.offlineOnly) {
            // Disabled provider or offline-only mode: no network access at all.
            return emptyList()
        }
        if (config.baseUrl.isBlank() || config.model.isBlank()) {
            logger.log("remote provider: the configuration is incomplete")
            return emptyList()
        }
        val timeoutMs = config.timeoutMs.coerceAtLeast(MIN_TIMEOUT_MS)
        val words = contextWords(request.ngramContext, config.maxContextTokens)
        if (words.isEmpty()) {
            logger.log("remote provider: no context to send")
            return emptyList()
        }
        val httpRequest = ProviderHttpRequest(
            url = buildUrl(config.baseUrl),
            method = "POST",
            headers = buildHeaders(config.apiKey),
            body = ProviderJson.buildChatCompletionBody(config.model, words.joinToString(" ")),
            timeoutMs = timeoutMs,
        )
        val startedAt = System.nanoTime()
        val response = try {
            withTimeout(timeoutMs.toLong()) { transport.execute(httpRequest) }
        } catch (e: TimeoutCancellationException) {
            throw ProviderTimeoutException(timeoutMs)
        } catch (e: IOException) {
            throw ProviderTransportException(e)
        } catch (e: ProviderException) {
            throw e
        } catch (e: Throwable) {
            throw ProviderTransportException(e)
        }
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L
        if (elapsedMs > timeoutMs) {
            // The transport ignored the cancellation, the deadline is enforced here.
            throw ProviderTimeoutException(timeoutMs)
        }
        if (!response.isSuccessful) {
            throw ProviderHttpException(response.statusCode)
        }
        val content = ProviderJson.parseChatCompletionContent(response.body)
            ?: throw ProviderResponseException()
        return toCandidates(content, request.limit)
    }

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

    private fun buildUrl(baseUrl: String): String {
        val trimmed = baseUrl.trim().trimEnd('/')
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            throw ProviderConfigurationException(
                "The provider base URL must start with http:// or https://"
            )
        }
        return trimmed + CHAT_COMPLETIONS_PATH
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

        private const val MIN_TIMEOUT_MS = 1
        private const val CHAT_COMPLETIONS_PATH = "/v1/chat/completions"
        private const val CONFIDENCE_STEP = 0.05f
        private const val TRIM_CHARS = ".,;:!?\"'()[]{}*`…"
    }
}
