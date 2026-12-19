/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages

import org.futo.inputmethod.latin.R
import org.futo.inputmethod.latin.uix.settings.navigationTargetOf
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The proof that the group of the constructor is a row of the home screen of the
 * settings.
 *
 * The test runs on a plain JVM: the home screen is a list of items, and the route
 * that an item opens is read from the item itself by navigationTargetOf.
 *
 * The list is read directly, without a stub of the platform: the product reads the
 * manufacturer of the device safely (Build.MANUFACTURER.orEmpty() of LatinIME.kt),
 * therefore the field of the platform, which the stub of the unit tests leaves null,
 * never breaks the initialization of the class.
 *
 * The route of the row is compared with the literal "constructor", which is written
 * here and is not taken from the product: the comparison of the route of the row
 * with the route of the product would prove nothing, a swap of the route of the row
 * would pass it.
 */
class HomeConstructorRowTest {

    @Test
    fun theHomeScreenHoldsOneRowOfTheConstructorAndItOpensTheRouteOfTheGroup() {
        // The home screen holds exactly one row of the group of the constructor.
        val rows = HomeScreenLite.settings.filter { it.name == R.string.constructor_menu_title }
        assertEquals(
            "the home screen holds not one row of the group of the constructor",
            1,
            rows.size,
        )

        // The row opens the route of the group of the constructor.
        assertEquals(
            "the row of the group of the constructor opens another route",
            "constructor",
            navigationTargetOf(rows.first()),
        )
    }
}
