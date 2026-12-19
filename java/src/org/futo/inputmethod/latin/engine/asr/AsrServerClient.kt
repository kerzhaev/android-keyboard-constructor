/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.asr

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.futo.inputmethod.latin.engine.provider.AndroidProviderLogger
import org.futo.inputmethod.latin.engine.provider.ProviderEndpoint
import org.futo.inputmethod.latin.engine.provider.ProviderHttpClient
import org.futo.inputmethod.latin.engine.provider.ProviderHttpRequest
import org.futo.inputmethod.latin.engine.provider.ProviderHttpTransport
import org.futo.inputmethod.latin.engine.provider.ProviderLogger
import org.futo.inputmethod.latin.network.NetworkPolicy
import org.futo.inputmethod.latin.network.NetworkSwitch
import org.futo.inputmethod.latin.network.OfflineGuard

/**
 * The server of the user: the address, the key and the model.
 *
 * The key travels only in the `Authorization` header of the request: it is never written
 * in the body, never in the url and never in a message or in the text of an exception.
 */
data class AsrServerConfig(
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val timeoutMs: Int = 1500,
) {

    /**
     * The key of the user never appears in the printed configuration.
     *
     * The generated `toString()` of a data class prints every field: the key of the
     * user would end up in a crash report or in a log line. The configuration prints
     * the key masked, exactly like the state and the snapshot of the screen do.
     */
    override fun toString(): String = "AsrServerConfig(" +
        "baseUrl=$baseUrl, " +
        "apiKey=***, " +
        "model=$model, " +
        "timeoutMs=$timeoutMs" +
        ")"
}

/**
 * The outcome of the check of the server of the user.
 */
sealed class AsrServerOutcome {

    /** The server answered and may be used. */
    data class Usable(val statusCode: Int) : AsrServerOutcome()

    /** The request was refused before it was sent: nothing left the device. */
    data class Refused(val reason: String) : AsrServerOutcome()

    /** The request was sent but the server did not answer properly. */
    data class Failed(val reason: String) : AsrServerOutcome()
}

/**
 * Talks to the server of the user.
 *
 * RESERVED: the client is prepared, but NO production code reaches it. The product
 * always recognizes the speech on the device: the choice of the model of the voice
 * input goes through `AsrModelProvider.modelFor`, which never asks the server of the
 * user. The client waits for the task [RESERVED_SERVER_PATH_TASK]: the request of
 * the recognition itself does not exist yet, the client only checks that the server
 * is alive. It must NOT be deleted, that task will need it.
 *
 * The class only checks that the server is usable: the recognition itself is not done
 * here. The transport is a constructor parameter, therefore a unit test can substitute a
 * fake and no test performs a real network call.
 *
 * The rules implemented here:
 *  - the rule of the endpoint has one implementation, in [ProviderEndpoint]: the client
 *    asks it and does not decide on its own whether a request may be sent;
 *  - the policy of the network is the policy of the application: the client asks
 *    [OfflineGuard] and never keeps a second policy of its own;
 *  - the API key only travels in the `Authorization` header;
 *  - a failure never escapes: the caller always gets an outcome and the voice input
 *    falls back to the local path.
 */
