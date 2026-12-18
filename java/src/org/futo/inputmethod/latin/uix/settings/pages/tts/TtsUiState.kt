/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.tts

import org.futo.inputmethod.latin.tts.TtsVoice

/**
 * The engine of the synthesis the user chose.
 *
 * The ids are the ones that are written in the setting `tts_engine`. The engine
 * of the system is the default: it needs neither the network nor a key, so it
 * always works.
 */
enum class TtsEngineChoice(val id: String) {

    /** The engine of the system of Android. */
    SYSTEM("system"),

    /** The external engine: a service of the user, with an address and a key. */
    REMOTE("remote");

    companion object {

        /**
         * The engine of an id of the settings.
         *
         * An id that is not known is read as the engine of the system: the screen
         * never refuses to open because of a value that another version of the
         * application wrote.
         */
        fun from(id: String): TtsEngineChoice =
            entries.firstOrNull { it.id == id.trim().lowercase() } ?: SYSTEM
    }
}

/**
 * The warnings the screen of the synthesis shows.
 *
 * They are plain values: the view model decides which of them apply to the
 * current values and the screen only renders the text of them.
 */
enum class TtsWarning {

    /** The keyboard works offline: no synthesis may leave the device. */
    OFFLINE_MODE,

    /** The external engine has no address. */
    MISSING_ADDRESS,

    /** The external engine has no key. */
    MISSING_KEY,

    /** The external engine cannot be used: the engine of the system is used instead. */
    REMOTE_UNUSABLE,
}

/**
 * The outcome of the check of the engine.
 *
 * A failure is a message and not an exception: the screen never crashes.
 */
enum class TtsMessage {

    /** The engine spoke the test text. */
    OK,

    /** The engine refused to speak the test text. */
    FAILED,

    /** The engine failed in an unexpected way. */
    ERROR,
}

/**
 * The state of the screen of the synthesis.
 *
 * It holds the values the user sees, the voices of the system and the outcome of
 * the last check.
 *
 * The API key is the only secret among them: it is never printed, see
 * [toString].
 */
data class TtsUiState(
    /** The engine the user chose. */
    val engine: TtsEngineChoice = TtsEngineChoice.SYSTEM,
    /** The address of the external service. */
    val baseUrl: String = "",
    /** The key of the user; it is only shown masked. */
    val apiKey: String = "",
    /** The model of the user. */
    val model: String = "",
    /**
     * The voice the user chose.
     *
     * It is the id of a voice of the system when the engine is the one of the
     * system, and the name that the external service knows when it is the
     * external one.
     */
    val voiceId: String = "",
    /** The voices of the system of Android. */
    val systemVoices: List<TtsVoice> = emptyList(),
    /** The master switch of the network: when it is on, nothing may leave the device. */
    val offlineOnly: Boolean = false,
    /** True while the check is running. */
    val busy: Boolean = false,
    /** The warnings of the current values. */
    val warnings: List<TtsWarning> = emptyList(),
    /** True when the external engine can be used with the current values. */
    val remoteUsable: Boolean = false,
    /** The id of the engine that really serves the current values. */
    val effectiveEngineId: String = TtsEngineChoice.SYSTEM.id,
    /** The outcome of the last check, null when there was none. */
    val message: TtsMessage? = null,
    /** The detail of the last check: the reason of a failure, never the key. */
    val detail: String? = null,
    /** True when the field of the API key must be masked. */
    val apiKeyMasked: Boolean = true,
) {

    /**
     * The API key never appears in the printed state.
     *
     * The state is printed by the crash reports and by the debug logs: the key
     * must not be a part of it.
     */
    override fun toString(): String = "TtsUiState(" +
        "engine=${engine.id}, " +
        "baseUrl=$baseUrl, " +
        "apiKey=***, " +
        "model=$model, " +
        "voiceId=$voiceId, " +
        "systemVoices=${systemVoices.size}, " +
        "offlineOnly=$offlineOnly, " +
        "busy=$busy, " +
        "warnings=$warnings, " +
        "remoteUsable=$remoteUsable, " +
        "effectiveEngineId=$effectiveEngineId, " +
        "message=$message, " +
        "detail=$detail, " +
        "apiKeyMasked=$apiKeyMasked" +
        ")"
}
