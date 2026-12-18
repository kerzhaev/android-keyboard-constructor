/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings

import org.futo.inputmethod.latin.R
import org.futo.inputmethod.latin.uix.settings.pages.VoiceInputMenu
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The tests of the registration of the screens of the settings.
 *
 * They run on a plain JVM: a registration is a route and a screen, so that no
 * Android class and no Robolectric are needed here.
 */
class SettingsNavigatorTest {

    @Test
    fun theScreenOfTheAsrModelIsRegisteredUnderItsOwnRoute() {
        // The route of the screen of the model of the recognition is its own.
        assertEquals("asrProvider", AsrProviderScreenRoute.route)

        // The route opens the screen of the ASR model and no other screen.
        assertEquals("AsrProviderSettingsScreen", AsrProviderScreenRoute.screenName)
    }

    @Test
    fun theMenuOfTheVoiceInputHoldsTheItemOfTheAsrModel() {
        // The item of the model of the recognition is in the menu of the voice input.
        val items = VoiceInputMenu.settings.filter { it.name == R.string.asr_settings_title }
        assertEquals("the menu of the voice input has not one item of the ASR model", 1, items.size)

        // Its subtitle is the tip of the screen of the model.
        assertEquals(R.string.asr_settings_tip, items.first().subtitle)
    }
}
