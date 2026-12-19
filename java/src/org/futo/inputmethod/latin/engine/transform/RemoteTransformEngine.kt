/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.transform

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.futo.inputmethod.latin.engine.ProviderType
import org.futo.inputmethod.latin.engine.provider.AndroidProviderLogger
import org.futo.inputmethod.latin.engine.provider.ProviderConfig
import org.futo.inputmethod.latin.engine.provider.ProviderEndpoint
import org.futo.inputmethod.latin.engine.provider.ProviderHttpClient
import org.futo.inputmethod.latin.engine.provider.ProviderHttpException
import org.futo.inputmethod.latin.engine.provider.ProviderHttpRequest
import org.futo.inputmethod.latin.engine.provider.ProviderHttpTransport
import org.futo.inputmethod.latin.engine.provider.ProviderJson
import org.futo.inputmethod.latin.engine.provider.ProviderLogger
import org.futo.inputmethod.latin.engine.provider.ProviderResponseException
import org.futo.inputmethod.latin.engine.provider.ProviderSettingsSource
import org.futo.inputmethod.latin.engine.provider.ProviderTimeoutException
import org.futo.inputmethod.latin.engine.provider.ProviderTransportException
import org.futo.inputmethod.latin.network.NetworkPolicy
import org.futo.inputmethod.latin.network.OfflineGuard
import org.futo.inputmethod.latin.network.OfflineOnlyNetworkPolicy

/**
 * The engine that rewrites a text the user handed over, over the network.
 *
 * It talks to the same OpenAI-compatible endpoint as the suggestion engine, with the
 * same transport, the same JSON, the same rule of the endpoint and the same settings
 * of the user. It is a separate operation all the same: it is never mixed with the
 * suggestion strip and it never sees the context of the keyboard.
 *
 * The rules it implements:
 *  - only the text the user handed over and the kind of the operation leave the device;
 *    no keyboard input, no history, no n-gram context, no contacts and no geometry of
 *    the gesture are ever part of the request;
 *  - the offline mode, a disabled provider and a provider whose type is `off` or
 *    unknown forbid the request before the transport is called;
 *  - the state of the master switch of the whole process is never written here: the
 *    publisher of the application owns it, and the request asks the policy of its own
 *    snapshot;
 *  - a custom rewriting without an instruction and a translation without a target
 *    language are refused before the transport is called too;
 *  - an error, a timeout, a non 2xx answer and an answer that cannot be read degrade
 *    to the original text, and no failure reaches the caller; the cancellation of the
 *    caller is kept and propagated;
 *  - the deadline of the caller wins over the configured timeout, and the bound is held
 *    in time: the blocking transport call is interruptible;
 *  - the API key only travels in the `Authorization` header, it is never written to a
 *    log and never part of the text of a failure;
 *  - the journal of the provider is not touched: it belongs to the suggestion path.
 */
