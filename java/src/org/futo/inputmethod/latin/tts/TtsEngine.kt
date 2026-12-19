/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.tts

/**
 * The kind of the engine of the synthesis.
 */
enum class TtsEngineKind { SYSTEM, REMOTE }

/**
 * The engine of the synthesis.
 */
interface TtsEngine {

    /** The stable identifier of the engine. */
    val id: String

    /** Whether the engine is the one of the system or the external one. */
    val kind: TtsEngineKind

    /** Whether the engine needs the network to speak. */
    val requiresNetwork: Boolean

    /**
     * Speaks [request] and returns the result.
     *
     * A failure is a result and not an exception: the caller always gets a result, with
     * the error set, when something went wrong.
     */
    suspend fun synthesize(request: TtsRequest): TtsResult
}

/**
 * The configuration of the synthesis, built by the caller.
 *
 * The engine layer never reads the datastore: the screen of the settings reads the
 * values and builds this object, so that the layer of the synthesis stays free of
 * Android and of the settings.
 *
 * The defaults are the ones of a keyboard that never talks to the network: the external
 * engine is off, it has no address and it has no key.
 */
data class TtsConfig(
    /** Whether the user turned the external engine on explicitly. */
    val enabled: Boolean = false,
    /** Whether the keyboard works offline: no synthesis may leave the device. */
    val offlineOnly: Boolean = false,
    /** The address of the service, empty when the user gave none. */
    val baseUrl: String = "",
    /** The key of the user, empty when the user gave none. */
    val apiKey: String = "",
    /** The model of the user. */
    val model: String = "",
    /** The voice of the user. */
    val voice: TtsVoice? = null,
    /** The language of the speech, written as the tag of a locale ("en-US"). */
    val language: String = "",
    /** The deadline of a request of the external engine, in milliseconds. */
    val timeoutMs: Int = DEFAULT_TIMEOUT_MS,
) {

    /**
     * The API key never appears in the printed configuration.
     *
     * The generated `toString()` of a data class prints every field: the key would end
     * up in a crash report or in a log line. The configuration prints the key masked, the
     * way the configuration of the provider does it.
     */
    override fun toString(): String = "TtsConfig(" +
        "enabled=$enabled, " +
        "offlineOnly=$offlineOnly, " +
        "baseUrl=$baseUrl, " +
        "apiKey=***, " +
        "model=$model, " +
        "voice=$voice, " +
        "language=$language, " +
        "timeoutMs=$timeoutMs" +
        ")"

    companion object {
        /** The deadline of a request of the external engine when the caller gave none. */
        const val DEFAULT_TIMEOUT_MS: Int = 15000
    }
}

/**
 * Chooses the engine of the synthesis.
 *
 * The rules of the choice are the rules of the product:
 *  - the engine of the system is the default and it always works: it needs neither the
 *    network nor a key;
 *  - the external engine is off by default: it is used only when the user turned it on
 *    explicitly AND gave an address AND gave a key. An empty address or an empty key
 *    means the engine of the system and no request is ever sent;
 *  - in the offline mode nothing may leave the device: the engine of the system is
 *    returned and the external engine is not even built.
 *
 * The class is plain Kotlin, without any Android dependency, so that the choice is
 * verified on a plain JVM. The engine of the system itself is not verified there: it
 * needs a real `TextToSpeech`.
 */
class TtsEngineSelector(
    /** The engine of the system: the default. */
    private val systemEngine: TtsEngine,
    /**
     * Builds the external engine when the user allowed one.
     *
     * The factory is called only when the rules allow the external engine, so that the
     * external engine does not even exist when the keyboard works offline.
     */
    private val remoteEngineFactory: ((TtsConfig) -> TtsEngine)? = null,
) {

    /**
     * The engine that has to serve [config].
     */
    fun select(config: TtsConfig): TtsEngine {
        if (!config.enabled) {
            // The external engine is off by default.
            return systemEngine
        }
        if (config.offlineOnly) {
            // The keyboard works offline: no synthesis may leave the device.
            return systemEngine
        }
        if (config.baseUrl.isBlank() || config.apiKey.isBlank()) {
            // An address and a key are both needed: the key of the user never travels
            // without the address of his own service.
            return systemEngine
        }
        val factory = remoteEngineFactory ?: return systemEngine
        return factory(config)
    }
}
