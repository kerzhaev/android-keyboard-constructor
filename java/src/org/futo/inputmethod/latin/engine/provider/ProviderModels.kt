/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.provider

import android.content.Context
import android.util.Log
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.futo.inputmethod.latin.engine.ProviderSettings
import org.futo.inputmethod.latin.engine.ProviderType
import org.futo.inputmethod.latin.uix.getSetting

/**
 * Snapshot of the provider settings, taken once per request.
 *
 * The API key lives here but it must never leave the process inside anything but the
 * `Authorization` header of the request.
 */
data class ProviderConfig(
    val enabled: Boolean,
    val offlineOnly: Boolean,
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val maxContextTokens: Int,
    val timeoutMs: Int,
    /**
     * The id of the provider type, `off` by default.
     *
     * The engine refuses to work with any type it does not support, whatever the
     * `enabled` flag says, so that no context ever leaves the device.
     */
    val type: String = ProviderType.OFF.id,
    /**
     * Whether the journal of the provider writes the content of the requests and of the
     * answers.
     *
     * It is read from the frozen key `ai_provider_log_write_content`, so the option
     * survives a restart of the application. It is off by default: the content of what
     * the user typed is never written unless the user allowed it.
     */
    val logWriteContent: Boolean = false,
    /**
     * Whether the journal of the provider keeps only the BEGINNING of the content of the
     * requests and of the answers.
     *
     * It is read from the frozen key `ai_provider_log_content_prefix_only`, the way
     * [logWriteContent] is read, so the option survives a restart of the application. It
     * is off by default: a user who never touched the setting keeps the whole content,
     * cut to the limit of the journal.
     */
    val logContentPrefixOnly: Boolean = false,
) {

    /**
     * The API key never appears in the printed snapshot.
     *
     * The generated `toString()` of a data class prints every field: the key would end
     * up in a crash report or in a log line. The snapshot prints the key masked, the
     * way the state of the screen does.
     */
    override fun toString(): String = "ProviderConfig(" +
        "enabled=$enabled, " +
        "offlineOnly=$offlineOnly, " +
        "baseUrl=$baseUrl, " +
        "apiKey=***, " +
        "model=$model, " +
        "maxContextTokens=$maxContextTokens, " +
        "timeoutMs=$timeoutMs, " +
        "type=$type, " +
        "logWriteContent=$logWriteContent, " +
        "logContentPrefixOnly=$logContentPrefixOnly" +
        ")"
}

/**
 * Reads the provider settings.
 *
 * Kept apart from `Context` so that the engine can be exercised by JVM unit tests; the
 * production implementation is [ContextProviderSettingsSource].
 */
fun interface ProviderSettingsSource {
    fun read(): ProviderConfig
}

/**
 * Production settings source, reading the frozen [ProviderSettings] keys.
 */
class ContextProviderSettingsSource(private val context: Context) : ProviderSettingsSource {

    override fun read(): ProviderConfig = ProviderConfig(
        enabled = context.getSetting(ProviderSettings.Enabled),
        offlineOnly = context.getSetting(ProviderSettings.OfflineOnly),
        baseUrl = context.getSetting(ProviderSettings.BaseUrl),
        apiKey = context.getSetting(ProviderSettings.ApiKey),
        model = context.getSetting(ProviderSettings.Model),
        maxContextTokens = context.getSetting(ProviderSettings.MaxContextTokens),
        timeoutMs = context.getSetting(ProviderSettings.TimeoutMs),
        type = context.getSetting(ProviderSettings.Type),
        logWriteContent = context.getSetting(ProviderSettings.LogWriteContent),
        logContentPrefixOnly = context.getSetting(ProviderSettings.LogContentPrefixOnly),
    )
}

/**
 * One HTTP request sent to the provider.
 *
 * [timeoutMs] is the effective deadline of the request: the transport derives its connect
 * and read timeouts from it.
 *
 * The body of the request is EITHER a text ([body]) OR a sequence of bytes
 * ([bodyBytes]): exactly ONE of them is not null. A request that carries both is a
 * programming error and the transport refuses it.
 */
data class ProviderHttpRequest(
    val url: String,
    val method: String,
    val headers: Map<String, String>,
    val body: String?,
    val timeoutMs: Int,
    /**
     * The body of the request, when it is not a text.
     *
     * It is the way a request that carries a binary payload (the audio of a
     * recognition) travels through the ONE HTTP stack of the tree, without a second
     * client and without a second rule of the connection.
     *
     * It is mutually exclusive with [body]: exactly ONE of the two is not null.
     */
    val bodyBytes: ByteArray? = null,
)

/**
 * One HTTP response received from the provider.
 */
data class ProviderHttpResponse(
    val statusCode: Int,
    val body: String,
) {
    val isSuccessful: Boolean
        get() = statusCode in 200..299
}

/**
 * Logging seam. The engine never logs the API key, the request body or the response body.
 */
fun interface ProviderLogger {
    fun log(message: String)
}

/**
 * Default logger, writing to logcat.
 *
 * Logging must never break suggestion generation, so failures are swallowed (logcat is not
 * available in JVM unit tests).
 */
object AndroidProviderLogger : ProviderLogger {

    private const val TAG = "RemoteProvider"

    override fun log(message: String) {
        try {
            Log.d(TAG, message)
        } catch (_: Throwable) {
            // Ignored on purpose.
        }
    }
}

/**
 * Minimal OpenAI-compatible chat-completions JSON support.
 */
object ProviderJson {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    /**
     * Builds the body of an OpenAI-compatible chat completion request.
     *
     * @param model the model name configured by the user
     * @param content the text sent to the model, already reduced to the minimal context
     */
    fun buildChatCompletionBody(model: String, content: String): String {
        return buildJsonObject {
            put("model", model)
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("content", content)
                })
            })
        }.toString()
    }

    /**
     * Extracts the text of the first choice of a chat completion response.
     *
     * Unknown fields are ignored. Returns null when the response cannot be understood.
     */
    fun parseChatCompletionContent(body: String): String? {
        val root = try {
            json.parseToJsonElement(body) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: return null
        val choices = root["choices"] as? JsonArray ?: return null
        val firstChoice = choices.firstOrNull() as? JsonObject ?: return null
        val message = firstChoice["message"] as? JsonObject ?: return null
        val content = message["content"] as? JsonPrimitive ?: return null
        if (!content.isString) return null
        return content.content
    }
}
