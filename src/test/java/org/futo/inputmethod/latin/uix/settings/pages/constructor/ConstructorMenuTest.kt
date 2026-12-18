/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.uix.settings.pages.constructor

import org.futo.inputmethod.latin.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tests of the menu of the constructor.
 *
 * They run on a plain JVM: the menu is a list of items and of routes, so that no
 * Android class and no Robolectric are needed here.
 */
class ConstructorMenuTest {

    /**
     * The six routes of the constructor, with the title of the screen that each of
     * them opens.
     *
     * The table is written here and it is not taken from the production code: it
     * is the expectation of the test, so a swap of two screens fails the test.
     */
    private val expectedScreens = listOf(
        "constructor/provider" to R.string.constructor_provider_title,
        "constructor/catalog" to R.string.constructor_catalog_title,
        "constructor/providerLog" to R.string.constructor_provider_log_title,
        "constructor/quality" to R.string.constructor_quality_title,
        "constructor/transform" to R.string.constructor_transform_title,
        "constructor/tts" to R.string.tts_menu_title,
    )

    @Test
    fun theMenuHoldsExactlyTheSixItemsOfTheConstructor() {
        assertEquals(6, ConstructorScreens.size)
        assertEquals(6, ConstructorMenu.settings.size)

        // The items of the menu are the items of the six screens, in the same order.
        assertEquals(ConstructorScreens.map { it.setting }, ConstructorMenu.settings)
        for (item in ConstructorMenu.settings) {
            assertTrue("an item of the menu has no title", item.name != 0)
        }
    }

    @Test
    fun theRoutesOfTheConstructorAreTheExpectedOnes() {
        // The routes and their order are the expected ones.
        assertEquals(expectedScreens.map { it.first }, ConstructorRoutes.ALL)

        // Every route of the constructor is different and not empty.
        val routes = ConstructorRoutes.ALL
        assertEquals(routes.size, routes.toSet().size)
        for (route in routes) {
            assertTrue("a route of the constructor is empty", route.isNotEmpty())
        }
    }

    @Test
    fun everyItemOfTheMenuOpensItsOwnRoute() {
        for (screen in ConstructorScreens) {
            // The item of the screen is the item of the menu.
            assertEquals(screen.title, screen.setting.name)

            // Its route is one of the routes of the constructor.
            assertTrue(
                "the route " + screen.route + " is not a route of the constructor",
                ConstructorRoutes.ALL.contains(screen.route)
            )
        }

        // Every screen has its own route.
        val own = ConstructorScreens.map { it.route }
        assertEquals(own.size, own.toSet().size)
        assertEquals(ConstructorRoutes.ALL.toSet(), own.toSet())
    }

    @Test
    fun everyRouteOpensItsOwnScreen() {
        // The graph of the navigator is built out of the list of the screens: the
        // binding of a route to its screen lives in ONE place, and this test pins it.
        // A swap of two screens would fail here.
        assertEquals(ConstructorScreens.size, ConstructorNavGraph.size)
        assertEquals(ConstructorRoutes.ALL, ConstructorNavGraph.map { it.first })

        for ((route, title) in expectedScreens) {
            // The route is registered once.
            val bound = ConstructorNavGraph.filter { it.first == route }
            assertEquals("the route " + route + " is not registered once", 1, bound.size)

            // The route opens the screen of its own title: the title is what tells
            // the screens apart, and the table above is the expectation.
            val screens = ConstructorScreens.filter { it.route == route }
            assertEquals("the route " + route + " has not one screen", 1, screens.size)
            assertEquals("the route " + route + " opens another screen", title, screens.first().title)

            // The graph opens exactly that screen under that route.
            assertSame(
                "the route " + route + " opens another screen",
                screens.first().screen,
                bound.first().second
            )
        }
    }

    @Test
    fun everyScreenOfTheConstructorIsItsOwn() {
        // No route opens the screen of another one.
        val screens = ConstructorScreens.map { it.screen }
        assertEquals(screens.size, screens.toSet().size)

        // No screen of the constructor carries the title of another one.
        val titles = ConstructorScreens.map { it.title }
        assertEquals(titles.size, titles.toSet().size)
    }

    @Test
    fun theScreenOfTheSpeechIsRegisteredUnderItsOwnRoute() {
        // The route of the synthesis of the speech is its own.
        assertEquals("constructor/tts", ConstructorRoutes.TTS)

        // One screen only carries it.
        val screens = ConstructorScreens.filter { it.route == ConstructorRoutes.TTS }
        assertEquals(1, screens.size)
        val screen = screens.first()

        // Its title is the title of its item of the menu, and it is its own title.
        assertEquals(R.string.tts_menu_title, screen.title)
        assertEquals(screen.title, screen.setting.name)
        assertEquals(1, ConstructorScreens.count { it.title == screen.title })

        // The graph of the navigator opens the screen of the speech under the
        // route of the speech, and under no other route.
        val bound = ConstructorNavGraph.filter { it.first == ConstructorRoutes.TTS }
        assertEquals(1, bound.size)
        assertSame(screen.screen, bound.first().second)
    }
}
