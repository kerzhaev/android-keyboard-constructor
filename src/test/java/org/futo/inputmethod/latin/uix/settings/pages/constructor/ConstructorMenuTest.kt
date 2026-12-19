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
import org.futo.inputmethod.latin.uix.settings.navigationTargetOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tests of the menu of the constructor.
 *
 * They run on a plain JVM: the menu is a list of items and of routes, so that no
 * Android class and no Robolectric are needed here.
 *
 * The product has two paths to the screens of the constructor: the MENU path (the
 * items of the menu, with the route that each of them opens) and the GRAPH path
 * (the table that the graph of the navigator registers). The tests compare each
 * of them with the table of the six screens, which is written here and not taken
 * from the product, and with each other.
 *
 * The limit of a plain JVM: the composable of a screen cannot be compared with
 * the title of the screen without rendering it. The tests prove the routes, the
 * items of the menu and the distinctness of the six composables; they do not
 * pretend to prove which title stands behind which composable.
 */
class ConstructorMenuTest {

    /**
     * The six routes of the constructor, with the title of the screen that each of
     * them opens.
     *
     * The table is written here and it is not taken from the production code: it
     * is the expectation of the test, so a swap of the titles or of the routes of
     * two screens fails the test.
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
        // The menu of the constructor holds six items.
        assertEquals(6, ConstructorMenu.settings.size)

        // The items of the menu are the six screens of the table, in the order of
        // the table: their titles are the expected ones.
        assertEquals(expectedScreens.map { it.second }, ConstructorMenu.settings.map { it.name })

        // No item of the menu is without a title.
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
    fun everyScreenOfTheConstructorHasTheExpectedTitleAndRoute() {
        // The constructor has six screens.
        assertEquals(6, ConstructorScreens.size)

        // The screens of the product are the six screens of the table.
        assertEquals(expectedScreens.map { it.second }.toSet(), ConstructorScreens.map { it.title }.toSet())

        for ((route, title) in expectedScreens) {
            // One screen only carries the title of the table.
            val screens = ConstructorScreens.filter { it.title == title }
            assertEquals("the title " + title + " is not the title of one screen", 1, screens.size)

            // Its route is the route that the table gives to that title.
            assertEquals(
                "the screen of the title " + title + " has another route",
                route,
                screens.first().route,
            )
        }

        // No screen has the route of another one.
        val own = ConstructorScreens.map { it.route }
        assertEquals(own.size, own.toSet().size)
    }

    @Test
    fun everyItemOfTheMenuOpensTheRouteOfItsScreen() {
        // The MENU path: the item of the menu of a screen opens the route of that
        // screen. The route that the item opens is read from the item itself, and
        // it is compared with the expectation of the table.
        for ((route, title) in expectedScreens) {
            val items = ConstructorMenu.settings.filter { it.name == title }
            assertEquals("the menu holds not one item of the title " + title, 1, items.size)

            val target = navigationTargetOf(items.first())
            assertEquals(
                "the item of the title " + title + " opens another route",
                route,
                target,
            )

            // The GRAPH path: the route that the item opens is a route that the
            // graph of the navigator registers. The menu and the navigator are two
            // paths of the product, and they cannot disagree about a route.
            assertTrue(
                "the route " + target + " that the item of the title " + title
                        + " opens is not registered in the graph of the navigator",
                ConstructorNavGraph.any { it.first == target },
            )
        }
    }

    @Test
    fun everyRouteOfTheGraphIsRegisteredOnceUnderTheExpectedRoutes() {
        // The GRAPH path: the table that the graph of the navigator registers holds
        // the six routes of the table, in the order of the table.
        assertEquals(expectedScreens.map { it.first }, ConstructorNavGraph.map { it.first })

        for (route in expectedScreens.map { it.first }) {
            // The route is registered once.
            val bound = ConstructorNavGraph.filter { it.first == route }
            assertEquals("the route " + route + " is not registered once", 1, bound.size)
        }

        // Every route of the graph opens a screen of its own: the six composables
        // that it holds are six different ones.
        //
        // What this does not prove: the composable behind a route cannot be
        // compared with the title of the screen without rendering it, so the title
        // that stands behind a route is not proved here.
        val screens = ConstructorNavGraph.map { it.second }
        assertEquals(screens.size, screens.toSet().size)
    }

    @Test
    fun theScreenOfTheSpeechIsRegisteredUnderItsOwnRoute() {
        // The route of the synthesis of the speech is its own.
        assertEquals("constructor/tts", ConstructorRoutes.TTS)

        // One screen only carries it.
        val screens = ConstructorScreens.filter { it.route == ConstructorRoutes.TTS }
        assertEquals(1, screens.size)
        val screen = screens.first()

        // Its title is the title of the table.
        assertEquals(R.string.tts_menu_title, screen.title)

        // The item of the menu of that title opens the route of the speech.
        val items = ConstructorMenu.settings.filter { it.name == R.string.tts_menu_title }
        assertEquals(1, items.size)
        assertEquals(ConstructorRoutes.TTS, navigationTargetOf(items.first()))

        // The route of the speech is registered once in the graph of the navigator.
        val bound = ConstructorNavGraph.filter { it.first == ConstructorRoutes.TTS }
        assertEquals(1, bound.size)
    }
}