@ReservedAsrServerPath
class AsrServerClient(
    private val transport: ProviderHttpTransport = ProviderHttpClient.defaultTransport,
    private val networkPolicy: NetworkPolicy = NetworkSwitch.policy(),
    private val logger: ProviderLogger = AndroidProviderLogger,
) {

    /**
     * Checks that the server of the user answers.
     *
     * The check is the listing of the models of an OpenAI compatible server: it proves
     * that the server is alive, that it accepts the key of the user and that it knows
     * the model of the user. A server that does not answer, that answers with an error or
     * that does not know the model is a failure: the caller falls back to the local path.
     *
     * RESERVED: no production code calls this method, the product never asks the server
     * of the user. It waits for the task [RESERVED_SERVER_PATH_TASK].
     */
    @ReservedAsrServerPath
    suspend fun probe(config: AsrServerConfig): AsrServerOutcome {
        // The rule of the endpoint has ONE implementation: the client asks it and does
        // not decide on its own. A refused endpoint never reaches the transport.
        val verdict = ProviderEndpoint.check(config.baseUrl)
        if (verdict != ProviderEndpoint.Verdict.ALLOWED) {
            logger.log("asr: the endpoint of the server is refused, no request is sent")
            return AsrServerOutcome.Refused(reasonForVerdict(verdict))
        }
        if (config.model.isBlank()) {
            logger.log("asr: the model of the server is not configured, no request is sent")
            return AsrServerOutcome.Refused("the model of the server is not configured")
        }
        // The policy of the application decides: the client never decides on its own
        // that the network is forbidden and it never keeps a second policy.
        if (!OfflineGuard.isAllowed(networkPolicy)) {
            logger.log("asr: the keyboard works offline, the server is not used")
            return AsrServerOutcome.Refused("the keyboard works offline, the server is not used")
        }
        val request = buildRequest(config)
        val response = try {
            withTimeout(effectiveTimeoutMs(config).toLong()) {
                // The transport is blocking: runInterruptible lets the deadline interrupt
                // the network read instead of waiting for a server that never answers.
                runInterruptible { transport.execute(request) }
            }
        } catch (e: TimeoutCancellationException) {
            logger.log("asr: the server of the user did not answer within the deadline")
            return AsrServerOutcome.Failed(
                "the server of the user did not answer within the deadline"
            )
        } catch (e: CancellationException) {
            // The caller went away: this is not a failure of the server, the
            // cancellation is kept.
            throw e
        } catch (e: Exception) {
            // The message of a low level failure may carry the details of the request,
            // therefore it is not propagated: the reason of the resolution is a text
            // without any secret.
            logger.log("asr: the server of the user is unreachable")
            return AsrServerOutcome.Failed("the server of the user is unreachable")
        }
        if (!response.isSuccessful) {
            logger.log("asr: the server of the user answered with an error")
            return AsrServerOutcome.Failed(
                "the server of the user answered with the status " + response.statusCode
            )
        }
        val missing = missingModel(response.body, config.model)
        if (missing != null) {
            logger.log("asr: the server of the user does not know the model of the user")
            return AsrServerOutcome.Failed(missing)
        }
        return AsrServerOutcome.Usable(response.statusCode)
    }

    /**
     * The request that checks the server.
     *
     * The request has no body at all: the key of the user cannot be in it.
     */
    private fun buildRequest(config: AsrServerConfig): ProviderHttpRequest {
        val headers = LinkedHashMap<String, String>()
        headers["Accept"] = "application/json"
        // The key travels only in this header: never in the body, never in the url.
        if (config.apiKey.isNotBlank()) {
            headers["Authorization"] = "Bearer " + config.apiKey
        }
        return ProviderHttpRequest(
            url = ProviderEndpoint.v1Url(config.baseUrl) + MODELS_PATH,
            method = "GET",
            headers = headers,
            body = null,
            timeoutMs = effectiveTimeoutMs(config),
        )
    }

    /**
     * The deadline of the request, in milliseconds.
     */
    private fun effectiveTimeoutMs(config: AsrServerConfig): Int =
        config.timeoutMs.coerceAtLeast(MIN_TIMEOUT_MS)

    /**
     * Why the endpoint of the server was refused.
     */
    private fun reasonForVerdict(verdict: ProviderEndpoint.Verdict): String = when (verdict) {
        ProviderEndpoint.Verdict.ALLOWED -> "the endpoint of the server is usable"
        ProviderEndpoint.Verdict.EMPTY -> "the endpoint of the server is empty"
        ProviderEndpoint.Verdict.NO_SCHEME -> "the endpoint of the server has no scheme"
        ProviderEndpoint.Verdict.EMPTY_HOST -> "the endpoint of the server has no host"
        ProviderEndpoint.Verdict.UNSUPPORTED_SCHEME ->
            "the endpoint of the server uses a scheme that is neither http nor https"
        ProviderEndpoint.Verdict.INSECURE ->
            "the plain http of the endpoint is only allowed towards a local server"
    }

    /**
     * The reason why the model of the user is not usable on the server, or null when it is.
     *
     * A server that does not answer with the list of its models is not refused: only a
     * list that does not hold the model of the user is a failure.
     */
    private fun missingModel(body: String, model: String): String? {
        val ids = modelIds(body)
        if (ids.isNullOrEmpty()) {
            return null
        }
        if (ids.any { id -> id == model }) {
            return null
        }
        return "the server of the user does not offer the model '" + model + "'"
    }

    /**
     * The models of the server, or null when the answer does not hold a list.
     */
    private fun modelIds(body: String): List<String>? {
        val root = try {
            Json.parseToJsonElement(body) as? JsonObject
        } catch (e: Exception) {
            null
        } ?: return null
        val data = root["data"] as? JsonArray ?: return null
        val ids = mutableListOf<String>()
        for (element in data) {
            val id = (element as? JsonObject)?.get("id") as? JsonPrimitive ?: continue
            if (id.isString) {
                ids.add(id.content)
            }
        }
        return ids
    }

    private companion object {
        /** The path that lists the models of an OpenAI compatible server. */
        const val MODELS_PATH = "/models"

        const val MIN_TIMEOUT_MS = 1
    }
}

/**
 * The backend that recognizes the speech on the server of the user.
 *
 * RESERVED: the backend is prepared, but NO production code reaches it. The product
 * recognizes the speech on the device. It waits for the task
 * [RESERVED_SERVER_PATH_TASK].
 *
 * The server never breaks the voice input: when it cannot be used, the resolution falls
 * back to the local path and says why.
 */
@ReservedAsrServerPath
class ServerAsrProvider(
    private val client: AsrServerClient,
) : AsrProvider {

    override val id: String = ID

    override val requiresNetwork: Boolean = true

    override suspend fun resolve(selection: AsrSelection): AsrResolution {
        val config = selection.server
        if (config == null) {
            return localResolution("the server of the user is not configured")
        }
        return when (val outcome = client.probe(config)) {
            is AsrServerOutcome.Usable -> AsrResolution(
                mode = AsrMode.SERVER,
                localPackageKey = null,
                server = config,
                usedFallback = false,
                reason = null,
            )
            is AsrServerOutcome.Refused -> localResolution(outcome.reason)
            is AsrServerOutcome.Failed -> localResolution(outcome.reason)
        }
    }

    /**
     * The local path, used when the server of the user cannot be used.
     */
    private fun localResolution(reason: String): AsrResolution = AsrResolution(
        mode = AsrMode.LOCAL,
        localPackageKey = null,
        server = null,
        usedFallback = true,
        reason = reason,
    )

    companion object {
        /** Stable identifier of the backend. */
        const val ID: String = "asr_server"
    }
}
