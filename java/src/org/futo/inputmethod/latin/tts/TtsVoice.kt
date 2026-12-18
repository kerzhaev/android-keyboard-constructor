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
 * The voice of the synthesis.
 *
 * [id] identifies the voice inside the settings of the user, [name] is the name that the
 * engine of the system and the external service know, and [language] is the language of
 * the voice, written as the tag of a locale ("en-US").
 */
data class TtsVoice(
    val id: String,
    val name: String,
    val language: String,
)
