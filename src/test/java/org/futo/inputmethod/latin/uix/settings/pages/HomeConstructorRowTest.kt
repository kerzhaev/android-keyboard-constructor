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
import org.junit.BeforeClass
import org.junit.Test
import java.lang.reflect.Field

/**
 * The proof that the group of the constructor is a row of the home screen of the
 * settings.
 *
 * The test runs on a plain JVM: the home screen is a list of items, and the route
 * that an item opens is read from the item itself by navigationTargetOf.
 *
 * The route of the row is compared with the literal "constructor", which is written
 * here and is not taken from the product: the comparison of the route of the row
 * with the route of the product would prove nothing, a swap of the route of the row
 * would pass it.
 */
class HomeConstructorRowTest {

    companion object {

        /**
         * The list of the home screen can be built on a plain JVM only if the stub of
         * the platform carries a manufacturer.
         *
         * The product reads Build.MANUFACTURER while it initializes (the constant
         * UseTransparentNavbar of LatinIME.kt), and the stub of the platform that the
         * unit tests run against has no manufacturer: without one the initialization
         * of the home screen fails with a NullPointerException, and the list of the
         * home screen cannot be read at all.
         *
         * The field of the platform is final, therefore the plain reflection refuses
         * to write it; the write goes through sun.misc.Unsafe, which the JDK still
         * carries. The write happens before the home screen is touched, and it changes
         * nothing of the product: the manufacturer of the stub is the name of nobody.
         */
        @BeforeClass
        @JvmStatic
        fun giveTheStubOfThePlatformAManufacturer() {
            val field = Class.forName("android.os.Build").getDeclaredField("MANUFACTURER")
            val unsafeClass = Class.forName("sun.misc.Unsafe")
            val theUnsafe = unsafeClass.getDeclaredField("theUnsafe")
            theUnsafe.isAccessible = true
            val unsafe = theUnsafe.get(null)
            val base = unsafeClass.getMethod("staticFieldBase", Field::class.java).invoke(unsafe, field)
            val offset = unsafeClass.getMethod("staticFieldOffset", Field::class.java).invoke(unsafe, field)
            unsafeClass.getMethod("putObject", Any::class.java, Long::class.java, Any::class.java)
                .invoke(unsafe, base, offset, "futo")
        }
    }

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
