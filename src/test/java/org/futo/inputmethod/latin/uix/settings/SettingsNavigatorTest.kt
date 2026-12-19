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
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tests of the registration of the screens of the settings.
 *
 * They run on a plain JVM: a registration is a route and a screen, so that no
 * Android class and no Robolectric are needed here.
 *
 * The product has two paths to the screen of the ASR model: the registration of
 * the screen under its route, and the item of the menu of the voice input that
 * opens that route. The tests compare the two paths with each other, and with
 * the expectations that the tests write themselves: a path that is compared
 * with itself proves nothing.
 *
 * The limit of a plain JVM: the composable of a screen cannot be compared with
 * the title of the screen without rendering it. The tests prove the routes and
 * the names, and they do not pretend to prove which composable stands behind
 * which route.
 */
class SettingsNavigatorTest {

    /** The class of the bytecode that holds the screen of the ASR model. */
    private val asrScreenFile =
        "org.futo.inputmethod.latin.uix.settings.pages.voiceinput.AsrProviderSettingsKt"

    @Test
    fun theScreenOfTheAsrModelIsRegisteredUnderItsOwnRoute() {
        // The route under which the screen of the model of the recognition is
        // registered in the navigation of the settings.
        assertEquals("asrProvider", AsrProviderScreenRoute.route)
    }

    @Test
    fun theItemOfTheVoiceInputOpensTheRouteOfTheScreenOfTheAsrModel() {
        // The menu of the voice input holds one item of the model of the recognition.
        val items = VoiceInputMenu.settings.filter { it.name == R.string.asr_settings_title }
        assertEquals("the menu of the voice input has not one item of the ASR model", 1, items.size)

        // The item opens the screen of the model: it navigates to the route under
        // which that screen is registered. The route of the registration and the
        // route of the item are two different paths of the product: the route of
        // the item is read from the item itself, and it is not taken from the
        // constant of the registration.
        assertEquals(
            "the item of the ASR model opens another route",
            AsrProviderScreenRoute.route,
            navigationTargetOf(items.first()),
        )

        // Its subtitle is the tip of the screen of the model.
        assertEquals(R.string.asr_settings_tip, items.first().subtitle)
    }

    @Test
    fun theNameOfTheScreenIsTheNameOfTheScreenOfTheProduct() {
        // The name of the screen is the name of the composable function of the
        // product: the screen of the model of the recognition is that function.
        assertTrue(
            "the product has no screen named AsrProviderSettingsScreen",
            functionNamesOf(asrScreenFile).contains("AsrProviderSettingsScreen"),
        )

        // The name under which the product registers the screen and opens it is
        // that name.
        assertEquals("AsrProviderSettingsScreen", AsrProviderScreenRoute.screenName)
    }
}