class RemoteTransformEngine(
    /** The source of the settings of the provider, read once per request. */
    private val settingsSource: ProviderSettingsSource,
    /**
     * The transport of the request.
     *
     * It is a parameter so that the unit tests substitute a fake: no test of the suite
     * performs a real network call.
     */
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
) : TextTransformEngine {

    override val id: String = ID

    override val requiresNetwork: Boolean = true

    override suspend fun transform(request: TextTransformRequest): TextTransformResult {
        return try {
            withContext(Dispatchers.IO) {
                transformNow(request)
            }
        } catch (e: ProviderTimeoutException) {
            logger.log("remote transform: the request timed out (" + e.timeoutMs + "ms)")
            unchanged(request)
        } catch (e: TimeoutCancellationException) {
            logger.log("remote transform: the request timed out")
            unchanged(request)
        } catch (e: CancellationException) {
            // The caller went away: this is not a provider failure, keep the cancellation.
            throw e
        } catch (e: Exception) {
            // Only the type of the failure is told: the message of a failure may carry the
            // details of the request and the API key.
            logger.log("remote transform: the request failed (" + e.javaClass.simpleName + ")")
            unchanged(request)
        }
    }

    /**
     * The request itself: the refusals first, then the call, then the answer.
     */
    private suspend fun transformNow(request: TextTransformRequest): TextTransformResult {
        val config = settingsSource.read()
        // The state of the master switch of the whole process belongs to its publisher:
        // the rewriting never writes it. The request asks the policy of its own
        // snapshot, the way the other transports do.
        // The type is checked first: "off" (the default) and any unknown type switch the
        // provider off, whatever the "enabled" flag says, so that no text leaves the
        // device by accident.
        if (ProviderType.from(config.type) !in SUPPORTED_PROVIDER_TYPES) {
            logger.log("remote transform: the provider type is off or unknown, no request is sent")
            return unchanged(request)
        }
        if (!config.enabled) {
            logger.log("remote transform: the provider is disabled, no request is sent")
            return unchanged(request)
        }
        if (!OfflineGuard.isAllowed(policyFor(config))) {
            // The master switch is on: the request is refused before the transport is
            // called, so nothing leaves the device.
            logger.log("remote transform: the keyboard works offline, no request is sent")
            return unchanged(request)
        }
        if (config.baseUrl.isBlank() || config.model.isBlank()) {
            logger.log("remote transform: the configuration is incomplete")
            return unchanged(request)
        }
        // The rule of the endpoint has ONE implementation, in [ProviderEndpoint]: the
        // engine asks it and does not decide on its own whether a request may be sent.
        when (ProviderEndpoint.check(config.baseUrl)) {
            ProviderEndpoint.Verdict.ALLOWED -> Unit
            ProviderEndpoint.Verdict.INSECURE -> {
                // Plain HTTP is only allowed towards a local server: the API key would
                // travel in clear text. The message carries neither the key nor the URL.
                logger.log("remote transform: plain HTTP is only allowed for a local server, no request is sent")
                return unchanged(request)
            }
            else -> {
                // The endpoint is not usable: it has no scheme, no host, or a scheme that
                // is neither http nor https.
                logger.log("remote transform: the endpoint of the provider is not usable, no request is sent")
                return unchanged(request)
            }
        }
        // The request is validated before any network call: a request that cannot be
        // answered never opens a connection.
        val content = buildContent(request) ?: return unchanged(request)
        val timeoutMs = effectiveTimeoutMs(request.deadlineMs, config.timeoutMs)
        val httpRequest = ProviderHttpRequest(
            url = ProviderEndpoint.v1Url(config.baseUrl) + CHAT_COMPLETIONS_PATH,
            method = "POST",
            headers = buildHeaders(config.apiKey),
            body = ProviderJson.buildChatCompletionBody(config.model, content),
            timeoutMs = timeoutMs,
        )
        val startedAt = System.nanoTime()
        val response = try {
            withTimeout(timeoutMs.toLong()) {
                // The transport is blocking: runInterruptible lets the cancellation of
                // the caller interrupt the network read instead of waiting for it.
                runInterruptible { transport.execute(httpRequest) }
            }
        } catch (e: TimeoutCancellationException) {
            throw ProviderTimeoutException(timeoutMs)
        } catch (e: CancellationException) {
            // The caller went away: this is not a provider failure, keep the cancellation.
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
        if (!response.isSuccessful) {
            throw ProviderHttpException(response.statusCode)
        }
        val answer = ProviderJson.parseChatCompletionContent(response.body)
            ?: throw ProviderResponseException()
        return toResult(request, answer)
    }

    /**
     * The policy that decides whether the request may leave the device.
     *
     * The injected policy wins. Without one the policy follows the `offline_only`
     * switch of the settings, read with the snapshot of this request.
     */
    private fun policyFor(config: ProviderConfig): NetworkPolicy =
        networkPolicy ?: OfflineOnlyNetworkPolicy { config.offlineOnly }

    /**
     * The effective deadline of the request, in milliseconds.
     *
     * The deadline of the caller wins over the configured timeout, and a deadline that
     * is not positive means that the caller did not impose one: the configured timeout
     * is then the bound. This is the rule of the suggestion path.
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
     * The content of the request: the text of the user and the kind of the operation.
     *
     * Nothing else travels: no keyboard input, no history, no n-gram context, no
     * contacts and no geometry of the gesture. The language of the text stays on the
     * device as well: the model does not need it and it would be one more detail about
     * the user. The content is kept short and readable on purpose, so that the body of
     * the request can be audited at a glance.
     *
     * Returns null when the request cannot be answered: a custom rewriting without an
     * instruction and a translation without a target language are refused here.
     */
    private fun buildContent(request: TextTransformRequest): String? {
        val builder = StringBuilder()
        builder.append("operation: ").append(request.kind.name.lowercase()).append('\n')
        when (request.kind) {
            TransformKind.TRANSLATE -> {
                val targetLanguage = request.targetLanguage?.trim().orEmpty()
                if (targetLanguage.isEmpty()) return null
                builder.append("target language: ").append(targetLanguage).append('\n')
            }
            TransformKind.CUSTOM -> {
                val instruction = request.instruction?.trim().orEmpty()
                if (instruction.isEmpty()) return null
                builder.append("instruction: ").append(instruction).append('\n')
            }
            else -> Unit
        }
        builder.append("text: ").append(request.text)
        return builder.toString()
    }

    /**
     * The API key only travels in the `Authorization` header, never in the body.
     */
    private fun buildHeaders(apiKey: String): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        headers["Content-Type"] = "application/json; charset=utf-8"
        headers["Accept"] = "application/json"
        if (apiKey.isNotBlank()) {
            headers["Authorization"] = "Bearer " + apiKey
        }
        return headers
    }

    /**
     * The result of the rewriting, read from the answer of the model.
     *
     * The main variant is the first one of the answer; the other ones become the
     * alternatives, at most three of them.
     */
    private fun toResult(request: TextTransformRequest, answer: String): TextTransformResult {
        val variants = splitVariants(answer)
        val transformed = variants.firstOrNull() ?: request.text
        val alternatives = variants.drop(1).distinct().take(MAX_ALTERNATIVES)
        return TextTransformResult(
            original = request.text,
            transformed = transformed,
            alternatives = alternatives,
            engineId = ID,
            changed = transformed != request.text,
        )
    }

    /**
     * The variants of the answer.
     *
     * A model that answers with several variants separates them with a blank line or
     * with a line of dashes. The convention is passive: the request stays minimal and
     * carries nothing but the text and the kind of the operation.
     */
    private fun splitVariants(answer: String): List<String> =
        answer.split(VARIANT_SEPARATOR)
            .flatMap { part -> part.split(PARAGRAPH_SEPARATOR) }
            .map { variant -> variant.trim() }
            .filter { variant -> variant.isNotEmpty() }

    /**
     * The result of a request that did not happen or that failed: the text of the user
     * comes back unchanged and nothing is claimed to have changed.
     */
    private fun unchanged(request: TextTransformRequest): TextTransformResult =
        TextTransformResult(
            original = request.text,
            transformed = request.text,
            alternatives = emptyList(),
            engineId = ID,
            changed = false,
        )

    companion object {
        /** Stable identifier of the engine. */
        const val ID: String = "remote_transform"

        /**
         * The provider types the engine can talk to.
         *
         * Every one of them speaks the same OpenAI-compatible chat completions protocol;
         * the type only tells the user interface which server is configured.
         */
        private val SUPPORTED_PROVIDER_TYPES: Set<ProviderType> = setOf(
            ProviderType.OPENAI_COMPATIBLE,
            ProviderType.OLLAMA,
            ProviderType.LLAMACPP_SERVER,
            ProviderType.CUSTOM,
        )

        /** The most variants the result carries besides the main one. */
        private const val MAX_ALTERNATIVES = 3

        private const val MIN_TIMEOUT_MS = 1
        private const val CHAT_COMPLETIONS_PATH = "/chat/completions"

        /** A line of dashes separates two variants of the answer. */
        private val VARIANT_SEPARATOR = Regex("(?m)^[ \t]*-{3,}[ \t]*$")

        /** A blank line separates two variants of the answer. */
        private val PARAGRAPH_SEPARATOR = Regex("\r?\n[ \t]*\r?\n")
    }
}
